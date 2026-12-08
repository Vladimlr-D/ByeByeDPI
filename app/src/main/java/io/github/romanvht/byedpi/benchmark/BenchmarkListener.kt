package io.github.romanvht.byedpi.benchmark

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Process
import io.github.romanvht.byedpi.data.AppStatus
import io.github.romanvht.byedpi.data.Configuration
import io.github.romanvht.byedpi.lab.ResearchProbeClient
import io.github.romanvht.byedpi.lab.ResearchProfile
import io.github.romanvht.byedpi.lab.ResearchResource
import io.github.romanvht.byedpi.lab.StrategyArguments
import io.github.romanvht.byedpi.services.NativeEngine
import io.github.romanvht.byedpi.services.TestService
import io.github.romanvht.byedpi.services.appStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

private const val HOST = "127.0.0.1"
private const val COMMAND = "-d1 -s6+s -s15+s -s20+s -s30+s"
private val HTTP_REPLY = ("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\n" +
    "Content-Length: 4\r\nConnection: close\r\n\r\nbody").toByteArray(Charsets.US_ASCII)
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

    val (port, endpoint) = withContext(Dispatchers.IO + NonCancellable) {
        val loopback = InetSocketAddress(HOST, 0)
        val listenerPort = ServerSocket().use { socket -> socket.bind(loopback); socket.localPort }
        listenerPort to ServerSocket().apply { bind(loopback, 1); soTimeout = 5_000 }
    }
    val requestPath = "/benchmark-${UUID.randomUUID()}"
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
        val (probe, endpointObservation) = supervisorScope {
            val responder = async(Dispatchers.IO) {
                try {
                    endpoint.accept().use { socket ->
                        socket.soTimeout = 2_500
                        val expected = "GET $requestPath HTTP/1.1"
                        val header = StringBuilder()
                        val input = socket.getInputStream()
                        while (header.length < 2048 && !header.endsWith("\r\n\r\n")) {
                            val byte = input.read()
                            if (byte == -1) break
                            header.append(byte.toChar())
                        }
                        val matched = header.toString().substringBefore("\r\n") == expected && header.endsWith("\r\n\r\n")
                        if (matched) socket.getOutputStream().write(HTTP_REPLY)
                        matched to (header.length + if (matched) HTTP_REPLY.size else 0)
                    }
                } catch (_: Exception) {
                    false to 0
                }
            }
            val resource = ResearchResource("http://$HOST:${endpoint.localPort}$requestPath", "core")
            val sampled = try {
                ResearchProbeClient(port).measure(listOf(resource),
                    ResearchProfile.quick.copy(parallelism = 1, timeoutSeconds = 3)).single()
            } finally {
                withContext(Dispatchers.IO + NonCancellable) { endpoint.close() }
            }
            sampled to (withTimeoutOrNull(3_000) { responder.await() } ?: (false to 0))
        }
        if (conflict()) throw BenchmarkBlocked("NETWORK_CONTEXT_CHANGED")
        val expected = mapOf("fixedArguments" to true, "separateProcess" to true, "endpointObservedRequest" to true,
            "httpStatus" to 200, "probeSucceeded" to true)
        val actual = mapOf("fixedArguments" to (args.takeLast(10) == listOf("-d", "1", "-s", "6+s",
            "-s", "15+s", "-s", "20+s", "-s", "30+s")),
            "separateProcess" to (workerPid > 0 && workerPid != Process.myPid()),
            "endpointObservedRequest" to endpointObservation.first, "httpStatus" to probe.statusCode,
            "probeSucceeded" to probe.success)
        Observation("engine.listener.loopback.v1", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
            benchmarkJson.toJsonTree(mapOf("commands" to COMMAND, "targetId" to "local-control", "method" to "GET",
                "workerPid" to workerPid, "latencyMs" to probe.elapsedMs, "httpStatus" to probe.statusCode,
                "probeSucceeded" to probe.success, "failure" to probe.failure?.name, "timeoutMs" to 3_000,
                "httpPayloadBytesAtEndpoint" to endpointObservation.second, "inspectedResponseBytes" to probe.bytes)),
            mapOf("controlId" to "local-socks-http-v1", "byteScope" to "loopback_http_application_payload"))
    } finally {
        withContext(NonCancellable) {
            withContext(Dispatchers.IO) { endpoint.close() }
            if (runCatching { worker.stop() }.isFailure) {
                cleanupFailed.set(true)
                throw IllegalStateException("Benchmark worker stop could not be verified")
            }
        }
    }
}
