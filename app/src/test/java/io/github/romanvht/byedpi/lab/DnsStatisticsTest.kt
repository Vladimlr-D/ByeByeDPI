package io.github.romanvht.byedpi.lab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DnsStatisticsTest {
    @Test
    fun percentilesUseNearestRankOnUnsortedSuccessfulSamples() {
        assertEquals(DnsStatistics(30, 90), DnsStatistics.from(listOf(90, 10, 60, 30, 22)))
        assertNull(DnsStatistics.from(emptyList()))
    }

    @Test
    fun acceptsDomainsAndRejectsUrlsPortsAndIpLiterals() {
        assertEquals("xn--e1afmkfd.xn--p1ai", dnsBenchmarkDomain(" пример.рф. "))
        assertEquals("example.org", dnsBenchmarkDomain("example.org."))
        for (invalid in listOf("https://example.org/", "example.org:53", "1.1.1.1", "localhost", "a..org")) {
            assertNull(dnsBenchmarkDomain(invalid))
        }
    }
}
