package io.github.romanvht.byedpi.benchmark

import android.content.Context
import android.os.Process
import android.os.SystemClock
import io.github.romanvht.byedpi.data.Configuration
import io.github.romanvht.byedpi.lab.*
import io.github.romanvht.byedpi.services.NativeWorkerPool
import io.github.romanvht.byedpi.services.NativeWorkerUnavailable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/** Only fixed local test configurations. Scenario files cannot supply argv or destinations. */
internal enum class LocalNonceBenchmarkProfile(val command: String) {
    NEUTRAL(""), SPLIT("-s1"),
}

internal suspend fun verifyNativeLocalNonce(context: Context, level: Int,
                                           profile: LocalNonceBenchmarkProfile): Observation = withContext(Dispatchers.Main.immediate) {
    require(level in setOf(1, 8))
    fun checkEnvironment() {
        requireIdleWorkerBenchmark(context)
        ResearchWorkerPolicy(true, level).admission(productionWorkerLimits(context)).blocker?.let {
            throw BenchmarkBlocked(it)
        }
        if (researchSocketExecutor.hasUnverifiedCleanup) throw BenchmarkBlocked("PROBE_IO_CLEANUP_UNVERIFIED")
    }
    checkEnvironment()
    val started = SystemClock.elapsedRealtime()
    val arrivals = AtomicInteger()
    val ready = CompletableDeferred<Unit>()
    val rows = try {
        NativeWorkerPool.use(context, level) { lease ->
            coroutineScope {
                (0 until level).map { slot -> async {
                    lease.run(slot, configuration = { port ->
                        checkEnvironment()
                        Configuration(StrategyArguments.parse(profile.command).isolatedArgv(port, "fixture.example"),
                            "127.0.0.1", port)
                    }) { worker ->
                        if (arrivals.incrementAndGet() == level) ready.complete(Unit)
                        ready.await()
                        checkEnvironment()
                        // Paired diagnostic measurements on the same worker.
                        // Balance order by slot; neither result is a fallback for the other.
                        suspend fun http() = localSocksProbe(worker.port, numericLoopback = true)
                        suspend fun nonce() = localNonceSocksProbeWithClock(worker.port, SystemClock::elapsedRealtime)
                        val (old, next) = if (slot % 2 == 0) {
                            val h = http()
                            checkEnvironment()
                            h to nonce()
                        } else {
                            val n = nonce()
                            checkEnvironment()
                            http() to n
                        }
                        checkEnvironment()
                        mapOf("slot" to slot + 1, "pid" to worker.pid, "port" to worker.port,
                            "workerId" to worker.id, "order" to if (slot % 2 == 0) "HTTP_NONCE" else "NONCE_HTTP",
                            "httpVerified" to (old.matched && old.probe.success &&
                                old.probe.transportDetail == "CONTROL_BODY_VERIFIED"),
                            "httpDetail" to old.probe.transportDetail, "httpShape" to old.requestShape?.name,
                            "httpMs" to old.probe.elapsedMs, "httpEndpointState" to old.endpointState.name,
                            "nonceVerified" to next.verified, "nonceDetail" to next.probe.transportDetail,
                            "nonceMs" to next.probe.elapsedMs, "nonceEndpointState" to next.endpointState.name,
                            "nonceShape" to next.requestShape?.name, "nonceEndpointRxBytes" to next.endpointRxBytes,
                            "nonceEndpointTxBytes" to next.endpointTxBytes)
                    }
                } }.awaitAll()
            }
        }
    } catch (unavailable: NativeWorkerUnavailable) {
        if (unavailable.code == "WORKER_POOL_BUSY") throw BenchmarkBlocked(unavailable.code)
        throw unavailable
    }
    checkEnvironment()
    val pids = rows.map { it["pid"] as Int }
    val expected = mapOf("level" to level, "independentProcesses" to true,
        "workersReadyTogether" to true, "nonceVerified" to level, "cleanupConfirmed" to true)
    val actual = mapOf("level" to rows.size, "independentProcesses" to (pids.toSet().size == level &&
        pids.all { it > 0 && it != Process.myPid() } && rows.map { it["port"] }.toSet().size == level),
        "workersReadyTogether" to ready.isCompleted, "nonceVerified" to rows.count { it["nonceVerified"] == true },
        "cleanupConfirmed" to (NativeWorkerPool.cleanupConfirmed && !researchSocketExecutor.hasUnverifiedCleanup))
    Observation("engine.local-nonce.v1", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
        benchmarkJson.toJsonTree(mapOf("profile" to profile.name, "workers" to rows, "elapsedMs" to
            SystemClock.elapsedRealtime() - started, "httpVerified" to rows.count { it["httpVerified"] == true })),
        mapOf("scope" to "ANDROID_LOOPBACK", "externalRouteVerified" to false,
            "workingMemoryWritten" to false, "productionControlChanged" to false))
}
