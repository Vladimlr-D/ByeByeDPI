package io.github.romanvht.byedpi.diagnostics

import com.google.gson.JsonParser
import io.github.romanvht.byedpi.benchmark.benchmarkHash
import io.github.romanvht.byedpi.lab.ResearchStatus
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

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

    @Test fun fullArchivePreservesEvidenceIdentityAndOmitsPrivateExceptionMessages() {
        val records = store()
        val session = records.current()
        val secret = "https://private.example/token=secret"
        val failure = IllegalStateException(secret, IllegalArgumentException(secret))
        assertTrue(records.append(session.sessionId, DiagnosticCategory.EXCEPTION, DiagnosticKind.DEPENDENCY_UNAVAILABLE,
            DiagnosticDetails(reason = secret, causes = failure.diagnosticCauses())))
        val (snapshot, omitted) = records.recentForExport(12, 4L * 1024 * 1024)
        assertTrue(omitted.isEmpty())
        val bytes = ByteArrayOutputStream()
        FullDiagnostics.write(bytes, currentBuild, session.startSnapshot, ResearchStatus(), snapshot, omitted.size,
            1000, 100, 2048, 4096)
        val exported = linkedMapOf<String, ByteArray>()
        ZipInputStream(bytes.toByteArray().inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                assertNull(exported.put(entry.name, zip.readBytes()))
                assertFalse(entry.name.startsWith('/') || ".." in entry.name.split('/'))
            }
        }
        val manifest = JsonParser.parseString(exported.getValue("manifest.json").decodeToString()).asJsonObject
        assertEquals(12, manifest.getAsJsonObject("sources").size())
        assertEquals("UNAVAILABLE", manifest.getAsJsonObject("sources").getAsJsonObject("memory").get("status").asString)
        for (fingerprint in manifest.getAsJsonArray("files").map { it.asJsonObject }) {
            val data = exported.getValue(fingerprint.get("path").asString)
            assertEquals(data.size, fingerprint.get("sizeBytes").asInt)
            assertEquals(data.benchmarkHash(), fingerprint.get("sha256").asString)
        }
        val timeline = exported.getValue("timeline.jsonl").decodeToString()
        assertTrue(timeline.contains("${session.sessionId}-2"))
        assertTrue(timeline.contains("java.lang.IllegalArgumentException"))
        assertFalse(exported.values.any { it.decodeToString().contains(secret) })
        assertEquals(snapshot, records.history())
        val overBudget = records.recentForExport(12, 1)
        assertTrue(overBudget.rows.isEmpty())
        assertEquals(listOf(OmittedDiagnosticSession(session.sessionId, "SESSION_BYTE_LIMIT")), overBudget.omitted)
    }

    @Test fun crashCapsuleKeepsStackCauseAndRouteAcrossNewReadersWithoutPrivateMessage() {
        val dir = folder.newFolder()
        val evidence = CrashEvidence(dir)
        evidence.prepare()
        val id = java.util.UUID.randomUUID().toString()
        val uri = "https://private.example/access?token=forbidden"
        val error = IllegalStateException("The specified child already has a parent", IllegalArgumentException(uri))
        error.addSuppressed(IllegalArgumentException(uri))
        val capsule = CrashCapsule(1, id, currentBuild, id, 42, "APP", 100, 10, true,
            listOf(EntryBreadcrumb(id, ResearchEntry.REPORT, EntryMilestone.REPORT_BIND, 7)), error.crashTrace())
        assertTrue(evidence.record(capsule))
        assertEquals(capsule, CrashEvidence(dir).snapshot().single())
        assertEquals("VIEW_ALREADY_ATTACHED", capsule.errors.first().messageCode)
        assertEquals(setOf("THROWN", "CAUSE", "SUPPRESSED"), capsule.errors.map { it.relation }.toSet())
        assertTrue(capsule.errors.first().frames.isNotEmpty())
        assertFalse(dir.resolve("$id.json").readText().contains(uri))
        assertFalse(CrashEvidence(dir.resolve("missing")).record(capsule))
    }
}
