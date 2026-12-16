package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

class DashboardEvidenceTest {
    @Test fun projectionMatchesExistingScoringAndInvalidatesChangedEvidence() {
        val resource = ResearchResource("https://fixture.invalid/", "core")
        val plan = ResearchPlan(false, "", 77, listOf(resource), emptyList(), null, 90, 120, 60,
            "test network", 17L, emptyList(), emptyMap(), "example.org")
        val measurement = ResearchMeasurement("-s2", null, 1, ResearchPhase.SCREENING, ResearchProfile.quick,
            listOf(ResearchProbe(resource.url, resource.category, 9L, false)), "fixture", 0)
        val report = ResearchReport("fixture", 1L, plan, measurements = listOf(measurement))
        val expected = ResearchPresentationCache()
        val snapshot = ResearchDashboardEvidence.compute(report)
        assertEquals(expected.summary(report), snapshot.summary)
        assertEquals(expected.ranking(report), snapshot.rows)
        assertEquals(1, snapshot.maxGeneration)
        assertTrue(snapshot.matches(report.copy(elapsedMs = 9000L)))
        assertFalse(snapshot.matches(report.copy(id = "different")))
        assertFalse(snapshot.matches(report.copy(measurements = report.measurements + measurement.copy(generation = 2))))
        assertFalse(snapshot.matches(report.copy(algorithmVersion = report.algorithmVersion + 1)))
    }
}
