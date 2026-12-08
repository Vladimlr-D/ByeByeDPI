package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

class AllowlistV2Test {
    private val groups = listOf(32, 33, 55).mapIndexed { group, count ->
        DiagnosticGroup(List(count) { "https://group-$group-$it.example" })
    }
    private val direct = DiagnosticRoute(DiagnosticTransport.WIFI, null, true, emptyList(), false)

    @Test fun sufficientNeutralGroupCanFinishAfterOneRound() {
        val run = run(listOf(24, 24, 47))
        assertEquals(AllowlistFinding.REACHABLE, classifyAllowlist(run))
        val correlated = run.copy(samples = run.samples.map { it.copy(result = it.result.copy(addressPrefix = "one")) })
        assertEquals(AllowlistFinding.INSUFFICIENT, classifyAllowlist(correlated))
        assertEquals(AllowlistFinding.INSUFFICIENT, classifyAllowlist(run.copy(route = direct.copy(captivePortal = true))))
        assertEquals(AllowlistFinding.INSUFFICIENT, classifyAllowlist(run.copy(route = direct.copy(localProxy = true))))
    }

    @Test fun positiveFindingRequiresIndependentRoundAndRejectsConflictingEvidence() {
        val selective = listOf(31, 5, 5)
        val reachable = listOf(24, 24, 47)
        assertEquals(AllowlistFinding.INSUFFICIENT, classifyAllowlist(run(selective)))
        assertEquals(AllowlistFinding.SELECTIVE, classifyAllowlist(run(selective, selective)))
        assertEquals(AllowlistFinding.INSUFFICIENT, classifyAllowlist(run(selective, reachable)))
        assertEquals(AllowlistFinding.OFFLINE, classifyAllowlist(run(listOf(0, 0, 0))))
        assertEquals(AllowlistFinding.INSUFFICIENT,
            classifyAllowlist(run(selective, selective).copy(exit = DiagnosticExit.NETWORK_CHANGED)))
    }

    @Test fun keepsHttpStatusSeparateFromAuthenticatedReachability() {
        val tls = mapOf(ProbeStage.TLS to 5L)
        assertTrue(ProbeResult(tls, status = 403).authenticatedReachability())
        assertTrue(ProbeResult(tls, status = 404).authenticatedReachability())
        assertFalse(ProbeResult(tls, status = 503).authenticatedReachability())
        assertFalse(ProbeResult(emptyMap(), status = 200).authenticatedReachability())
        assertTrue(ProbeResult(tls, status = 302, redirectScope = RedirectScope.SAME_ORIGIN).authenticatedReachability())
        assertFalse(ProbeResult(tls, status = 302, redirectScope = RedirectScope.OTHER_OR_MISSING).authenticatedReachability())
        assertTrue(ProbeResult(tls, status = 405).shouldRetryAllowlistGet())
        assertFalse(ProbeResult(emptyMap(), failedStage = ProbeStage.TLS, error = ProbeError.CERTIFICATE).shouldRetryAllowlistGet())

        val target = checkNotNull(ProbeTarget.parse("https://example.org/a"))
        assertEquals(RedirectScope.SAME_ORIGIN, redirectScope(target, "/content"))
        assertEquals(RedirectScope.OTHER_OR_MISSING, redirectScope(target, "https://other.example/"))
        assertEquals(RedirectScope.OTHER_OR_MISSING, redirectScope(target, "http://example.org/"))
    }

    private fun run(vararg reachableCounts: List<Int>): DiagnosticRun {
        val rows = reachableCounts.flatMapIndexed { index, counts ->
            groups.flatMapIndexed { group, resources ->
                resources.resources.mapIndexed { item, url ->
                    val result = if (item < counts[group]) {
                        ProbeResult(mapOf(ProbeStage.TLS to 5), 200, addressPrefix = "prefix-${item % 6}")
                    } else ProbeResult(emptyMap(), failedStage = ProbeStage.TCP, error = ProbeError.TIMEOUT)
                    DiagnosticSample(group, url, index + 1, result)
                }
            }
        }
        return DiagnosticRun(100, direct, groups, reachableCounts.size, 5000, 0, ProbeStage.HTTP, ALLOWLIST_PRESET_VERSION,
            rows, DiagnosticExit.DONE, ALLOWLIST_CLASSIFIER_V2)
    }
}
