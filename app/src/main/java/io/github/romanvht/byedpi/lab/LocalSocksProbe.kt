package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.UUID

private const val LOOPBACK = "127.0.0.1"
private val localReply = ("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\n" +
    "Content-Length: 4\r\nConnection: close\r\n\r\nbody").toByteArray(Charsets.US_ASCII)

internal data class LocalSocksResult(
    val probe: ResearchProbe,
    val matched: Boolean,
    val endpointRxBytes: Int?,
    val endpointTxBytes: Int?,
)

/**
 * Retry only an absent transport exchange on an already isolated adaptive worker.
 * A contradictory nonce, malformed protocol, HTTP/body mismatch, or unproved
 * isolation is not a transient fault. No result or score may be derived from it.
 */
internal fun LocalSocksResult.preflightIssue(adaptiveIsolated: Boolean): ResearchTransportIssue? {
    probe.executionFault?.let {
        return ResearchTransportIssue(ResearchPathStage.CONTEXT, it, 1, 1, 1, retryable = false)
    }
    if (matched && probe.success) return null
    val stage = probe.pathStage ?: ResearchPathStage.LISTENER_TCP
    val isolated = adaptiveIsolated && !matched && !probe.success &&
        endpointRxBytes == null && endpointTxBytes == null &&
        probe.failure == ProbeFailure.SOCKS && probe.socksReplyCode == null &&
        stage in setOf(ResearchPathStage.LISTENER_TCP, ResearchPathStage.SOCKS_GREETING, ResearchPathStage.SOCKS_CONNECT) &&
        probe.transportDetail in setOf("PROBE_DEADLINE", "SOCKET_TIMEOUT", "IO_ERROR")
    return ResearchTransportIssue(stage, "LOCAL_CONTROL_FAILED", 1, 1, 1,
        retryable = isolated, isolatedLocalPreflight = isolated)
}

internal suspend fun localSocksProbe(port: Int, numericLoopback: Boolean = false,
                                     beforeResponse: suspend () -> Unit = {}): LocalSocksResult {
    val endpoint = withContext(Dispatchers.IO + NonCancellable) {
        ServerSocket().apply { bind(InetSocketAddress(LOOPBACK, 0), 1); soTimeout = 5_000 }
    }
    val accepted = ProbeSocket()
    try {
        return supervisorScope {
            val path = "/control-${UUID.randomUUID()}"
            val response = async(Dispatchers.IO) {
                try {
                    endpoint.accept().use { socket ->
                        if (!accepted.acquire(socket)) return@async Triple(false, null, null)
                        socket.soTimeout = 2_500
                        val request = StringBuilder()
                        val input = socket.getInputStream()
                        while (request.length < 2048 && !request.endsWith("\r\n\r\n")) {
                            val byte = input.read()
                            if (byte == -1) break
                            request.append(byte.toChar())
                        }
                        val matched = request.toString().substringBefore("\r\n") == "GET $path HTTP/1.1" &&
                            request.endsWith("\r\n\r\n")
                        if (matched) {
                            beforeResponse()
                            socket.getOutputStream().write(localReply)
                        }
                        Triple(matched, request.length, if (matched) localReply.size else 0)
                    }
                } catch (_: java.io.IOException) {
                    Triple(false, null, null)
                }
            }
            val sampled = try {
                ResearchProbeClient(port).measureControl("http://$LOOPBACK:${endpoint.localPort}$path",
                    // SHA-256 of the fixed four-byte body in the endpoint contract.
                    ResearchControlResponse(4, "230d8358dc8e8890b4c58deeb62912ee2f20357ae92a5cc861b98e68fe31acb5"), 3000,
                    numericLoopback)
            } finally {
                accepted.cancel()
                withContext(Dispatchers.IO + NonCancellable) { endpoint.close() }
            }
            val (matched, received, sent) = withTimeoutOrNull(3_000) { response.await() } ?: run {
                response.cancel()
                Triple(false, null, null)
            }
            LocalSocksResult(sampled, matched, received, sent)
        }
    } finally {
        accepted.cancel()
        withContext(Dispatchers.IO + NonCancellable) { endpoint.close() }
    }
}
