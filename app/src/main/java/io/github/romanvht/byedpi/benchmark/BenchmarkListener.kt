package io.github.romanvht.byedpi.benchmark

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Process
import io.github.romanvht.byedpi.data.AppStatus
import io.github.romanvht.byedpi.data.Configuration
import io.github.romanvht.byedpi.lab.localSocksProbe
import io.github.romanvht.byedpi.lab.StrategyArguments
import io.github.romanvht.byedpi.services.NativeEngine
import io.github.romanvht.byedpi.services.TestService
import io.github.romanvht.byedpi.services.appStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicBoolean

private const val HOST = "127.0.0.1"
private const val COMMAND = "-d1 -s6+s -s15+s -s20+s -s30+s"
private val cleanupFailed = AtomicBoolean()

/** Fixed loopback endpoint and a separate bound process. No caller-supplied host, command or port. */
internal suspend fun verifyBenchmarkListener(context: Context): Observation = withContext(Dispatchers.Main.immediate) {
    if (cleanupFailed.get()) throw BenchmarkBlocked("PREVIOUS_WORKER_STOP_UNVERIFIED")
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) throw BenchmarkBlocked("NETWORK_CONTEXT_UNAVAILABLE")
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    fun conflict() = TestService.isRunning || appStatus.first == AppStatus.Running ||
        NativeEngine.running(context) != null || manager.activeNetwork?.let(manager::getNetworkCapabilities)
            ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    if (conflict()) throw BenchmarkBlocked("VPN_OR_RESEARCH_ACTIVE")

    val port = withContext(Dispatchers.IO) {
        ServerSocket().use { it.bind(InetSocketAddress(HOST, 0)); it.localPort }
    }
    val args = StrategyArguments.parse(COMMAND).isolatedArgv(port, "fixture.example")
    val worker = NativeEngine(context, foreground = false, appBenchmark = true)
    try {
        try {
            worker.start(Configuration(args, HOST, port))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            throw BenchmarkBlocked("LISTENER_NOT_READY")
        }
        if (conflict()) throw BenchmarkBlocked("NETWORK_CONTEXT_CHANGED")
        val workerPid = worker.processId
        val endpointObservation = localSocksProbe(port)
        val probe = endpointObservation.probe
        if (conflict()) throw BenchmarkBlocked("NETWORK_CONTEXT_CHANGED")
        val expected = mapOf("fixedArguments" to true, "separateProcess" to true, "endpointObservedRequest" to true,
            "httpStatus" to 200, "probeSucceeded" to true)
        val actual = mapOf("fixedArguments" to (args.takeLast(10) == listOf("-d", "1", "-s", "6+s",
            "-s", "15+s", "-s", "20+s", "-s", "30+s")),
            "separateProcess" to (workerPid > 0 && workerPid != Process.myPid()),
            "endpointObservedRequest" to endpointObservation.matched, "httpStatus" to probe.statusCode,
            "probeSucceeded" to probe.success)
        Observation("engine.listener.loopback.v1", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
            benchmarkJson.toJsonTree(mapOf("commands" to COMMAND, "targetId" to "local-control", "method" to "GET",
                "workerPid" to workerPid, "latencyMs" to probe.elapsedMs, "httpStatus" to probe.statusCode,
                "probeSucceeded" to probe.success, "failure" to probe.failure?.name, "timeoutMs" to 3_000,
                 "endpointRxBytes" to endpointObservation.endpointRxBytes, "endpointTxBytes" to endpointObservation.endpointTxBytes,
                "inspectedResponseBytes" to probe.bytes)),
            mapOf("controlId" to "local-socks-http-v1", "byteScope" to "loopback_http_application_payload",
                "bodyVerified" to (probe.transportDetail == "CONTROL_BODY_VERIFIED")))
    } finally {
        withContext(NonCancellable) {
            if (runCatching { worker.stop() }.isFailure) {
                cleanupFailed.set(true)
                throw IllegalStateException("Benchmark worker stop could not be verified")
            }
        }
    }
}
