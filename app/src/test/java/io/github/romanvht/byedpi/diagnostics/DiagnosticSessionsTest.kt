package io.github.romanvht.byedpi.diagnostics

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DiagnosticSessionsTest {
    @get:Rule val folder = TemporaryFolder()
    private val currentBuild = DiagnosticBuild("1.8.2-test", 1830, "source", "core", 2, 1)
    private var now = 100L
    private fun store(build: DiagnosticBuild = currentBuild, owner: String = "operator") =
        DiagnosticSessions(folder.root, build, { now }, { ++now }, { DiagnosticSnapshot("wifi", "VPN", false, false) }, owner)

    @Test fun rollingAppSessionKeepsConcurrentOperationsWithTheirOwnBuildAndId() {
        val records = store()
        val app = records.current()
        val research = records.begin(DiagnosticOrigin.RESEARCH, "research-run")
        val bench = records.begin(DiagnosticOrigin.BENCHMARK, "benchmark-run")
        val fresh = records.openNew()
        assertTrue(records.append(research.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.BATCH,
            DiagnosticDetails(reason = "VALID_BATCH", completed = 12)))
        assertTrue(records.append(bench.sessionId, DiagnosticCategory.SCORING, DiagnosticKind.RUN_STATE, DiagnosticDetails()))
        assertFalse(records.append(app.sessionId, DiagnosticCategory.GENERAL, DiagnosticKind.USER_MARKER, DiagnosticDetails()))
        assertEquals(1, records.read(fresh.sessionId)!!.events.size)
        assertEquals("research-run", records.read(research.sessionId)!!.relatedRunId)
        assertEquals("benchmark-run", records.read(bench.sessionId)!!.relatedRunId)
        val later = store(build = currentBuild.copy(versionCode = 1831), owner = "restarted")
        assertEquals(1831, later.current().build.versionCode)
        assertEquals(1830, later.read(fresh.sessionId)!!.build.versionCode)
        assertEquals("BUILD_CHANGED", later.read(fresh.sessionId)!!.events.last().details.reason)
    }

    @Test fun stalePreviewCannotClearNewEventsAndOperationalEvidenceIsProtected() {
        val records = store()
        val app = records.current()
        val protected = records.begin(DiagnosticOrigin.RESEARCH, "run")
        assertTrue(records.append(protected.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.TERMINAL,
            DiagnosticDetails(reason = "SOCKS_BATCH", stage = "SOCKS_GREETING", invalid = 1, completed = 12)))
        assertTrue(records.append(app.sessionId, DiagnosticCategory.GENERAL, DiagnosticKind.USER_MARKER,
            DiagnosticDetails(reason = "private.example or secret-token")))
        assertFalse(records.clear(app.sessionId, setOf(DiagnosticCategory.GENERAL), app.nextSeq))
        val current = records.read(app.sessionId)!!
        assertNull(current.events.last().details.reason)
        assertTrue(records.clear(app.sessionId, setOf(DiagnosticCategory.GENERAL), current.nextSeq))
        assertEquals(listOf(1, 3), records.read(app.sessionId)!!.events.map(DiagnosticEvent::seq))
        val evidence = records.read(protected.sessionId)!!
        assertFalse(records.clear(protected.sessionId, setOf(DiagnosticCategory.ENGINE), evidence.nextSeq))
        assertEquals(evidence, records.read(protected.sessionId))
    }
}
