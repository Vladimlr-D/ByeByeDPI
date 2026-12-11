package io.github.romanvht.byedpi.diagnostics

import io.github.romanvht.byedpi.lab.*
import org.junit.Assert.*
import org.junit.Test

class DiagnosticResourceCountsTest {
    @Test fun allProbeCountsAreKeptWithoutPrivateUrlsAndIdentityIsBoundToFullResource() {
        val a = ResearchResource("https://private.fixture/", "custom")
        val b = a.copy(category = "core")
        val c = ResearchResource("https://public.fixture/", "core")
        val identities = diagnosticResourceIdentities(listOf(a, b, c), mapOf(c to "youtube_universal-1"))
        fun row(r: ResearchResource, status: Int?, success: Boolean = false) =
            ResearchProbe(r.url, r.category, 3, success, statusCode = status)
        val rows = List(80) { row(a, 404) } + List(5) { row(b, 400) } +
            listOf(row(c, 200, true), row(c, 301), row(c, null))
        val counts = diagnosticResourceCounts(rows, identities)
        assertEquals(3, counts.size)
        assertEquals(80L, counts[0].http404)
        assertEquals(5L, counts[1].http400)
        assertEquals(1L, counts[2].successful)
        assertEquals(1L, counts[2].redirects)
        assertEquals(1L, counts[2].withoutHttpStatus)
        assertNull(counts[0].identity.catalogRef)
        assertEquals("youtube_universal-1", counts[2].identity.catalogRef)
        assertEquals(88L, counts.sumOf { it.observed })
        assertTrue(counts.none { it.toString().contains("fixture") })
    }

    @Test fun boundedIdentityAndSanitization() {
        val resources = List(140) { ResearchResource("https://fixture.invalid/$it", "web") }
        val ids = diagnosticResourceIdentities(resources, emptyMap())
        assertEquals(128, ids.size)
        assertFalse(resources.last() in ids)
        val bad = DiagnosticResourceCounts(DiagnosticResourceIdentity(1, "private-value"), observed = 1, http404 = 1)
        assertNull(checkNotNull(bad.sanitized()).identity.catalogRef)
        assertNull(bad.copy(http404 = 2).sanitized())
    }
}
