package io.github.romanvht.byedpi

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.romanvht.byedpi.services.NativeEngine
import io.github.romanvht.byedpi.lab.ProbeFailure
import io.github.romanvht.byedpi.lab.ResearchProbeClient
import io.github.romanvht.byedpi.lab.ResearchProfile
import io.github.romanvht.byedpi.lab.ResearchResource
import io.github.romanvht.byedpi.utility.testConfiguration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class NativeCandidateTest {
    @Test
    fun importsRelativeOffsetsAndRunsEachCandidateInItsOwnWorker() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        loopbackServer().use { target ->
            val responder = FutureTask {
                repeat(2) {
                    target.accept().use { peer ->
                        peer.soTimeout = 2_500
                        val reader = peer.getInputStream().bufferedReader(Charsets.US_ASCII)
                        assertEquals("GET /candidate HTTP/1.1", reader.readLine())
                        while (!reader.readLine().isNullOrEmpty()) Unit
                        peer.getOutputStream().write(
                            "HTTP/1.1 200 OK\r\nContent-Length: 9\r\nConnection: close\r\n\r\nloopback!".toByteArray(),
                        )
                    }
                }
            }
            thread(isDaemon = true, name = "candidate-http-endpoint") { responder.run() }
            val port = loopbackServer().use { it.localPort }
            runBlocking(Dispatchers.Main) {
                val first = NativeEngine(app, foreground = false)
                try {
                    val config = testConfiguration(app, IMPORTED, HOST, port)
                    assertEquals(IMPORTED.split(' '), config.args.takeLast(5))
                    first.start(config)
                    assertEquals(0, udpReply(port))
                    assertTrue(httpReply(port, target.localPort).endsWith("loopback!"))
                } finally {
                    first.stop()
                }

                val second = NativeEngine(app, foreground = false)
                try {
                    second.start(testConfiguration(app, "$IMPORTED --no-udp", HOST, port))
                    assertNotEquals(first.processId, second.processId)
                    assertEquals(7, udpReply(port))
                    assertTrue(httpReply(port, target.localPort).endsWith("loopback!"))
                } finally {
                    second.stop()
                }
            }
            responder.get(2, TimeUnit.SECONDS)
        }
    }

    @Test
    fun productionProbeUsesTheReadyCandidateAndItsHostnameResolution() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        loopbackServer().use { target ->
            target.soTimeout = 5_000
            val responder = FutureTask {
                target.accept().use { peer ->
                    peer.soTimeout = 2_500
                    val input = peer.getInputStream().bufferedReader(Charsets.US_ASCII)
                    assertEquals("GET /production-probe HTTP/1.1", input.readLine())
                    while (!input.readLine().isNullOrEmpty()) Unit
                    peer.getOutputStream().write(
                        "HTTP/1.1 200 OK\r\nContent-Length: 4\r\nConnection: close\r\n\r\nbody".toByteArray(),
                    )
                }
            }
            thread(isDaemon = true) { responder.run() }
            val port = loopbackServer().use { it.localPort }
            val resource = ResearchResource("http://127.0.0.1:${target.localPort}/production-probe", "core")
            runBlocking(Dispatchers.Main) {
                val worker = NativeEngine(app, foreground = false)
                try {
                    worker.start(testConfiguration(app, IMPORTED, HOST, port))
                    val probe = ResearchProbeClient(port).measure(listOf(resource), ResearchProfile.quick).single()
                    assertEquals(200, probe.statusCode)
                    assertTrue(probe.success)
                } finally {
                    worker.stop()
                }
                val denied = NativeEngine(app, foreground = false)
                try {
                    denied.start(testConfiguration(app, "$IMPORTED --no-domain", HOST, port))
                    val probe = ResearchProbeClient(port).measure(listOf(resource), ResearchProfile.quick).single()
                    assertEquals(ProbeFailure.CONNECT, probe.failure)
                } finally {
                    denied.stop()
                }
            }
            responder.get(2, TimeUnit.SECONDS)
        }
    }

    @Test
    fun occupiedPortCannotProduceFalseReadiness() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        loopbackServer().use { unrelated ->
            val fakeSocks = FutureTask {
                try {
                    unrelated.accept().use { peer ->
                        peer.soTimeout = 500
                        peer.getInputStream().read(ByteArray(3))
                        peer.getOutputStream().write(byteArrayOf(5, 0))
                    }
                    true
                } catch (_: SocketException) {
                    false
                }
            }
            thread(isDaemon = true, name = "unrelated-socks-endpoint") { fakeSocks.run() }
            runBlocking(Dispatchers.Main) {
                val testing = NativeEngine(app, foreground = false)
                try {
                    val result = runCatching {
                        testing.start(testConfiguration(app, IMPORTED, HOST, unrelated.localPort))
                    }
                    assertTrue(result.isFailure)
                } finally {
                    testing.stop()
                }
            }
            unrelated.close()
            assertEquals(false, fakeSocks.get(3, TimeUnit.SECONDS))
        }
    }

    private fun loopbackServer(): ServerSocket =
        ServerSocket().apply { bind(InetSocketAddress(HOST, 0)) }

    private suspend fun udpReply(port: Int): Int = withContext(Dispatchers.IO) {
        Socket().use { socket ->
            socket.soTimeout = 2_500
            socket.connect(InetSocketAddress(HOST, port), 2_500)
            val output = socket.getOutputStream()
            val input = socket.getInputStream()
            output.write(byteArrayOf(5, 1, 0))
            assertEquals(5, input.read())
            assertEquals(0, input.read())
            output.write(byteArrayOf(5, 3, 0, 1, 127, 0, 0, 1, 0, 1))
            assertEquals(5, input.read())
            input.read()
        }
    }

    private suspend fun httpReply(port: Int, targetPort: Int): String = withContext(Dispatchers.IO) {
        Socket(Proxy(Proxy.Type.SOCKS, InetSocketAddress(HOST, port))).use { socket ->
            socket.soTimeout = 2_500
            socket.connect(InetSocketAddress(HOST, targetPort), 2_500)
            socket.getOutputStream().write("GET /candidate HTTP/1.1\r\nHost: localhost\r\n\r\n".toByteArray())
            socket.getInputStream().bufferedReader(Charsets.US_ASCII).readText()
        }
    }

    private companion object {
        const val HOST = "127.0.0.1"
        const val IMPORTED = "-d1 -s6+s -s15+s -s20+s -s30+s"
    }
}
