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

    @Test fun distinguishesSelectiveFailuresOutagesAndIncompleteEvidence() {
        val ok = ProbeResult(emptyMap(), 200)
        val blocked = ProbeResult(emptyMap(), failedStage = ProbeStage.TCP, error = ProbeError.TIMEOUT)
        val denied = ProbeResult(emptyMap(), 403)
        val selected = run(listOf(ok, blocked, blocked))
        assertEquals(AllowlistFinding.SELECTIVE, classifyAllowlist(selected))
        assertEquals(AllowlistFinding.INSUFFICIENT, classifyAllowlist(selected.copy(
            route = selected.route.copy(transport = DiagnosticTransport.WIFI))))
        assertEquals(AllowlistFinding.INSUFFICIENT, classifyAllowlist(selected.copy(samples = selected.samples.dropLast(1))))
        assertEquals(AllowlistFinding.INSUFFICIENT, classifyAllowlist(run(List(3) { denied })))
        assertEquals(AllowlistFinding.OFFLINE, classifyAllowlist(run(List(3) { blocked })))
        assertEquals(AllowlistFinding.REACHABLE, classifyAllowlist(run(List(3) { ok })))
    }

    @Test fun classificationRejectsContradictoryRoundsAndVpnEvenWithSuccesses() {
        val ok = ProbeResult(emptyMap(), 200)
        val blocked = ProbeResult(emptyMap(), failedStage = ProbeStage.TCP, error = ProbeError.TIMEOUT)
        val first = run(listOf(ok, blocked, blocked))
        val other = run(listOf(ok, ok, ok))
        val conflicting = first.copy(samples = first.samples.filter { it.attempt == 1 } +
            other.samples.filter { it.attempt == 2 })
        assertEquals(AllowlistFinding.INSUFFICIENT, classifyAllowlist(conflicting))
        assertEquals(AllowlistFinding.INSUFFICIENT, classifyAllowlist(other.copy(
            route = other.route.copy(transport = DiagnosticTransport.VPN))))
        assertEquals(AllowlistFinding.INSUFFICIENT, classifyAllowlist(first.copy(exit = DiagnosticExit.NETWORK_CHANGED)))
    }

    private fun run(results: List<ProbeResult>): DiagnosticRun {
        val groups = List(3) { index -> DiagnosticGroup(List(2) { "site-$index-$it.example" }) }
        val samples = groups.flatMapIndexed { index, group ->
            group.resources.flatMap { host -> (1..2).map { DiagnosticSample(index, host, it, results[index]) } }
        }
        return DiagnosticRun(0, DiagnosticRoute(DiagnosticTransport.CELLULAR, null, true, emptyList(), false),
            groups, 2, 3000, 0, ProbeStage.HTTP, ALLOWLIST_PRESET_VERSION, samples, DiagnosticExit.DONE)
    }
}
