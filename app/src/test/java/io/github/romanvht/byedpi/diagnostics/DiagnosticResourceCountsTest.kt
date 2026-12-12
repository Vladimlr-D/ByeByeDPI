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

    @Test fun matchesOnlyExactPublicTargetsAcrossCustomCategoriesAndSeparatesDeadlineStages() {
        val known = ResearchResource("https://public.fixture/path", "core")
        val edited = known.copy(category = "custom")
        val privateTarget = edited.copy(url = "https://public.fixture/path?token=private")
        val ambiguous = ResearchResource("https://shared.fixture", "custom")
        val ids = diagnosticResourceIdentities(listOf(edited, privateTarget, ambiguous),
            mapOf(known to "youtube_universal-1",
                ambiguous.copy(category = "a") to "telegram_universal-1",
                ambiguous.copy(category = "b") to "discord_universal-1"))
        assertEquals("youtube_universal-1", ids[edited]?.catalogRef)
        assertNull(ids[privateTarget]?.catalogRef)
        assertNull(ids[ambiguous]?.catalogRef)
        fun row(stage: ResearchPathStage, detail: String, reply: Int? = null,
                failure: ProbeFailure = ProbeFailure.SOCKS) =
            ResearchProbe(edited.url, edited.category, 9L, false, failure = failure,
                pathStage = stage, socksReplyCode = reply, transportDetail = detail)
        val rows = listOf(
            row(ResearchPathStage.SOCKS_CONNECT, "PROBE_DEADLINE"),
            row(ResearchPathStage.SOCKS_GREETING, "SOCKET_TIMEOUT"),
            row(ResearchPathStage.SOCKS_GREETING, "INVALID_GREETING"),
            row(ResearchPathStage.SOCKS_CONNECT, "DESTINATION_HOST_UNREACHABLE", 4, ProbeFailure.CONNECT))
        val counts = diagnosticResourceCounts(rows, ids).single()
        assertEquals(3L, counts.socksFailures)
        assertEquals(1L, counts.socksConnectDeadlines)
        assertEquals(1L, counts.socksGreetingDeadlines)
        assertEquals(1L, counts.destinationHostUnreachable)
        assertEquals(2L, counts.plus(counts).socksConnectDeadlines)
        assertNotNull(counts.sanitized())
        assertNull(counts.copy(socksConnectDeadlines = 3).sanitized())
        assertFalse(counts.toString().contains("fixture"))
    }

    @Test fun actualFrozenOptionalRoleIsNotInferredFromFactoryUrl() {
        val known = ResearchResource("https://public.fixture/", "morphe-support")
        val edited = known.copy(category = "custom")
        val ids = diagnosticResourceIdentities(listOf(known, edited), mapOf(known to "youtube_universal-29"))
        assertEquals("youtube_universal-29", ids[known]?.catalogRef)
        assertEquals("youtube_universal-29", ids[edited]?.catalogRef)
        assertEquals(true, ids[known]?.optionalForScoring)
        assertEquals(false, ids[edited]?.optionalForScoring)
        assertNull(DiagnosticResourceIdentity(1).optionalForScoring)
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
