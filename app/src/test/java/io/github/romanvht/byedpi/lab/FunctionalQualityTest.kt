package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

class FunctionalQualityTest {
    private val profile = FunctionalProfile("video-fixture", 1, listOf(
        FunctionalScenarioSpec("playback", 50, true, 2),
        FunctionalScenarioSpec("feed", 20, true, 2),
        FunctionalScenarioSpec("images", 15, false, 2),
        FunctionalScenarioSpec("seek", 15, true, 2),
        FunctionalScenarioSpec("extra", 0, false, 2),
    ))

    private fun rows(outcome: FunctionalOutcome = FunctionalOutcome.SUCCESS) =
        profile.scenarios.filter { it.weight > 0 }.flatMap { spec ->
            (1..spec.plannedBlocks).map { FunctionalObservation(spec.id, it, outcome) }
        }

    @Test fun fullFunctionalSuccessAndOptionalFailureAreSeparate() {
        val samples = rows() + (1..2).map { FunctionalObservation("extra", it, FunctionalOutcome.FAILURE) }
        val result = assessFunctionalQuality(profile, samples)
        assertEquals(100.0, result.qualityPercent!!, 0.0001)
        assertEquals(100.0, result.availabilityPercent!!, 0.0001)
        assertEquals(true, result.criticalSatisfied)
        assertEquals(0.0, result.scenarios.last().successPercent!!, 0.0001)
    }

    @Test fun realFailureHasZeroScoreButUnknownOrReachableOnlyDoesNot() {
        val zero = assessFunctionalQuality(profile, rows(FunctionalOutcome.FAILURE))
        assertEquals(0.0, zero.qualityPercent!!, 0.0001)
        assertEquals(false, zero.criticalSatisfied)
        for (outcome in listOf(FunctionalOutcome.UNKNOWN, FunctionalOutcome.REACHABLE_ONLY,
            FunctionalOutcome.INVALID, FunctionalOutcome.UNQUALIFIED)) {
            val partial = assessFunctionalQuality(profile, rows().mapIndexed { index, row ->
                if (index == 0) row.copy(outcome = outcome) else row
            })
            assertNull(partial.qualityPercent)
            assertNull(partial.criticalSatisfied)
            assertEquals(7, partial.requiredBlocksQualified)
            assertEquals(8, partial.requiredBlocksPlanned)
        }
    }

    @Test fun weightedScoresCannotMaskCriticalFailure() {
        val result = assessFunctionalQuality(profile, rows().map {
            if (it.scenarioId == "playback" && it.block == 2) it.copy(outcome = FunctionalOutcome.FAILURE) else it
        })
        assertEquals(75.0, result.qualityPercent!!, 0.0001)
        assertEquals(100.0, result.availabilityPercent!!, 0.0001)
        assertEquals(false, result.criticalSatisfied)
    }

    @Test fun missingDuplicateUnexpectedAndOutOfRangeBlocksCannotConfirmQuality() {
        val samples = rows()
        assertNull(assessFunctionalQuality(profile, samples.dropLast(1)).qualityPercent)
        for (extra in listOf(samples.first(), FunctionalObservation("alien", 1, FunctionalOutcome.SUCCESS),
            FunctionalObservation("playback", 3, FunctionalOutcome.SUCCESS))) {
            val invalid = assessFunctionalQuality(profile, samples + extra)
            assertTrue(invalid.structuralError)
            assertNull(invalid.qualityPercent)
        }
    }
}
