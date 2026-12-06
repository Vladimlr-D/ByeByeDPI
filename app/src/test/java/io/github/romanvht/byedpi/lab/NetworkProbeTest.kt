package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

class NetworkProbeTest {
    @Test fun distinguishesHttpErrorsFromReachability() {
        assertEquals(403, parseHttpStatus("HTTP/1.1 403 Forbidden\r"))
        assertTrue(ProbeResult(emptyMap(), 302).accessible)
        assertFalse(ProbeResult(emptyMap(), 403).accessible)
        assertNull(parseHttpStatus("garbage HTTP/1.1 200 OK"))
    }

    @Test fun doesNotInferAllowlistingFromWifiOrAnIsolatedFailure() {
        val selected = listOf(listOf(true, true), listOf(false, false), listOf(false, false))
        assertEquals(AllowlistFinding.SELECTIVE, classifyAllowlist(true, selected))
        assertEquals(AllowlistFinding.INSUFFICIENT, classifyAllowlist(false, selected))
        assertEquals(AllowlistFinding.INSUFFICIENT, classifyAllowlist(true, selected.take(2)))
        assertEquals(AllowlistFinding.OFFLINE, classifyAllowlist(true, List(3) { listOf(false, false) }))
    }
}
