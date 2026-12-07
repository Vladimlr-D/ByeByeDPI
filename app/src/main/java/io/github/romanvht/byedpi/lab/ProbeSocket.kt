package io.github.romanvht.byedpi.lab

import java.io.IOException
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Owns the raw socket while a probe may be cancelled from Main. Closing the raw
 * socket unblocks TLS on the probe thread without running Conscrypt on Main.
 */
internal class ProbeSocket {
    private val current = AtomicReference<Socket?>()
    private val cancelled = AtomicBoolean()

    fun acquire(socket: Socket): Boolean {
        check(current.compareAndSet(null, socket))
        if (!cancelled.get()) return true
        release(socket)
        return false
    }

    fun release(socket: Socket) {
        if (current.compareAndSet(socket, null)) close(socket)
    }

    fun cancel() {
        cancelled.set(true)
        val socket = current.getAndSet(null) ?: return
        closeExecutor.execute { close(socket) }
    }

    private companion object {
        val closeExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "netevolve-probe-close").apply { isDaemon = true }
        }

        fun close(socket: Socket) {
            try { socket.close() } catch (_: IOException) { } catch (_: RuntimeException) { }
        }
    }
}
