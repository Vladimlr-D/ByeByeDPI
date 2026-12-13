package io.github.romanvht.byedpi.diagnostics

import android.os.SystemClock

/** Bounded, process-local timings only. No input text, URLs, run IDs, or
 * disk writes. Pre-draw measures the UI callback/layout, not frame presentation. */
internal enum class DashboardTimingKind { SECTION_BIND, SECTION_PRE_DRAW, EVIDENCE_COMPUTE, TABLE_BIND }

internal data class DashboardTimingSample(
    val kind: DashboardTimingKind,
    val durationMs: Long,
    val recordedAtEpochMs: Long,
)

internal class DashboardTimingBuffer(private val capacity: Int) {
    private val samples = ArrayDeque<DashboardTimingSample>()

    init { require(capacity in 1..256) }

    @Synchronized fun add(sample: DashboardTimingSample) {
        if (samples.size == capacity) samples.removeFirst()
        samples.addLast(sample.copy(durationMs = sample.durationMs.coerceAtLeast(0L)))
    }

    @Synchronized fun snapshot(): List<DashboardTimingSample> = samples.toList()
}

internal object DashboardTiming {
    const val LIMIT = 64
    private val buffer = DashboardTimingBuffer(LIMIT)

    fun record(kind: DashboardTimingKind, startedAtElapsedMs: Long) {
        buffer.add(DashboardTimingSample(kind, SystemClock.elapsedRealtime() - startedAtElapsedMs,
            System.currentTimeMillis()))
    }

    fun snapshot(): List<DashboardTimingSample> = buffer.snapshot()
}
