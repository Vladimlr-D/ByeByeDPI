package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

class ResearchFactorEvidenceTest {
    private val baseline = "-T1 -t3"

    private fun comparison(run: String, treatment: String, mean: Double, scope: String = "fixture",
                           look: ConfirmationLook = ConfirmationLook.FINAL): PairedKnowledge =
        PairedKnowledge(run, run, scope, baseline, treatment, baseline, treatment, "strategy", null, 7, 4,
            1, "core", 100, 1, PairedVerdict.IMPROVED, 32,
            listOf(ScenarioEffect("core", 1, mean, mean - 0.05, mean + 0.05)), assessedLook = look)

    @Test fun exactOptionContrastsKeepRepeatedPositionsAndRequireDistinctArms() {
        val left = comparison("left", "-T2 -t3", 0.2)
        val right = comparison("right", "-T1 -t4", 0.1)
        val combined = comparison("combined", "-T2 -t4", 0.5)
        val result = researchFactorEvidence(listOf(left, right, combined))
        assertEquals(2, result.parameters.size)
        val interaction = result.interactions.single()
        assertEquals(setOf("left", "right", "combined"), interaction.runIds)
        assertEquals(0.2, interaction.contrasts.single().mean, 0.0001)
        assertTrue(researchFactorEvidence(listOf(left, right.copy(scope = "different"), combined)).interactions.isEmpty())
        assertTrue(researchFactorEvidence(listOf(left, right.copy(runId = "left"), combined)).interactions.isEmpty())
        assertTrue(researchFactorEvidence(listOf(left, right.copy(assessedLook = ConfirmationLook.INTERIM), combined)).interactions.isEmpty())

        assertNull(changedResearchFactors("-T1 -T1", "-T1"))
        assertTrue(checkNotNull(changedResearchFactors(baseline, "-t3")).single().removal)
    }

    @Test fun plateauRequiresConsecutiveMatchedGenerationsAndCanDistinguishGrowth() {
        val resource = ResearchResource("https://controlled.invalid/", "core")
        val profile = ResearchProfile.quick
        val rows = (1..3).map { generation -> ResearchMeasurement(baseline, null, generation, ResearchPhase.SCREENING,
            profile, listOf(ResearchProbe(resource.url, resource.category, 12, true)), "fixture", 0, listOf(resource)) }
        assertTrue(researchSearchPlateau(rows) { it.assessment() })
        assertFalse(researchSearchPlateau(rows.take(2)) { it.assessment() })
        val changed = rows.take(2) + rows.last().copy(expectedResources = listOf(resource.copy(url = "https://other.invalid/")))
        assertFalse(researchSearchPlateau(changed) { it.assessment() })
        assertFalse(researchSearchPlateau(rows) { it.assessment().copy(networkRating = it.generation * 5.0) })
    }
}
