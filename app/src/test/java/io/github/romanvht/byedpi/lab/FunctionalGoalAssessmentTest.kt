package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

class FunctionalGoalAssessmentTest {
    private val scope = FunctionalScope("video-service", 1, "network-context", "candidate")
    private val scenarios = listOf(FunctionalScenario("playback", true, 3, 3),
        FunctionalScenario("images", true, 2, 2), FunctionalScenario("extra", false, 2, 2))
    private fun rows() = scenarios.flatMap { s -> (1..s.repeats).map { r ->
        FunctionalTrial(scope, s.id, r, "session-$r", "${s.id}-$r",
            FunctionalEvidenceSource.QUALIFIED_AUTOMATED, FunctionalTrialOutcome.PASS)
    } }
    private fun assess(rows: List<FunctionalTrial>) = assessFunctionalGoal(scope, scenarios, rows)

    @Test fun optionalFunctionsDoNotDetermineMandatoryGoal() {
        val result = assess(rows().filterNot { it.scenarioId == "extra" })
        assertTrue(result.meetsGoal)
        assertEquals(100.0, result.qualityPercent!!, 0.0)
        assertEquals(2, result.qualifiedScenarios)
        val optionalFailure = rows().map { if (it.scenarioId == "extra") it.copy(outcome = FunctionalTrialOutcome.FAIL) else it }
        assertTrue(assess(optionalFailure).meetsGoal)
    }
    @Test fun failedMandatoryFunctionVetoesEvenHighAverage() {
        val result = assess(rows().map {
            if (it.scenarioId == "playback" && it.round == 1) it.copy(outcome = FunctionalTrialOutcome.FAIL) else it
        })
        assertEquals(FunctionalGoalStatus.CONFIRMED_FAIL, result.status)
        assertFalse(result.meetsGoal)
        assertEquals((2.0 / 3 + 1.0) * 50, result.qualityPercent!!, 0.00001)
    }
    @Test fun incompleteInvalidAndUnqualifiedEvidenceNeverBecomesScoreOrGoal() {
        val all = rows()
        val cases = listOf(all.drop(1) to FunctionalGoalStatus.INCOMPLETE,
            all.map { it.copy(source = FunctionalEvidenceSource.OWNER_OBSERVATION) } to FunctionalGoalStatus.UNQUALIFIED,
            all.map { it.copy(source = FunctionalEvidenceSource.DIAGNOSTIC_ONLY) } to FunctionalGoalStatus.UNQUALIFIED,
            all.map { if (it == all.first()) it.copy(outcome = FunctionalTrialOutcome.INVALID) else it } to FunctionalGoalStatus.INVALID)
        for ((input, expected) in cases) {
            val result = assess(input)
            assertEquals(expected, result.status)
            assertNull(result.qualityPercent)
            assertFalse(result.meetsGoal)
        }
    }
    @Test fun mismatchedContextReplayAndSubstitutedScenarioAreRejected() {
        val all = rows()
        val first = all.first()
        for (replacement in listOf(first.copy(scope = scope.copy(contextId = "other")),
            first.copy(scope = scope.copy(revision = 2)),
            first.copy(scope = scope.copy(strategyId = "other")),
            first.copy(scenarioId = "foreign"), first.copy(round = 2),
            first.copy(evidenceId = all[1].evidenceId), first.copy(sessionId = all[1].sessionId))) {
            val result = assess(listOf(replacement) + all.drop(1))
            assertEquals(FunctionalGoalStatus.INVALID, result.status)
            assertNull(result.qualityPercent)
        }
    }
    @Test fun emptyOrMalformedContractCannotPass() {
        assertFalse(assessFunctionalGoal(scope, emptyList(), emptyList()).meetsGoal)
        assertFalse(assessFunctionalGoal(scope, scenarios + scenarios.first(), rows()).meetsGoal)
        assertFalse(assessFunctionalGoal(scope, listOf(FunctionalScenario("a", true, 1, 1)), emptyList()).meetsGoal)
    }
    @Test fun legacyAutomaticThresholdIsNotRestoredButExplicitNewChoiceIsPreserved() {
        assertEquals(ResearchGoalDraft(false, true), resolveResearchGoalDraft(null, true, true))
        assertEquals(ResearchGoalDraft(false, true), resolveResearchGoalDraft(null, false, true))
        assertEquals(ResearchGoalDraft(false, false), resolveResearchGoalDraft(null, false, false))
        assertEquals(ResearchGoalDraft(true, false), resolveResearchGoalDraft(true, false, true))
        assertEquals(ResearchGoalDraft(false, false), resolveResearchGoalDraft(false, false, true))
    }
}
