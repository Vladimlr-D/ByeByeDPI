package io.github.romanvht.byedpi.diagnostics

import android.content.Context
import io.github.romanvht.byedpi.R
import java.util.Locale

/** Completeness of this bounded export only, never a diagnosis or a success metric. */
internal data class DiagnosticEvidenceCoverage(
    val journalStatus: String,
    val sessionCount: Int,
    val omittedSessions: Int,
    val eventCount: Int,
    val missingSequenceSlots: Long,
    val retentionOmissions: Long,
    val writerFailures: Long?,
    val progress: CheckpointProgress,
    val crashCapsuleCount: Int,
    val researchRunning: Boolean,
    val includedSources: Int,
    val partialSources: Int,
    val unavailableSources: Int,
    val unknownSources: Int,
    val crashStore: CrashStoreCoverage = CrashStoreCoverage("UNKNOWN"),
) {
    fun summary(context: Context?): String {
        fun text(id: Int, english: String, vararg args: Any): String =
            context?.getString(id, *args) ?: String.format(Locale.ROOT, english, *args)
        fun storeStatus(status: String) = when (status) {
            "READABLE" -> text(R.string.diagnostic_evidence_readable, "readable")
            "NOT_PRESENT" -> text(R.string.diagnostic_evidence_absent, "not present")
            "UNREADABLE" -> text(R.string.diagnostic_evidence_unreadable, "unreadable")
            else -> text(R.string.diagnostic_preview_unknown, "unknown")
        }
        val journal = storeStatus(journalStatus)
        val unknown = text(R.string.diagnostic_preview_unknown, "unknown")
        fun count(value: Int?) = value?.toString() ?: unknown
        val errors = writerFailures?.toString() ?: unknown
        val run = if (researchRunning) text(R.string.diagnostic_evidence_active, "active")
            else text(R.string.diagnostic_evidence_inactive, "inactive")
        return listOf(
            text(R.string.diagnostic_evidence_heading, "What this report contains"),
            text(R.string.diagnostic_evidence_journal, "Journal: %1\$s. Sessions: %2\$d; omitted: %3\$d; events: %4\$d.",
                journal, sessionCount, omittedSessions, eventCount),
            text(R.string.diagnostic_evidence_loss, "Missing sequence slots: %1\$d; retention omissions: %2\$d. These counts may overlap.",
                missingSequenceSlots, retentionOmissions),
            text(R.string.diagnostic_evidence_writer, "Current writer failures: %1\$s.", errors),
            text(R.string.diagnostic_evidence_run, "Research at capture: %1\$s. Recorded terminal checkpoints: %2\$d; exported Java/Kotlin crash capsules: %3\$d.",
                run, progress.count, crashCapsuleCount),
            text(R.string.diagnostic_evidence_progress,
                "Progress flags by record — saved %1\$d, not saved %2\$d, unknown %3\$d. Excluded %4\$d. Recovery unverified.",
                progress.saved, progress.notSaved, progress.unknown, progress.excluded),
            text(R.string.diagnostic_evidence_crash_store,
                "Crash store listing: %1\$s. Indexed files: %2\$s; inspected: %3\$s; invalid/unreadable: %4\$s; readable omitted: %5\$s; uninspected: %6\$s; pending files: %7\$s.",
                storeStatus(crashStore.status), count(crashStore.indexedCapsuleFiles),
                count(crashStore.inspectedCapsuleFiles), count(crashStore.invalidOrUnreadableFiles),
                count(crashStore.omittedReadableCapsules), count(crashStore.uninspectedCapsuleFiles),
                count(crashStore.pendingCapsuleFiles)),
            text(R.string.diagnostic_evidence_sources, "Sources included: %1\$d; partial: %2\$d; unavailable: %3\$d; unknown: %4\$d.",
                includedSources, partialSources, unavailableSources, unknownSources),
            text(R.string.diagnostic_evidence_limit,
                "This is a bounded snapshot. Missing data or zero crash capsules do not prove that there was no failure. The counts are not a score or root-cause finding."),
        ).joinToString("\n")
    }

    fun payload(summary: String): Map<String, Any?> = mapOf(
        "schemaVersion" to 1, "scope" to "FULL_BOUNDED_EXPORT",
        "journalStatus" to journalStatus, "sessionCount" to sessionCount,
        "omittedSessions" to omittedSessions, "eventCount" to eventCount,
        "missingSequenceSlots" to missingSequenceSlots, "retentionOmissions" to retentionOmissions,
        "writerFailureScope" to "CURRENT_PROCESS", "writerFailures" to writerFailures,
        "terminalCheckpointCount" to progress.count, "checkpointProgress" to progress.payload(),
        "crashCapsuleCount" to crashCapsuleCount,
        "researchRunning" to researchRunning, "sourceCounts" to mapOf(
            "included" to includedSources, "partial" to partialSources,
            "unavailable" to unavailableSources, "unknown" to unknownSources),
        "crashStore" to crashStore.payload(),
        "summary" to summary,
    )

    companion object {
        fun capture(sessions: List<DiagnosticSession>, omittedSessions: Int, exportedEvents: Int,
                    crashCapsuleCount: Int, researchRunning: Boolean,
                    journalStatus: String?, writer: DiagnosticWriterStatus?,
                    sources: List<DiagnosticPreviewSource>,
                    crashStoreCoverage: CrashStoreCoverage? = null): DiagnosticEvidenceCoverage {
            val included = sources.count { it.status == "INCLUDED" }
            val partial = sources.count { it.status == "PARTIAL" }
            val unavailable = sources.count { it.status == "UNAVAILABLE" }
            return DiagnosticEvidenceCoverage(
                journalStatus?.takeIf { it in setOf("READABLE", "NOT_PRESENT", "UNREADABLE") } ?: "UNKNOWN",
                sessions.size, omittedSessions, exportedEvents,
                sessions.sumOf { (it.nextSeq.toLong() - 1L - it.events.size).coerceAtLeast(0L) },
                sessions.sumOf { it.omittedEvents.toLong() },
                writer?.failures?.values?.sum(), CheckpointProgress.capture(sessions), crashCapsuleCount,
                researchRunning, included, partial, unavailable,
                sources.size - included - partial - unavailable,
                crashStoreCoverage ?: CrashStoreCoverage("UNKNOWN"))
        }
    }
}
