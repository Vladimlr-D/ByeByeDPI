package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.Semaphore
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal sealed interface ResearchSocketResult<out T> {
    data class Completed<T>(val result: Result<T>) : ResearchSocketResult<T>
    object Deadline : ResearchSocketResult<Nothing>
    object CleanupUnverified : ResearchSocketResult<Nothing>
    object Unavailable : ResearchSocketResult<Nothing>
}

/** Blocking socket calls are not children of the caller's timeout Job. A
 * separate timer closes the raw socket, waits at most a bounded cleanup grace,
 * and quarantines unreturned slots. Neither a blocked TLS call nor a blocked
 * close can consume the deadline scheduler or create unlimited background IO.
 * The permit is returned only after both work and socket close have completed.
 */
internal class ResearchSocketExecutor(private val capacity: Int = 32, private val graceMs: Long = 1_000L) {
    init { require(capacity in 1..32 && graceMs > 0) }
    private val slots = Semaphore(capacity)
    private val quarantined = AtomicInteger()
    private fun pool(name: String) = ThreadPoolExecutor(capacity, capacity, 30, TimeUnit.SECONDS,
        ArrayBlockingQueue<Runnable>(capacity), { task -> Thread(task, name).apply { isDaemon = true } }
    ).apply { allowCoreThreadTimeOut(true) }
    private val workers = pool("netevolve-research-io")
    private val closers = pool("netevolve-research-close")
    private val timer = ScheduledThreadPoolExecutor(1) { task ->
        Thread(task, "netevolve-research-deadline").apply { isDaemon = true }
    }.apply { removeOnCancelPolicy = true }
    val hasUnverifiedCleanup: Boolean get() = quarantined.get() != 0

    suspend fun <T> execute(deadlineMs: Long, trace: ResearchSocketTrace? = null,
                            work: (Socket) -> T): ResearchSocketResult<T> =
        suspendCancellableCoroutine { continuation ->
            require(deadlineMs > 0)
            val blocked = hasUnverifiedCleanup
            trace?.admission(blocked, slots.availablePermits())
            if (blocked || !slots.tryAcquire()) {
                trace?.admission(hasUnverifiedCleanup, slots.availablePermits())
                trace?.publish()
                continuation.resume(ResearchSocketResult.Unavailable)
                return@suspendCancellableCoroutine
            }
            if (hasUnverifiedCleanup) {
                slots.release()
                trace?.admission(true, slots.availablePermits())
                trace?.publish()
                continuation.resume(ResearchSocketResult.Unavailable)
                return@suspendCancellableCoroutine
            }
            val socket = try { Socket() } catch (error: Exception) {
                slots.release()
                continuation.resumeWithException(error)
                return@suspendCancellableCoroutine
            }
            val task = Task(socket, continuation, trace, work)
            continuation.invokeOnCancellation { task.cancel() }
            task.start(deadlineMs)
        }

    private inner class Task<T>(private val socket: Socket,
                                private val continuation: CancellableContinuation<ResearchSocketResult<T>>,
                                private val trace: ResearchSocketTrace?,
                                private val work: (Socket) -> T) {
        private var deadline: ScheduledFuture<*>? = null
        private var grace: ScheduledFuture<*>? = null
        private var expired = false
        private var cancelled = false
        private var delivered = false
        private var settled = false
        private var workDone = false
        private var closeRequested = false
        private var closeDone = false
        private var closeOk = false
        private var isolated = false
        private var result: Result<T>? = null

        @Synchronized fun start(deadlineMs: Long) {
            if (!cancelled) deadline = timer.schedule({ expire() }, deadlineMs, TimeUnit.MILLISECONDS)
            workers.execute {
                trace?.workerStarted()
                val allowed = synchronized(this) { !cancelled && !expired }
                val value = if (allowed) runCatching { work(socket) } else null
                trace?.workReturned()
                synchronized(this) {
                    result = value
                    workDone = true
                    requestClose()
                    settle()
                }
            }
        }

        @Synchronized fun cancel() {
            if (settled || cancelled) return
            cancelled = true
            delivered = true
            deadline?.cancel(false)
            // Do not admit replacement probes before a cancelled operation has
            // actually released its socket and returned from blocking work.
            quarantine()
            requestClose()
            armGrace()
            settle()
        }

        private fun expire() {
            trace?.deadlineFired()
            synchronized(this) {
                if (settled || cancelled) return
                expired = true
                requestClose()
                armGrace()
                settle()
            }
        }

        // All transitions except the actual work and close hold this task's
        // monitor. No network operation runs on the timer or owner dispatcher.
        private fun requestClose() {
            if (closeRequested) return
            closeRequested = true
            closers.execute {
                trace?.closeStarted()
                val closed = try { socket.close(); true } catch (_: Exception) { false }
                trace?.closeReturned()
                synchronized(this) {
                    closeDone = true
                    closeOk = closed
                    settle()
                }
            }
        }

        private fun armGrace() {
            if (grace == null) grace = timer.schedule({ graceExpired() }, graceMs, TimeUnit.MILLISECONDS)
        }

        private fun graceExpired() {
            trace?.graceFired()
            synchronized(this) {
                if (settled) return
                quarantine()
                deliver(ResearchSocketResult.CleanupUnverified)
            }
        }

        private fun quarantine() {
            if (!isolated) {
                isolated = true
                quarantined.incrementAndGet()
            }
        }

        private fun settle() {
            if (settled || !workDone || !closeDone) return
            settled = true
            deadline?.cancel(false)
            grace?.cancel(false)
            if (closeOk) {
                if (isolated) quarantined.decrementAndGet()
                slots.release()
            } else {
                // A failed close has no verified recovery; retain its slot
                // and block fresh research work until process restart.
                quarantine()
            }
            deliver(when {
                !closeOk -> ResearchSocketResult.CleanupUnverified
                expired -> ResearchSocketResult.Deadline
                else -> result?.let { ResearchSocketResult.Completed(it) } ?: ResearchSocketResult.Unavailable
            })
        }

        private fun deliver(value: ResearchSocketResult<T>) {
            if (delivered) return
            delivered = true
            trace?.publish()
            continuation.resume(value)
        }
    }
}

internal val researchSocketExecutor = ResearchSocketExecutor()
