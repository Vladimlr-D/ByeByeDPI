package io.github.romanvht.byedpi.diagnostics

import androidx.annotation.Keep
import io.github.romanvht.byedpi.lab.ResearchBatchFault
import io.github.romanvht.byedpi.lab.ResearchPhase
import io.github.romanvht.byedpi.lab.ResearchProbe
import java.util.WeakHashMap

@Keep
internal data class DiagnosticBatchTiming(val count: Int, val minOffsetMs: Long, val maxOffsetMs: Long)

internal data class SelectedBatch(val attemptId: String, val phase: ResearchPhase, val timing: DiagnosticBatchTiming?)

/**
 * One instance per running research. ResearchBatchFault has identity equality.
 * The scheduler may retain a failure while other workers finish, or construct
 * a new exception from a saved issue. Only the original object has provenance.
 */
internal class BatchStopJournal {
    private val attempts = WeakHashMap<ResearchBatchFault, SelectedBatch?>()

    @Synchronized
    fun record(fault: ResearchBatchFault, attemptId: String, phase: ResearchPhase, probes: List<ResearchProbe>) {
        if (fault.issue.reason != "SOCKS_BATCH" || attemptId.isBlank()) return
        if (attempts.containsKey(fault)) {
            attempts[fault] = null // ambiguous reuse
            return
        }
        val offsets = if (probes.size != fault.issue.completed) emptyList() else probes.mapNotNull { probe ->
            val timer = probe.executionTiming?.primaryDeadline ?: return@mapNotNull null
            val elapsed = timer.nanoElapsedMs ?: return@mapNotNull null
            if (timer.requestedDelayMs <= 0 || elapsed < 0) null else elapsed - timer.requestedDelayMs
        }
        val timing = if (offsets.isEmpty()) null else DiagnosticBatchTiming(
            offsets.size, offsets.min(), offsets.max())
        attempts[fault] = SelectedBatch(attemptId, phase, timing)
    }

    @Synchronized
    fun selected(fault: ResearchBatchFault): SelectedBatch? = attempts[fault]
}
