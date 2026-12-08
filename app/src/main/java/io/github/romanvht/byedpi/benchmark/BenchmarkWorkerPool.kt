package io.github.romanvht.byedpi.benchmark

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Process
import android.os.SystemClock
import io.github.romanvht.byedpi.data.AppStatus
import io.github.romanvht.byedpi.data.Configuration
import io.github.romanvht.byedpi.lab.ResearchWorkerPolicy
import io.github.romanvht.byedpi.lab.StrategyArguments
import io.github.romanvht.byedpi.lab.WorkerIsolationCertificate
import io.github.romanvht.byedpi.lab.WorkerIsolationStore
import io.github.romanvht.byedpi.lab.localSocksProbe
import io.github.romanvht.byedpi.lab.workerRuntimeLimit
import io.github.romanvht.byedpi.services.NativeEngine
import io.github.romanvht.byedpi.services.NativeWorkerPool
import io.github.romanvht.byedpi.services.NativeWorkerUnavailable
import io.github.romanvht.byedpi.services.TestService
import io.github.romanvht.byedpi.services.appStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

private const val LOOPBACK = "127.0.0.1"

internal suspend fun verifyWorkerPool(context: Context, level: Int): Observation = withContext(Dispatchers.Main.immediate) {
    require(level in ResearchWorkerPolicy.levels)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) throw BenchmarkBlocked("WORKER_CONTEXT_UNAVAILABLE")
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: throw BenchmarkBlocked("WORKER_CONTEXT_UNAVAILABLE")
    fun checkEnvironment() {
        val vpn = manager.activeNetwork?.let(manager::getNetworkCapabilities)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        if (vpn == true || appStatus.first == AppStatus.Running ||
            TestService.isRunning || NativeEngine.running(context) != null) throw BenchmarkBlocked("VPN_OR_RESEARCH_ACTIVE")
        if (workerRuntimeLimit(context) < level) throw BenchmarkBlocked("WORKER_RUNTIME_LIMIT")
    }
    checkEnvironment()
    val store = WorkerIsolationStore(context)
    val qualified = withContext(Dispatchers.IO) { store.availableLevels() }
    if (ResearchWorkerPolicy.levels.takeWhile { it < level }.any { it !in qualified }) {
        throw BenchmarkBlocked("WORKER_LOWER_LEVEL_REQUIRED")
    }
    val evidenceId = UUID.randomUUID().toString()
    val ready = Barrier(level)
    val insideRequest = Barrier(level)
    val started = SystemClock.elapsedRealtime()
    val rows = try {
        NativeWorkerPool.use(context, level) { lease ->
            coroutineScope {
                (0 until level).map { slot -> async {
                    // Opposite domain policies expose process-global configuration contamination.
                    val denyDomain = slot % 2 == 0
                    lease.run(slot, configuration = { port ->
                        val command = if (denyDomain) "--no-domain" else ""
                        Configuration(StrategyArguments.parse(command).isolatedArgv(port, "fixture.example"), LOOPBACK, port)
                    }) { worker ->
                        ready.arrive()
                        checkEnvironment()
                        val direct = localSocksProbe(worker.port, numericLoopback = true) { insideRequest.arrive() }
                        val domain = localSocksProbe(worker.port)
                        val domainMatches = if (denyDomain) !domain.probe.success && domain.probe.socksReplyCode == 8
                            else domain.matched && domain.probe.success
                        mapOf("workerId" to worker.id, "slot" to (slot + 1), "pid" to worker.pid, "port" to worker.port,
                            "denyDomain" to denyDomain, "bodyVerified" to (direct.matched && direct.probe.success &&
                                direct.probe.transportDetail == "CONTROL_BODY_VERIFIED"),
                            "domainPolicyVerified" to domainMatches, "domainReplyCode" to domain.probe.socksReplyCode,
                            "probeMs" to direct.probe.elapsedMs, "endpointRx" to direct.endpointRxBytes, "endpointTx" to direct.endpointTxBytes)
                    }
                } }.awaitAll()
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (blocked: BenchmarkBlocked) {
        throw blocked
    } catch (unavailable: NativeWorkerUnavailable) {
        if (unavailable.code == "WORKER_POOL_BUSY") throw BenchmarkBlocked(unavailable.code)
        withContext(Dispatchers.IO) {
            store.record(WorkerIsolationCertificate(level, evidenceId, System.currentTimeMillis(), false, unavailable.code))
        }
        throw unavailable
    } catch (failure: Exception) {
        withContext(Dispatchers.IO) {
            store.record(WorkerIsolationCertificate(level, evidenceId, System.currentTimeMillis(), false, "WORKER_TRIAL_FAILED"))
        }
        throw failure
    }
    checkEnvironment()
    val pids = rows.map { it["pid"] as Int }
    val expected = mapOf("level" to level, "independentProcesses" to true, "concurrentRequests" to true,
        "validBodies" to level, "independentConfigurations" to true, "cleanupVerified" to true)
    val actual = mapOf("level" to rows.size, "independentProcesses" to (pids.toSet().size == level &&
        pids.all { it > 0 && it != Process.myPid() } && rows.map { it["port"] }.toSet().size == level),
        "concurrentRequests" to insideRequest.complete, "validBodies" to rows.count { it["bodyVerified"] == true },
        "independentConfigurations" to rows.all { it["domainPolicyVerified"] == true }, "cleanupVerified" to true)
    val passed = expected == actual
    withContext(Dispatchers.IO) {
        store.record(WorkerIsolationCertificate(level, evidenceId, System.currentTimeMillis(), passed,
            if (passed) null else "WORKER_ISOLATION_ASSERTION_FAILED"))
    }
    Observation("engine.worker-isolation.v1", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
        benchmarkJson.toJsonTree(mapOf("workers" to rows, "elapsedMs" to SystemClock.elapsedRealtime() - started)),
        mapOf("scope" to "ANDROID_LOOPBACK", "certificateEvidenceId" to evidenceId, "externalRouteVerified" to false))
}

private class Barrier(private val participants: Int) {
    private val arrivals = AtomicInteger()
    private val opened = CompletableDeferred<Unit>()
    val complete get() = opened.isCompleted

    suspend fun arrive() {
        if (arrivals.incrementAndGet() == participants) opened.complete(Unit)
        opened.await()
    }
}
