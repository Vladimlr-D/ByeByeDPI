package io.github.romanvht.byedpi.lab

internal enum class LiveAttemptStage { PREPARING, MEASURING, CLOSING }

/** Transient telemetry, not accepted evidence or a durable probe budget.
 * observedSinceStart includes rejected and cancelled attempts, never controls.
 */
internal data class ResearchLiveProgress(
    val preparing: Int, val measuring: Int, val closing: Int,
    val activeCompleted: Int, val activePlanned: Int, val observedSinceStart: Long,
) {
    val checkingOnly: Boolean get() = preparing > 0 && measuring == 0 && closing == 0
}

/** Single owner dispatcher, bounded to active attempts. No per-probe disk I/O. */
internal class ResearchAttemptProgressTracker {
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
        active.values.sumOf { it.completed }, active.values.sumOf { it.planned }, observed)
}
