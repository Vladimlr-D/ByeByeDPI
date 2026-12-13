package io.github.romanvht.byedpi.diagnostics

import org.junit.Assert.*
import org.junit.Test

class DashboardTimingTest {
    @Test fun timingBufferIsBoundedAndSnapshotsAreIndependent() {
        val buffer = DashboardTimingBuffer(2)
        buffer.add(DashboardTimingSample(DashboardTimingKind.SECTION_BIND, 5L, 1L))
        val old = buffer.snapshot()
        buffer.add(DashboardTimingSample(DashboardTimingKind.EVIDENCE_COMPUTE, 50L, 2L))
        buffer.add(DashboardTimingSample(DashboardTimingKind.SECTION_PRE_DRAW, -1L, 3L))
        assertEquals(1, old.size)
        assertEquals(listOf(50L, 0L), buffer.snapshot().map { it.durationMs })
        assertEquals(listOf(2L, 3L), buffer.snapshot().map { it.recordedAtEpochMs })
    }
}
