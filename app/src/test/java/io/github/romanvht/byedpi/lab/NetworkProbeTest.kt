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

    @Test fun adaptiveRunsUseDirectWifiAndCellularAndExcludeTheUserGroup() {
        val ok = ProbeResult(mapOf(ProbeStage.TLS to 4), 200)
        val blocked = ProbeResult(emptyMap(), failedStage = ProbeStage.TCP, error = ProbeError.TIMEOUT)
        val run = adaptiveRun(listOf(ok, ok, ok), listOf(ok, ok, ok))
        assertEquals(AllowlistFinding.REACHABLE, classifyAllowlist(run))
        val mobile = run.copy(route = run.route.copy(transport = DiagnosticTransport.CELLULAR))
        assertEquals(AllowlistFinding.REACHABLE, classifyAllowlist(mobile))
        val proxy = run.copy(route = run.route.copy(localProxy = true))
        assertEquals(AllowlistFinding.INSUFFICIENT, classifyAllowlist(proxy))
        val vpn = run.copy(route = run.route.copy(transport = DiagnosticTransport.VPN))
        assertEquals(AllowlistFinding.INSUFFICIENT, classifyAllowlist(vpn))
        val selective = adaptiveRun(listOf(ok, blocked, blocked), listOf(ok, blocked, blocked))
        assertEquals(AllowlistFinding.SELECTIVE, classifyAllowlist(selective))
        assertEquals(AllowlistFinding.INSUFFICIENT,
            classifyAllowlist(selective.copy(exit = DiagnosticExit.NETWORK_CHANGED)))
    }

    @Test fun adaptiveThirdRoundCanCorroborateButCannotOverrideContradictionsOrHttpRedirects() {
        val ok = ProbeResult(mapOf(ProbeStage.TLS to 4), 200)
        val redirect = ProbeResult(mapOf(ProbeStage.TLS to 4), 302)
        val blocked = ProbeResult(emptyMap(), failedStage = ProbeStage.TCP, error = ProbeError.TIMEOUT)
        val reach = listOf(ok, ok, ok)
        val ambiguous = listOf(redirect, redirect, redirect)
        val restricted = listOf(ok, blocked, blocked)
        assertEquals(AllowlistFinding.INSUFFICIENT, classifyAllowlist(adaptiveRun(reach, ambiguous)))
        assertEquals(AllowlistFinding.REACHABLE, classifyAllowlist(adaptiveRun(reach, ambiguous, reach)))
        assertEquals(AllowlistFinding.INSUFFICIENT, classifyAllowlist(adaptiveRun(reach, restricted, reach)))
        assertEquals(AllowlistFinding.OFFLINE, classifyAllowlist(adaptiveRun(
            List(3) { blocked }, List(3) { blocked },
        )))
    }

    private fun adaptiveRun(vararg rounds: List<ProbeResult>): DiagnosticRun {
        val groups = listOf(32, 33, 55, 1).mapIndexed { index, count ->
            DiagnosticGroup(List(count) { "site-$index-$it.example" })
        }
        val samples = rounds.flatMapIndexed { index, results ->
            groups.flatMapIndexed { group, catalog ->
                catalog.resources.map { host ->
                    DiagnosticSample(group, host, index + 1, results.getOrElse(group) {
                        ProbeResult(emptyMap(), status = 403)
                    })
                }
            }
        }
        return DiagnosticRun(0, DiagnosticRoute(DiagnosticTransport.WIFI, null, true, emptyList(), false),
            groups, rounds.size, 3000, 0, ProbeStage.HTTP, ALLOWLIST_PRESET_VERSION, samples, DiagnosticExit.DONE,
            classifierVersion = ALLOWLIST_CLASSIFIER_VERSION)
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
