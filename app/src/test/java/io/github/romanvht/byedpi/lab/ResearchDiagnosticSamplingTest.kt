package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

class ResearchDiagnosticSamplingTest {
    private fun http(i: Int, code: Int = 404) = ResearchProbe(
        "https://fixture.invalid/${i / 5}", "video", 20, code in 200..299,
        statusCode = code, failure = ProbeFailure.HTTP_STATUS.takeUnless { code in 200..299 },
        pathStage = ResearchPathStage.DESTINATION_HTTP, socksReplyCode = 0, plannedOrdinal = i + 1,
    )

    @Test fun lateSocksFaultsAreNotHiddenByEarlierHttpFailures() {
        val rows = List(145) { http(it) }.toMutableList()
        val faults = listOf(63, 91, 126, 144)
        for ((n, index) in faults.withIndex()) rows[index] = rows[index].copy(
            statusCode = null, failure = ProbeFailure.SOCKS, socksReplyCode = null,
            pathStage = if (n == 0) ResearchPathStage.SOCKS_CONNECT else ResearchPathStage.SOCKS_GREETING,
            transportDetail = "PROBE_DEADLINE",
        )
        val selected = selectResearchDiagnosticProbes(rows)
        assertEquals(24, selected.size)
        assertEquals(121, rows.size - selected.size)
        assertEquals(faults, selected.filter { it.value.failure == ProbeFailure.SOCKS }.map { it.index })
        assertEquals(selected.map { it.index }.sorted().distinct(), selected.map { it.index })
        assertTrue(selected.all { it.value == rows[it.index] })
    }

    @Test fun repeatedHttpErrorsDoNotCrowdOutOtherObservedResourcesAndSuccesses() {
        val failed = List(100) { http(0) }
        val rows = failed + List(10) { http(10, 200) } + List(10) { http(20, 400) }
        val sample = selectResearchDiagnosticProbes(rows)
        assertTrue(sample.any { it.value.statusCode == 404 })
        assertTrue(sample.any { it.value.statusCode == 200 })
        assertTrue(sample.any { it.value.statusCode == 400 })
        assertEquals(24, sample.size)
    }

    @Test fun boundedWhenProtocolFaultsExceedCapacityAndUnchangedForSmallBatches() {
        val small = List(10) { http(it) }
        assertEquals(small.withIndex().toList(), selectResearchDiagnosticProbes(small))
        assertTrue(selectResearchDiagnosticProbes(small, 0).isEmpty())
        val faults = List(40) { http(it).copy(failure = ProbeFailure.IO, statusCode = null) }
        val sample = selectResearchDiagnosticProbes(faults)
        assertEquals(24, sample.size)
        assertEquals((0 until 24).toList(), sample.map { it.index })
    }
}
