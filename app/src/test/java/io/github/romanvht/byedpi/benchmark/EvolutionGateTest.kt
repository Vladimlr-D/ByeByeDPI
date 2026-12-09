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
}
