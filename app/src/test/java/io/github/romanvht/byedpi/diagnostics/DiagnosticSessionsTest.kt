package io.github.romanvht.byedpi.diagnostics

import com.google.gson.JsonParser
import io.github.romanvht.byedpi.benchmark.benchmarkHash
import io.github.romanvht.byedpi.lab.ResearchStatus
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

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

    @Test fun differentialArchiveOmitsOnlyIdenticalEventsAndPreservesCurrentSourceSnapshots() {
        val records = store()
        val session = records.current()
        val capsule = testCrash()
        val full = archive(listOf(session), listOf(capsule))
        val baseline = DiagnosticArchiveBaseline.read(full.inputStream())
        assertTrue(records.append(session.sessionId, DiagnosticCategory.GENERAL, DiagnosticKind.USER_MARKER,
            DiagnosticDetails(reason = "AFTER_BASELINE")))
        val current = records.read(session.sessionId)!!
        val newer = capsule.copy(eventId = UUID.randomUUID().toString())
        val delta = archive(listOf(current), listOf(capsule, newer), baseline)
        val entries = unzip(delta)
        val manifest = JsonParser.parseString(entries.getValue("manifest.json").decodeToString()).asJsonObject
        assertEquals("DIFFERENTIAL", manifest.get("mode").asString)
        assertEquals(baseline.reportId, manifest.get("baseReportId").asString)
        assertEquals(1, manifest.get("matchingEventsOmitted").asInt)
        assertEquals(1, manifest.get("matchingCrashesOmitted").asInt)
        assertTrue(entries.getValue("timeline.jsonl").decodeToString().contains("AFTER_BASELINE"))
        assertTrue(entries.getValue("reliability/crash-capsules.json").decodeToString().contains(newer.eventId))
        assertTrue("device.json" in entries && "nae/snapshot.json" in entries)
        val changed = current.copy(events = listOf(session.events.first().copy(details = DiagnosticDetails(reason = "CORRECTED"))))
        assertTrue(unzip(archive(listOf(changed), emptyList(), baseline)).getValue("timeline.jsonl").decodeToString().contains("CORRECTED"))
        assertTrue(runCatching { DiagnosticArchiveBaseline.read(delta.inputStream()) }.isFailure)
        assertEquals(current, records.read(session.sessionId))
    }

    @Test fun diagnosticBaselineRejectsTruncationAndRepackedPayloadWithInvalidHashes() {
        val full = archive(listOf(store().current()), emptyList())
        assertTrue(runCatching { DiagnosticArchiveBaseline.read(full.copyOf(full.size - 1).inputStream()) }.isFailure)
        val entries = unzip(full)
        entries["timeline.jsonl"] = "{}\n".toByteArray()
        val modified = ByteArrayOutputStream()
        ZipOutputStream(modified).use { zip ->
            entries.forEach { (name, data) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        assertTrue(runCatching { DiagnosticArchiveBaseline.read(modified.toByteArray().inputStream()) }.isFailure)
    }

    @Test fun safeStartupSuggestionRequiresRecentMatchingFailuresInTwoAppProcesses() {
        val first = testCrash()
        val second = first.copy(eventId = UUID.randomUUID().toString(), processSegment = UUID.randomUUID().toString())
        assertTrue(RecoveryMode.hasRecentLoop(listOf(first, second), currentBuild.versionCode, 1000))
        assertFalse(RecoveryMode.hasRecentLoop(listOf(first, first), currentBuild.versionCode, 1000))
        assertFalse(RecoveryMode.hasRecentLoop(listOf(first, second.copy(role = "WORKER")), currentBuild.versionCode, 1000))
        assertFalse(RecoveryMode.hasRecentLoop(listOf(first, second), currentBuild.versionCode - 1, 1000))
        assertFalse(RecoveryMode.hasRecentLoop(listOf(first, second), currentBuild.versionCode, 1_000_000))
        val otherRoute = second.copy(breadcrumbs = second.breadcrumbs.map { it.copy(route = ResearchEntry.CREATE) })
        assertFalse(RecoveryMode.hasRecentLoop(listOf(first, otherRoute), currentBuild.versionCode, 1000))
    }

    private fun testCrash(): CrashCapsule {
        val id = UUID.randomUUID().toString()
        return CrashCapsule(1, id, currentBuild, id, 42, "APP", 100, 10, true,
            listOf(EntryBreadcrumb(id, ResearchEntry.REPORT, EntryMilestone.REPORT_BIND, 7)),
            IllegalStateException("The specified child already has a parent").crashTrace())
    }

    private fun archive(sessions: List<DiagnosticSession>, crashes: List<CrashCapsule>, baseline: DiagnosticArchiveBaseline? = null) =
        ByteArrayOutputStream().also { bytes ->
            FullDiagnostics.write(bytes, currentBuild, sessions.first().startSnapshot, ResearchStatus(), sessions, 0,
                1000, 100, 2048, 4096, crashes = crashes, baseline = baseline)
        }.toByteArray()

    private fun unzip(bytes: ByteArray) = linkedMapOf<String, ByteArray>().apply {
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                put(entry.name, zip.readBytes())
            }
        }
    }
}
