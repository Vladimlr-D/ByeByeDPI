package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

class AdaptiveScoringV5Test {
    private fun row(probes: List<ResearchProbe>, repeats: Int = 2, timeout: Int = 5, version: Int = 5) =
        ResearchMeasurement("-s2", null, 1, ResearchPhase.SCREENING,
            ResearchProfile.balanced.copy(repeats = repeats, timeoutSeconds = timeout), probes, "fixture", 0,
            probes.map { ResearchResource(it.url, it.category) }.distinct(), version)
    private fun probe(url: String, category: String, ok: Boolean, ms: Long = 100) =
        ResearchProbe(url, category, ms, ok)
    @Test fun partialReliabilityDoesNotDisappearAndLegacyUnchanged() {
        val probes = listOf(probe("a", "core", true), probe("a", "core", false),
            probe("b", "images", true), probe("b", "images", true))
        val current = row(probes).assessment()
        val legacy = row(probes, version = 4).assessment()
        assertEquals(0.0, legacy.networkRating!!, 0.0001)
        assertTrue(current.networkRating!! > 0.0)
        assertTrue(current.networkRating!! <= 65.0)
        assertEquals(50.0, current.stability!!, 0.0001)
        assertEquals(75.0, current.successfulTrialRate!!, 0.0001)
        assertEquals(50.0, current.categoryScores.first { it.category == "core" }.reliability, 0.0001)
    }
    @Test fun fixedLatencyAnchorsAndTailPenalty() {
        val fast = List(20) { probe("a", "video", true, 100) }
        val burst = fast.toMutableList().apply { set(18, probe("a", "video", true, 4000)); set(19, probe("a", "video", true, 4000)) }
        val a = row(fast, 20).assessment()
        val b = row(burst, 20).assessment()
        assertTrue(a.networkRating!! > b.networkRating!!)
        assertEquals(a.networkRating!!, row(fast, 20, 10).assessment().networkRating!!, 0.0001)
        assertFalse(a.categoryScores.single().tailSampleLimited)
    }
    @Test fun categoryBalanceOptionalAndInvalid() {
        val good = (1..10).flatMap { n -> List(2) { probe("a$n", "core", true) } }
        val bad = List(2) { probe("b", "images", false) }
        val result = row(good + bad).assessment()
        assertTrue(result.networkRating!! <= 15.0)
        val optional = List(2) { probe("optional", "morphe-extra", false) }
        assertEquals(result.networkRating!!, row(good + bad + optional).assessment().networkRating!!, 0.0001)
        assertNull(row(good + bad.dropLast(1)).assessment().networkRating)
        assertEquals(0.0, row(bad).assessment().networkRating!!, 0.0001)
    }
    @Test fun creationPoolFillsEightUniqueSlotsWithExistingOperators() {
        val plan = ResearchPlan(false, "", 42L, emptyList(), emptyList(), null, 90, 60, 200,
            "fixture", 22L, emptyList(), emptyMap(), "fixture.test")
        val candidates = AdaptiveSearch(plan, ResearchReport.CREATION_POOL_ALGORITHM, creationSlots = 8).generation(1, emptyList())
        assertEquals(8, candidates.size)
        assertEquals(8, candidates.map { it.args.key() }.distinct().size)
        assertTrue(candidates.all { it.args.blockedFlags.isEmpty() })
    }

    @Test fun improvementPoolFillsEightSlotsWithoutReplacingOriginalOrUsingUnrelatedTemplates() {
        val plan = ResearchPlan(true, "-s6+s -d1", 42L, emptyList(), emptyList(), null, 90, 60, 200,
            "fixture", 22L, listOf("-q99+s"), emptyMap(), "fixture.test")
        val baseline = StrategyArguments.parse(plan.baseline)
        val candidates = AdaptiveSearch(plan, ResearchReport.CREATION_POOL_ALGORITHM, creationSlots = 8)
            .generation(1, emptyList())
        assertEquals(8, candidates.size)
        assertEquals(8, candidates.map { it.args.key() }.distinct().size)
        assertTrue(candidates.all { it.args.blockedFlags.isEmpty() && it.args.key() != baseline.key() })
        assertTrue(candidates.all { it.parent != null })
    }

}
