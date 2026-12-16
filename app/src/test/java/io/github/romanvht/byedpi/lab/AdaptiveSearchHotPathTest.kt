package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

class AdaptiveSearchHotPathTest {
    private val resource = ResearchResource("https://fixture.invalid/", "web")
    private fun row(generation: Int, slot: Int, valid: Boolean = true,
                    phase: ResearchPhase = ResearchPhase.SCREENING) = ResearchMeasurement(
        "-s${generation * 10 + slot}+s", null, generation, phase, ResearchProfile.quick,
        listOf(ResearchProbe(resource.url, resource.category, 3, valid,
            failure = ProbeFailure.SOCKS.takeUnless { valid })),
        "fixture", 100, expectedResources = listOf(resource), scoringVersion = ADAPTIVE_SCORING_VERSION,
    )

    @Test fun onlyLatestUsableCohortIsAssessedAndStableOrderIsPreserved() {
        val latest = listOf(row(40, 2), row(40, 1), row(40, 3, false))
        val newestInvalid = row(41, 1, false)
        val old = (1..39).flatMap { generation -> (1..8).map { row(generation, it) } }
        val history = listOf(latest[0]) + old + listOf(newestInvalid, latest[1], latest[2],
            row(99, 1, phase = ResearchPhase.VALIDATION))
        var assessments = 0
        val fast = assessedSearchScreening(history, true) { assessments++; it.assessment() }
        val all = assessedSearchScreening(history, false) { it.assessment() }
        val expected = all.filter { it.first.generation == all.maxOf { p -> p.first.generation } }
        assertEquals(expected, fast)
        assertEquals(listOf(latest[0], latest[1]), fast.map { it.first })
        assertEquals(4, assessments)
    }

    @Test fun invalidOrEmptyHistoryDoesNotInventParentsAndLegacyStillReadsAll() {
        val rows = listOf(row(1, 1, false), row(2, 1, false))
        assertTrue(assessedSearchScreening(rows, true) { it.assessment() }.isEmpty())
        assertTrue(assessedSearchScreening(emptyList(), true) { it.assessment() }.isEmpty())
        val valid = listOf(row(3, 1), row(2, 1))
        assertEquals(valid, assessedSearchScreening(valid, false) { it.assessment() }.map { it.first })
    }
}
