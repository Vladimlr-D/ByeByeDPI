package io.github.romanvht.byedpi.benchmark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class EvolutionGateTest {
    private val reference = EvolutionFingerprint("champion", "core", "scoring", "holdout", "empty", "test-route", "baseline")
    private val arms = (1..2).map { index ->
        val reference = EvolutionArm("reference-$index", true, EvolutionResolution.CORRECT, 80, 90)
        val candidate = EvolutionArm("candidate-$index", true, EvolutionResolution.CORRECT, 70, 80)
        EvolutionCase("case-$index", "oracle-$index", 120L + index, reference, candidate)
    }
    private val design = EvolutionDesign(EvolutionComparisonMode.LEARNED, reference, reference.copy(memory = "frozen"),
        arms.map(EvolutionCase::caseId).toSet(), setOf("train-1"), 100, 100, 1000)

    @Test fun missingFingerprintOrCaseLabelCannotQualify() {
        val missing = design.copy(reference = reference.copy(core = ""), candidate = design.candidate.copy(core = ""))
        assertEquals("INCOMPLETE_FINGERPRINT", evaluateEvolution(missing, arms).reason)
        val unlabeled = arms.take(1) + arms.last().copy(caseId = " ")
        val acceptedSet = design.copy(expectedCases = unlabeled.map(EvolutionCase::caseId).toSet())
        assertEquals("INCOMPLETE_OR_REUSED_EVIDENCE", evaluateEvolution(acceptedSet, unlabeled).reason)
    }

    @Test fun correctDecisionsRequireAtLeastOneProbeWhileUnresolvedCasesStayInTheDenominator() {
        val empty = arms.map { it.copy(candidate = it.candidate.copy(probes = 0)) }
        assertEquals("INVALID_MEASUREMENT", evaluateEvolution(design, empty).reason)

        val unresolved = arms.take(1) + arms.last().let {
            it.copy(candidate = it.candidate.copy(resolution = EvolutionResolution.UNRESOLVED, probes = 0, elapsedMs = 0))
        }
        val evaluation = evaluateEvolution(design, unresolved)
        assertEquals(EvolutionVerdict.REGRESSION, evaluation.verdict)
        assertEquals(1, evaluation.candidate?.unresolved)
        assertEquals(170L, evaluation.candidate?.probesIncludingUnresolved)
        assertEquals(1080L, evaluation.candidate?.timeIncludingUnresolvedMs)
    }

    @Test fun aggregateTimeOverflowDoesNotPublishAScore() {
        val largeBudget = design.copy(timeBudgetMs = Long.MAX_VALUE)
        val overflowing = arms.map { it.copy(candidate = it.candidate.copy(elapsedMs = Long.MAX_VALUE / 2 + 1)) }
        val evaluation = evaluateEvolution(largeBudget, overflowing)
        assertEquals(EvolutionVerdict.INSUFFICIENT_EVIDENCE, evaluation.verdict)
        assertEquals("AGGREGATE_COST_OVERFLOW", evaluation.reason)
        assertNull(evaluation.candidate)
        assertFalse(evaluation.eligibleForLiveClaim)

        val valid = evaluateEvolution(largeBudget, arms)
        assertEquals(160L, valid.candidate?.timeIncludingUnresolvedMs)
        assertFalse(valid.eligibleForLiveClaim)
    }

    @Test fun noProvenGainIsOnlyStableWhenTheWholeIntervalFitsTheRegisteredMargin() {
        val short = repeatedComparison(2, 80)
        assertEquals(EvolutionVerdict.NO_PROVEN_GAIN, short.verdict)
        assertEquals(EvolutionTrend.INSUFFICIENT_EVIDENCE, short.trend)

        val precise = repeatedComparison(512, 80)
        assertEquals(EvolutionVerdict.NO_PROVEN_GAIN, precise.verdict)
        assertEquals(EvolutionTrend.STABLE, precise.trend)
        assertEquals(1, precise.trendVersion)
        assertFalse(precise.eligibleForLiveClaim)

        val unsolved = repeatedComparison(512, 80, oneUnresolvedPair = true)
        assertEquals(EvolutionTrend.INSUFFICIENT_EVIDENCE, unsolved.trend)
        assertEquals(1, unsolved.candidate?.unresolved)
    }

    @Test fun aClearSearchCostIncreaseIsReportedWithoutChangingGateAdmission() {
        val regression = repeatedComparison(512, 100)
        assertEquals(EvolutionTrend.REGRESSION, regression.trend)
        assertEquals(EvolutionVerdict.NO_PROVEN_GAIN, regression.verdict)
        assertFalse(regression.eligibleForLiveClaim)

        val improvement = repeatedComparison(512, 50)
        assertEquals(EvolutionTrend.IMPROVING, improvement.trend)
        assertFalse(improvement.eligibleForLiveClaim)
    }

    private fun repeatedComparison(count: Int, candidateProbes: Int, oneUnresolvedPair: Boolean = false): EvolutionEvaluation {
        val registered = (1..count).map { index ->
            val resolution = if (index == count && oneUnresolvedPair) EvolutionResolution.UNRESOLVED else EvolutionResolution.CORRECT
            EvolutionCase("case-$index", "oracle-$index", 120L + index,
                EvolutionArm("ref-$index", true, resolution, 80, 90),
                EvolutionArm("trial-$index", true, resolution, candidateProbes, 80))
        }
        return evaluateEvolution(design.copy(expectedCases = registered.map(EvolutionCase::caseId).toSet()), registered)
    }
}
