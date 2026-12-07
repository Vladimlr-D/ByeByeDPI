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

    @Test fun invalidBatchesCannotProduceZeroMetrics() {
        val unreachable = ResearchProbe("https://example.org", "web", 2, false, failure = ProbeFailure.TLS)
        val good = unreachable.copy(success = true, failure = null)
        val infrastructure = unreachable.copy(failure = ProbeFailure.SOCKS)
        assertFalse(usableMonitorBatch(listOf(unreachable, unreachable), 2, validated = false))
        assertFalse(usableMonitorBatch(listOf(good, infrastructure), 2, validated = true))
        assertFalse(usableMonitorBatch(listOf(good), 2, validated = true))
        assertTrue(usableMonitorBatch(listOf(good, unreachable), 2, validated = false))
        assertTrue(usableMonitorBatch(listOf(unreachable, unreachable), 2, validated = true))
    }
}
