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

internal enum class LocalExactObjectFixture { GENUINE, WRONG_BODY, NOT_FOUND }

internal suspend fun localSocksProbe(port: Int, numericLoopback: Boolean = false,
                                     exactFixture: LocalExactObjectFixture? = null,
                                     beforeResponse: suspend () -> Unit = {}): LocalSocksResult {
    require(exactFixture == null || !numericLoopback)
    val payload = when (exactFixture) {
        LocalExactObjectFixture.WRONG_BODY -> localReply.decodeToString().removeSuffix("body").plus("fake").toByteArray(Charsets.US_ASCII)
        LocalExactObjectFixture.NOT_FOUND -> "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII)
        else -> localReply
    }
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
                            socket.getOutputStream().write(payload)
                        }
                        Triple(matched, request.length, if (matched) payload.size else 0)
                    }
                } catch (_: java.io.IOException) {
                    Triple(false, null, null)
                }
            }
            val sampled = try {
                val url = "http://$LOOPBACK:${endpoint.localPort}$path"
                val hash = "230d8358dc8e8890b4c58deeb62912ee2f20357ae92a5cc861b98e68fe31acb5"
                val client = ResearchProbeClient(port)
                if (exactFixture == null) client.measureControl(url, ResearchControlResponse(4, hash), 3000, numericLoopback)
                else {
                    val resource = ResearchResource(url, "fixture")
                    val now = System.currentTimeMillis()
                    val exact = ExactHttpObjectContract("local-exact-fixture", 1, "object-transfer",
                        resource, 4, hash, now, now + 60_000L)
                    // Exercise the common batch adapter, with ordinary target permits.
                    client.measure(listOf(resource), ResearchProfile.quick, exactObjects = mapOf(resource to exact)).single()
                }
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
