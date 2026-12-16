package io.github.romanvht.byedpi.lab

import androidx.annotation.Keep

internal enum class LiveAttemptStage { PREPARING, MEASURING, CLOSING }

/** Transient telemetry, not accepted evidence or a durable probe budget.
 * observedSinceStart includes rejected and cancelled attempts, never controls.
 */
internal data class ResearchLiveProgress(
    val preparing: Int, val measuring: Int, val closing: Int,
    val activeCompleted: Int, val activePlanned: Int, val observedSinceStart: Long,
    val committedAtStart: Long? = null, val reservedAtStart: Long? = null,
) {
    val checkingOnly: Boolean get() = preparing > 0 && measuring == 0 && closing == 0
}

/** Single owner dispatcher, bounded to active attempts. No per-probe disk I/O. */
internal class ResearchAttemptProgressTracker(
    private val committedAtStart: Long? = null,
    private val reservedAtStart: Long? = null,
) {
    private data class Attempt(val planned: Int, var completed: Int = 0,
                               var stage: LiveAttemptStage = LiveAttemptStage.PREPARING)
    private val active = mutableMapOf<String, Attempt>()
    private var observed = 0L

    fun begin(id: String, planned: Int) {
        require(planned > 0 && id !in active)
        active[id] = Attempt(planned)
    }

    fun stage(id: String, stage: LiveAttemptStage) {
        active[id]?.stage = stage
    }

    fun observed(id: String) {
        val attempt = active[id] ?: return
        if (attempt.completed < attempt.planned) {
            attempt.completed++
            observed++
        }
    }

    fun finish(id: String) { active.remove(id) }

    fun snapshot() = ResearchLiveProgress(
        active.values.count { it.stage == LiveAttemptStage.PREPARING },
        active.values.count { it.stage == LiveAttemptStage.MEASURING },
        active.values.count { it.stage == LiveAttemptStage.CLOSING },
        active.values.sumOf { it.completed }, active.values.sumOf { it.planned }, observed,
        committedAtStart, reservedAtStart)
}

/** Export-only accounting. A resumed checkpoint has a different scope than
 * the observed attempts in the current service segment. The signed difference
 * is diagnostic, not a reconstruction of rejected or successful evidence.
 */
@Keep
internal data class ResearchProbeAccounting(
    val committedTotal: Long,
    val committedAtSegmentStart: Long?,
    val committedInSegment: Long?,
    val observedInSegment: Long?,
    val observedMinusCommittedInSegment: Long?,
    val reservedTotal: Long,
    val reservedAtSegmentStart: Long?,
    val reservedInSegment: Long?,
    val committedByPhase: Map<String, Long>,
    val duplicateAttemptRows: Int,
)

internal fun ResearchReport.probeAccounting(live: ResearchLiveProgress?): ResearchProbeAccounting {
    val total = measurements.sumOf { it.total.toLong() }
    val start = live?.committedAtStart
    val delta = start?.let { total - it }
    val observed = live?.observedSinceStart
    val reserveStart = live?.reservedAtStart
    val reserved = reservedProbes.toLong()
    val attempts = measurements.mapNotNull { it.workerTask?.attemptId }
    return ResearchProbeAccounting(total, start, delta, observed,
        if (delta != null && observed != null) observed - delta else null,
        reserved, reserveStart, reserveStart?.let { reserved - it },
        measurements.groupBy { it.phase.name }.mapValues { (_, rows) -> rows.sumOf { it.total.toLong() } },
        attempts.size - attempts.toSet().size)
}
