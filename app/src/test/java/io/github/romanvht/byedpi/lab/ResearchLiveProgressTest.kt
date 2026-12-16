package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

class ResearchLiveProgressTest {
    @Test fun overlappingPreflightDoesNotMaskActiveMeasurement() {
        val tracker = ResearchAttemptProgressTracker()
        tracker.begin("a", 29)
        tracker.begin("b", 29)
        assertTrue(tracker.snapshot().checkingOnly)
        tracker.stage("a", LiveAttemptStage.MEASURING)
        assertFalse(tracker.snapshot().checkingOnly)
        repeat(15) { tracker.observed("a") }
        assertEquals(ResearchLiveProgress(1, 1, 0, 15, 58, 15), tracker.snapshot())
        tracker.finish("a")
        assertTrue(tracker.snapshot().checkingOnly)
        assertEquals(ResearchLiveProgress(1, 0, 0, 0, 29, 15), tracker.snapshot())
        tracker.stage("b", LiveAttemptStage.MEASURING)
        repeat(30) { tracker.observed("b") }
        tracker.stage("b", LiveAttemptStage.CLOSING)
        assertFalse(tracker.snapshot().checkingOnly)
        assertEquals(ResearchLiveProgress(0, 0, 1, 29, 29, 44), tracker.snapshot())
        tracker.finish("b")
        tracker.observed("b")
        assertEquals(ResearchLiveProgress(0, 0, 0, 0, 0, 44), tracker.snapshot())
    }
}
