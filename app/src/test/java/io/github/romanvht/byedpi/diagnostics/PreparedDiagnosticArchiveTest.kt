package io.github.romanvht.byedpi.diagnostics

import com.google.gson.JsonParser
import io.github.romanvht.byedpi.lab.ResearchStatus
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class PreparedDiagnosticArchiveTest {
    @Test fun previewMatchesActualArchiveAndNeverRecapturesChangedSource() {
        val records = mutableListOf("first")
        val prepared = FullDiagnostics.prepare(
            DiagnosticBuild("test", 1909, "source", "core", 2, 1),
            DiagnosticSnapshot("wifi", "VPN", false, false), ResearchStatus(),
            emptyList(), 2, 1000, 100, 2048, 4096,
            capturedSources = mapOf("memory" to FullDiagnostics.Source("PARTIAL",
                "BOUNDED_AGGREGATE_WITHOUT_PRIVATE_INPUT", "memory/summary.json", mapOf("records" to records))))
        records.clear()
        records.add("changed")
        assertEquals(2, prepared.omittedSessions)
        assertEquals(0, prepared.sessionCount)
        assertEquals(0, prepared.eventCount)
        assertEquals("PARTIAL", prepared.sources.single { it.name == "memory" }.status)
        assertEquals("UNAVAILABLE", prepared.sources.single { it.name == "network" }.status)

        val output = ByteArrayOutputStream()
        prepared.writeTo(output)
        val entries = linkedMapOf<String, ByteArray>()
        ZipInputStream(output.toByteArray().inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                assertNull(entries.put(entry.name, zip.readBytes()))
            }
        }
        assertEquals(entries.map { (name, data) -> DiagnosticPreviewFile(name, data.size) }, prepared.files)
        assertEquals(entries.values.sumOf { it.size.toLong() }, prepared.uncompressedBytes)
        assertTrue(entries.getValue("memory/summary.json").decodeToString().contains("first"))
        assertFalse(entries.getValue("memory/summary.json").decodeToString().contains("changed"))

        val manifest = JsonParser.parseString(entries.getValue("manifest.json").decodeToString()).asJsonObject
        assertEquals(prepared.capturedAtUtc, manifest.get("capturedAtUtc").asString)
        val sources = manifest.getAsJsonObject("sources")
        assertEquals(sources.keySet(), prepared.sources.map { it.name }.toSet())
        for (source in prepared.sources) {
            val value = sources.getAsJsonObject(source.name)
            assertEquals(source.status, value.get("status").asString)
            assertEquals(source.reason, value.get("reason").asString)
            assertEquals(source.path, value.get("path")?.takeUnless { it.isJsonNull }?.asString)
        }
        // Verify the exact archive is still a valid differential-export baseline.
        assertTrue(DiagnosticArchiveBaseline.read(output.toByteArray().inputStream()).reportId.isNotBlank())
    }

    @Test fun readinessSummaryAndManifestMatchFrozenReport() {
        val summary = "Local readiness: 2 OK, 1 ATTENTION, 1 UNKNOWN. No service measurement."
        val values = mutableMapOf<String, Any?>("scope" to "LOCAL_DEVICE_READINESS", "summary" to summary,
            "externalServiceVerified" to false)
        val prepared = FullDiagnostics.prepare(
            DiagnosticBuild("test", 1910, "source", "core", 2, 1),
            DiagnosticSnapshot("wifi", "VPN", false, false), ResearchStatus(),
            emptyList(), 0, 1000, 100, 2048, 4096,
            readiness = ReadinessArchiveReport(values, summary))
        values["summary"] = "changed"
        assertEquals(summary, prepared.readinessSummary)
        val entries = unzip(prepared)
        val readiness = JsonParser.parseString(entries.getValue(ReadinessArchiveReport.PATH)).asJsonObject
        assertEquals(summary, readiness.get("summary").asString)
        assertFalse(readiness.get("externalServiceVerified").asBoolean)
        assertTrue(entries.getValue("ANALYSIS.md").contains(summary))
        val manifest = JsonParser.parseString(entries.getValue("manifest.json")).asJsonObject
        val source = manifest.getAsJsonObject("sources").getAsJsonObject("deviceReadiness")
        assertEquals("PARTIAL", source.get("status").asString)
        assertEquals(ReadinessArchiveReport.PATH, source.get("path").asString)
        assertTrue(prepared.files.any { it.path == ReadinessArchiveReport.PATH })
        assertTrue(entries.getValue("SHA256SUMS.txt").contains("  " + ReadinessArchiveReport.PATH))
    }

    @Test fun missingReadinessReportedAndScopedExportsCannotIncludeCurrentReadiness() {
        val build = DiagnosticBuild("test", 1910, "source", "core", 2, 1)
        val device = DiagnosticSnapshot("wifi", "VPN", false, false)
        val unavailable = FullDiagnostics.prepare(build, device, ResearchStatus(), emptyList(), 0, 1000, 100, 2048, 4096,
            readinessRequested = true)
        assertNull(unavailable.readinessSummary)
        assertEquals("UNAVAILABLE", unavailable.sources.single { it.name == "deviceReadiness" }.status)
        assertFalse(unavailable.files.any { it.path == ReadinessArchiveReport.PATH })
        val output = ByteArrayOutputStream()
        unavailable.writeTo(output)
        val baseline = DiagnosticArchiveBaseline.read(output.toByteArray().inputStream())
        val fresh = ReadinessArchiveReport(mapOf("scope" to "LOCAL_DEVICE_READINESS"), "new observation")
        val run = FullDiagnostics.prepare(build, device, ResearchStatus(), emptyList(), 0, 1000, 100, 2048, 4096,
            scopedRunId = "old-run", readiness = fresh)
        val delta = FullDiagnostics.prepare(build, device, ResearchStatus(), emptyList(), 0, 1000, 100, 2048, 4096,
            baseline = baseline, readiness = fresh)
        for (prepared in listOf(run, delta)) {
            assertNull(prepared.readinessSummary)
            assertNull(prepared.evidenceSummary)
            assertFalse(JsonParser.parseString(unzip(prepared).getValue("manifest.json")).asJsonObject.has("evidenceCoverage"))
            assertFalse(prepared.files.any { it.path == ReadinessArchiveReport.PATH })
            assertFalse(prepared.sources.any { it.name == "deviceReadiness" })
        }
    }

    @Test fun coverageMatchesManifestJournalAndFrozenAnalysis() {
        val build = DiagnosticBuild("test", 1911, "source", "core", 2, 1)
        val device = DiagnosticSnapshot("wifi", "VPN", false, false)
        val checkpoint = DiagnosticEvent("session-3", 3, "2026-12-27T00:00:00Z", 50,
            DiagnosticCategory.ENGINE, DiagnosticKind.CHECKPOINT,
            DiagnosticDetails(runId = "a951dc00-ef1f-48b2-9690-562b46bf0bc9", decision = "TIME"))
        val session = DiagnosticSession(1, "session", DiagnosticOrigin.RESEARCH, "segment",
            build, "a951dc00-ef1f-48b2-9690-562b46bf0bc9", "2026-12-27T00:00:00Z", 0, device, DiagnosticLevel.NORMAL,
            events = listOf(checkpoint), nextSeq = 4, omittedEvents = 1)
        val prepared = FullDiagnostics.prepare(build, device, ResearchStatus(), listOf(session), 2,
            1000, 100, 2048, 4096, journalStatus = "READABLE",
            writer = DiagnosticWriterStatus("segment", mapOf("IO" to 3L), null))
        val entries = unzip(prepared)
        val manifest = JsonParser.parseString(entries.getValue("manifest.json")).asJsonObject
        val coverage = manifest.getAsJsonObject("evidenceCoverage")
        val journal = JsonParser.parseString(entries.getValue("reliability/journal-coverage.json")).asJsonObject
        assertEquals("FULL_BOUNDED_EXPORT", coverage.get("scope").asString)
        assertEquals(journal.get("readableSessions").asInt, coverage.get("sessionCount").asInt)
        assertEquals(journal.get("omittedSessions").asInt, coverage.get("omittedSessions").asInt)
        assertEquals(prepared.eventCount, coverage.get("eventCount").asInt)
        assertEquals(2L, coverage.get("missingSequenceSlots").asLong)
        assertEquals(1L, coverage.get("retentionOmissions").asLong)
        assertEquals(3L, coverage.get("writerFailures").asLong)
        assertEquals(1, coverage.get("terminalCheckpointCount").asInt)
        assertEquals(0, coverage.get("crashCapsuleCount").asInt)
        assertFalse(coverage.get("researchRunning").asBoolean)
        val sourceCounts = coverage.getAsJsonObject("sourceCounts")
        assertEquals(prepared.sources.count { it.status == "PARTIAL" }, sourceCounts.get("partial").asInt)
        assertEquals(prepared.sources.count { it.status == "UNAVAILABLE" }, sourceCounts.get("unavailable").asInt)
        assertEquals(prepared.sources.size, sourceCounts.entrySet().sumOf { it.value.asInt })
        val summary = checkNotNull(prepared.evidenceSummary)
        assertEquals(summary, coverage.get("summary").asString)
        assertTrue(entries.getValue("ANALYSIS.md").contains(summary))
        assertTrue(summary.contains("These counts may overlap"))
        assertTrue(summary.contains("do not prove"))
        assertFalse(summary.contains("session-3"))
    }

    @Test fun coverageUnknownAndAbsentAreNotRepresentedAsSuccessfulChecks() {
        val build = DiagnosticBuild("test", 1911, "source", "core", 2, 1)
        val device = DiagnosticSnapshot("wifi", "VPN", false, false)
        for (status in listOf(null, "NOT_PRESENT", "UNREADABLE", "READABLE")) {
            val prepared = FullDiagnostics.prepare(build, device, ResearchStatus(), emptyList(), 0,
                1000, 100, 2048, 4096, journalStatus = status)
            val manifest = JsonParser.parseString(unzip(prepared).getValue("manifest.json")).asJsonObject
            val coverage = manifest.getAsJsonObject("evidenceCoverage")
            assertEquals(status ?: "UNKNOWN", coverage.get("journalStatus").asString)
            assertTrue(coverage.get("writerFailures").isJsonNull)
            assertEquals(0, coverage.get("terminalCheckpointCount").asInt)
            assertEquals(0, coverage.get("crashCapsuleCount").asInt)
            assertTrue(checkNotNull(prepared.evidenceSummary).contains("Current writer failures: unknown"))
        }
    }

    private fun unzip(prepared: PreparedDiagnosticArchive): Map<String, String> {
        val output = ByteArrayOutputStream()
        prepared.writeTo(output)
        val entries = linkedMapOf<String, String>()
        ZipInputStream(output.toByteArray().inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                assertNull(entries.put(entry.name, zip.readBytes().decodeToString()))
            }
        }
        return entries
    }
}
