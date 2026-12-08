package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class ResearchSocksProbeTest {
    @Test fun preservesHostnameAndPathAndRejectsFailedResourceContracts() = runBlocking {
        val response = "HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nContent-Length: 3\r\n\r\nPNG"
        val accepted = exchange("images", response)
        assertTrue(accepted.success)
        assertEquals(1, accepted.plannedOrdinal)
        assertEquals(1, accepted.repeatOrdinal)
        assertEquals(3000, accepted.deadlineMs)
        assertEquals(response.substringBefore("\r\n\r\n").length + 5, accepted.bytes)
        val notAnImage = exchange("images", response.replace("image/png", "text/html"))
        assertEquals(ProbeFailure.RESPONSE, notAnImage.failure)
        val redirect = exchange("core", "HTTP/1.1 302 Found\r\nLocation: /elsewhere\r\n\r\n")
        assertEquals(302, redirect.statusCode)
        assertEquals(ProbeFailure.HTTP_STATUS, redirect.failure)
        val oversized = exchange("core", "HTTP/1.1 200 OK\r\nX-Test: " + "x".repeat(9000))
        assertEquals(ProbeFailure.RESPONSE, oversized.failure)
        assertEquals(ResearchExpert.MAX_HTTP_BYTES_PER_PROBE, oversized.bytes)
    }

    @Test fun distinguishesBrokenLocalGreetingFromAValidDestinationRefusal() = runBlocking {
        suspend fun sample(replyGreeting: ByteArray, reply: Int?, suffix: ByteArray = byteArrayOf(0, 1, 127, 0, 0, 1, 0, 0)): ResearchProbe {
            return ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
                server.soTimeout = 4000
                val handled = java.util.concurrent.CompletableFuture<Unit>()
                thread(isDaemon = true) {
                    try {
                        server.accept().use { socket ->
                            socket.soTimeout = 4000
                            val input = DataInputStream(socket.getInputStream())
                            val output = socket.getOutputStream()
                            check(ByteArray(3).also(input::readFully).contentEquals(byteArrayOf(5, 1, 0)))
                            output.write(replyGreeting)
                            if (reply != null) {
                                check(ByteArray(4).also(input::readFully).contentEquals(byteArrayOf(5, 1, 0, 3)))
                                val length = input.readUnsignedByte()
                                input.readFully(ByteArray(length + 2))
                                output.write(byteArrayOf(5, reply.toByte()) + suffix)
                            }
                        }
                        handled.complete(Unit)
                    } catch (issue: Throwable) {
                        handled.completeExceptionally(issue)
                    }
                }
                val result = ResearchProbeClient(server.localPort) { System.nanoTime() / 1_000_000L }
                    .measure(listOf(ResearchResource("http://fixture.example/", "core")), ResearchProfile.quick).single()
                handled.get(5, TimeUnit.SECONDS)
                result
            }
        }
        val invalid = sample(byteArrayOf(4, 0), null)
        assertEquals(ProbeFailure.SOCKS, invalid.failure)
        assertEquals("INVALID_GREETING", invalid.transportDetail)
        assertEquals(ResearchPathStage.SOCKS_GREETING, invalid.pathStage)
        assertNull(invalid.socksReplyCode)
        val refused = sample(byteArrayOf(5, 0), 4)
        assertEquals(ProbeFailure.CONNECT, refused.failure)
        assertEquals(ResearchPathStage.SOCKS_CONNECT, refused.pathStage)
        assertEquals(4, refused.socksReplyCode)
        assertEquals("DESTINATION_HOST_UNREACHABLE", refused.transportDetail)
        assertNull(transportIssue(listOf(refused), 1))
        val truncated = sample(byteArrayOf(5, 0), 4, byteArrayOf(0, 1))
        assertEquals(ProbeFailure.SOCKS, truncated.failure)
        assertEquals("UNEXPECTED_EOF", truncated.transportDetail)
        val unknown = sample(byteArrayOf(5, 0), 255)
        assertEquals(ProbeFailure.SOCKS, unknown.failure)
        assertEquals("INVALID_CONNECT_REPLY", unknown.transportDetail)
        val network = sample(byteArrayOf(5, 0), 3)
        assertEquals(ProbeFailure.CONNECT, network.failure)
        assertEquals("DESTINATION_NETWORK_UNREACHABLE", network.transportDetail)
        val mixed = transportIssue(List(11) { refused } + invalid, 12)!!
        assertEquals("Isolated worker SOCKS protocol failures: 1/12 probes", mixed.technicalMessage)
        assertTrue(mixed.retryable)
        assertEquals(mapOf("SOCKS_GREETING" to 1), mixed.stageCounts)
        assertEquals(mapOf(4 to 11), mixed.replyCodes)
    }

    private suspend fun exchange(kind: String, response: String): ResearchProbe {
        val transcript = java.util.concurrent.CompletableFuture<Pair<String, String>>()
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 4000
            thread(isDaemon = true) {
                try {
                    server.accept().use { socket ->
                        socket.soTimeout = 4000
                        val input = DataInputStream(socket.getInputStream())
                        val output = socket.getOutputStream()
                        val greeting = ByteArray(3).also(input::readFully)
                        check(greeting.contentEquals(byteArrayOf(5, 1, 0)))
                        output.write(byteArrayOf(5, 0))
                        val connect = ByteArray(4).also(input::readFully)
                        check(connect.contentEquals(byteArrayOf(5, 1, 0, 3)))
                        val domain = ByteArray(input.readUnsignedByte()).also(input::readFully).toString(Charsets.US_ASCII)
                        check(input.readUnsignedShort() == 80)
                        output.write(byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, 0, 0))
                        val request = input.bufferedReader()
                        val firstLine = request.readLine()
                        while (request.readLine().orEmpty().isNotEmpty()) Unit
                        output.write(response.toByteArray(Charsets.US_ASCII))
                        transcript.complete(domain to firstLine)
                    }
                } catch (issue: Throwable) {
                    transcript.completeExceptionally(issue)
                }
            }
            val client = ResearchProbeClient(server.localPort) { System.nanoTime() / 1_000_000L }
            val result = client.measure(listOf(ResearchResource("http://example.org/maps?q=1", kind)), ResearchProfile.quick)
                .single()
            assertEquals("example.org" to "GET /maps?q=1 HTTP/1.1", transcript.get(5, TimeUnit.SECONDS))
            return result
        }
    }
}
