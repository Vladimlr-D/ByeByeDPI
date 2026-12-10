package io.github.romanvht.byedpi.lab

import io.github.romanvht.byedpi.data.DomainList
import org.junit.Assert.*
import org.junit.Test

class ConnectionMonitorTest {
    @Test fun explicitCatalogKeepsDistinctTargetsAndDoesNotFallBackAfterDeletion() {
        val sources = listOf(
            DomainList("wanted", "Wanted", listOf("example.org", "https://example.org/", "example.org/media")),
            DomainList("other", "Other", listOf("not-selected.example")),
        )
        assertEquals(listOf("https://example.org", "https://example.org/media"),
            monitorResources(setOf("wanted"), sources).map(ResearchResource::url))
        assertTrue(monitorResources(setOf("deleted"), sources).isEmpty())
    }

    @Test fun rollingWindowUsesTenSecondsInForegroundAndTenAttemptsInBackground() {
        val window = LiveMonitorWindow()
        val good = LiveMonitorSample(100.0, 100.0, 200.0)
        val weak = LiveMonitorSample(0.0, 50.0, 400.0)
        window.add(0, true, good)
        window.add(1_000, true, weak)
        window.add(2_000, true, null)
        val first = window.reading(2_000, 2_000, 1, 1, true, 2, 4)
        assertEquals(2, first.validSamples)
        assertEquals(3, first.samples)
        assertEquals(50.0, first.stability!!, 0.001)
        assertEquals(75.0, first.availability!!, 0.001)
        assertEquals(300L, first.latencyMs)
        window.add(10_000, true, weak)
        assertEquals(0.0, window.reading(10_000, 10_000, 1, 1, true, 2, 4).stability!!, 0.001)
        for (index in 0..10) window.add(12_000L + index * 6_000L, false, if (index == 0) good else weak)
        val background = window.reading(72_000, 72_000, 1, 1, false, 2, 4)
        assertEquals(10, background.samples)
        assertEquals(0.0, background.stability!!, 0.001)
        assertTrue(background.isFresh(78_000))
        assertFalse(background.isFresh(90_000))
        window.add(73_000, true, null)
        assertNull(window.reading(73_000, 73_000, 1, 1, true, 2, 4).stability)
    }

    @Test fun sampleDistinguishesAvailabilityFromRepeatabilityAndRejectsBrokenTransport() {
        val a = ResearchResource("https://a.example", "web")
        val b = ResearchResource("https://b.example", "web")
        val good = ResearchProbe(a.url, a.category, 100L, true, statusCode = 200,
            pathStage = ResearchPathStage.DESTINATION_HTTP, socksReplyCode = 0)
        val bad = good.copy(url = b.url, success = false, statusCode = null, failure = ProbeFailure.TLS,
            pathStage = ResearchPathStage.DESTINATION_TLS)
        val sample = checkNotNull(liveMonitorSample(listOf(good, good, bad, bad.copy(success = true, failure = null, statusCode = 200, pathStage = ResearchPathStage.DESTINATION_HTTP)),
            listOf(a,b), true))
        assertEquals(50.0, sample.stability, 0.001)
        assertEquals(100.0, sample.availability, 0.001)
        assertNull(liveMonitorSample(listOf(good, good, bad, bad.copy(failure = ProbeFailure.SOCKS)), listOf(a,b), true))
    }

    @Test fun traceRetainsBothModesAndExcludesRowsBeforeHistoryClear() {
        val trace = MonitorTrace()
        fun row(i: Int, fg: Boolean) = MonitorTraceRow(1849, i.toLong(), i.toLong(),
            100, fg, "VALID", 2, 1, 1, 100.0, 100.0, 100)
        for (i in 0..79) trace.add(row(i, false))
        for (i in 80..159) trace.add(row(i, true))
        val rows = trace.snapshot()
        assertEquals(120, rows.size)
        assertEquals(60, rows.count { it.foreground })
        assertEquals(20L, rows.first().capturedAt)
        val filtered = monitorTraceAfterClear(rows, 100L)
        assertEquals(60, filtered.size)
        assertTrue(filtered.all { it.foreground && it.capturedAt >= 100L })
        assertTrue(monitorTraceAfterClear(rows, 160L).isEmpty())
    }

    @Test fun statusOutsideContractContributesOnlyToHttpMonitorAndMatchesSharedObservation() {
        val target = ResearchResource("https://i.ytimg.com", "custom")
        val response = ResearchProbe(target.url, target.category, 100L, false, statusCode = 404,
            failure = ProbeFailure.HTTP_STATUS, pathStage = ResearchPathStage.DESTINATION_HTTP,
            socksReplyCode = 0, transportDetail = "HTTP_STATUS_OUTSIDE_CONTRACT")
        val probes = listOf(response, response)
        val sample = checkNotNull(liveMonitorSample(probes, listOf(target), false))
        val shared = checkNotNull(endpointObservations(probes))
        assertEquals(shared.resourceAvailability, sample.availability, 0.0001)
        assertEquals(shared.resourceRepeatability, sample.stability, 0.0001)
        assertEquals(100.0, sample.stability, 0.0001)
        val row = ResearchMeasurement("", null, 0, ResearchPhase.CONTROL, ResearchProfile.quick.copy(repeats = 2),
            probes, "fixture", 1, expectedResources = listOf(target))
        assertEquals(0.0, row.assessment().stability!!, 0.0001)
        assertNull(liveMonitorSample(probes.map { it.copy(pathStage = ResearchPathStage.CONTEXT) }, listOf(target), true))
    }

    @Test fun invalidBatchesCannotProduceZeroMetrics() {
        val unreachable = ResearchProbe("https://example.org", "web", 2, false, failure = ProbeFailure.TLS,
            pathStage = ResearchPathStage.DESTINATION_TLS, socksReplyCode = 0)
        val good = unreachable.copy(success = true, failure = null, statusCode = 200,
            pathStage = ResearchPathStage.DESTINATION_HTTP)
        val infrastructure = unreachable.copy(failure = ProbeFailure.SOCKS)
        assertFalse(usableMonitorBatch(listOf(unreachable, unreachable), 2, validated = false))
        assertFalse(usableMonitorBatch(listOf(good, infrastructure), 2, validated = true))
        assertFalse(usableMonitorBatch(listOf(good), 2, validated = true))
        assertTrue(usableMonitorBatch(listOf(good, unreachable), 2, validated = false))
        assertTrue(usableMonitorBatch(listOf(unreachable, unreachable), 2, validated = true))
    }
}
