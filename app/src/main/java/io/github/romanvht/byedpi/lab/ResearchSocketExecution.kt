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
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal sealed interface ResearchSocketResult<out T> {
    data class Completed<T>(val result: Result<T>) : ResearchSocketResult<T>
    object Deadline : ResearchSocketResult<Nothing>
    object CleanupUnverified : ResearchSocketResult<Nothing>
    object CleanupPending : ResearchSocketResult<Nothing>
    object Unavailable : ResearchSocketResult<Nothing>
}

/** Blocking socket calls are not children of the caller's timeout Job. A
 * separate timer closes the raw socket, waits at most a bounded cleanup grace,
 * and quarantines unreturned slots. Neither a blocked TLS call nor a blocked
 * close can consume the deadline scheduler or create unlimited background IO.
 * The permit is returned only after both work and socket close have completed.
 */
internal class ResearchSocketExecutor(private val capacity: Int = 32, private val graceMs: Long = 1_000L,
                                      private val nowNanos: () -> Long = { System.nanoTime() },
                                      private val timer: ScheduledThreadPoolExecutor = researchDeadlineTimer("netevolve-research-deadline"),
                                      private val watchdog: ScheduledThreadPoolExecutor = researchDeadlineTimer("netevolve-research-watchdog")) {
    init { require(capacity in 1..32 && graceMs > 0) }
    private val slots = Semaphore(capacity)
    private val quarantined = AtomicInteger()
    private val pendingCleanup = AtomicInteger()
    private fun pool(name: String) = ThreadPoolExecutor(capacity, capacity, 30, TimeUnit.SECONDS,
        ArrayBlockingQueue<Runnable>(capacity), { task -> Thread(task, name).apply { isDaemon = true } }
    ).apply { allowCoreThreadTimeOut(true) }
    private val workers = pool("netevolve-research-io")
    private val closers = pool("netevolve-research-close")
    // Never resume an arbitrary continuation on a timer, closer, or task
    // monitor. Unconfined/immediate dispatch may execute caller code inline.
    // Queued deliveries retain their slot; at most capacity can be queued
    // even if all publisher threads are occupied by resumed callers.
    private val publishers = pool("netevolve-research-publish")
    // Separate queue/thread for the deadline and grace backstop. No per-probe
    // threads. A process-wide stall may still delay both timers.
    private val watchdogDelayMs = 100L
    // Keep the existing fail-closed admission contract. Pending cancellation
    // is not a permanent quarantine or an exhausted pool.
    val hasUnverifiedCleanup: Boolean get() = quarantined.get() != 0 || pendingCleanup.get() != 0

    private fun admissionFailure(trace: ResearchSocketTrace?): ResearchSocketResult<Nothing>? {
        val pending = pendingCleanup.get()
        val hard = quarantined.get()
        trace?.admission(pending != 0 || hard != 0, slots.availablePermits(), pending, hard)
        return when {
            hard != 0 -> ResearchSocketResult.CleanupUnverified
            pending != 0 -> ResearchSocketResult.CleanupPending
            else -> null
        }
    }

    suspend fun <T> execute(deadlineMs: Long, trace: ResearchSocketTrace? = null,
                            work: (Socket) -> T): ResearchSocketResult<T> =
        suspendCancellableCoroutine { continuation ->
            require(deadlineMs > 0)
            val blocked = admissionFailure(trace)
            if (blocked != null || !slots.tryAcquire()) {
                val reason = admissionFailure(trace) ?: blocked ?: ResearchSocketResult.Unavailable
                trace?.publish()
                trace?.deliveryStarted()
                continuation.resume(reason)
                return@suspendCancellableCoroutine
            }
            admissionFailure(trace)?.let { reason ->
                slots.release()
                trace?.publish()
                trace?.deliveryStarted()
                continuation.resume(reason)
                return@suspendCancellableCoroutine
            }
            val socket = try { Socket() } catch (error: Exception) {
                slots.release()
                continuation.resumeWithException(error)
                return@suspendCancellableCoroutine
            }
            val task = Task(socket, continuation, trace, work, deadlineMs)
            continuation.invokeOnCancellation { task.cancel() }
            task.start(deadlineMs)
        }

    private inner class Task<T>(private val socket: Socket,
                                private val continuation: CancellableContinuation<ResearchSocketResult<T>>,
                                private val trace: ResearchSocketTrace?,
                                private val work: (Socket) -> T,
                                deadlineMs: Long) {
        private val lock = ReentrantLock()
        private val startedNanos = nowNanos()
        private val budgetNanos = TimeUnit.MILLISECONDS.toNanos(deadlineMs)
        private var deadline: ScheduledFuture<*>? = null
        private var grace: ScheduledFuture<*>? = null
        private var backupDeadline: ScheduledFuture<*>? = null
        private var backupGrace: ScheduledFuture<*>? = null
        @Volatile private var deadlineTransitionDone = false
        @Volatile private var graceTransitionDone = false
        private var expired = false
        @Volatile private var cancelled = false
        private var delivered = false
        @Volatile private var settled = false
        private var workDone = false
        private var closeRequested = false
        private var closeDone = false
        private var closeOk = false
        private var isolated = false
        private var pending = false
        private var publicationPending = false
        private var slotReleased = false
        private var result: Result<T>? = null

        fun start(deadlineMs: Long) = lock.withLock {
            if (!cancelled) {
                trace?.deadlineScheduled(false, deadlineMs)
                deadline = timer.schedule({ expire(timer, false) }, deadlineMs, TimeUnit.MILLISECONDS)
                trace?.deadlineScheduled(true, deadlineMs + watchdogDelayMs)
                backupDeadline = watchdog.schedule({ expire(watchdog, true) },
                    deadlineMs + watchdogDelayMs, TimeUnit.MILLISECONDS)
            }
            workers.execute {
                trace?.workerStarted()
                val allowed = lock.withLock {
                    observeElapsedDeadline()
                    !cancelled && !expired
                }
                val value = if (allowed) runCatching { work(socket) } else null
                trace?.workReturned()
                lock.withLock {
                    result = value
                    workDone = true
                    observeElapsedDeadline()
                    requestClose()
                    if (expired && !cancelled) armGrace()
                    settle()
                }
            }
        }

        fun cancel() = lock.withLock {
            if (settled || cancelled) return
            cancelled = true
            delivered = true
            cancelDeadlineSchedules()
            // A cancellation has a bounded normal cleanup window. Keep
            // admission closed, but distinguish this from a failed cleanup.
            pending = true
            pendingCleanup.incrementAndGet()
            requestClose()
            armGrace()
            settle()
        }

        // The scheduled callback is responsible for interrupting blocked IO,
        // but is not the sole authority on whether the deadline has elapsed.
        // Called only under the task monitor. A delayed timer must not allow
        // new work or a Completed result after the monotonic deadline.
        private fun observeElapsedDeadline() {
            if (!expired && !cancelled && nowNanos() - startedNanos >= budgetNanos) {
                expired = true
                trace?.deadlineObserved()
            }
        }

        private fun cancelDeadlineSchedules() {
            deadline?.let { future ->
                val accepted = future.cancel(false)
                trace?.deadlineCancelled(false, accepted)
            }
            backupDeadline?.let { future ->
                val accepted = future.cancel(false)
                trace?.deadlineCancelled(true, accepted)
            }
        }

        private fun expire(scheduler: ScheduledThreadPoolExecutor, backup: Boolean) {
            val skip = settled || cancelled || deadlineTransitionDone
            trace?.deadlineCallbackEntered(backup, skip)
            if (skip) return
            trace?.deadlineFired(backup)
            timerTransition(scheduler, { settled || cancelled || deadlineTransitionDone }) {
                deadlineTransitionDone = true
                trace?.deadlineHandled()
                if (backup) trace?.watchdogDeadlineHandled()
                expired = true
                requestClose()
                armGrace()
                settle()
            }
        }

        // A timer callback must never wait for another thread holding a task
        // lock. Keep at most one scheduled retry for each active transition;
        // back off while contended and discard stale retries after settlement.
        // Actual close/publication still use the existing bounded pools.
        private fun timerTransition(scheduler: ScheduledThreadPoolExecutor, skip: () -> Boolean,
                                    retryMs: Long = 5L, action: () -> Unit) {
            if (skip()) return
            if (!lock.tryLock()) {
                scheduler.schedule({ timerTransition(scheduler, skip, minOf(retryMs * 2, 100L), action) },
                    retryMs, TimeUnit.MILLISECONDS)
                return
            }
            try {
                if (!skip()) action()
            } finally {
                lock.unlock()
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
                lock.withLock {
                    closeDone = true
                    closeOk = closed
                    settle()
                }
            }
        }

        private fun armGrace() {
            if (grace == null) {
                grace = timer.schedule({ graceExpired(timer, false) }, graceMs, TimeUnit.MILLISECONDS)
                backupGrace = watchdog.schedule({ graceExpired(watchdog, true) },
                    graceMs + watchdogDelayMs, TimeUnit.MILLISECONDS)
            }
        }

        private fun graceExpired(scheduler: ScheduledThreadPoolExecutor, backup: Boolean) {
            if (settled || graceTransitionDone) return
            trace?.graceFired(backup)
            timerTransition(scheduler, { settled || graceTransitionDone }) {
                graceTransitionDone = true
                trace?.graceHandled()
                if (backup) trace?.watchdogGraceHandled()
                quarantine()
                deliver(ResearchSocketResult.CleanupUnverified)
            }
        }

        private fun quarantine() {
            if (!isolated) {
                isolated = true
                quarantined.incrementAndGet()
            }
            clearPending()
        }

        private fun clearPending() {
            if (pending) {
                pending = false
                pendingCleanup.decrementAndGet()
            }
        }

        private fun releaseSlotIfReady() {
            if (settled && closeOk && !publicationPending && !slotReleased) {
                slotReleased = true
                slots.release()
            }
        }

        private fun settle() {
            if (settled || !workDone || !closeDone) return
            observeElapsedDeadline()
            settled = true
            cancelDeadlineSchedules()
            grace?.cancel(false)
            backupGrace?.cancel(false)
            if (closeOk) {
                if (isolated) quarantined.decrementAndGet()
                clearPending()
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
            releaseSlotIfReady()
        }

        private fun deliver(value: ResearchSocketResult<T>) {
            if (delivered) return
            delivered = true
            publicationPending = true
            trace?.publish()
            publishers.execute {
                // Release the slot before resuming caller code, but only
                // after the actual operation and raw close have returned.
                lock.withLock {
                    publicationPending = false
                    releaseSlotIfReady()
                }
                trace?.deliveryStarted()
                if (continuation.isActive) continuation.resume(value)
            }
        }
    }
}

private fun researchDeadlineTimer(name: String) = ScheduledThreadPoolExecutor(1) { task ->
    Thread(task, name).apply { isDaemon = true }
}.apply { removeOnCancelPolicy = true }

internal val researchSocketExecutor = ResearchSocketExecutor()
