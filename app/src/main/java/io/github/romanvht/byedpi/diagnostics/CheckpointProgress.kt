package io.github.romanvht.byedpi.diagnostics

/** Reporting only. Never change stored events or the state used for recovery. */
internal fun DiagnosticSession.acceptsCheckpoint(event: DiagnosticEvent): Boolean =
    origin == DiagnosticOrigin.RESEARCH && event.kind == DiagnosticKind.CHECKPOINT &&
        !relatedRunId.isNullOrBlank() && event.details.runId == relatedRunId &&
        !event.details.decision.isNullOrBlank() &&
        (event.segmentId == null || (ownerSegment.isNotBlank() && event.segmentId == ownerSegment))

// Legacy rows have no segment. Retain the observation but withhold the save claim.
internal val DiagnosticEvent.reportedProgress: Boolean?
    get() = details.checkpointSaved.takeIf { !segmentId.isNullOrBlank() }

/** Counts of declarations, not distinct runs or independently restored files. */
internal data class CheckpointProgress(val saved: Int, val notSaved: Int, val unknown: Int, val excluded: Int) {
    val count get() = saved + notSaved + unknown

    fun payload() = mapOf("saved" to saved, "notSaved" to notSaved, "unknown" to unknown,
        "excluded" to excluded, "restorability" to "UNKNOWN")

    companion object {
        fun capture(sessions: List<DiagnosticSession>): CheckpointProgress {
            var saved = 0
            var notSaved = 0
            var unknown = 0
            var excluded = 0
            for (session in sessions) for (event in session.events) {
                if (event.kind != DiagnosticKind.CHECKPOINT) continue
                if (!session.acceptsCheckpoint(event)) {
                    excluded++
                    continue
                }
                when (event.reportedProgress) {
                    true -> saved++
                    false -> notSaved++
                    null -> unknown++
                }
            }
            return CheckpointProgress(saved, notSaved, unknown, excluded)
        }
    }
}
