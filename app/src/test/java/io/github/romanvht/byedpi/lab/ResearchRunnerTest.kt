package io.github.romanvht.byedpi.lab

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
