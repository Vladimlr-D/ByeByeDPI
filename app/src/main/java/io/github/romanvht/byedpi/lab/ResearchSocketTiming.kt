package io.github.romanvht.byedpi.lab

import androidx.annotation.Keep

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
)

/** Only stores scalars; never performs disk IO or invokes caller code. The
 * worker/close/timer marks are taken outside the task monitor to distinguish
 * scheduling delays from time spent waiting for that monitor. The snapshot
 * is frozen on publication before resuming the continuation. */
internal class ResearchSocketTrace(private val now: () -> Long, private val started: Long = now()) {
    private fun elapsed() = (now() - started).coerceAtLeast(0L)
    @Volatile private var workerStarted: Long? = null
    @Volatile private var deadlineFired: Long? = null
    @Volatile private var workReturned: Long? = null
    @Volatile private var closeStarted: Long? = null
    @Volatile private var closeReturned: Long? = null
    @Volatile private var graceFired: Long? = null
    @Volatile private var blockedByCleanup: Boolean? = null
    @Volatile private var availableSlots: Int? = null
    @Volatile private var pendingCleanupCount: Int? = null
    @Volatile private var quarantinedCount: Int? = null
    @Volatile private var deliveryStarted: Long? = null
    @Volatile private var published: ResearchSocketTiming? = null

    fun workerStarted() { workerStarted = elapsed() }
    fun deadlineFired() { deadlineFired = elapsed() }
    fun workReturned() { workReturned = elapsed() }
    fun closeStarted() { closeStarted = elapsed() }
    fun closeReturned() { closeReturned = elapsed() }
    fun graceFired() { graceFired = elapsed() }
    fun admission(blocked: Boolean, slots: Int, pending: Int, quarantined: Int) {
        blockedByCleanup = blocked
        availableSlots = slots
        pendingCleanupCount = pending
        quarantinedCount = quarantined
    }
    fun deliveryStarted() { deliveryStarted = elapsed() }
    fun publish() {
        published = ResearchSocketTiming(workerStarted, deadlineFired, workReturned,
            closeStarted, closeReturned, graceFired, elapsed(), blockedByCleanup = blockedByCleanup,
            availableSlots = availableSlots, pendingCleanupCount = pendingCleanupCount,
            quarantinedCount = quarantinedCount)
    }
    fun resumed(): ResearchSocketTiming? = published?.copy(callerResumedMs = elapsed(),
        deliveryStartedMs = deliveryStarted)
}
