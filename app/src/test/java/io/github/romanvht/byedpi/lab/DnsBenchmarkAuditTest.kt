package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

class DnsBenchmarkAuditTest {
    @Test fun warmupsAndNegativeAnswersUseDifferentStatisticsDenominators() {
        val samples = listOf(
            sample(DnsOutcome.ADDRESS, 300, warmup = true),
            sample(DnsOutcome.ADDRESS, 80),
            sample(DnsOutcome.ADDRESS, 20),
            sample(DnsOutcome.NXDOMAIN, 14),
            sample(DnsOutcome.TIMEOUT, 600),
        )
        val summary = DnsSummary.measured(samples)
        assertEquals(DnsStatistics(20, 80), summary.latency)
        assertEquals(3, summary.protocolResponses)
        assertEquals(0.5, summary.reliability!!, 0.0001)
    }

    @Test fun queryRecordDoesNotLimitTheTransportFamilyAndUnsupportedDoqIsExcluded() {
        val ipv6 = checkNotNull(DnsEndpoint.custom(DnsTransport.UDP, "2001:4860:4860::8888", ""))
        val ipv4 = checkNotNull(DnsEndpoint.custom(DnsTransport.TCP, "1.1.1.1", ""))
        assertEquals(DnsAddressFamily.IPV6, ipv6.family)
        assertEquals(DnsAddressFamily.IPV4, ipv4.family)
        val plan = DnsBenchmarkConfig(listOf(ipv6, ipv4), listOf("example.org"),
            listOf(DnsQueryType.A, DnsQueryType.AAAA), 2, 900, 2, 1)
        assertTrue(plan.valid)
        assertEquals(8L, plan.plannedMain)
        assertEquals(4L, plan.plannedWarmup)
        assertEquals(setOf(DnsQueryType.A, DnsQueryType.AAAA),
            plan.queries(false).filter { it.endpoint == ipv6 }.map { it.type }.toSet())
        assertFalse(plan.copy(endpoints = listOf(ipv6.copy(transport = DnsTransport.DOQ))).valid)
    }

    private fun sample(outcome: DnsOutcome, elapsed: Long, warmup: Boolean = false) =
        DnsObservation("resolver", "example.org", DnsQueryType.A, 1, warmup, outcome, elapsed)
}
