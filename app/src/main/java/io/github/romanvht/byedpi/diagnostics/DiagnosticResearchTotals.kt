package io.github.romanvht.byedpi.diagnostics

import androidx.annotation.Keep
import io.github.romanvht.byedpi.lab.ResearchPhase

/**
 * Bounded, cumulative counts of successfully journaled events in one research session.
 * Not a score, not a count of committed measurements, and not a whole-run guarantee.
 * A BATCH event can precede a later cleanup/commit rejection. Failed journal writes
 * and interrupted attempts without an event are not represented.
 */
@Keep
internal data class DiagnosticResearchTotals(
    val byPhase: Map<String, DiagnosticPhaseTotals> = emptyMap(),
    // Full control BATCH events only; never combined with terminal/rejected attempts.
    val fullBatchResources: Map<Int, DiagnosticResourceCounts>? = null,
    val fullBatchUntrackedProbes: Long = 0,
    // Observed probes in rejected/cancelled attempts; never accepted evidence.
    val terminalResources: Map<Int, DiagnosticResourceCounts>? = null,
    val terminalUntrackedProbes: Long = 0,
    // Mandatory-only preliminary results; optional invalid probes remain visible.
    val screeningCoreResources: Map<Int, DiagnosticResourceCounts>? = null,
    val screeningCoreUntrackedProbes: Long = 0,
    // Complete preliminary screening, not STANDARD or STRICT proof.
    // Null on historical journals without this resource accounting.
    val screeningFullResources: Map<Int, DiagnosticResourceCounts>? = null,
    val screeningFullUntrackedProbes: Long = 0,
) {
    fun record(event: DiagnosticEvent): DiagnosticResearchTotals {
        val d = event.details
        val phase = d.phase?.takeIf { name -> ResearchPhase.entries.any { it.name == name } } ?: return this
        if (d.attemptId == null) return this
        val before = byPhase[phase] ?: DiagnosticPhaseTotals()
        val after = when (event.kind) {
            DiagnosticKind.ATTEMPT -> before.copy(
                attemptEvents = before.attemptEvents + 1,
                retryAttemptEvents = before.retryAttemptEvents + if (d.retry == 1) 1 else 0,
            )
            DiagnosticKind.BATCH -> before.copy(
                batchEvents = before.batchEvents + 1,
                batchReportedProbes = before.batchReportedProbes + d.completed.nonnegative(),
                batchReportedSuccesses = before.batchReportedSuccesses +
                    minOf(d.successful.nonnegative(), d.completed.nonnegative()),
                batchReportedInvalidProbes = before.batchReportedInvalidProbes +
                    minOf(d.invalid.nonnegative(), d.completed.nonnegative()),
                scopedCoreBatchEvents = before.scopedCoreBatchEvents +
                    if (phase == "SCREENING" && d.decision == "SCREENING_CORE_PRELIMINARY_OPTIONAL_UNRESOLVED") 1 else 0,
            )
            DiagnosticKind.TERMINAL -> before.copy(
                terminalEvents = before.terminalEvents + 1,
                terminalReportedProbes = before.terminalReportedProbes + d.completed.nonnegative(),
            )
            DiagnosticKind.PREFLIGHT -> {
                if (d.probes.isNullOrEmpty()) return this
                return copy(byPhase = byPhase + (phase to before.copy(
                    controlReportedProbes = (before.controlReportedProbes ?: 0) + d.completed.nonnegative(),
                    controlReportedInvalid = (before.controlReportedInvalid ?: 0) +
                        minOf(d.invalid.nonnegative(), d.completed.nonnegative()))))
            }
            else -> return this
        }
        val full = event.kind == DiagnosticKind.BATCH && phase in setOf("COMPARISON", "VALIDATION", "MANUAL", "CONTROL") &&
            d.decision in setOf("STANDARD_BATCH_ACCEPTED", "BATCH_ACCEPTED")
        val terminal = event.kind == DiagnosticKind.TERMINAL && d.resourceCounts != null
        val core = event.kind == DiagnosticKind.BATCH && phase == "SCREENING" &&
            d.decision == "SCREENING_CORE_PRELIMINARY_OPTIONAL_UNRESOLVED"
        val screeningFull = event.kind == DiagnosticKind.BATCH && phase == "SCREENING" &&
            d.decision == "SCREENING_PRELIMINARY_ACCEPTED" && d.resourceCounts != null
        if (!full && !terminal && !core && !screeningFull) return copy(byPhase = byPhase + (phase to after))
        val resources = (when {
            terminal -> terminalResources
            core -> screeningCoreResources
            screeningFull -> screeningFullResources
            else -> fullBatchResources
        }).orEmpty().toMutableMap()
        val accepted = d.resourceCounts.orEmpty().take(DIAGNOSTIC_RESOURCE_LIMIT).mapNotNull { it.sanitized() }
            .distinctBy { it.identity.ordinal }
        val completed = d.completed.nonnegative()
        val tracked = accepted.sumOf { it.observed }
        if (tracked <= completed) {
            for (row in accepted) {
                val ordinal = row.identity.ordinal
                resources[ordinal] = resources[ordinal]?.plus(row) ?: row
            }
        }
        val untracked = if (tracked <= completed) completed - tracked else completed
        return if (terminal) copy(byPhase = byPhase + (phase to after),
            terminalResources = resources, terminalUntrackedProbes = terminalUntrackedProbes + untracked)
        else if (core) copy(byPhase = byPhase + (phase to after),
            screeningCoreResources = resources, screeningCoreUntrackedProbes = screeningCoreUntrackedProbes + untracked)
        else if (screeningFull) copy(byPhase = byPhase + (phase to after),
            screeningFullResources = resources, screeningFullUntrackedProbes = screeningFullUntrackedProbes + untracked)
        else copy(byPhase = byPhase + (phase to after),
            fullBatchResources = resources, fullBatchUntrackedProbes = fullBatchUntrackedProbes + untracked)
    }
}

@Keep
internal data class DiagnosticPhaseTotals(
    val attemptEvents: Long = 0,
    val retryAttemptEvents: Long = 0,
    val batchEvents: Long = 0,
    val batchReportedProbes: Long = 0,
    val batchReportedSuccesses: Long = 0,
    val terminalEvents: Long = 0,
    val terminalReportedProbes: Long = 0,
    val batchReportedInvalidProbes: Long = 0,
    val scopedCoreBatchEvents: Long = 0,
    // Nullable: historical journals did not count controls separately.
    val controlReportedProbes: Long? = null,
    val controlReportedInvalid: Long? = null,
)

private fun Int?.nonnegative(): Long = (this ?: 0).coerceAtLeast(0).toLong()
