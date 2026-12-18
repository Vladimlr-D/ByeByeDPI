package io.github.romanvht.byedpi.diagnostics

import com.google.gson.JsonParser
import io.github.romanvht.byedpi.benchmark.benchmarkHash
import io.github.romanvht.byedpi.benchmark.benchmarkJson
import io.github.romanvht.byedpi.lab.ResearchSocketTrace
import io.github.romanvht.byedpi.lab.ResearchStatus
import io.github.romanvht.byedpi.lab.ResearchTransportIssue
import io.github.romanvht.byedpi.lab.ResearchPathStage
import io.github.romanvht.byedpi.lab.ResearchBatchFault
import io.github.romanvht.byedpi.lab.ResearchPhase
import io.github.romanvht.byedpi.lab.ResearchProbe
import io.github.romanvht.byedpi.lab.ResearchSocketTiming
import io.github.romanvht.byedpi.lab.ResearchDeadlineScheduleTiming
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class DiagnosticSessionsTest {
    @Test fun fullSessionWindowKeepsAllThirtySixSmallSessionsAndCanBeReadAsBaseline() {
        val store = store()
        val ids = List(36) {
            val session = store.begin(DiagnosticOrigin.RESEARCH)
            store.close(session.sessionId, "TEST", false)
            session.sessionId
        }.toSet()
        val window = store.recentForExport(byteLimit = FullDiagnostics.SESSION_BYTES)
        assertEquals(ids, window.rows.map(DiagnosticSession::sessionId).toSet())
        assertTrue(window.omitted.isEmpty())
        val zip = archive(window.rows, emptyList())
        val entries = unzip(zip)
        val coverage = com.google.gson.JsonParser.parseString(entries.getValue("reliability/journal-coverage.json").decodeToString()).asJsonObject
        assertEquals(36, coverage.get("indexedSessions").asInt)
        DiagnosticArchiveBaseline.read(zip.inputStream())
    }

    @Test fun runExportFindsAllMatchingSessionsAndFiltersUnrelatedEvents() {
        val journal = store()
        val runId = UUID.randomUUID().toString()
        val otherRun = UUID.randomUUID().toString()
        val app = journal.current()
        val own = List(3) { journal.begin(DiagnosticOrigin.RESEARCH, runId) }
        journal.begin(DiagnosticOrigin.RESEARCH, otherRun)
        journal.append(app.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.BATCH, DiagnosticDetails(runId = runId))
        journal.append(app.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.BATCH, DiagnosticDetails(runId = otherRun))
        val scoped = journal.recentForExport(byteLimit = FullDiagnostics.SESSION_BYTES, runId = runId)
        assertEquals(own.map(DiagnosticSession::sessionId).toSet() + app.sessionId, scoped.rows.map(DiagnosticSession::sessionId).toSet())
        assertEquals(runId, scoped.rows.single { it.sessionId == app.sessionId }.events.single().details.runId)
        assertEquals(2, scoped.excludedEvents[app.sessionId])
        assertTrue(scoped.omitted.isEmpty())
    }
    @Test fun filteredMixedRunExportDoesNotLeakWholeSessionResearchTotals() {
        val journal = store()
        val firstRun = UUID.randomUUID().toString()
        val secondRun = UUID.randomUUID().toString()
        val session = journal.begin(DiagnosticOrigin.RESEARCH, firstRun)
        val attempt = UUID.randomUUID().toString()
        fun details(run: String) = DiagnosticDetails(runId = run, phase = "VALIDATION",
            attemptId = attempt, decision = "STANDARD_BATCH_ACCEPTED", completed = 12)
        assertTrue(journal.append(session.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.BATCH, details(firstRun)))
        assertTrue(journal.append(session.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.BATCH, details(secondRun)))
        val scoped = journal.recentForExport(byteLimit = FullDiagnostics.SESSION_BYTES, runId = secondRun)
        val filtered = scoped.rows.single()
        assertEquals(secondRun, filtered.events.single().details.runId)
        assertNull(filtered.researchTotals)
        assertEquals(24L, journal.read(session.sessionId)?.researchTotals?.byPhase?.get("VALIDATION")?.batchReportedProbes)
        assertEquals(2, scoped.excludedEvents[session.sessionId])
        val ownerScoped = journal.recentForExport(byteLimit = FullDiagnostics.SESSION_BYTES, runId = firstRun)
        assertTrue(ownerScoped.rows.single().events.all { it.details.runId == firstRun })
        assertNull(ownerScoped.rows.single().researchTotals)
        assertEquals(1, ownerScoped.excludedEvents[session.sessionId])
    }

    @get:Rule val folder = TemporaryFolder()
    private val currentBuild = DiagnosticBuild("1.8.2-test", 1830, "source", "core", 2, 1)
    private var now = 100L
    private fun store(build: DiagnosticBuild = currentBuild, owner: String = "operator") =
        DiagnosticSessions(folder.root, build, { now }, { ++now }, { DiagnosticSnapshot("wifi", "VPN", false, false) }, owner)

    @Test fun researchTotalsSurviveEventEvictionAndExportWithoutMixingPhases() {
        val journal = store()
        val session = journal.begin(DiagnosticOrigin.RESEARCH)
        val id = session.sessionId
        val attempt = UUID.randomUUID().toString()
        repeat(210) { i ->
            val phase = if (i % 2 == 0) "SCREENING" else "VALIDATION"
            assertTrue(journal.append(id, DiagnosticCategory.ENGINE, DiagnosticKind.ATTEMPT,
                DiagnosticDetails(phase = phase, attemptId = attempt, retry = if (i % 3 == 0) 1 else 0)))
            assertTrue(journal.append(id, DiagnosticCategory.ENGINE, DiagnosticKind.BATCH,
                DiagnosticDetails(phase = phase, attemptId = attempt, completed = 12, successful = 3)))
        }
        assertTrue(journal.append(id, DiagnosticCategory.ENGINE, DiagnosticKind.TERMINAL,
            DiagnosticDetails(phase = "VALIDATION", attemptId = attempt, completed = 4)))
        val saved = checkNotNull(journal.close(id))
        assertTrue(saved.omittedEvents > 0)
        assertEquals(400, saved.events.size)
        val totals = checkNotNull(saved.researchTotals).byPhase
        assertEquals(setOf("SCREENING", "VALIDATION"), totals.keys)
        assertEquals(DiagnosticPhaseTotals(105, 35, 105, 1260, 315, 0, 0), totals.getValue("SCREENING"))
        assertEquals(DiagnosticPhaseTotals(105, 35, 105, 1260, 315, 1, 4), totals.getValue("VALIDATION"))
        val entries = unzip(archive(listOf(saved), emptyList()))
        val exported = JsonParser.parseString(entries.getValue("reliability/sessions.json").decodeToString())
            .asJsonArray[0].asJsonObject.getAsJsonObject("researchTotals").getAsJsonObject("byPhase")
        assertEquals(1260L, exported.getAsJsonObject("VALIDATION").get("batchReportedProbes").asLong)
    }

    @Test fun fullBatchResourceTotalsAreCumulativeButNeverIncludePreliminaryOrRejectedRows() {
        val journal = store()
        val id = journal.begin(DiagnosticOrigin.RESEARCH).sessionId
        val attempt = UUID.randomUUID().toString()
        val counts = DiagnosticResourceCounts(DiagnosticResourceIdentity(1, "youtube_universal-4"),
            observed = 12, successful = 2, http400 = 3, http404 = 6, otherHttp = 2, withoutHttpStatus = 1)
        val details = DiagnosticDetails(phase = "VALIDATION", attemptId = attempt, completed = 15,
            successful = 2, decision = "STANDARD_BATCH_ACCEPTED", resourceCounts = listOf(counts))
        repeat(2) { assertTrue(journal.append(id, DiagnosticCategory.ENGINE, DiagnosticKind.BATCH, details)) }
        assertTrue(journal.append(id, DiagnosticCategory.ENGINE, DiagnosticKind.BATCH,
            details.copy(phase = "SCREENING", decision = "SCREENING_PRELIMINARY_ACCEPTED")))
        assertTrue(journal.append(id, DiagnosticCategory.ENGINE, DiagnosticKind.TERMINAL, details))
        val saved = checkNotNull(journal.close(id))
        val totals = checkNotNull(saved.researchTotals)
        assertEquals(24L, totals.fullBatchResources?.get(1)?.observed)
        assertEquals(12L, totals.fullBatchResources?.get(1)?.http404)
        assertEquals(6L, totals.fullBatchUntrackedProbes)
        assertEquals(12L, totals.terminalResources?.get(1)?.observed)
        assertEquals(6L, totals.terminalResources?.get(1)?.http404)
        assertEquals(3L, totals.terminalUntrackedProbes)
        assertTrue(saved.events.all { it.details.resourceCounts == null })
    }

    @Test fun scopedPreliminaryResourceTotalsAreSeparateFromFullAndRejectedEvidence() {
        val journal = store()
        val id = journal.begin(DiagnosticOrigin.RESEARCH).sessionId
        val attempt = UUID.randomUUID().toString()
        val counts = DiagnosticResourceCounts(DiagnosticResourceIdentity(2, "youtube_universal-29"),
            observed = 1, withoutHttpStatus = 1, socksFailures = 1, socksConnectDeadlines = 1)
        val details = DiagnosticDetails(phase = "SCREENING", attemptId = attempt, completed = 2, valid = 1, invalid = 1,
            successful = 1, decision = "SCREENING_CORE_PRELIMINARY_OPTIONAL_UNRESOLVED", resourceCounts = listOf(counts))
        assertTrue(journal.append(id, DiagnosticCategory.ENGINE, DiagnosticKind.BATCH, details))
        val totals = checkNotNull(journal.close(id)?.researchTotals)
        assertNull(totals.fullBatchResources)
        assertNull(totals.terminalResources)
        assertEquals(1L, totals.screeningCoreResources?.get(2)?.socksConnectDeadlines)
        assertEquals(1L, totals.screeningCoreUntrackedProbes)
        assertEquals(1L, totals.byPhase["SCREENING"]?.batchReportedInvalidProbes)
        assertEquals(1L, totals.byPhase["SCREENING"]?.scopedCoreBatchEvents)
    }

    @Test fun completeScreeningResourceCountsAreSeparateFromConfirmedAndScopedEvidence() {
        val journal = store()
        val id = journal.begin(DiagnosticOrigin.RESEARCH).sessionId
        val attempt = UUID.randomUUID().toString()
        val counts = DiagnosticResourceCounts(DiagnosticResourceIdentity(1, "youtube_universal-1"),
            observed = 2, http404 = 1, otherHttp = 1, successful = 1)
        val details = DiagnosticDetails(phase = "SCREENING", attemptId = attempt, completed = 2, valid = 2,
            successful = 1, decision = "SCREENING_PRELIMINARY_ACCEPTED", resourceCounts = listOf(counts))
        assertTrue(journal.append(id, DiagnosticCategory.ENGINE, DiagnosticKind.BATCH, details))
        val totals = checkNotNull(journal.close(id)?.researchTotals)
        assertEquals(2L, totals.screeningFullResources?.get(1)?.observed)
        assertEquals(1L, totals.screeningFullResources?.get(1)?.http404)
        assertEquals(0L, totals.screeningFullUntrackedProbes)
        assertNull(totals.screeningCoreResources)
        assertNull(totals.fullBatchResources)
        assertNull(totals.terminalResources)
    }

    @Test fun localAndReferenceControlCountsNeverInflateRejectedTargetTotals() {
        val journal = store()
        val id = journal.begin(DiagnosticOrigin.RESEARCH).sessionId
        val attempt = UUID.randomUUID().toString()
        val control = DiagnosticDetails(phase = "SCREENING", attemptId = attempt, planned = 1,
            completed = 1, invalid = 1, decision = "LOCAL_SOCKS_REJECTED",
            probes = listOf(DiagnosticProbe("local-control", "DESTINATION_HTTP", 0, 8, null, "RESPONSE")))
        assertTrue(journal.append(id, DiagnosticCategory.NETWORK, DiagnosticKind.PREFLIGHT, control))
        assertTrue(journal.append(id, DiagnosticCategory.NETWORK, DiagnosticKind.PREFLIGHT,
            control.copy(decision = "NEUTRAL_SHAPE_REFERENCE_OK", invalid = 0,
                probes = listOf(DiagnosticProbe("neutral-reference", "DESTINATION_HTTP", 0, 9, 200, "SUCCESS")))))
        assertTrue(journal.append(id, DiagnosticCategory.ENGINE, DiagnosticKind.TERMINAL,
            DiagnosticDetails(phase = "SCREENING", attemptId = attempt, planned = 29, completed = 0, invalid = 0,
                faultPlanned = 1, faultCompleted = 1, faultInvalid = 1, resourceCounts = emptyList())))
        val totals = checkNotNull(journal.close(id)?.researchTotals)
        val phase = checkNotNull(totals.byPhase["SCREENING"])
        assertEquals(2L, phase.controlReportedProbes)
        assertEquals(1L, phase.controlReportedInvalid)
        assertEquals(0L, phase.terminalReportedProbes)
        assertEquals(0L, totals.terminalUntrackedProbes)
    }

    @Test fun oldResearchJournalDoesNotPretendToHaveCompleteTotals() {
        val journal = store()
        val session = journal.begin(DiagnosticOrigin.RESEARCH)
        val file = folder.root.resolve("${session.sessionId}.json")
        file.writeText(benchmarkJson.toJson(session.copy(researchTotals = null)))
        assertNull(journal.read(session.sessionId)?.researchTotals)
        assertTrue(journal.append(session.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.BATCH,
            DiagnosticDetails(phase = "SCREENING", attemptId = UUID.randomUUID().toString(), completed = 12)))
        assertNull(journal.read(session.sessionId)?.researchTotals)
        assertNull(journal.current().researchTotals)
    }

    @Test fun explicitBulkCleanupBlocksActiveOwnersAndKeepsFreshAppSession() {
        val journal = store()
        val app = journal.current()
        val research = journal.begin(DiagnosticOrigin.RESEARCH)
        assertTrue(journal.clearHistory().blocked)
        assertNotNull(journal.read(research.sessionId))
        journal.close(research.sessionId)
        val bench = journal.begin(DiagnosticOrigin.BENCHMARK)
        journal.close(bench.sessionId)
        val foreign = folder.root.resolve("unrelated.txt").apply { writeText("keep") }
        val invalid = folder.root.resolve("${UUID.randomUUID()}.json").apply { writeText("malformed") }
        val result = journal.clearHistory()
        assertFalse(result.blocked)
        assertEquals(3, result.removed)
        assertEquals(1, result.retained)
        val fresh = journal.current()
        assertNotEquals(app.sessionId, fresh.sessionId)
        assertEquals(listOf(fresh.sessionId), journal.history().map { it.sessionId })
        assertTrue(foreign.isFile)
        assertTrue(invalid.isFile)
        assertFalse(journal.append(app.sessionId, DiagnosticCategory.GENERAL, DiagnosticKind.USER_MARKER, DiagnosticDetails()))
        assertTrue(journal.append(fresh.sessionId, DiagnosticCategory.GENERAL, DiagnosticKind.USER_MARKER, DiagnosticDetails()))
    }

    @Test fun failedRolloverCommitLeavesTheCurrentSessionWritable() {
        val journal = store()
        val previous = journal.current()
        assertTrue(folder.root.resolve("active-app.pending").mkdir())
        assertThrows(java.io.IOException::class.java) { journal.openNew() }
        assertEquals(previous.sessionId, journal.current().sessionId)
        assertTrue(journal.append(previous.sessionId, DiagnosticCategory.GENERAL, DiagnosticKind.USER_MARKER, DiagnosticDetails()))
        assertEquals(1, journal.history().size)
    }

    @Test fun deletingAnArchiveRequiresAnUnchangedPreviewAndCannotTouchCurrentOrProtectedEvidence() {
        val journal = store()
        val original = journal.current()
        val research = journal.begin(DiagnosticOrigin.RESEARCH, "research")
        val next = journal.openNew()
        assertNull(journal.previewArchiveDeletion(next.sessionId))
        assertNull(journal.previewArchiveDeletion(research.sessionId))
        val stale = checkNotNull(journal.previewArchiveDeletion(original.sessionId))
        val archive = checkNotNull(journal.read(original.sessionId))
        assertTrue(journal.clear(original.sessionId, setOf(DiagnosticCategory.GENERAL), archive.nextSeq))
        assertFalse(journal.deleteArchive(stale))
        assertTrue(journal.deleteArchive(checkNotNull(journal.previewArchiveDeletion(original.sessionId))))
        assertNull(journal.read(original.sessionId))
        assertEquals(next.sessionId, journal.current().sessionId)
        assertNotNull(journal.read(research.sessionId))
        assertTrue(journal.append(next.sessionId, DiagnosticCategory.EXCEPTION, DiagnosticKind.DEPENDENCY_UNAVAILABLE,
            DiagnosticDetails(reason = "CONTROLLED_FAILURE")))
        journal.openNew()
        assertNull(journal.previewArchiveDeletion(next.sessionId))
    }

    @Test fun committedRolloverRetiresTheOldWriterWhenArchiveWriteFails() {
        val first = store()
        val old = first.current()
        assertTrue(folder.root.resolve("${old.sessionId}.json.pending").mkdir())
        val next = first.openNew()
        assertEquals(next.sessionId, first.current().sessionId)
        assertFalse(first.append(old.sessionId, DiagnosticCategory.GENERAL, DiagnosticKind.USER_MARKER, DiagnosticDetails()))
        assertEquals(next.openedAt, first.read(old.sessionId)?.closedAt)
        val restarted = store(owner = "after-restart")
        val fresh = restarted.current()
        assertNotEquals(next.sessionId, fresh.sessionId)
        assertEquals(listOf(fresh.sessionId), restarted.history().filter { it.closedAt == null }.map { it.sessionId })
        assertEquals("ROLLOVER", restarted.read(old.sessionId)?.events?.last()?.details?.reason)
    }

    @Test fun sessionAtByteLimitRetainsTerminalCheckpointAndCloses() {
        val journal = store()
        val session = journal.begin(DiagnosticOrigin.RESEARCH, "research-run")
        val file = folder.root.resolve("${session.sessionId}.json")
        val limit = 2 * 1024 * 1024
        file.writeText(saturatedSession(session, limit))
        assertTrue(file.length() in (limit - 64)..limit)
        assertTrue(journal.append(session.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.CHECKPOINT,
            DiagnosticDetails(decision = "STOPPED", checkpointSaved = true, workerStopped = true)))
        val closed = checkNotNull(journal.close(session.sessionId, "STOPPED"))
        assertEquals(listOf(1, 2, 4, 5), closed.events.map(DiagnosticEvent::seq))
        assertEquals(1, closed.omittedEvents)
        assertEquals(1, closed.byteLimitOmissions)
        assertTrue(journal.recentForExport(1, limit.toLong()).writer.failures.isEmpty())
        assertEquals(listOf("PAUSED", "STOPPED"), closed.events.filter { it.kind == DiagnosticKind.CHECKPOINT }
            .map { it.details.decision })
        assertNotNull(journal.read(session.sessionId)?.closedAt)
        assertTrue(file.length() < limit)
    }

    @Test fun recordsHostJournalAndExportTimingsAtOrdinaryAndSaturatedSizes() {
        val output = File("build/r9-diagnostic-evidence").apply { mkdirs() }
        val directory = Files.createTempDirectory(output.toPath(), "journal-").toFile()
        try {
            val capture = DiagnosticSnapshot("none", null, false, false)
            val journal = DiagnosticSessions(directory, currentBuild, { now }, { ++now }, { capture })
            val session = journal.begin(DiagnosticOrigin.RESEARCH)
            val journalFile = directory.resolve("${session.sessionId}.json")
            val ordinary = journalFile.readText()
            val saturated = saturatedSession(session, 2 * 1024 * 1024)
            val samples = listOf("ordinary" to ordinary, "byte-limit" to saturated).associate { (condition, seed) ->
                condition to (0..7).mapNotNull { trial ->
                    journalFile.writeText(seed)
                    val startExport = System.nanoTime()
                    val packed = archive(journal.recentForExport(1, 3 * 1024 * 1024L).rows, emptyList())
                    val exportNs = System.nanoTime() - startExport
                    val startWrite = System.nanoTime()
                    assertTrue(journal.append(session.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.CHECKPOINT,
                        DiagnosticDetails(decision = "STOPPED", checkpointSaved = true)))
                    val writeNs = System.nanoTime() - startWrite
                    val saved = checkNotNull(journal.read(session.sessionId))
                    assertEquals(condition == "byte-limit", saved.byteLimitOmissions > 0)
                    if (trial == 0) null else mapOf("writeNs" to writeNs, "exportNs" to exportNs,
                        "remainingEvents" to saved.events.size, "archiveBytes" to packed.size)
                }
            }
            output.resolve("journal-overhead-host.json").writeText(benchmarkJson.toJson(mapOf(
                "scope" to "HOST_JVM_SYNTHETIC_JOURNAL", "warmupPerCondition" to 1,
                "fileSystem" to Files.getFileStore(directory.toPath()).type(), "samples" to samples)))
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun saturatedSession(session: DiagnosticSession, limit: Int): String {
        val priorCheckpoint = session.events.single().copy(eventId = "${session.sessionId}-2",
            seq = 2, kind = DiagnosticKind.CHECKPOINT, details = DiagnosticDetails(decision = "PAUSED"))
        val routine = priorCheckpoint.copy(eventId = "${session.sessionId}-3", seq = 3, kind = DiagnosticKind.BATCH)
        val padded = session.copy(events = session.events + listOf(priorCheckpoint, routine), nextSeq = 4)
        val base = benchmarkJson.toJson(padded)
        val payload = "x".repeat(limit - base.length - 32)
        return benchmarkJson.toJson(padded.copy(
            events = padded.events.dropLast(1) + routine.copy(details = routine.details.copy(exceptionData = payload))))
    }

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

    @Test fun archiveKeepsOlderBuildsSeparateFromUnattributedLegacyEvidence() {
        val original = store().current()
        val latestBuild = currentBuild.copy(versionCode = 1831)
        val replacement = store(latestBuild, "restarted")
        val latest = replacement.current()
        val bytes = ByteArrayOutputStream()
        val legacyMarker = "LEGACY_TEST_MARKER"
        FullDiagnostics.write(bytes, latestBuild, latest.startSnapshot, ResearchStatus(), replacement.history(),
            0, 1000, 100, 2048, 4096, safeLegacyJournal = legacyMarker)
        val files = unzip(bytes.toByteArray())
        val timeline = files.getValue("timeline.jsonl").decodeToString()
        val events = timeline.lineSequence().filter(String::isNotBlank).map { JsonParser.parseString(it).asJsonObject }
            .associate { it.getAsJsonObject("event").let { event ->
                event.get("eventId").asString to event.getAsJsonObject("build").get("versionCode").asInt
            } }
        assertEquals(1830, events.getValue("${original.sessionId}-1"))
        assertEquals(1831, events.getValue("${latest.sessionId}-1"))
        assertFalse(timeline.contains(legacyMarker))
        assertEquals("status=UNATTRIBUTED_HISTORICAL_BUFFER\n$legacyMarker",
            files.getValue("reliability/legacy-journal.txt").decodeToString())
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
        val sources = manifest.getAsJsonObject("sources")
        assertEquals(13, sources.size())
        assertEquals("nae/stop-evidence.json", sources.getAsJsonObject("researchStops").get("path").asString)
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

    @Test fun readableSessionSurvivesCorruptNewerJournalWithoutConsumingTheExportLimit() {
        val records = store()
        val actual = records.current()
        val corruptId = UUID.randomUUID().toString()
        val corrupt = folder.root.resolve("$corruptId.json")
        val contents = """{"schemaVersion":1,"sessionId":"$corruptId","events":null}"""
        corrupt.writeText(contents)
        assertTrue(corrupt.setLastModified(System.currentTimeMillis() + 10_000))
        assertNull(records.read(corruptId))
        assertEquals(listOf(actual), records.history())
        val window = records.recentForExport(1, folder.root.resolve("${actual.sessionId}.json").length())
        assertEquals(listOf(actual), window.rows)
        assertEquals(listOf(OmittedDiagnosticSession(corruptId, "UNREADABLE_OR_INVALID")), window.omitted)
        assertEquals(contents, corrupt.readText())
    }

    @Test fun journalRejectsADamagedSequenceWithoutOverwritingIt() {
        val records = store()
        val stored = records.current()
        val json = JsonParser.parseString(folder.root.resolve("${stored.sessionId}.json").readText()).asJsonObject
        json.getAsJsonArray("events").first().asJsonObject.addProperty("seq", 20)
        val file = folder.root.resolve("${stored.sessionId}.json")
        file.writeText(json.toString())
        assertNull(records.read(stored.sessionId))
        assertEquals(listOf(OmittedDiagnosticSession(stored.sessionId, "UNREADABLE_OR_INVALID")),
            records.recentForExport(1, 99999).omitted)
        assertEquals(json.toString(), file.readText())
    }

    @Test fun fullReportExplainsRetainedSequenceGapsAndUnreadableFiles() {
        val records = store()
        val session = records.current()
        assertTrue(records.append(session.sessionId, DiagnosticCategory.GENERAL, DiagnosticKind.USER_MARKER, DiagnosticDetails()))
        val oldArchive = archive(listOf(checkNotNull(records.read(session.sessionId))), emptyList())
        val oldRecord = "${session.sessionId}-2"
        assertTrue(unzip(oldArchive).getValue("timeline.jsonl").decodeToString().contains(oldRecord))
        assertTrue(records.clear(session.sessionId, setOf(DiagnosticCategory.GENERAL), 3))
        folder.root.resolve("${UUID.randomUUID()}.json").writeText("broken")
        val selected = records.recentForExport(12, 100000)
        val bytes = ByteArrayOutputStream()
        FullDiagnostics.write(bytes, currentBuild, session.startSnapshot, ResearchStatus(), selected.rows,
            selected.omitted.size, 1000, 100, 2048, 4096, omittedDetails = selected.omitted, journalStatus = selected.storeStatus)
        val entries = unzip(bytes.toByteArray())
        val coverage = JsonParser.parseString(entries.getValue("reliability/journal-coverage.json").decodeToString()).asJsonObject
        assertEquals("READABLE", coverage.get("storeStatus").asString)
        assertEquals(1, coverage.getAsJsonObject("omittedByReason").get("UNREADABLE_OR_INVALID").asInt)
        val item = coverage.getAsJsonArray("sessions").single().asJsonObject
        assertEquals(1, item.get("missingSequenceSlots").asInt)
        assertEquals(1, item.get("userClearsInRetainedEvents").asInt)
        assertEquals(0, item.get("unattributedSequenceSlots").asInt)
        assertFalse(entries.getValue("timeline.jsonl").decodeToString().contains(oldRecord))
        assertTrue(unzip(oldArchive).getValue("timeline.jsonl").decodeToString().contains(oldRecord))
        assertTrue(DiagnosticArchiveBaseline.read(oldArchive.inputStream()).reportId.isNotBlank())
        assertTrue(DiagnosticArchiveBaseline.read(bytes.toByteArray().inputStream()).reportId.isNotBlank())
    }

    @Test fun unavailableJournalDoesNotPreventAFullDiagnosticReport() {
        val blockedPath = folder.newFile()
        val snapshot = DiagnosticSnapshot("wifi", "VPN", false, false)
        val records = DiagnosticSessions(blockedPath, currentBuild, { now }, { ++now }, { snapshot })
        assertTrue(runCatching { records.begin(DiagnosticOrigin.RESEARCH, "failed-write") }.isFailure)
        val window = records.recentForExport(12, 100000)
        assertEquals("UNREADABLE", window.storeStatus)
        assertEquals(mapOf("DIRECTORY_UNAVAILABLE" to 1L), window.writer.failures)
        assertTrue(window.rows.isEmpty())
        val bytes = ByteArrayOutputStream()
        FullDiagnostics.write(bytes, currentBuild, snapshot, ResearchStatus(), window.rows,
            window.omitted.size, 1000, 100, 2048, 4096, journalStatus = window.storeStatus, writer = window.writer)
        val files = unzip(bytes.toByteArray())
        assertTrue(files.getValue("timeline.jsonl").isEmpty())
        assertTrue("device.json" in files && "nae/snapshot.json" in files)
        val coverage = JsonParser.parseString(files.getValue("reliability/journal-coverage.json").decodeToString()).asJsonObject
        assertEquals("UNREADABLE", coverage.get("storeStatus").asString)
        assertEquals(0, coverage.get("readableSessions").asInt)
        assertEquals(1, coverage.getAsJsonObject("writer").getAsJsonObject("writeFailuresByReason")
            .get("DIRECTORY_UNAVAILABLE").asInt)
    }

    private fun testCrash(): CrashCapsule {
        val id = UUID.randomUUID().toString()
        return CrashCapsule(1, id, currentBuild, id, 42, "APP", 100, 10, true,
            listOf(EntryBreadcrumb(id, ResearchEntry.REPORT, EntryMilestone.REPORT_BIND, 7)),
            IllegalStateException("The specified child already has a parent").crashTrace())
    }

    @Test fun checkpointDiagnosticCodeDropsUnstructuredAndOversizedReasons() {
        assertNull(checkpointDiagnosticCode(null))
        assertNull(checkpointDiagnosticCode("unstructured exception text"))
        assertNull(checkpointDiagnosticCode("A".repeat(65)))
        assertNull(checkpointDiagnosticCode("CODE" + '\n'))
        assertEquals("TEST_CAPTURED_FAILURE", checkpointDiagnosticCode("TEST_CAPTURED_FAILURE"))
    }

    @Test fun analysisSeparatesOutcomeFromProgressAndExplicitReason() {
        val runId = UUID.randomUUID().toString()
        val journal = store()
        val session = journal.begin(DiagnosticOrigin.RESEARCH, runId)
        fun files() = unzip(archive(listOf(checkNotNull(journal.read(session.sessionId))), emptyList()))
        fun summary() = files().getValue("ANALYSIS.md").decodeToString()
        fun snapshot() = JsonParser.parseString(files().getValue("nae/snapshot.json").decodeToString())
            .asJsonObject.getAsJsonObject("lastTerminalInSelectedSessions")
        fun checkpoint(outcome: String, saved: Boolean, reason: String? = null) {
            assertTrue(journal.append(session.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.CHECKPOINT,
                DiagnosticDetails(runId = runId, decision = outcome, checkpointSaved = saved, reason = reason)))
        }

        assertTrue(summary().contains("Run outcome: no checkpoint recorded"))
        checkpoint("COMPLETED", true)
        val completed = summary()
        assertTrue(completed.contains("Run outcome at last checkpoint: COMPLETED."))
        assertTrue(completed.contains("Progress at last checkpoint: saved."))

        assertTrue(journal.append(session.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.TERMINAL,
            DiagnosticDetails(runId = runId, reason = "UNRELATED_ATTEMPT_FAILURE")))
        checkpoint("INFRASTRUCTURE", true)
        val unknown = summary()
        assertTrue(unknown.contains("Run outcome at last checkpoint: INFRASTRUCTURE."))
        assertTrue(unknown.contains("Root cause: unknown."))
        assertFalse(unknown.contains("UNRELATED_ATTEMPT_FAILURE"))
        assertTrue(snapshot().get("recordedReason").isJsonNull)

        checkpoint("INFRASTRUCTURE", false, "TEST_RECORDED_FAILURE")
        val recorded = summary()
        assertEquals("TEST_RECORDED_FAILURE", snapshot().get("recordedReason").asString)
        assertFalse(snapshot().get("checkpointSaved").asBoolean)
        assertTrue(recorded.contains("Progress at last checkpoint: not saved."))
        assertTrue(recorded.contains("Reason recorded at last checkpoint: TEST_RECORDED_FAILURE. Root cause not inferred."))

        checkpoint("INFRASTRUCTURE", true, "unstructured test text")
        assertFalse(summary().contains("unstructured test text"))
        assertTrue(snapshot().get("recordedReason").isJsonNull)
        assertTrue(summary().contains("Root cause: unknown."))
    }

    @Test fun faultMetadataSurvivesOnlyAnUnchangedFailureIdentity() {
        val issue = io.github.romanvht.byedpi.lab.ResearchTransportIssue(
            io.github.romanvht.byedpi.lab.ResearchPathStage.DESTINATION_HTTP, "LOCAL_CONTROL_FAILED",
            1, 1, 1, retryable = false)
        val local = DiagnosticLocalControl("REQUEST_MISMATCH", false, 231, null, null, 0, false)
        val fault = io.github.romanvht.byedpi.lab.ResearchBatchFault(issue, local)
        assertEquals(local, fault.withIssue(issue.copy(completed = 2)).diagnosticLocalControl)
        assertEquals(null, fault.withIssue(issue.copy(reason = "UNRELATED")).diagnosticLocalControl)
        assertEquals(null, fault.withIssue(issue.copy(
            stage = io.github.romanvht.byedpi.lab.ResearchPathStage.CLEANUP)).diagnosticLocalControl)
    }

    @Test fun archiveKeepsOnlySelectedStandardControlAndBothBoundedAttempts() {
        val journal = store()
        val runId = UUID.randomUUID().toString()
        val session = journal.begin(DiagnosticOrigin.RESEARCH, runId)
        val initial = DiagnosticControlAttempt("CONTEXT",
            io.github.romanvht.byedpi.lab.DirectControlStep.DNS_LOOKUP, 4003L, 4000,
            "TIMEOUT", "PROBE_DEADLINE", null, 0, null)
        val retry = initial.copy(lastDirectStep = io.github.romanvht.byedpi.lab.DirectControlStep.TCP_CONNECT,
            elapsedMs = 492L, deadlineMs = 491)
        val exact = DiagnosticStandardControl("AFTER", "DIRECT", "ANDROID", "VALIDATION", initial, retry)
        assertTrue(journal.append(session.sessionId, DiagnosticCategory.NETWORK, DiagnosticKind.PREFLIGHT,
            DiagnosticDetails(runId = runId, standardControl = exact.copy(endpoint = "OLDER_ATTEMPT"))))
        fun export(control: DiagnosticStandardControl?): Pair<com.google.gson.JsonElement, String> {
            assertTrue(journal.append(session.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.CHECKPOINT,
                DiagnosticDetails(runId = runId, decision = "INFRASTRUCTURE",
                    stage = "CAUGHT_EXCEPTION", exceptionType = "ResearchBatchFault",
                    reason = "STANDARD_CONTROL_AFTER_DIRECT_ANDROID_PROBE_DEADLINE", standardControl = control)))
            val files = unzip(archive(listOf(checkNotNull(journal.read(session.sessionId))), emptyList()))
            val snapshot = JsonParser.parseString(files.getValue("nae/snapshot.json").decodeToString())
                .asJsonObject.getAsJsonObject("lastTerminalInSelectedSessions")
            return snapshot.get("finalStandardControl") to files.getValue("ANALYSIS.md").decodeToString()
        }
        val (missing, missingSummary) = export(null)
        assertTrue(missing.isJsonNull)
        assertTrue(missingSummary.contains("not recorded at the checkpoint"))
        val (record, summary) = export(exact)
        assertEquals("ANDROID", record.asJsonObject.get("endpoint").asString)
        assertEquals("DNS_LOOKUP", record.asJsonObject.getAsJsonObject("initial").get("lastDirectStep").asString)
        assertEquals(491, record.asJsonObject.getAsJsonObject("retry").get("deadlineMs").asInt)
        assertTrue(summary.contains("last direct step TCP_CONNECT, 492 / 491 ms"))
        assertFalse(summary.contains("OLDER_ATTEMPT"))
    }

    @Test fun archiveProjectsOnlyTheLocalControlFromTheFinalCheckpoint() {
        val runId = UUID.randomUUID().toString()
        val journal = store()
        val session = journal.begin(DiagnosticOrigin.RESEARCH, runId)
        val earlier = DiagnosticLocalControl("INCOMPLETE_REQUEST", false, 42, null, null, 0, true)
        val final = DiagnosticLocalControl("REQUEST_MISMATCH", false, 231, null, null, 0, false,
            requestShape = "TARGET_MISMATCH",
            mismatchWitness = io.github.romanvht.byedpi.lab.LocalControlWitnessEvidence.EXACT,
            mismatchTarget = io.github.romanvht.byedpi.lab.LocalControlTargetEvidence.DIFFERENT_CANONICAL_TOKEN)
        fun export(reason: String, local: DiagnosticLocalControl?): Map<String, ByteArray> {
            assertTrue(journal.append(session.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.CHECKPOINT,
                DiagnosticDetails(runId = runId, decision = "INFRASTRUCTURE", reason = reason, localControl = local)))
            return unzip(archive(listOf(checkNotNull(journal.read(session.sessionId))), emptyList()))
        }
        fun finalControl(files: Map<String, ByteArray>) =
            JsonParser.parseString(files.getValue("nae/snapshot.json").decodeToString()).asJsonObject
                .getAsJsonObject("lastTerminalInSelectedSessions").get("finalLocalControl")
        assertTrue(journal.append(session.sessionId, DiagnosticCategory.NETWORK, DiagnosticKind.PREFLIGHT,
            DiagnosticDetails(runId = runId, reason = "IO_ERROR", localControl = earlier)))
        val missing = export("LOCAL_CONTROL_FAILED", null)
        assertTrue(finalControl(missing).isJsonNull)
        assertFalse(missing.getValue("ANALYSIS.md").decodeToString().contains("Final local control:"))
        val files = export("LOCAL_CONTROL_FAILED", final)
        assertEquals(231, finalControl(files).asJsonObject.get("endpointRxBytes").asInt)
        assertEquals("TARGET_MISMATCH", finalControl(files).asJsonObject.get("requestShape").asString)
        assertEquals("EXACT", finalControl(files).asJsonObject.get("mismatchWitness").asString)
        assertEquals("DIFFERENT_CANONICAL_TOKEN", finalControl(files).asJsonObject.get("mismatchTarget").asString)
        val summary = files.getValue("ANALYSIS.md").decodeToString()
        assertTrue(summary.contains("Final local control: REQUEST_MISMATCH; request shape TARGET_MISMATCH"))
        assertFalse(summary.contains("INCOMPLETE_REQUEST"))
        val startLine = final.copy(requestShape = "OTHER_TARGET_METHOD_VERSION",
            mismatchWitness = null, mismatchTarget = null,
            writtenStartLine = io.github.romanvht.byedpi.lab.LocalControlStartLine.EXACT,
            receivedStartLine = io.github.romanvht.byedpi.lab.LocalControlStartLine.HTTP_VERSION_ONLY)
        val lineFiles = export("LOCAL_CONTROL_FAILED", startLine)
        val line = finalControl(lineFiles).asJsonObject
        assertEquals("EXACT", line.get("writtenStartLine").asString)
        assertEquals("HTTP_VERSION_ONLY", line.get("receivedStartLine").asString)
        assertTrue(lineFiles.getValue("ANALYSIS.md").decodeToString().contains(
            "Loopback start line: write returned EXACT; receiver HTTP_VERSION_ONLY."))
        val withoutWriter = finalControl(export("LOCAL_CONTROL_FAILED",
            startLine.copy(writtenStartLine = null))).asJsonObject
        assertTrue(withoutWriter.get("writtenStartLine").isJsonNull)
        assertEquals("HTTP_VERSION_ONLY", withoutWriter.get("receivedStartLine").asString)
        val template = final.copy(
            endpointRxBytes = 43,
            mismatchWitness = io.github.romanvht.byedpi.lab.LocalControlWitnessEvidence.ABSENT,
            mismatchTarget = io.github.romanvht.byedpi.lab.LocalControlTargetEvidence.NO_DIFFERENT_CANONICAL_TOKEN,
            writtenStartLine = io.github.romanvht.byedpi.lab.LocalControlStartLine.EXACT,
            builtinTemplate = io.github.romanvht.byedpi.lab.LocalControlTemplateEvidence.BUILTIN_HTTP_MATCH,
            readOrder = io.github.romanvht.byedpi.lab.LocalControlReadOrder.BEFORE_WRITE_START_MARK)
        val templateFiles = export("LOCAL_CONTROL_FAILED", template)
        val templateJson = finalControl(templateFiles).asJsonObject
        assertEquals("BUILTIN_HTTP_MATCH", templateJson.get("builtinTemplate").asString)
        assertEquals("EXACT", templateJson.get("writtenStartLine").asString)
        assertTrue(templateJson.get("receivedStartLine").isJsonNull)
        assertEquals("BEFORE_WRITE_START_MARK", templateJson.get("readOrder").asString)
        assertTrue(line.get("readOrder").isJsonNull)
        assertTrue(templateFiles.getValue("ANALYSIS.md").decodeToString().contains(
            "Loopback complete-read order: BEFORE_WRITE_START_MARK. This does not identify a socket or sender."))
        assertFalse(templateJson.has("completeReadNs"))
        assertFalse(templateJson.has("writeStartedNs"))
        assertFalse(templateJson.has("writeReturnedNs"))
        assertTrue(templateFiles.getValue("ANALYSIS.md").decodeToString().contains(
            "Rejected loopback native sample: BUILTIN_HTTP_MATCH; write returned EXACT. Origin not inferred."))
        assertTrue(finalControl(export("SOCKS_BATCH", final)).isJsonNull)
        assertTrue(finalControl(export("LOCAL_CONTROL_FAILED", final.copy(matched = true))).isJsonNull)
    }

    @Test fun stopEvidenceSeparatesMissingEndFromKnownOutcome() {
        val journal = store()
        val runId = UUID.randomUUID().toString()
        val first = journal.begin(DiagnosticOrigin.RESEARCH, runId, ownerPid = 712)
        val second = journal.begin(DiagnosticOrigin.RESEARCH, runId)
        journal.append(first.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.CHECKPOINT,
            DiagnosticDetails(runId = runId, decision = "INFRASTRUCTURE", reason = "OLD_FAULT"))
        journal.close(first.sessionId)
        journal.append(second.sessionId, DiagnosticCategory.PERFORMANCE, DiagnosticKind.RUN_STATE,
            DiagnosticDetails(runId = runId, stage = "FINALIZATION", decision = "RUNNER_SCOPE_EXIT_REQUESTED"))
        journal.append(second.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.CHECKPOINT,
            DiagnosticDetails(runId = UUID.randomUUID().toString(), decision = "INFRASTRUCTURE", reason = "FOREIGN"))
        val files = unzip(archive(listOf(first, second).map { checkNotNull(journal.read(it.sessionId)) }, emptyList()))
        val report = files.getValue("nae/stop-evidence.json").decodeToString()
        val rows = JsonParser.parseString(report).asJsonObject.getAsJsonArray("journals")
            .associate { it.asJsonObject.get("sessionId").asString to it.asJsonObject }
        val closed = rows.getValue(first.sessionId)
        val absent = rows.getValue(second.sessionId)
        assertEquals(712, closed.get("ownerPid").asInt)
        assertEquals("CLOSED_WITH_RECORDED_CHECKPOINT", closed.get("boundaryStatus").asString)
        assertEquals("NO_RECORDED_END", absent.get("boundaryStatus").asString)
        assertTrue(absent.get("checkpoint").isJsonNull)
        assertEquals("RUNNER_SCOPE_EXIT_REQUESTED", absent.getAsJsonObject("lastObservedFinalizationStep").get("step").asString)
        assertFalse(report.contains("FOREIGN"))
    }

    @Test fun archiveDistinguishesOutcomeSourceFromRootCause() {
        val runId = UUID.randomUUID().toString()
        val journal = store()
        val session = journal.begin(DiagnosticOrigin.RESEARCH, runId)
        for (source in CheckpointOutcomeSource.entries) {
            assertTrue(journal.append(session.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.CHECKPOINT,
                DiagnosticDetails(runId = runId, decision = "INFRASTRUCTURE", stage = source.name)))
            val files = unzip(archive(listOf(checkNotNull(journal.read(session.sessionId))), emptyList()))
            val snapshot = JsonParser.parseString(files.getValue("nae/snapshot.json").decodeToString())
                .asJsonObject.getAsJsonObject("lastTerminalInSelectedSessions")
            assertEquals(source.name, snapshot.get("outcomeSource").asString)
            assertTrue(snapshot.get("recordedReason").isJsonNull)
            val summary = files.getValue("ANALYSIS.md").decodeToString()
            assertTrue(summary.contains("Outcome source: ${source.name} (not a root cause)."))
            assertTrue(summary.contains("Root cause: unknown."))
        }
    }

    @Test fun archiveKeepsOnlyFinalFaultCountersAndDistinguishesMissingFromZeroReplies() {
        val runId = UUID.randomUUID().toString()
        val journal = store()
        val session = journal.begin(DiagnosticOrigin.RESEARCH, runId)
        fun archiveFiles() = unzip(archive(listOf(checkNotNull(journal.read(session.sessionId))), emptyList()))
        fun snapshot(files: Map<String, ByteArray>) =
            JsonParser.parseString(files.getValue("nae/snapshot.json").decodeToString()).asJsonObject
                .getAsJsonObject("lastTerminalInSelectedSessions")
        assertTrue(journal.append(session.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.TERMINAL,
            DiagnosticDetails(runId = runId, faultPlanned = 9, faultCompleted = 9, faultInvalid = 9)))
        assertTrue(journal.append(session.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.CHECKPOINT,
            DiagnosticDetails(runId = runId, decision = "INFRASTRUCTURE", stage = CheckpointOutcomeSource.CAUGHT_EXCEPTION.name)))
        assertTrue(snapshot(archiveFiles()).get("finalBatch").isJsonNull)
        for (replies in listOf(null, emptyMap(), mapOf(1 to 2))) {
            assertTrue(journal.append(session.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.CHECKPOINT,
                DiagnosticDetails(runId = runId, decision = "INFRASTRUCTURE",
                    stage = CheckpointOutcomeSource.CAUGHT_EXCEPTION.name, reason = "TEST_FAILURE",
                    faultPlanned = 7, faultCompleted = 5, faultInvalid = 3,
                    stageCounts = mapOf("CONTEXT" to 3), replyCodes = replies)))
            val files = archiveFiles()
            val batch = snapshot(files).getAsJsonObject("finalBatch")
            assertEquals(7, batch.get("planned").asInt)
            assertEquals(5, batch.get("completed").asInt)
            assertEquals(3, batch.get("invalid").asInt)
            assertEquals(3, batch.getAsJsonObject("stageCounts").get("CONTEXT").asInt)
            val actual = batch.get("protocolReplyCount")
            if (replies == null) assertTrue(actual.isJsonNull) else assertEquals(replies.values.sum(), actual.asInt)
            assertTrue(files.getValue("ANALYSIS.md").decodeToString().contains("Final failed batch: 3 invalid / 5 completed"))
        }
    }

    @Test fun archiveSummarizesOnlyVisibleEarlierRejectedRowsFromCheckpointSession() {
        val runId = UUID.randomUUID().toString()
        val journal = store()
        val older = journal.begin(DiagnosticOrigin.RESEARCH, runId)
        val session = journal.begin(DiagnosticOrigin.RESEARCH, runId)
        fun record(id: String, reason: String, vararg labels: String?) {
            assertTrue(journal.append(id, DiagnosticCategory.ENGINE, DiagnosticKind.TERMINAL,
                DiagnosticDetails(runId = runId, decision = "ATTEMPT_REJECTED", reason = reason,
                    probes = labels.map { label -> DiagnosticProbe(UUID.randomUUID().toString(),
                        null, null, null, null, "INVALID", transportDetail = label) })))
        }
        record(older.sessionId, "TEST_FAILURE", "PROBE_DEADLINE")
        record(session.sessionId, "OTHER_FAILURE", "PROBE_DEADLINE")
        record(session.sessionId, "TEST_FAILURE", "PROBE_DEADLINE", "PROBE_DEADLINE",
            "UNEXPECTED_EOF", "IO_ERROR", null, "FUTURE_LABEL")
        assertTrue(journal.append(session.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.CHECKPOINT,
            DiagnosticDetails(runId = runId, decision = "INFRASTRUCTURE",
                stage = CheckpointOutcomeSource.CAUGHT_EXCEPTION.name, reason = "TEST_FAILURE",
                faultPlanned = 1, faultCompleted = 1, faultInvalid = 1)))
        record(session.sessionId, "TEST_FAILURE", "SOCKET_TIMEOUT")
        val sessions = listOf(checkNotNull(journal.read(older.sessionId)),
            checkNotNull(journal.read(session.sessionId)))
        val full = archive(sessions, emptyList())
        val files = unzip(full)
        fun checkpointOf(entries: Map<String, ByteArray>) =
            JsonParser.parseString(entries.getValue("nae/snapshot.json").decodeToString())
                .asJsonObject.getAsJsonObject("lastTerminalInSelectedSessions")
        val checkpoint = checkpointOf(files)
        assertEquals(1, checkpoint.getAsJsonObject("finalBatch").get("invalid").asInt)
        val details = checkpoint.getAsJsonObject("precedingRejectedProbeDetails")
        assertEquals(mapOf("PROBE_DEADLINE" to 2, "UNEXPECTED_EOF" to 1,
            "IO_ERROR" to 1, "NOT_RECORDED" to 1, "OTHER" to 1), details.entrySet()
            .associate { it.key to it.value.asInt })
        assertTrue(files.getValue("ANALYSIS.md").decodeToString().contains("context only"))
        val baseline = DiagnosticArchiveBaseline.read(full.inputStream())
        val diffFiles = unzip(archive(sessions, emptyList(), baseline))
        assertTrue(checkpointOf(diffFiles).get("precedingRejectedProbeDetails").isJsonNull)
        assertTrue(!diffFiles.getValue("ANALYSIS.md").decodeToString().contains("context only"))
    }

    @Test fun archiveKeepsOnlyObservedSchedulerMarksWithAndroidClockAnchor() {
        var clock = 420000L
        var tid = 671
        val trace = ResearchSocketTrace({ clock }, schedulerProcessId = 612, schedulerThreadId = { tid })
        trace.deadlineScheduled(false, 10)
        trace.deadlineScheduled(true, 110)
        clock += 50
        trace.deadlineCallbackEntered(false, false)
        trace.deadlineCancelled(true, true)
        trace.publish()
        tid = 672
        clock += 70
        trace.deadlineCallbackEntered(true, true)
        val unanchored = ResearchSocketTrace({ clock })
        unanchored.deadlineScheduled(false, 10)
        unanchored.deadlineCallbackEntered(false, false)
        unanchored.publish()

        val journal = store()
        val session = journal.begin(DiagnosticOrigin.RESEARCH)
        val probes = listOf(trace, unanchored).map {
            DiagnosticProbe(UUID.randomUUID().toString(), "CONTEXT", null, 50L,
                null, "INVALID", transportDetail = "PROBE_EXECUTION_DEADLINE_OVERRUN", executionTiming = it.resumed())
        }
        assertTrue(journal.append(session.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.TERMINAL,
            DiagnosticDetails(probes = probes)))
        val saved = checkNotNull(journal.read(session.sessionId))
        val row = unzip(archive(listOf(saved), emptyList())).getValue("timeline.jsonl")
            .decodeToString().lineSequence().filter { it.isNotBlank() }
            .map { JsonParser.parseString(it).asJsonObject.getAsJsonObject("event") }
            .single { it.get("kind").asString == "TERMINAL" }
        val timing = row.getAsJsonObject("details").getAsJsonArray("probes")
            .map { it.asJsonObject.getAsJsonObject("executionTiming") }
        val anchor = timing[0].getAsJsonObject("schedulerAnchor")
        assertEquals(420000L, anchor.get("probeStartElapsedRealtimeMs").asLong)
        assertEquals(612, anchor.get("processId").asInt)
        val primary = timing[0].getAsJsonObject("primaryDeadline")
        assertEquals(50L, primary.get("callbackAtMs").asLong)
        assertEquals(671, primary.get("callbackThreadId").asInt)
        val backup = timing[0].getAsJsonObject("backupDeadline")
        assertTrue(backup.get("cancelAccepted").asBoolean)
        assertTrue(backup.get("callbackThreadId")?.isJsonNull != false)
        assertTrue(backup.get("callbackAtMs")?.isJsonNull != false)
        assertTrue(timing[1].get("schedulerAnchor")?.isJsonNull != false)
        assertTrue(timing[1].getAsJsonObject("primaryDeadline").get("callbackThreadId")?.isJsonNull != false)
    }

    @Test fun archiveUsesJournalSequenceWhenWallClockMovesBackWithinSession() {
        val runId = UUID.randomUUID().toString()
        val journal = store()
        val opened = journal.begin(DiagnosticOrigin.RESEARCH, runId)
        fun finish(reason: String, saved: Boolean) {
            assertTrue(journal.append(opened.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.CHECKPOINT,
                DiagnosticDetails(runId = runId, decision = "INFRASTRUCTURE", reason = reason,
                    checkpointSaved = saved, stage = CheckpointOutcomeSource.CAUGHT_EXCEPTION.name)))
        }
        finish("OLD_DIAGNOSTIC", false)
        finish("NEW_DIAGNOSTIC", true)
        val session = checkNotNull(journal.read(opened.sessionId))
        val earlier = session.events.first { it.kind == DiagnosticKind.CHECKPOINT }
        val later = session.events.last { it.kind == DiagnosticKind.CHECKPOINT }
        assertTrue(later.seq > earlier.seq)
        val shifted = session.copy(events = session.events.map {
            when (it.seq) {
                earlier.seq -> it.copy(timestampUtc = "2026-01-01T10:01:00.000Z")
                later.seq -> it.copy(timestampUtc = "2026-01-01T10:00:00.000Z")
                else -> it
            }
        })
        val files = unzip(archive(listOf(shifted), emptyList()))
        val checkpoint = JsonParser.parseString(files.getValue("nae/snapshot.json").decodeToString())
            .asJsonObject.getAsJsonObject("lastTerminalInSelectedSessions")
        assertEquals(later.eventId, checkpoint.get("eventId").asString)
        assertEquals("NEW_DIAGNOSTIC", checkpoint.get("recordedReason").asString)
        assertTrue(checkpoint.get("checkpointSaved").asBoolean)
        assertTrue(files.getValue("ANALYSIS.md").decodeToString().contains("Progress at last checkpoint: saved."))
    }

    @Test fun archiveUsesCaughtCheckpointExceptionAndNeverItsPrivateMessage() {
        val runId = UUID.randomUUID().toString()
        val journal = store()
        val opened = journal.begin(DiagnosticOrigin.RESEARCH, runId)
        val type = IllegalStateException::class.java.simpleName
        val error = IllegalStateException("private payload").apply {
            stackTrace = arrayOf(StackTraceElement("external.Class", "outside", "Unknown.kt", 11),
                StackTraceElement("io.github.romanvht.byedpi.lab.ReportFixture", "recordFailure", "Fixture.kt", 21))
        }
        assertTrue(journal.append(opened.sessionId, DiagnosticCategory.EXCEPTION, DiagnosticKind.TERMINAL,
            DiagnosticDetails(runId = runId, exceptionType = "UnrelatedException")))
        assertTrue(journal.append(opened.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.CHECKPOINT,
            DiagnosticDetails(runId = runId, decision = "INFRASTRUCTURE",
                stage = CheckpointOutcomeSource.CAUGHT_EXCEPTION.name, reason = "TEST_FAILURE",
                faultPlanned = 1, faultStage = "CONTEXT", boundaryElapsedMs = 81,
                exceptionType = type, causes = error.diagnosticCauses())))
        fun files() = unzip(archive(listOf(checkNotNull(journal.read(opened.sessionId))), emptyList()))
        fun snapshot(entries: Map<String, ByteArray>) =
            JsonParser.parseString(entries.getValue("nae/snapshot.json").decodeToString())
                .asJsonObject.getAsJsonObject("lastTerminalInSelectedSessions")
        val archived = files()
        val caught = snapshot(archived).getAsJsonObject("caughtException")
        assertEquals(type, caught.get("type").asString)
        assertEquals(81, caught.get("caughtRunElapsedMs").asInt)
        assertEquals("io.github.romanvht.byedpi.lab.ReportFixture.recordFailure",
            caught.getAsJsonObject("firstAppFrame").get("symbol").asString)
        assertEquals("CONTEXT", snapshot(archived).getAsJsonObject("finalBatch").get("recordedStage").asString)
        val summary = archived.getValue("ANALYSIS.md").decodeToString()
        assertTrue(summary.contains("Exception caught at 81 ms"))
        assertTrue(summary.contains("Final fault stage: CONTEXT."))
        assertFalse(summary.contains("UnrelatedException"))
        assertFalse(archived.getValue("timeline.jsonl").decodeToString().contains("private payload"))
        assertTrue(journal.append(opened.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.CHECKPOINT,
            DiagnosticDetails(runId = runId, decision = "INFRASTRUCTURE",
                stage = CheckpointOutcomeSource.REPORTED_OUTCOME.name)))
        assertTrue(snapshot(files()).get("caughtException").isJsonNull)
    }

    private fun stopZip(final: DiagnosticDetails?, earlier: DiagnosticDetails? = null,
                        foreign: Boolean = false, simulateOmission: Boolean = false): com.google.gson.JsonObject {
        val journal = store()
        val runId = UUID.randomUUID().toString()
        val id = journal.begin(DiagnosticOrigin.RESEARCH, runId).sessionId
        if (earlier != null) assertTrue(journal.append(id, DiagnosticCategory.NETWORK, DiagnosticKind.PREFLIGHT,
            earlier.copy(runId = runId, attemptId = "PREVIOUS_ATTEMPT")))
        if (final != null) assertTrue(journal.append(id, DiagnosticCategory.ENGINE, DiagnosticKind.CHECKPOINT,
            final.copy(runId = if (foreign) UUID.randomUUID().toString() else runId)))
        if (final != null && !foreign) journal.close(id)
        val source = checkNotNull(journal.read(id))
        val selected = if (simulateOmission) source.copy(omittedEvents = 1) else source
        val files = unzip(archive(listOf(selected), emptyList()))
        val report = JsonParser.parseString(files.getValue("nae/stop-evidence.json").decodeToString())
            .asJsonObject.getAsJsonObject("stopAnalysis")
        val text = files.getValue("ANALYSIS.md").decodeToString()
        assertTrue(text.contains("## Latest exported research journal"))
        val journalPath = "timeline.jsonl"
        val bytes = files.getValue(journalPath)
        val record = files.getValue("SHA256SUMS.txt").decodeToString().lineSequence()
            .single { it.endsWith("  $journalPath") }
        val published = record.substringBefore("  ")
        assertEquals(published, bytes.benchmarkHash())
        val changed = bytes.copyOf()
        changed[0] = (changed[0].toInt() xor 1).toByte()
        assertFalse(published == changed.benchmarkHash())
        assertFalse(report.toString().contains(runId))
        assertFalse(report.toString().contains("PREVIOUS_ATTEMPT"))
        assertEquals("UNKNOWN", report.get("rootCause").asString)
        for ((key, value) in report.entrySet()) {
            if (value.isJsonPrimitive) assertTrue("Missing $key", text.contains("$key=" + value.asString))
        }
        return report
    }

    @Test fun stopZipSeparatesJournalCoverageFromMeasurementQuality() {
        val final = DiagnosticDetails(decision = "TIME")
        val complete = stopZip(final)
        val partial = stopZip(final, simulateOmission = true)
        assertEquals("COMPLETE", complete.get("journalCoverage").asString)
        assertEquals("PARTIAL", partial.get("journalCoverage").asString)
        for (report in listOf(complete, partial)) {
            assertEquals("NOT_ASSESSED", report.get("measurementQuality").asString)
            assertEquals("INCLUDED_NOT_INDEPENDENTLY_VERIFIED", report.get("exportChecksum").asString)
        }
    }

    @Test fun stopZipLocalTemplateIsNotSenderEvidence() {
        val local = DiagnosticLocalControl("REQUEST_MISMATCH", false, 43, null, null, 0, false,
            requestShape = "TARGET_MISMATCH",
            mismatchWitness = io.github.romanvht.byedpi.lab.LocalControlWitnessEvidence.ABSENT,
            builtinTemplate = io.github.romanvht.byedpi.lab.LocalControlTemplateEvidence.BUILTIN_HTTP_MATCH)
        val report = stopZip(DiagnosticDetails(decision = "INFRASTRUCTURE", reason = "LOCAL_CONTROL_FAILED",
            stage = "CAUGHT_EXCEPTION", localControl = local, completed = 203))
        assertEquals("LOCAL_REQUEST_REJECTED", report["confirmedDecisionCause"].asString)
        assertEquals("BUILTIN_HTTP_MATCH", report["template"].asString)
        assertEquals("ABSENT", report["witness"].asString)
        assertTrue(report["missing"].toString().contains("SENDER_TO_RECEIVER_CORRELATION"))
    }

    @Test fun stopZipClosingWorkerDeadlineDistinguishesAbsentBytes() {
        val timing = io.github.romanvht.byedpi.lab.ResearchSocketTiming(primaryDeadline =
            io.github.romanvht.byedpi.lab.ResearchDeadlineScheduleTiming(0L, 4000L, 4001L, 4001L))
        val sample = DiagnosticControlAttempt("DESTINATION_HTTP", null, 4003L, 4000,
            "TIMEOUT", "PROBE_DEADLINE", null, 0, timing)
        for (path in listOf("WORKER", "DIRECT")) {
            val control = DiagnosticStandardControl("AFTER", path, "PRIVATE_ENDPOINT", "VALIDATION", sample,
                retry = if (path == "DIRECT") sample.copy(receivedBytes = null, timing = null) else null)
            val result = stopZip(DiagnosticDetails(decision = "INFRASTRUCTURE", stage = "CAUGHT_EXCEPTION",
                exceptionType = "ResearchBatchFault", standardControl = control, completed = 4118, checkpointSaved = true))
            assertEquals("CONTROL_DEADLINE", result["confirmedDecisionCause"].asString)
            assertEquals("AFTER", result["boundary"].asString)
            assertEquals(path, result["path"].asString)
            assertEquals(4118, result["completed"].asInt)
            assertTrue(result["saved"].asBoolean)
            assertFalse(result.toString().contains("PRIVATE_ENDPOINT"))
            assertEquals(if (path == "DIRECT") "UNKNOWN" else "NO_STATUS_ZERO_BYTES", result["response"].asString)
            assertEquals(if (path == "DIRECT") "UNKNOWN" else "PRIMARY_WITHIN_10_MS", result["timer"].asString)
        }
    }

    @Test fun stopZipDoesNotBorrowAnEarlierControl() {
        val prior = DiagnosticDetails(localControl = DiagnosticLocalControl("REQUEST_MISMATCH", false,
            43, null, null, 0, false, requestShape = "TARGET_MISMATCH"))
        val result = stopZip(DiagnosticDetails(decision = "INFRASTRUCTURE", reason = "LOCAL_CONTROL_FAILED"), prior)
        assertEquals("UNKNOWN", result["confirmedDecisionCause"].asString)
        assertFalse(result.has("shape"))
        assertTrue(result["missing"].toString().contains("CHECKPOINT_CONTROL_OR_PROBE"))
    }

    @Test fun stopZipOpenJournalCannotUseForeignCheckpointAsExit() {
        val result = stopZip(DiagnosticDetails(decision = "INFRASTRUCTURE"), foreign = true)
        assertEquals("UNKNOWN", result["outcome"].asString)
        assertFalse(result["closed"].asBoolean)
        assertTrue(result["missing"].toString().contains("CORRELATED_PROCESS_EXIT"))
        assertTrue(result["missing"].toString().contains("UNAMBIGUOUS_CHECKPOINT"))
    }

    @Test fun functionalScaleUsesOnlySyntheticCasesInFullAndDifferentialZip() {
        val journal = store()
        val full = archive(listOf(journal.current()), emptyList())
        val base = DiagnosticArchiveBaseline.read(full.inputStream())
        val changed = journal.begin(DiagnosticOrigin.RESEARCH, UUID.randomUUID().toString())
        val diff = archive(listOf(changed), emptyList(), base)
        val path = LocalFunctionalScaleExperiment.PATH
        for (zip in listOf(full, diff)) {
            val entries = unzip(zip)
            val bytes = entries.getValue(path)
            assertArrayEquals(unzip(full).getValue(path), bytes)
            assertTrue(entries.getValue("SHA256SUMS.txt").decodeToString().contains(bytes.benchmarkHash() + "  " + path))
            val data = JsonParser.parseString(bytes.decodeToString()).asJsonObject
            assertEquals("EXPERIMENTAL_SYNTHETIC_ONLY", data["scope"].asString)
            assertEquals("NOT_ASSESSED", data["realMeasurements"].asString)
            val cases = data.getAsJsonArray("cases").associate { it.asJsonObject["case"].asString to it.asJsonObject }
            assertEquals("100%", cases.getValue("PERFECT")["display"].asString)
            assertEquals("0%", cases.getValue("ZERO")["display"].asString)
            val incomplete = cases.getValue("INCOMPLETE")
            assertEquals("INCOMPLETE", incomplete["status"].asString)
            assertTrue(incomplete["percent"]?.isJsonNull != false)
            assertEquals(90, incomplete["coveragePct"].asInt)
            assertEquals(80, incomplete["lowerPct"].asInt)
            assertEquals(90, incomplete["upperPct"].asInt)
            val invalid = cases.getValue("INVALID_ONLY")
            assertEquals("NO_EVIDENCE", invalid["status"].asString)
            assertTrue(invalid["percent"]?.isJsonNull != false)
            assertEquals(50, cases.getValue("FIXED_OPERATION_WEIGHTS")["percent"].asInt)
            assertEquals(1, cases.getValue("FIXED_OPERATION_WEIGHTS")["failedOperations"].asInt)
            assertEquals(">99%", cases.getValue("NEAR_PERFECT")["display"].asString)
            assertEquals("<1%", cases.getValue("NEAR_ZERO")["display"].asString)
            assertTrue(entries.getValue("ANALYSIS.md").decodeToString().contains(path))
        }
    }

    @Test fun localQualityExperimentStaysSyntheticInFullAndDifferentialZip() {
        val journal = store()
        val first = journal.current()
        val full = archive(listOf(first), emptyList())
        val base = DiagnosticArchiveBaseline.read(full.inputStream())
        val changed = journal.begin(DiagnosticOrigin.RESEARCH, UUID.randomUUID().toString())
        val diff = archive(listOf(changed), emptyList(), base)
        val path = LocalQualityExperiment.PATH
        val expected = unzip(full).getValue(path)
        for (zip in listOf(full, diff)) {
            val entries = unzip(zip)
            val bytes = entries.getValue(path)
            assertArrayEquals(expected, bytes)
            assertTrue(entries.getValue("SHA256SUMS.txt").decodeToString().contains(bytes.benchmarkHash() + "  " + path))
            val data = JsonParser.parseString(bytes.decodeToString()).asJsonObject
            assertEquals("EXPERIMENTAL_SYNTHETIC_ONLY", data["scope"].asString)
            assertEquals("NOT_ASSESSED", data["realMeasurements"].asString)
            assertEquals(1, data["falseReliable"].asInt)
            assertEquals(1, data["falseReview"].asInt)
            assertEquals(2, data["abstained"].asInt)
            val cases = data.getAsJsonArray("cases").associate { it.asJsonObject["case"].asString to it.asJsonObject }
            assertEquals(9, cases.size)
            assertTrue(cases.getValue("SILENT_DRIFT")["integrity"].asBoolean)
            assertEquals("INVALID_TIME", cases.getValue("SILENT_DRIFT")["oracle"].asString)
            assertEquals("USABLE", cases.getValue("AT_LIMIT")["oracle"].asString)
            assertEquals("INVALID_BYTES", cases.getValue("SAME_LENGTH_MUTATION")["oracle"].asString)
            for (name in listOf("NO_REFERENCE", "NO_CLOCK")) {
                assertEquals("NOT_ASSESSED", cases.getValue(name)["oracle"].asString)
                assertEquals("NOT_ASSESSED", cases.getValue(name)["fixedRule"].asString)
            }
            val text = entries.getValue("ANALYSIS.md").decodeToString()
            assertTrue(text.contains("NOT_ASSESSED") && text.contains(path))
            assertTrue(text.contains("Ошибочно признаны надёжными: 1"))
        }
        assertTrue(LocalQualityExperiment.summary(null).contains("Самотест недоступен"))
    }

    @Test fun selectedSocksBatchUsesOnlyItsOwnTimingAndNeverBorrowsSiblingPhase() {
        val issue = ResearchTransportIssue(ResearchPathStage.SOCKS_CONNECT, "SOCKS_BATCH", 19, 19, 19,
            false, stageCounts = mapOf("SOCKS_CONNECT" to 19))
        val fault = ResearchBatchFault(issue)
        val other = ResearchBatchFault(issue.copy())
        val ledger = BatchStopJournal()
        val probes = List(19) { index ->
            ResearchProbe("fixture", "fixture", 5003L, false,
                executionTiming = ResearchSocketTiming(primaryDeadline =
                    ResearchDeadlineScheduleTiming(0L, 5000L, 5001L, 5000L + index % 3)))
        }
        ledger.record(fault, "selected", ResearchPhase.SCREENING, probes)
        ledger.record(other, "other", ResearchPhase.COMPARISON, emptyList())
        assertNull(ledger.selected(ResearchBatchFault(issue)))
        assertNull(BatchStopJournal().selected(fault))
        val selected = checkNotNull(ledger.selected(fault))
        fun export(exact: SelectedBatch?, partial: Boolean = false): com.google.gson.JsonObject {
            val journal = store()
            val run = UUID.randomUUID().toString()
            val id = journal.begin(DiagnosticOrigin.RESEARCH, run).sessionId
            for (attempt in listOf("selected", "other")) {
                assertTrue(journal.append(id, DiagnosticCategory.ENGINE, DiagnosticKind.TERMINAL,
                    DiagnosticDetails(runId = run, attemptId = attempt, reason = issue.reason,
                        decision = "ATTEMPT_REJECTED", phase = if (attempt == "selected") "SCREENING" else "COMPARISON",
                        replyCodes = if (attempt == "selected") emptyMap() else mapOf(1 to 7))))
            }
            assertTrue(journal.append(id, DiagnosticCategory.ENGINE, DiagnosticKind.CHECKPOINT,
                DiagnosticDetails(runId = run, attemptId = exact?.attemptId, phase = exact?.phase?.name,
                    batchTiming = exact?.timing, decision = "INFRASTRUCTURE", stage = "CAUGHT_EXCEPTION",
                    reason = issue.reason, completed = 133, faultStage = issue.stage.name,
                    faultCompleted = issue.completed, faultPlanned = issue.planned, faultInvalid = issue.invalid,
                    stageCounts = issue.stageCounts, replyCodes = issue.replyCodes)))
            val full = checkNotNull(journal.close(id))
            val session = if (partial) full.copy(events = full.events.filterNot { it.details.attemptId == "other" },
                omittedEvents = 1) else full
            val files = unzip(archive(listOf(session), emptyList()))
            val result = JsonParser.parseString(files.getValue("nae/stop-evidence.json").decodeToString())
                .asJsonObject.getAsJsonObject("stopAnalysis")
            val text = files.getValue("ANALYSIS.md").decodeToString()
            assertTrue(text.contains("protocolReplies=0"))
            assertTrue(text.contains("phase=" + result["phase"].asString))
            assertEquals("UNKNOWN", result["rootCause"].asString)
            assertEquals("NO_PROTOCOL_REPLY", result["response"].asString)
            assertEquals(19, result["stageFailures"].asInt)
            assertEquals(133, result["completed"].asInt)
            assertEquals(if (partial) "PARTIAL" else "COMPLETE", result["journalCoverage"].asString)
            return result
        }
        val full = export(selected)
        assertEquals("SCREENING", full["phase"].asString)
        assertEquals(19, full["primaryTimerCount"].asInt)
        assertEquals(0, full["minOffsetMs"].asInt)
        assertEquals(2, full["maxOffsetMs"].asInt)
        assertEquals("SCREENING", export(selected, true)["phase"].asString)
        val legacy = export(null)
        assertEquals("UNKNOWN", legacy["phase"].asString)
        assertTrue(legacy["primaryTimerCount"].isJsonNull)
        assertTrue(legacy["missing"].toString().contains("CHECKPOINT_ATTEMPT"))
        ledger.record(fault, "reused", ResearchPhase.CONTROL, probes)
        assertNull(ledger.selected(fault))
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
