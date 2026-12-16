package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

class FunctionalGoalAssessmentTest {
    private val scope = FunctionalScope("video-service", 1, "network-context", "candidate")
    private val scenarios = listOf(FunctionalScenario("playback", true, 3, 3),
        FunctionalScenario("images", true, 2, 2), FunctionalScenario("extra", false, 2, 2))
    private fun rows(scenarios: List<FunctionalScenario> = this.scenarios,
                     scope: FunctionalScope = this.scope): List<FunctionalTrial> {
        val plan = FunctionalTrialPlan(scenarios)
        return scenarios.flatMap { scenario ->
            (1..scenario.repeats).map { round ->
                FunctionalTrial(scope, scenario.id, round, "session-$round", "${scenario.id}-$round",
                    FunctionalEvidenceSource.SYNTHETIC_FIXTURE, FunctionalTrialOutcome.PASS, plan,
                    FunctionalFixtureExecution("run", "block-$round", "attempt-$round", "test-route"))
            }
        }
    }
    private fun assess(rows: List<FunctionalTrial>) = assessFunctionalGoal(scope, scenarios, rows)

    @Test fun optionalFunctionsDoNotDetermineMandatoryGoal() {
        val result = assess(rows().filterNot { it.scenarioId == "extra" })
        assertTrue(result.simulatedThresholdMet)
        assertEquals(100.0, result.simulatedQualityPercent!!, 0.0)
        assertEquals(2, result.completeScenarios)
        val optionalFailure = rows().map { if (it.scenarioId == "extra") it.copy(outcome = FunctionalTrialOutcome.FAIL) else it }
        assertTrue(assess(optionalFailure).simulatedThresholdMet)
    }
    @Test fun failedMandatoryFunctionVetoesEvenHighAverage() {
        val result = assess(rows().map {
            if (it.scenarioId == "playback" && it.round == 1) it.copy(outcome = FunctionalTrialOutcome.FAIL) else it
        })
        assertEquals(FunctionalGoalStatus.SHADOW_FAIL, result.status)
        assertFalse(result.simulatedThresholdMet)
        assertEquals((2.0 / 3 + 1.0) * 50, result.simulatedQualityPercent!!, 0.00001)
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
            assertNull(result.simulatedQualityPercent)
            assertFalse(result.simulatedThresholdMet)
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
            assertNull(result.simulatedQualityPercent)
        }
    }
    @Test fun observationsRequireTheSameFrozenPlanAcrossProfiles() {
        val reader = listOf(FunctionalScenario("open", true, 2, 2),
            FunctionalScenario("read", true, 3, 3), FunctionalScenario("preview", false, 2, 1))
        for ((profile, plan) in listOf(scope to scenarios, scope.copy(profileId = "reader") to reader)) {
            val evidence = rows(plan, profile)
            assertTrue(assessFunctionalGoal(profile, plan.reversed(), evidence).simulatedThresholdMet)
            val optional = plan.last()
            for (changed in listOf(optional.copy(required = true), optional.copy(weight = 2),
                optional.copy(repeats = 3), optional.copy(minimumPasses = if (optional.minimumPasses == 1) 2 else 1))) {
                val foreign = rows(plan.dropLast(1) + changed, profile).first()
                val result = assessFunctionalGoal(profile, plan, listOf(foreign) + evidence.drop(1))
                assertEquals(FunctionalGoalStatus.INVALID, result.status)
                assertNull(result.simulatedQualityPercent)
            }
        }
    }

    @Test fun pairedShadowComparisonRequiresIndependentFrozenArmsAndNoMandatoryRegression() {
        val plan = scenarios.map { it.copy(minimumPasses = 1) }
        val blocks = (1..3).map { r -> FunctionalFixtureBlock("block-$r",
            FunctionalFixtureArm(scope.strategyId, "attempt-$r", "session-$r"),
            FunctionalFixtureArm("other", "other-attempt-$r", "other-session-$r")) }
        val reference = rows(plan).map { if (it.scenarioId == "playback" && it.round < 3)
            it.copy(outcome = FunctionalTrialOutcome.FAIL) else it }
        val other = rows(plan, scope.copy(strategyId = "other")).map {
            it.copy(evidenceId = "other-" + it.evidenceId, sessionId = "other-" + it.sessionId,
                execution = it.execution.copy(attemptId = "other-" + it.execution.attemptId))
        }
        fun compare(rows: List<FunctionalTrial>) =
            compareFunctionalFixtures(scope, "other", plan, "run", "test-route", blocks, reference, rows)
        assertEquals(FunctionalShadowComparison.GAIN, compare(other))
        assertEquals(FunctionalShadowComparison.REQUIRED_REGRESSION, compare(other.map {
            if (it.scenarioId == "images" && it.round == 1) it.copy(outcome = FunctionalTrialOutcome.FAIL) else it }))
        for (bad in listOf(other.drop(1), other.map { it.copy(sessionId = "session-" + it.round) },
            other.map { it.copy(execution = it.execution.copy(runId = "different")) },
            other.map { it.copy(execution = it.execution.copy(routeId = "wrong-route")) },
            other.map { it.copy(source = FunctionalEvidenceSource.DIAGNOSTIC_ONLY) },
            listOf(other.first().copy(evidenceId = reference.first().evidenceId)) + other.drop(1)))
            assertEquals(FunctionalShadowComparison.INCOMPARABLE, compare(bad))
    }

    @Test fun coverageRetainsMissingOptionalAndIndependentMandatoryReasons() {
        val result = assess(rows().drop(1).filterNot { it.scenarioId == "extra" }.map {
            if (it.scenarioId == "images") it.copy(source = FunctionalEvidenceSource.OWNER_OBSERVATION) else it })
        assertNull(result.simulatedQualityPercent)
        assertEquals(setOf(FunctionalReason.MISSING_ROUNDS, FunctionalReason.UNSUPPORTED_SOURCE), result.reasons)
        val optional = result.coverage.single { !it.operation.required }
        assertEquals(0, optional.observedRounds)
        assertEquals(2, optional.operation.repeats)
        assertEquals(2, result.scoringRevision)
    }

    @Test fun explicitlyUnknownObservationKeepsCoverageAndWithholdsScore() {
        val evidence = rows()
        val unknown = evidence.first().copy(outcome = FunctionalTrialOutcome.UNKNOWN)
        val result = assess(listOf(unknown) + evidence.drop(1))
        assertEquals(FunctionalGoalStatus.INCOMPLETE, result.status)
        assertEquals(setOf(FunctionalReason.UNKNOWN_OUTCOME), result.reasons)
        assertEquals(3, result.coverage.first().observedRounds)
        assertNull(result.simulatedQualityPercent)
        val mixed = evidence.first().copy(execution = evidence.first().execution.copy(routeId = "other"))
        assertEquals(FunctionalGoalStatus.INVALID, assess(listOf(mixed) + evidence.drop(1)).status)
    }

    @Test fun emptyOrMalformedContractCannotPass() {
        assertFalse(assessFunctionalGoal(scope, emptyList(), emptyList()).simulatedThresholdMet)
        assertFalse(assessFunctionalGoal(scope, scenarios + scenarios.first(), rows()).simulatedThresholdMet)
        assertFalse(assessFunctionalGoal(scope, listOf(FunctionalScenario("a", true, 1, 1)), emptyList()).simulatedThresholdMet)
    }
    @Test fun legacyAutomaticThresholdIsNotRestoredButExplicitNewChoiceIsPreserved() {
        assertEquals(ResearchGoalDraft(false, true), resolveResearchGoalDraft(null, true, true))
        assertEquals(ResearchGoalDraft(false, true), resolveResearchGoalDraft(null, false, true))
        assertEquals(ResearchGoalDraft(false, false), resolveResearchGoalDraft(null, false, false))
        assertEquals(ResearchGoalDraft(true, false), resolveResearchGoalDraft(true, false, true))
        assertEquals(ResearchGoalDraft(false, false), resolveResearchGoalDraft(false, false, true))
    }

    @Test fun ownerObservationIsWeightedButNotAutomatedEvidence() {
        val observation = MorpheOwnerObservation(true, true, false, true, true)
        val result = observation.assessment()
        assertEquals(5, result.observedFunctions)
        assertEquals(75.0, result.reportedQualityPercent!!, 0.00001)
        assertEquals(false, result.allRequiredPassed)
        val complete = MorpheOwnerObservation(true, true, true, true, true).assessment()
        assertEquals(100.0, complete.reportedQualityPercent!!, 0.0)
        assertEquals(true, complete.allRequiredPassed)
        val partial = MorpheOwnerObservation(true, true).assessment()
        assertEquals(2, partial.observedFunctions)
        assertNull(partial.reportedQualityPercent)
        assertNull(partial.allRequiredPassed)
    }

    @Test fun weightedQualifiedScoreDoesNotOverrideMandatoryFailure() {
        val weighted = scenarios.map { if (it.id == "playback") it.copy(weight = 3) else it }
        val trials = rows(weighted).map {
            if (it.scenarioId == "playback" && it.round == 1) it.copy(outcome = FunctionalTrialOutcome.FAIL) else it
        }
        val result = assessFunctionalGoal(scope, weighted, trials)
        assertEquals(75.0, result.simulatedQualityPercent!!, 0.00001)
        assertFalse(result.simulatedThresholdMet)
        assertEquals(FunctionalGoalStatus.INVALID,
            assessFunctionalGoal(scope, weighted.map { it.copy(weight = 0) }, trials).status)
    }

    @Test fun ownerCalibrationV2SeparatesStartupContinuityOptionalAndUnknownWithoutWeights() {
        val scope = FunctionalScope(MORPHE_FUNCTIONAL_PROFILE_ID, MORPHE_OWNER_OBSERVATION_REVISION,
            "owner-context", "candidate")
        val passed = morpheOwnerCoreFunctions.associateWith { OwnerObservationOutcome.PASS }
        fun session(id: String, continuation: OwnerObservationOutcome, sponsor: OwnerObservationOutcome) =
            OwnerCalibrationSession(scope, id, passed + mapOf("continuity_180s" to continuation, "sponsorblock" to sponsor))
        val first = session("first", OwnerObservationOutcome.PARTIAL, OwnerObservationOutcome.PASS)
        val mixed = assessMorpheOwnerCalibration(scope, listOf(first))
        assertEquals(OwnerCalibrationStatus.OBSERVED_UNSTABLE, mixed.status)
        assertEquals(1, mixed.core.getValue("playback_4k_start").passed)
        assertEquals(1, mixed.core.getValue("continuity_180s").partial)
        assertEquals(1, mixed.optional.getValue("sponsorblock").passed)
        assertEquals(0, mixed.allCorePassedSessions)

        val failed = session("second", OwnerObservationOutcome.FAIL, OwnerObservationOutcome.PASS)
        val result = assessMorpheOwnerCalibration(scope, listOf(first, failed))
        assertEquals(OwnerCalibrationStatus.OBSERVED_FAILURE, result.status)
        assertEquals(OwnerFunctionCounts(0, 1, 1, 0), result.core.getValue("continuity_180s"))
        assertEquals(2, result.core.getValue("playback_4k_start").passed)

        val good = session("third", OwnerObservationOutcome.PASS, OwnerObservationOutcome.FAIL)
        val goodOnly = assessMorpheOwnerCalibration(scope, listOf(good))
        assertEquals(OwnerCalibrationStatus.OBSERVED_PASS, goodOnly.status)
        assertEquals(1, goodOnly.allCorePassedSessions)
        assertEquals(1, goodOnly.optional.getValue("sponsorblock").failed)
        val repeated = assessMorpheOwnerCalibration(scope, listOf(good, failed))
        assertEquals(OwnerCalibrationStatus.OBSERVED_FAILURE, repeated.status)
        assertEquals(1, repeated.allCorePassedSessions)
        val unknown = assessMorpheOwnerCalibration(scope, listOf(good.copy(observations = passed - "continuity_180s")))
        assertEquals(OwnerCalibrationStatus.INCOMPLETE, unknown.status)
        assertEquals(1, unknown.core.getValue("continuity_180s").unobserved)
        assertEquals(1, unknown.optional.getValue("sponsorblock").unobserved)
        assertEquals(OwnerCalibrationStatus.NO_OBSERVATIONS,
            assessMorpheOwnerCalibration(scope, emptyList()).status)
        assertEquals(OwnerCalibrationStatus.NO_OBSERVATIONS,
            assessMorpheOwnerCalibration(scope, listOf(good.copy(observations = emptyMap()))).status)
    }

    @Test fun ownerCalibrationV2RejectsMixedScopeReplayAndUnknownFunction() {
        val scope = FunctionalScope(MORPHE_FUNCTIONAL_PROFILE_ID, MORPHE_OWNER_OBSERVATION_REVISION,
            "context", "candidate")
        val row = OwnerCalibrationSession(scope, "session", mapOf("startup_feed" to OwnerObservationOutcome.PASS))
        for (invalid in listOf(listOf(row, row),
            listOf(row.copy(scope = scope.copy(contextId = "other"))),
            listOf(row.copy(scope = scope.copy(strategyId = "other"))),
            listOf(row.copy(sessionId = "")),
            listOf(row.copy(observations = mapOf("http_status" to OwnerObservationOutcome.PASS))))) {
            val result = assessMorpheOwnerCalibration(scope, invalid)
            assertEquals(OwnerCalibrationStatus.INVALID, result.status)
            assertTrue(result.core.isEmpty())
        }
        assertEquals(OwnerCalibrationStatus.INVALID,
            assessMorpheOwnerCalibration(scope.copy(revision = 1), listOf(row)).status)
    }
}
