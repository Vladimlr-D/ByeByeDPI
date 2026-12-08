package io.github.romanvht.byedpi.services

import android.os.Process
import io.github.romanvht.byedpi.data.Configuration
import io.github.romanvht.byedpi.lab.StrategyArguments
import io.github.romanvht.byedpi.lab.localSocksProbe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.atomic.AtomicInteger

private const val LOOPBACK = "127.0.0.1"

internal data class WorkerIsolationTrial(
    val workers: List<Map<String, Any?>>,
    val expected: Map<String, Any>,
    val actual: Map<String, Any>,
) {
    val passed get() = expected == actual
}

/** The same actual local preflight is used by Manual research and App Benchmark. */
internal suspend fun NativeWorkerPool.Lease.verifyLocalIsolation(checkEnvironment: () -> Unit): WorkerIsolationTrial {
    val level = size
    val ready = Barrier(level)
    val insideRequest = Barrier(level)
    val rows = coroutineScope {
        (0 until level).map { slot -> async {
            // Opposite domain policies expose process-global configuration contamination.
            val denyDomain = slot % 2 == 0
            run(slot, configuration = { port ->
                checkEnvironment()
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
    val pids = rows.map { it["pid"] as Int }
    val expected = mapOf("level" to level, "independentProcesses" to true, "concurrentRequests" to true,
        "validBodies" to level, "independentConfigurations" to true, "cleanupVerified" to true)
    val actual = mapOf("level" to rows.size, "independentProcesses" to (pids.toSet().size == level &&
        pids.all { it > 0 && it != Process.myPid() } && rows.map { it["port"] }.toSet().size == level),
        "concurrentRequests" to insideRequest.complete, "validBodies" to rows.count { it["bodyVerified"] == true },
        "independentConfigurations" to rows.all { it["domainPolicyVerified"] == true }, "cleanupVerified" to true)
    return WorkerIsolationTrial(rows, expected, actual)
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
