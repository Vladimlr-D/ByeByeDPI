package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ResearchRunnerTest {
    private val plan = ResearchPlan(
        improve = false, baseline = "", seed = 854,
        resources = listOf(ResearchResource("https://example.org/", "web")),
        listNames = listOf("Control"), profile = ResearchProfile.quick, targetPercent = 100,
        durationSeconds = 10, maxProbes = 30, networkLabel = "test", networkHandle = 33,
        templates = emptyList(), hostLists = emptyMap(), sni = "example.org",
    )

    @Test fun searchesBeyondTwoGenerationsAndStopsAtProbeBudget() = runBlocking {
        var clock = 0L
        val runner = runner({ clock }, { _, _ -> clock += 50; false })
        val result = runner.run(report())
        assertEquals(ResearchOutcome.BUDGET, result.outcome)
        assertTrue(result.measurements.maxOf { it.generation } > 2)
        assertEquals(plan.maxProbes, result.reservedProbes)
        assertTrue(result.confirmed.isEmpty())
    }

    @Test fun confirmsCandidateTwiceBeforeReportingTarget() = runBlocking {
        val result = runner({ 0L }, { _, phase -> phase != ResearchPhase.CONTROL }).run(report())
        assertEquals(ResearchOutcome.TARGET, result.outcome)
        assertEquals(2, result.measurements.count { it.phase == ResearchPhase.VALIDATION })
        assertEquals(1, result.confirmed.size)
    }

    @Test fun elapsedBudgetCancelsAStalledMeasurement() = runBlocking {
        val result = runner({ 0L }, { _, _ -> delay(5_000); true })
            .run(report().copy(plan = plan.copy(durationSeconds = 1)))
        assertEquals(ResearchOutcome.TIME, result.outcome)
        assertTrue(result.measurements.isEmpty())
        assertEquals(1, result.reservedProbes)
    }

    @Test fun keepsExplorationSlotsEvenWithManyParentsAndTemplates() {
        val templates = (100..115).map { "-s${it}+s" }
        val search = AdaptiveSearch(plan.copy(templates = templates))
        val first = search.generation(1, emptyList())
        assertTrue(first.count { it.args.original in templates } <= 3)
        assertNotEquals(first, AdaptiveSearch(plan.copy(seed = 42, templates = templates)).generation(1, emptyList()))
        val measurements = (10..14).map {
            ResearchMeasurement("-s$it+s -d${it + 10}+s -o${it + 20}+s", null, 1, ResearchPhase.SCREENING,
                ResearchProfile.quick, listOf(ResearchProbe("https://example.org/", "web", 7, true)), "engine", 12)
        }
        val following = search.generation(2, measurements)
        assertTrue(following.any { it.parent != null })
        assertTrue(following.any { it.parent == null && it.args.original !in templates })
        assertEquals(following.size, following.map { it.args.key() }.distinct().size)
    }

    @Test fun resumesCompletedBatchesWithoutReissuingThem() = runBlocking {
        val invoked = mutableListOf<String>()
        val first = runner({ 0L }, { candidate, phase ->
            if (phase == ResearchPhase.SCREENING && invoked.size == 2) throw CancellationException()
            invoked.add(candidate.args.original)
            false
        })
        assertTrue(runCatching { first.run(report()) }.exceptionOrNull() is CancellationException)
        val checkpoint = checkNotNull(first.current)
        assertEquals(2, checkpoint.probesUsed)
        assertEquals(3, checkpoint.reservedProbes)
        val resumed = mutableListOf<String>()
        val result = runner({ 0L }, { candidate, _ ->
            resumed.add(candidate.args.original)
            false
        }).run(checkpoint)
        assertEquals(ResearchOutcome.BUDGET, result.outcome)
        assertTrue(resumed.none { it in invoked })
        assertEquals(plan.maxProbes - 1, result.probesUsed)
    }

    @Test fun handlesRelativeSyntaxAndRetainsNonMutableOptions() {
        val source = "-d1 -s6+s -s15+s -s20+s -s30+s --hosts \":example.org www.example.org\""
        val parsed = StrategyArguments.parse(source)
        assertEquals(source, parsed.original)
        val argv = parsed.isolatedArgv(10222, "example.org")
        assertTrue(argv.containsAll(listOf("-d", "1", "-s", "6+s", "15+s", "20+s", "30+s")))
        assertEquals(":example.org www.example.org", argv.last())
        val search = AdaptiveSearch(plan.copy(improve = true, baseline = source))
        val first = search.generation(1, emptyList())
        assertTrue(first.isNotEmpty())
        assertEquals(first, search.generation(1, emptyList()))
        assertTrue(first.all { it.parent == source && it.args.options.last() == parsed.options.last() })
    }

    private fun report() = ResearchReport("run", 0, plan)

    private fun runner(
        now: () -> Long,
        success: suspend (Candidate, ResearchPhase) -> Boolean,
    ) = ResearchRunner(now, { candidate, profile, phase, generation ->
        ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
            List(profile.repeats) { ResearchProbe(plan.resources.single().url, "web", 7, success(candidate, phase)) },
            "test engine", 12)
    }, {})
}
