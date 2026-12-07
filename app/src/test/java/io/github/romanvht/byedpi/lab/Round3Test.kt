package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File

class Round3Test {
    @get:Rule val folder = TemporaryFolder()

    @Test fun resolvesCatalogReferenceAndPreservesOrderedOptions() {
        val command = """-d1 -s6+s -s15+s -s20+s -s30+s --hosts ":{list:YouTube Universal}" """
        val argv = StrategyArguments.parse(command).isolatedArgv(10080, "google.com") {
            assertEquals("YouTube Universal", it)
            listOf("youtube.com", "www.youtube.com")
        }
        assertEquals(listOf("ciadpi", "-i127.0.0.1", "-p10080", "-d", "1",
            "-s", "6+s", "-s", "15+s", "-s", "20+s", "-s", "30+s", "-H", ":youtube.com www.youtube.com"), argv)
    }

    @Test fun factoryDnsProfileContainsExactEndpointsAndQueryCounts() {
        val baseline = DnsBenchmarkCatalog.research(List(18) { "domain-$it.example" })
        assertTrue(baseline.valid)
        assertEquals(1800L, baseline.plannedMain)
        assertEquals(180L, baseline.plannedWarmup)
        assertEquals(listOf(DnsQueryType.A), baseline.types)
        assertEquals(setOf(DnsTransport.DOT), baseline.endpoints.map(DnsEndpoint::transport).toSet())
        assertEquals(setOf(DnsAddressFamily.IPV4), baseline.endpoints.map(DnsEndpoint::family).toSet())
        assertEquals(mapOf("1.1.1.1" to "cloudflare-dns.com", "8.8.8.8" to "dns.google",
            "9.9.9.10" to "dns10.quad9.net", "194.242.2.2" to "dns.mullvad.net",
            "45.90.28.0" to "dns.nextdns.io"), baseline.endpoints.associate { it.endpoint to it.tlsHostname })
    }

    @Test fun manualPlanUsesOnlyUserCommandsAndKeepsCompletedMeasurements() = runBlocking {
        val commands = listOf("-d1 -s6+s -s15+s -s20+s -s30+s", "-s20+s")
        val plan = manualPlan(commands)
        val called = mutableListOf<String>()
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, _ ->
            called += candidate.args.original
            assertEquals(ResearchPhase.MANUAL, phase)
            assertEquals(ResearchProfile.balanced, profile)
            ResearchMeasurement(candidate.args.original, null, generation, phase, profile,
                plan.resources.flatMap { row -> List(profile.repeats) { ResearchProbe(row.url, row.category, 9L, false) } },
                "test", 42)
        }, {})
        val finished = runner.run(ResearchReport("manual", 12L, plan))
        assertEquals(commands, called)
        assertEquals(ResearchOutcome.MANUAL_COMPLETE, finished.outcome)
        assertEquals(listOf(66, 66), finished.measurements.map { it.total })
        assertTrue(finished.measurements.all { it.successes == 0 })
        called.clear()
        runner.run(finished)
        assertTrue(called.isEmpty())
    }

    @Test fun checkedPastCandidatesSeedOnlyAnExactlyComparableNewStudy() {
        val plan = manualPlan(emptyList()).copy(manualCommands = null)
        val probe = plan.resources.flatMap { resource -> List(3) { ResearchProbe(resource.url, resource.category, 10, true) } }
        val command = "-d1 -s6+s"
        val result = ResearchMeasurement(command, null, 2, ResearchPhase.VALIDATION, ResearchProfile.balanced, probe, "test", 42)
        val prior = ResearchReport("earlier", 0L, plan, measurements = listOf(result, result))
        assertEquals(listOf(command), compatibleResearchLeaders(listOf(prior), plan))
        assertTrue(compatibleResearchLeaders(listOf(prior), plan.copy(networkHandle = 73L)).isEmpty())
        assertTrue(compatibleResearchLeaders(listOf(prior), plan.copy(resources = plan.resources.take(21))).isEmpty())
        assertEquals(command, AdaptiveSearch(plan.copy(priorCommands = listOf(command))).generation(1, emptyList()).first().args.original)
    }

    @Test fun cacheCleanupProtectsStateAndSkipsFilesChangedAfterPreview() {
        val files = folder.newFolder("files")
        val cache = folder.newFolder("cache")
        val prefs = folder.newFolder("prefs")
        File(files, "research_v2").mkdir()
        val checkpoint = File(files, "research_v2/checkpoint.json").apply { writeText("protected") }
        val time = System.currentTimeMillis()
        val expired = File(cache, "expired").apply { writeText("remove"); assertTrue(setLastModified(time - 90_000_000L)) }
        val changed = File(cache, "changed").apply { writeText("old"); assertTrue(setLastModified(time - 90_000_000L)) }
        val storage = ManagedStorage(files, cache, prefs)
        val eligible = storage.previewExpiredCache(time)
        assertEquals(setOf("expired", "changed"), eligible.map(CacheEntry::path).toSet())
        changed.writeText("regenerated")
        val removed = storage.cleanExpiredCache(eligible, time)
        assertEquals(CleanupResult(1, 6), removed)
        assertFalse(expired.exists())
        assertEquals("regenerated", changed.readText())
        assertEquals("protected", checkpoint.readText())
    }

    private fun manualPlan(commands: List<String>) = ResearchPlan(
        false, "", 42L, List(22) { ResearchResource("https://site-$it.example", "web") }, listOf("YouTube Universal"),
        ResearchProfile.balanced, 90, 60, 200, "test", 42L, emptyList(), emptyMap(), "google.com", manualCommands = commands,
    )
}
