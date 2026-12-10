package io.github.romanvht.byedpi.services

import android.content.Context
import android.os.Process
import io.github.romanvht.byedpi.data.Configuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.UUID

class ResearchWorkerService1 : ByeDpiTestProxyService()
class ResearchWorkerService2 : ByeDpiTestProxyService()
class ResearchWorkerService3 : ByeDpiTestProxyService()
class ResearchWorkerService4 : ByeDpiTestProxyService()
class ResearchWorkerService5 : ByeDpiTestProxyService()
class ResearchWorkerService6 : ByeDpiTestProxyService()
class ResearchWorkerService7 : ByeDpiTestProxyService()
class ResearchWorkerService8 : ByeDpiTestProxyService()

internal enum class NativeWorkerSlot(val service: Class<out ByeDpiTestProxyService>) {
    ONE(ResearchWorkerService1::class.java), TWO(ResearchWorkerService2::class.java),
    THREE(ResearchWorkerService3::class.java), FOUR(ResearchWorkerService4::class.java),
    FIVE(ResearchWorkerService5::class.java), SIX(ResearchWorkerService6::class.java),
    SEVEN(ResearchWorkerService7::class.java), EIGHT(ResearchWorkerService8::class.java);

    val processSuffix get() = ":research_worker_${ordinal + 1}"
}

internal class NativeWorkerUnavailable(val code: String) : IllegalStateException(code)

/** Uses the same process engine for research and controlled isolation trials. A slot never reuses a live native instance. */
internal object NativeWorkerPool {
    private const val HOST = "127.0.0.1"
    private val ownership = Mutex()
    private var cleanupUnverified = false
    val occupied get() = ownership.isLocked
    val cleanupConfirmed get() = !cleanupUnverified
    val capacity get() = NativeWorkerSlot.entries.size

    suspend fun <T> use(
        context: Context, count: Int, onState: (ready: Int, busy: Int) -> Unit = { _, _ -> },
        block: suspend (Lease) -> T,
    ): T = withContext(Dispatchers.Main.immediate) {
        require(count in 1..capacity)
        verifyCleanup()
        if (!ownership.tryLock()) throw NativeWorkerUnavailable("WORKER_POOL_BUSY")
        val lease = Lease(context, count, onState)
        try {
            block(lease)
        } finally {
            lease.active = false
            ownership.unlock()
        }
    }

    private fun verifyCleanup() {
        if (cleanupUnverified) throw NativeWorkerUnavailable("WORKER_CLEANUP_UNVERIFIED")
    }

    internal data class Running(val id: String, val port: Int, val configuration: Configuration, val native: NativeEngine,
                                val slotNumber: Int) {
        val pid get() = native.processId
    }

    internal class Lease(private val context: Context, val size: Int, private val onState: (Int, Int) -> Unit) {
        private val slots = NativeWorkerSlot.entries.take(size)
        private val locks = List(size) { Mutex() }
        private val portsInUse = mutableSetOf<Int>()
        private val activePids = mutableSetOf<Int>()
        private var busyCount = 0
        private val available = Channel<Int>(size).apply { repeat(size) { trySend(it) } }
        internal var active = true

        suspend fun <T> runAvailable(configuration: (Int) -> Configuration,
                                     onSlot: (Int) -> Unit = {}, action: suspend (Running) -> T): T {
            val index = available.receive()
            return try {
                onSlot(index + 1)
                run(index, configuration, action)
            } finally {
                available.trySend(index)
            }
        }

        suspend fun <T> run(index: Int, configuration: (Int) -> Configuration, action: suspend (Running) -> T): T =
            withContext(Dispatchers.Main.immediate) {
                check(active)
                val slot = slots[index]
                val lock = locks[index]
                check(lock.tryLock()) { "Native slot already owned" }
                var port: Int? = null
                var pid: Int? = null
                var busy = false
                val native = NativeEngine(context, foreground = false, workerSlot = slot)
                var attempted = false
                var primary: Throwable? = null
                try {
                    val available = withContext(Dispatchers.IO) {
                        ServerSocket().use { socket ->
                            socket.bind(InetSocketAddress(HOST, 0))
                            socket.localPort
                        }
                    }
                    // Another slot can lose cleanup while this slot is waiting for its port.
                    verifyCleanup()
                    if (!portsInUse.add(available)) throw NativeWorkerUnavailable("WORKER_PORT_REUSED")
                    port = available
                    val config = configuration(available)
                    require(config.host == HOST && config.port == available)
                    attempted = true
                    native.start(config)
                    val workerPid = native.processId
                    if (workerPid <= 0 || workerPid == Process.myPid() || !activePids.add(workerPid))
                        throw NativeWorkerUnavailable("WORKER_PROCESS_NOT_ISOLATED")
                    pid = workerPid
                    onState(activePids.size, busyCount)
                    busy = true
                    busyCount++
                    onState(activePids.size, busyCount)
                    action(Running(UUID.randomUUID().toString(), available, config, native, index + 1))
                } catch (failure: Throwable) {
                    primary = failure
                    throw failure
                } finally {
                    val stopped = withContext(NonCancellable) {
                        if (busy) busyCount--
                        onState(activePids.size, busyCount)
                        val result = if (attempted) runCatching { native.stop() } else Result.success(Unit)
                        if (result.isFailure) cleanupUnverified = true
                        pid?.let(activePids::remove)
                        port?.let(portsInUse::remove)
                        lock.unlock()
                        onState(activePids.size, busyCount)
                        result.exceptionOrNull()
                    }
                    if (stopped != null) {
                        val failure = NativeWorkerUnavailable("WORKER_CLEANUP_UNVERIFIED").also { it.addSuppressed(stopped) }
                        if (primary == null) throw failure
                        primary.addSuppressed(failure)
                    }
                }
            }
    }
}
