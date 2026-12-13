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

internal enum class LocalControlEndpointState {
    UNKNOWN, NOT_ACCEPTED, ACCEPTED, INCOMPLETE_REQUEST, REQUEST_MISMATCH,
    NONCE_MATCHED, RESPONSE_SENT, UNSETTLED,
}

internal enum class LocalControlEndpointError { SOCKET_CANCELLED, TIMEOUT, IO_ERROR, AWAIT_TIMEOUT }

internal data class LocalSocksResult(
    val probe: ResearchProbe,
    val matched: Boolean,
    val endpointRxBytes: Int?,
    val endpointTxBytes: Int?,
    val endpointState: LocalControlEndpointState = LocalControlEndpointState.UNKNOWN,
    val endpointError: LocalControlEndpointError? = null,
)

private data class LocalEndpointObservation(
    val matched: Boolean,
    val received: Int?,
    val sent: Int?,
    val state: LocalControlEndpointState,
    val error: LocalControlEndpointError? = null,
)

/**
 * Retry only a missing or interrupted empty-response exchange on an already
 * isolated adaptive worker. A wrong nonce, partial unverified request, malformed
 * response, explicit HTTP/body mismatch, unknown cleanup or shared execution
 * fault remains fatal. The retry must establish a new complete control; the
 * rejected attempt never contributes evidence, score or learning.
 */
internal fun LocalSocksResult.preflightIssue(adaptiveIsolated: Boolean): ResearchTransportIssue? {
    probe.executionFault?.let {
        return ResearchTransportIssue(ResearchPathStage.CONTEXT, it, 1, 1, 1, retryable = false)
    }
    if (matched && probe.success) return null
    val stage = probe.pathStage ?: ResearchPathStage.LISTENER_TCP
    val absent = !matched && !probe.success && endpointState != LocalControlEndpointState.UNSETTLED &&
        endpointRxBytes == null && endpointTxBytes == null &&
        probe.failure == ProbeFailure.SOCKS && probe.socksReplyCode == null &&
        stage in setOf(ResearchPathStage.LISTENER_TCP, ResearchPathStage.SOCKS_GREETING, ResearchPathStage.SOCKS_CONNECT) &&
        probe.transportDetail in setOf("PROBE_DEADLINE", "SOCKET_TIMEOUT", "IO_ERROR")
    // REP=0 establishes that the local SOCKS listener acknowledged CONNECT.
    // Retry an empty response only if the independent endpoint finished with
    // either no request bytes or a complete matching nonce. Do not retry
    // contradictions or a response that has already supplied unverified bytes.
    val emptyEndpoint = !matched && endpointTxBytes == null && when (endpointState) {
        LocalControlEndpointState.NOT_ACCEPTED -> endpointRxBytes == null
        LocalControlEndpointState.ACCEPTED, LocalControlEndpointState.INCOMPLETE_REQUEST -> endpointRxBytes == 0
        else -> false
    }
    val matchingEndpoint = matched && endpointRxBytes?.let { it in 1..2048 } == true &&
        when (endpointState) {
            LocalControlEndpointState.NONCE_MATCHED -> endpointTxBytes == null
            LocalControlEndpointState.RESPONSE_SENT -> endpointTxBytes == localReply.size
            else -> false
        }
    val interruptedHttp = !probe.success && stage == ResearchPathStage.DESTINATION_HTTP &&
        probe.socksReplyCode == 0 && probe.statusCode == null && probe.bytes == 0 &&
        probe.failure in setOf(ProbeFailure.RESPONSE, ProbeFailure.TIMEOUT) &&
        probe.transportDetail in setOf("IO_ERROR", "UNEXPECTED_EOF", "PROBE_DEADLINE", "SOCKET_TIMEOUT") &&
        (emptyEndpoint || matchingEndpoint)
    val isolated = adaptiveIsolated && (absent || interruptedHttp)
    return ResearchTransportIssue(stage,
        if (isolated && interruptedHttp) "LOCAL_CONTROL_HTTP_INTERRUPTED" else "LOCAL_CONTROL_FAILED",
        1, 1, 1, retryable = isolated, isolatedLocalPreflight = isolated)
}

internal suspend fun localSocksProbe(port: Int, numericLoopback: Boolean = false,
                                     beforeResponse: suspend () -> Unit = {}): LocalSocksResult =
    localSocksProbeWithClock(port, numericLoopback, { android.os.SystemClock.elapsedRealtime() }, beforeResponse)

internal suspend fun localSocksProbeWithClock(port: Int, numericLoopback: Boolean,
                                              now: () -> Long,
                                              beforeResponse: suspend () -> Unit = {}): LocalSocksResult {
    val endpoint = withContext(Dispatchers.IO + NonCancellable) {
        ServerSocket().apply { bind(InetSocketAddress(LOOPBACK, 0), 1); soTimeout = 5_000 }
    }
    val accepted = ProbeSocket()
    try {
        return supervisorScope {
            val path = "/control-${UUID.randomUUID()}"
            val response = async(Dispatchers.IO) {
                var state = LocalControlEndpointState.NOT_ACCEPTED
                var matched = false
                var sent: Int? = null
                val request = StringBuilder()
                fun observation(error: LocalControlEndpointError? = null) = LocalEndpointObservation(
                    matched, if (state == LocalControlEndpointState.NOT_ACCEPTED) null else request.length,
                    sent, state, error)
                try {
                    endpoint.accept().use { socket ->
                        state = LocalControlEndpointState.ACCEPTED
                        if (!accepted.acquire(socket)) return@async observation(LocalControlEndpointError.SOCKET_CANCELLED)
                        socket.soTimeout = 2_500
                        val input = socket.getInputStream()
                        while (request.length < 2048 && !request.endsWith("\r\n\r\n")) {
                            val byte = input.read()
                            if (byte == -1) break
                            request.append(byte.toChar())
                            state = LocalControlEndpointState.INCOMPLETE_REQUEST
                        }
                        val complete = request.endsWith("\r\n\r\n")
                        matched = complete && request.toString().substringBefore("\r\n") == "GET $path HTTP/1.1"
                        state = when {
                            matched -> LocalControlEndpointState.NONCE_MATCHED
                            complete || request.length == 2048 -> LocalControlEndpointState.REQUEST_MISMATCH
                            else -> LocalControlEndpointState.INCOMPLETE_REQUEST
                        }
                        if (matched) {
                            beforeResponse()
                            socket.getOutputStream().write(localReply)
                            sent = localReply.size
                            state = LocalControlEndpointState.RESPONSE_SENT
                        }
                        observation()
                    }
                } catch (_: java.net.SocketTimeoutException) {
                    observation(LocalControlEndpointError.TIMEOUT)
                } catch (_: java.io.IOException) {
                    // Preserve the facts already observed even if read/write
                    // or close throws. Never turn partial/mismatched bytes into
                    // an apparently absent request.
                    observation(LocalControlEndpointError.IO_ERROR)
                }
            }
            val sampled = try {
                ResearchProbeClient(port, now = now).measureControl("http://$LOOPBACK:${endpoint.localPort}$path",
                    // SHA-256 of the fixed four-byte body in the endpoint contract.
                    ResearchControlResponse(4, "230d8358dc8e8890b4c58deeb62912ee2f20357ae92a5cc861b98e68fe31acb5"), 3000,
                    numericLoopback)
            } finally {
                accepted.cancel()
                withContext(Dispatchers.IO + NonCancellable) { endpoint.close() }
            }
            val observed = withTimeoutOrNull(3_000) { response.await() } ?: run {
                response.cancel()
                LocalEndpointObservation(false, null, null, LocalControlEndpointState.UNSETTLED,
                    LocalControlEndpointError.AWAIT_TIMEOUT)
            }
            LocalSocksResult(sampled, observed.matched, observed.received, observed.sent, observed.state, observed.error)
        }
    } finally {
        accepted.cancel()
        withContext(Dispatchers.IO + NonCancellable) { endpoint.close() }
    }
}
