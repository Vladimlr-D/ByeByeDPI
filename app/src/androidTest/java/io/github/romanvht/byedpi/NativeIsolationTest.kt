package io.github.romanvht.byedpi

import android.os.Process
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.romanvht.byedpi.activities.MainActivity
import io.github.romanvht.byedpi.data.Configuration
import io.github.romanvht.byedpi.services.NativeEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class NativeIsolationTest {
    @Test
    fun crashingTestWorkerDoesNotStopWorkingProxy() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        ActivityScenario.launch(MainActivity::class.java).use {
            ServerSocket().use { target ->
                target.bind(InetSocketAddress(LOOPBACK, 0))
                val responder = FutureTask {
                    repeat(3) {
                        target.accept().use { peer ->
                            peer.soTimeout = 2_000
                            assertEquals(REQUEST_BYTE, peer.getInputStream().read())
                            peer.getOutputStream().write(RESPONSE_BYTE)
                        }
                    }
                }
                thread(isDaemon = true, name = "local-probe") { responder.run() }
                runBlocking(Dispatchers.Main) {
                    val working = NativeEngine(app)
                    val testing = NativeEngine(app, foreground = false)
                    try {
                        val workingPort = availablePort()
                        working.start(configuration(workingPort))
                        val testPort = availablePort()
                        testing.start(configuration(testPort))
                        assertTrue(working.processId > 0 && testing.processId > 0)
                        assertNotEquals(working.processId, testing.processId)
                        assertEquals(RESPONSE_BYTE, probe(workingPort, target.localPort))
                        assertEquals(RESPONSE_BYTE, probe(testPort, target.localPort))

                        Process.killProcess(testing.processId)
                        withTimeout(5_000) { testing.awaitStopped() }
                        assertEquals(RESPONSE_BYTE, probe(workingPort, target.localPort))
                    } finally {
                        withContext(NonCancellable) {
                            try {
                                testing.stop()
                            } finally {
                                working.stop()
                            }
                        }
                    }
                }
                responder.get(2, TimeUnit.SECONDS)
            }
        }
    }

    private fun availablePort(): Int = ServerSocket().use {
        it.bind(InetSocketAddress(LOOPBACK, 0))
        it.localPort
    }

    private fun configuration(port: Int) = Configuration(
        args = listOf("ciadpi", "--ip", LOOPBACK, "--port", port.toString()),
        host = LOOPBACK,
        port = port,
    )

    private suspend fun probe(proxyPort: Int, targetPort: Int): Int = withContext(Dispatchers.IO) {
        Socket(Proxy(Proxy.Type.SOCKS, InetSocketAddress(LOOPBACK, proxyPort))).use { socket ->
            socket.soTimeout = 2_000
            socket.connect(InetSocketAddress(LOOPBACK, targetPort), 2_000)
            socket.getOutputStream().write(REQUEST_BYTE)
            socket.getInputStream().read()
        }
    }

    private companion object {
        const val LOOPBACK = "127.0.0.1"
        const val REQUEST_BYTE = 35
        const val RESPONSE_BYTE = 73
    }
}
