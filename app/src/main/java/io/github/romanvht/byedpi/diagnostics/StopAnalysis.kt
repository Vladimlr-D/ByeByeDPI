package io.github.romanvht.byedpi.diagnostics

import io.github.romanvht.byedpi.lab.ResearchDeadlineScheduleTiming
import io.github.romanvht.byedpi.lab.ResearchOutcome
import io.github.romanvht.byedpi.lab.ResearchPathStage
import io.github.romanvht.byedpi.lab.ResearchPhase

/** Same scope as audit-research-archive.py --stop. Never join a neighbouring preflight by time. */
internal object StopAnalysis {
    private const val UNKNOWN = "UNKNOWN"

    fun project(sessions: List<DiagnosticSession>, exported: List<Pair<String, DiagnosticEvent>>): Map<String, Any?>? {
        val session = sessions.filter { it.origin == DiagnosticOrigin.RESEARCH }
            .maxWithOrNull(compareBy({ it.openedAt }, { it.sessionId })) ?: return null
        val rows = exported.filter { it.first == session.sessionId }.map { it.second }.sortedBy { it.seq }
        val ordered = rows.all { it.seq > 0 && it.elapsedMs >= 0 } &&
            rows.zipWithNext().all { (a, b) -> a.seq < b.seq && a.elapsedMs <= b.elapsedMs }
        val run = session.relatedRunId?.takeIf { it.isNotBlank() }
        val scoped = rows.filter { run != null && it.details.runId == run &&
            (it.segmentId == null || it.segmentId == session.ownerSegment) }
        val checkpoint = scoped.singleOrNull { it.kind == DiagnosticKind.CHECKPOINT }?.takeIf { ordered && session.acceptsCheckpoint(it) }
        val d = checkpoint?.details
        val outcome = ResearchOutcome.entries.firstOrNull { it.name == d?.decision }?.name ?: UNKNOWN
        val infrastructure = outcome == "INFRASTRUCTURE"
        val source = CheckpointOutcomeSource.entries.firstOrNull { infrastructure && it.name == d?.stage }?.name ?: UNKNOWN
        val missing = linkedSetOf<String>()
        if (session.closedAt == null) missing.addAll(listOf("SESSION_CLOSE", "CORRELATED_PROCESS_EXIT"))
        if (outcome == UNKNOWN) missing.add("UNAMBIGUOUS_CHECKPOINT")
        if (run == null) missing.add("RUN_ID")
        if (!ordered) missing.add("MONOTONIC_SEQUENCE")
        if (scoped.any { it.segmentId == null }) missing.add("SEGMENT_BINDING")
        if (infrastructure && source == UNKNOWN) missing.add("OUTCOME_SOURCE")
        if (d?.attemptId.isNullOrBlank()) missing.add("CHECKPOINT_ATTEMPT")
        val gaps = (session.nextSeq - 1 - rows.size).takeIf { ordered && session.nextSeq > (rows.lastOrNull()?.seq ?: 0) }
        if (gaps != 0 || session.omittedEvents != 0 || session.byteLimitOmissions != 0) missing.add("FULL_TIMELINE")
        val result = linkedMapOf<String, Any?>(
            "schema" to 1, "journalSchema" to session.schemaVersion, "build" to session.build.versionCode,
            "events" to rows.size, "missingSlots" to gaps, "omitted" to session.omittedEvents,
            "byteLimit" to session.byteLimitOmissions, "monotonic" to ordered, "closed" to (session.closedAt != null),
            "journalCoverage" to when {
                !ordered -> "INCONSISTENT"
                session.omittedEvents > 0 || session.byteLimitOmissions > 0 || (gaps ?: 0) > 0 -> "PARTIAL"
                rows.isEmpty() || gaps == null -> UNKNOWN
                else -> "COMPLETE"
            },
            // The archive writer hashes the exported bytes. This can detect
            // later corruption, not missing or inaccurate original observations.
            "exportChecksum" to "INCLUDED_NOT_INDEPENDENTLY_VERIFIED",
            "measurementQuality" to "NOT_ASSESSED",
            "checkpointSeq" to checkpoint?.seq, "outcome" to outcome, "source" to source,
            "completed" to d?.completed, "saved" to checkpoint?.reportedProgress,
            "confirmedDecisionCause" to UNKNOWN, "rootCause" to UNKNOWN, "boundary" to UNKNOWN)
        val local = d?.localControl
        val control = d?.standardControl
        var phase = d?.phase
        when {
            !infrastructure -> Unit
            local != null && control != null -> missing.add("UNAMBIGUOUS_CONTROL")
            local != null && !local.matched && d?.reason == "LOCAL_CONTROL_FAILED" -> {
                result["boundary"] = "LOCAL_CONTROL"
                val shape = local.requestShape?.takeIf { it in setOf("TARGET_MISMATCH", "OTHER_TARGET_METHOD_VERSION", "OTHER") }
                result["shape"] = shape ?: UNKNOWN
                result["bytes"] = local.endpointRxBytes
                result["replyBytes"] = local.clientRxBytes
                result["witness"] = local.mismatchWitness?.name ?: UNKNOWN
                result["target"] = local.mismatchTarget?.name ?: UNKNOWN
                result["written"] = local.writtenStartLine?.name ?: UNKNOWN
                result["received"] = local.receivedStartLine?.name ?: UNKNOWN
                result["readOrder"] = local.readOrder?.name ?: UNKNOWN
                result["template"] = local.builtinTemplate?.takeIf {
                    shape == "TARGET_MISMATCH" && local.endpointRxBytes == 43
                }?.name ?: UNKNOWN
                if (shape != null) result["confirmedDecisionCause"] = "LOCAL_REQUEST_REJECTED"
                missing.add("SENDER_TO_RECEIVER_CORRELATION")
            }
            source == "CAUGHT_EXCEPTION" && control != null -> {
                phase = control.phase
                val boundary = control.boundary.takeIf { it == "AFTER" || it == "BEFORE" }
                val path = control.path.takeIf { it == "DIRECT" || it == "WORKER" }
                result["boundary"] = boundary ?: UNKNOWN
                result["path"] = path ?: UNKNOWN
                val sample = control.retry ?: control.initial
                result["sample"] = if (control.retry == null) "INITIAL" else "RETRY"
                result["stage"] = ResearchPathStage.entries.firstOrNull { it.name == sample.pathStage }?.name ?: UNKNOWN
                result["directStep"] = sample.lastDirectStep?.name ?: UNKNOWN
                result["budgetMs"] = sample.deadlineMs
                result["elapsedMs"] = sample.elapsedMs
                result["response"] = when {
                    (sample.statusCode ?: 0) in 100..599 || (sample.receivedBytes ?: 0) > 0 -> "DATA_OBSERVED"
                    sample.statusCode == null && sample.receivedBytes == 0 -> "NO_STATUS_ZERO_BYTES"
                    else -> UNKNOWN
                }
                val primary = offset(sample.timing?.primaryDeadline)
                val backup = offset(sample.timing?.backupDeadline)
                result["primaryOffsetMs"] = primary
                result["backupOffsetMs"] = backup
                // Display bands only. No changes to the deadline or admission policy.
                result["timer"] = when {
                    primary == null -> UNKNOWN
                    primary >= 100 && backup != null && backup >= 100 -> "BOTH_LATE"
                    primary in -10L..10L -> "PRIMARY_WITHIN_10_MS"
                    else -> "OTHER_OFFSET"
                }
                if (sample.reason == "PROBE_DEADLINE" && control.retryWithoutProbeReason.isNullOrBlank() &&
                    path != null && boundary != null) result["confirmedDecisionCause"] = "CONTROL_DEADLINE"
                for (key in listOf("path", "stage", "timer", "response")) {
                    if (result[key] == UNKNOWN) missing.add(key.uppercase())
                }
                if (result["timer"] == "BOTH_LATE") missing.add("SCHEDULER_TRACE")
                missing.add("INDEPENDENT_PEER_OBSERVATION")
            }
            source == "CAUGHT_EXCEPTION" && d?.reason == "SOCKS_BATCH" -> {
                result["boundary"] = "SOCKS_BATCH"
                result["confirmedDecisionCause"] = "SOCKS_BATCH"
                val stage = ResearchPathStage.entries.firstOrNull { it.name == d.faultStage }?.name ?: UNKNOWN
                val completed = d.faultCompleted?.takeIf { it >= 0 }
                val invalid = d.faultInvalid?.takeIf { completed != null && it in 0..completed }
                val failures = d.stageCounts?.get(stage)?.takeIf { stage != UNKNOWN && invalid != null && it in 0..invalid }
                val replies = d.replyCodes?.takeIf { codes -> codes.values.all { it >= 0 } }
                    ?.values?.sumOf { it.toLong() }?.takeIf { completed != null && it <= completed.toLong() }
                result["faultStage"] = stage
                result["faultPlanned"] = d.faultPlanned?.takeIf { it >= 0 }
                result["faultCompleted"] = completed
                result["faultInvalid"] = invalid
                result["stageFailures"] = failures
                result["protocolReplies"] = replies
                result["response"] = when (replies) {
                    null -> UNKNOWN
                    0L -> "NO_PROTOCOL_REPLY"
                    else -> "PROTOCOL_REPLY_OBSERVED"
                }
                val timing = d.batchTiming?.takeIf { !d.attemptId.isNullOrBlank() && completed != null &&
                    it.count in 1..completed && it.minOffsetMs <= it.maxOffsetMs }
                result["primaryTimerCount"] = timing?.count
                result["minOffsetMs"] = timing?.minOffsetMs
                result["maxOffsetMs"] = timing?.maxOffsetMs
                if (timing == null || timing.count != completed) missing.add("PRIMARY_TIMER_COVERAGE")
                if (failures == null) missing.add("FAULT_STAGE_COUNTS")
                if (replies == null) missing.add("PROTOCOL_REPLY_COUNTS")
                if (replies == 0L) missing.add("INDEPENDENT_PEER_OBSERVATION")
            }
            else -> {
                result["boundary"] = d?.reason?.takeIf { it in setOf("LOCAL_CONTROL_FAILED", "SOCKS_BATCH",
                    "LOCAL_CONTROL_HTTP_INTERRUPTED") } ?: UNKNOWN
                missing.add("CHECKPOINT_CONTROL_OR_PROBE")
            }
        }
        result["phase"] = ResearchPhase.entries.firstOrNull { it.name == phase }?.name ?: UNKNOWN
        if (infrastructure && result["phase"] == UNKNOWN) missing.add("PHASE")
        if (infrastructure && result["boundary"] == UNKNOWN) missing.add("EXACT_BOUNDARY")
        result["missing"] = missing.sorted()
        return result
    }

    private fun offset(schedule: ResearchDeadlineScheduleTiming?): Long? {
        val elapsed = schedule?.nanoElapsedMs ?: return null
        return if (elapsed >= 0 && schedule.requestedDelayMs > 0) elapsed - schedule.requestedDelayMs else null
    }

    fun markdown(report: Map<String, Any?>): String = buildString {
        appendLine("## Latest exported research journal")
        appendLine("Decision evidence only. The root cause may be outside the journal.")
        appendLine("Journal coverage is not measurement reliability. Export checksums do not verify the original observations.")
        report.entries.filter { it.value != null }.chunked(5).forEach { group ->
            appendLine(group.joinToString(" · ", "- ") { (key, value) -> "$key=$value" })
        }
    }
}
