package io.github.romanvht.byedpi.diagnostics

/** Projection only. It never uses an earlier fault to explain a later stop. */
internal object ResearchStopEvidence {
    private const val LIMIT = 12

    fun project(sessions: List<DiagnosticSession>, writer: DiagnosticWriterStatus?): Map<String, Any> {
        val research = sessions.filter { it.origin == DiagnosticOrigin.RESEARCH && it.relatedRunId != null }
            .sortedWith(compareByDescending<DiagnosticSession> { it.openedAt }.thenByDescending { it.sessionId })
        return mapOf(
            "schemaVersion" to 1,
            "scope" to "SELECTED_JOURNALS_NOT_PROCESS_EXIT_ATTRIBUTION",
            "journalsOutsideSummaryLimit" to (research.size - LIMIT).coerceAtLeast(0),
            "journals" to research.take(LIMIT).map { session -> row(session, writer) },
        )
    }

    private fun row(session: DiagnosticSession, writer: DiagnosticWriterStatus?): Map<String, Any?> {
        val runEvents = session.events.filter {
            it.details.runId == session.relatedRunId && (it.segmentId == null || it.segmentId == session.ownerSegment)
        }
        val checkpoint = runEvents.filter { it.kind == DiagnosticKind.CHECKPOINT && it.details.decision != null }
            .maxByOrNull { it.seq }
        val phase = runEvents.filter { it.kind == DiagnosticKind.RUN_STATE &&
            it.details.stage == "FINALIZATION" }.maxByOrNull { it.seq }
        val last = runEvents.maxByOrNull { it.seq }
        val end = when {
            session.closedAt != null && checkpoint != null -> "CLOSED_WITH_RECORDED_CHECKPOINT"
            session.closedAt != null -> "CLOSED_WITHOUT_RETAINED_CHECKPOINT"
            checkpoint != null -> "CHECKPOINT_WITHOUT_RECORDED_CLOSE"
            else -> "NO_RECORDED_END"
        }
        return mapOf(
            "runId" to session.relatedRunId,
            "sessionId" to session.sessionId,
            "ownerPid" to session.ownerPid,
            "ownerRelation" to when {
                writer == null -> "NOT_AVAILABLE"
                writer.segmentId == session.ownerSegment -> "CURRENT_WRITER"
                else -> "DIFFERENT_WRITER"
            },
            "startedAtUtc" to session.openedAt,
            "startElapsedRealtimeMs" to session.elapsedStart,
            "closedAtUtc" to session.closedAt,
            "boundaryStatus" to end,
            "lastObservedEvent" to last?.let {
                mapOf("seq" to it.seq, "kind" to it.kind, "timestampUtc" to it.timestampUtc,
                    "sessionElapsedMs" to it.elapsedMs)
            },
            "lastObservedFinalizationStep" to phase?.let {
                mapOf("seq" to it.seq, "step" to checkpointDiagnosticCode(it.details.decision),
                    "runElapsedMs" to it.details.boundaryElapsedMs)
            },
            "checkpoint" to checkpoint?.let {
                mapOf("seq" to it.seq, "outcome" to checkpointDiagnosticCode(it.details.decision),
                    "recordedReason" to checkpointDiagnosticCode(it.details.reason),
                    "progressSaved" to it.details.checkpointSaved, "workerStopped" to it.details.workerStopped,
                    "completedMeasurements" to it.details.completed)
            },
            "recordedRetentionOmissions" to session.omittedEvents,
            "recordedByteLimitOmissions" to session.byteLimitOmissions,
        )
    }
}
