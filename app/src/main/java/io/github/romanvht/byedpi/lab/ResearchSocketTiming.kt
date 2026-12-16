package io.github.romanvht.byedpi.lab

import androidx.annotation.Keep
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.TimeUnit

/** Relative monotonic times from one probe start. Null means not observed
 * before the result was published, not zero duration or a failed operation. */
@Keep
internal data class ResearchSocketTiming(
    val workerStartedMs: Long? = null,
    val deadlineFiredMs: Long? = null,
    val workReturnedMs: Long? = null,
    val closeStartedMs: Long? = null,
    val closeReturnedMs: Long? = null,
    val graceFiredMs: Long? = null,
    val resultPublishedMs: Long? = null,
    val callerResumedMs: Long? = null,
    val blockedByCleanup: Boolean? = null,
    val availableSlots: Int? = null,
    val pendingCleanupCount: Int? = null,
    val quarantinedCount: Int? = null,
    val deliveryStartedMs: Long? = null,
    // Independent elapsed-time guard; not the scheduler callback.
    val deadlineObservedMs: Long? = null,
    val deadlineHandledMs: Long? = null,
    val graceHandledMs: Long? = null,
    val watchdogDeadlineFiredMs: Long? = null,
    val watchdogDeadlineHandledMs: Long? = null,
    val watchdogGraceFiredMs: Long? = null,
    val watchdogGraceHandledMs: Long? = null,
    // Legacy deadlineFiredMs is the FIRST timer to enter a transition,
    // not necessarily the primary. Separate schedules resolve that ambiguity.
    val primaryDeadline: ResearchDeadlineScheduleTiming? = null,
    val backupDeadline: ResearchDeadlineScheduleTiming? = null,
    val schedulerAnchor: ResearchSchedulerAnchor? = null,
)


/** Android elapsed realtime includes device sleep. The same boot and the
 * same process lifetime must be established before matching a system trace. */
@Keep
internal data class ResearchSchedulerAnchor(val probeStartElapsedRealtimeMs: Long, val processId: Int)

/** Bounded scalar observations frozen at publication. The elapsed clock is
 * the probe's clock; nanoElapsedMs uses the scheduler's System.nanoTime domain.
 * A missing callback may simply have been cancelled before publication.
 * cancelAccepted is ScheduledFuture.cancel(false)'s result, not proof that
 * an already running callback was suppressed.
 */
@Keep
internal data class ResearchDeadlineScheduleTiming(
    val scheduledAtMs: Long,
    val requestedDelayMs: Long,
    val callbackAtMs: Long? = null,
    val nanoElapsedMs: Long? = null,
    val skippedAtEntry: Boolean? = null,
    val cancelAccepted: Boolean? = null,
    val callbackThreadId: Int? = null,
)

/** Only stores scalars; never performs disk IO or invokes caller code. The
 * worker/close/timer marks are taken outside the task monitor to distinguish
 * scheduling delays from time spent waiting for that monitor. The snapshot
 * is frozen on publication before resuming the continuation. */
internal class ResearchSocketTrace(private val now: () -> Long, private val started: Long = now(),
                                   private val schedulerProcessId: Int? = null,
                                   private val schedulerThreadId: (() -> Int)? = null) {
    private fun elapsed() = (now() - started).coerceAtLeast(0L)
    @Volatile private var workerStarted: Long? = null
    private val deadlineFired = AtomicReference<Long?>(null)
    @Volatile private var watchdogDeadlineFired: Long? = null
    @Volatile private var watchdogDeadlineHandled: Long? = null
    @Volatile private var workReturned: Long? = null
    @Volatile private var closeStarted: Long? = null
    @Volatile private var closeReturned: Long? = null
    private val graceFired = AtomicReference<Long?>(null)
    @Volatile private var watchdogGraceFired: Long? = null
    @Volatile private var watchdogGraceHandled: Long? = null
    @Volatile private var blockedByCleanup: Boolean? = null
    @Volatile private var availableSlots: Int? = null
    @Volatile private var pendingCleanupCount: Int? = null
    @Volatile private var quarantinedCount: Int? = null
    @Volatile private var deliveryStarted: Long? = null
    @Volatile private var deadlineObserved: Long? = null
    @Volatile private var deadlineHandled: Long? = null
    @Volatile private var graceHandled: Long? = null
    @Volatile private var published: ResearchSocketTiming? = null

    private data class CallbackEntry(val atMs: Long, val nanosMs: Long, val skipped: Boolean, val tid: Int?)

    private class DeadlineSchedule(val atMs: Long, val delayMs: Long, val nanoStart: Long) {
        @Volatile var callback: CallbackEntry? = null
        @Volatile var cancelAccepted: Boolean? = null
        fun snapshot(): ResearchDeadlineScheduleTiming {
            val entry = callback
            return ResearchDeadlineScheduleTiming(atMs, delayMs, entry?.atMs,
                entry?.nanosMs, entry?.skipped, cancelAccepted, entry?.tid)
        }
    }
    @Volatile private var primarySchedule: DeadlineSchedule? = null
    @Volatile private var backupSchedule: DeadlineSchedule? = null

    private fun schedule(backup: Boolean) = if (backup) backupSchedule else primarySchedule

    fun deadlineScheduled(backup: Boolean, delayMs: Long) {
        val mark = DeadlineSchedule(elapsed(), delayMs, System.nanoTime())
        if (backup) backupSchedule = mark else primarySchedule = mark
    }

    fun deadlineCallbackEntered(backup: Boolean, skipped: Boolean) {
        val mark = schedule(backup) ?: return
        val at = elapsed()
        val nanosMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - mark.nanoStart)
        val tid = if (schedulerProcessId != null && schedulerProcessId > 0 && started >= 0L)
            schedulerThreadId?.invoke()?.takeIf { it > 0 } else null
        mark.callback = CallbackEntry(at, nanosMs, skipped, tid)
    }

    fun deadlineCancelled(backup: Boolean, accepted: Boolean) {
        val mark = schedule(backup) ?: return
        // Cancellation/settlement are serialized by the existing task lock.
        if (mark.cancelAccepted == null) mark.cancelAccepted = accepted
    }

    fun workerStarted() { workerStarted = elapsed() }
    fun deadlineFired(backup: Boolean = false) {
        val time = elapsed()
        deadlineFired.compareAndSet(null, time)
        if (backup) watchdogDeadlineFired = time
    }
    fun watchdogDeadlineHandled() { watchdogDeadlineHandled = elapsed() }
    fun deadlineObserved() { deadlineObserved = elapsed() }
    fun deadlineHandled() { deadlineHandled = elapsed() }
    fun graceHandled() { graceHandled = elapsed() }
    fun workReturned() { workReturned = elapsed() }
    fun closeStarted() { closeStarted = elapsed() }
    fun closeReturned() { closeReturned = elapsed() }
    fun graceFired(backup: Boolean = false) {
        val time = elapsed()
        graceFired.compareAndSet(null, time)
        if (backup) watchdogGraceFired = time
    }
    fun watchdogGraceHandled() { watchdogGraceHandled = elapsed() }
    fun admission(blocked: Boolean, slots: Int, pending: Int, quarantined: Int) {
        blockedByCleanup = blocked
        availableSlots = slots
        pendingCleanupCount = pending
        quarantinedCount = quarantined
    }
    fun deliveryStarted() { deliveryStarted = elapsed() }
    fun publish() {
        published = ResearchSocketTiming(workerStarted, deadlineFired.get(), workReturned,
            closeStarted, closeReturned, graceFired.get(), elapsed(), blockedByCleanup = blockedByCleanup,
            availableSlots = availableSlots, pendingCleanupCount = pendingCleanupCount,
            quarantinedCount = quarantinedCount, deadlineObservedMs = deadlineObserved,
            deadlineHandledMs = deadlineHandled, graceHandledMs = graceHandled,
            watchdogDeadlineFiredMs = watchdogDeadlineFired, watchdogDeadlineHandledMs = watchdogDeadlineHandled,
            watchdogGraceFiredMs = watchdogGraceFired, watchdogGraceHandledMs = watchdogGraceHandled,
            primaryDeadline = primarySchedule?.snapshot(), backupDeadline = backupSchedule?.snapshot(),
            schedulerAnchor = schedulerProcessId?.takeIf { it > 0 && started >= 0L }?.let {
                ResearchSchedulerAnchor(started, it)
            })
    }
    fun resumed(): ResearchSocketTiming? = published?.copy(callerResumedMs = elapsed(),
        deliveryStartedMs = deliveryStarted)
}

/** Only called for an executor Deadline (successful socket close and settled
 * work), never for Completed, cleanup faults or rejected admission. Separate
 * bounded caller-dispatch lag from actual execution overrun. Unknown, late,
 * inconsistent or quarantined timing remains fail-closed. */
internal fun ResearchSocketTiming.verifiedDeadlinePublication(deadlineMs: Long,
                                                              graceMs: Long,
                                                              maxCallerLagMs: Long): Long? {
    if (deadlineMs <= 0 || graceMs <= 0 || maxCallerLagMs <= 0 ||
        deadlineMs > Long.MAX_VALUE - graceMs) return null
    if (blockedByCleanup != false || pendingCleanupCount != 0 ||
        quarantinedCount != 0 || availableSlots !in 0..31 || graceFiredMs != null) return null
    val worker = workerStartedMs ?: return null
    val fired = deadlineFiredMs ?: return null
    val closeStarted = closeStartedMs ?: return null
    val closeReturned = closeReturnedMs ?: return null
    val work = workReturnedMs ?: return null
    val published = resultPublishedMs ?: return null
    val delivery = deliveryStartedMs ?: return null
    val caller = callerResumedMs ?: return null
    val limit = deadlineMs + graceMs
    if (worker !in 0..fired || fired !in deadlineMs..limit ||
        closeStarted !in fired..closeReturned || work !in fired..published ||
        closeReturned > published || published !in fired..delivery ||
        delivery > limit || caller < delivery || caller - delivery > maxCallerLagMs) return null
    return published
}
