package io.github.romanvht.byedpi.diagnostics

import com.google.gson.JsonNull
import com.google.gson.JsonParser
import io.github.romanvht.byedpi.benchmark.benchmarkJson
import io.github.romanvht.byedpi.lab.ResearchStatus
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipInputStream

class CrashEvidenceRetentionTest {
    @Rule @JvmField val folder = TemporaryFolder()

    private val build = DiagnosticBuild("test", 1912, "source", "core", 2, 1)
    private fun capsule(): CrashCapsule {
        val id = UUID.randomUUID().toString()
        return CrashCapsule(1, id, build, id, 42, "APP", 100, 10, true,
            emptyList(), IllegalStateException("local fixture").crashTrace())
    }

    private fun recordOlderCapsule(dir: File, store: CrashEvidence): CrashCapsule {
        val capsule = capsule()
        assertTrue(store.record(capsule))
        assertTrue(dir.resolve("${capsule.eventId}.json").setLastModified(1_000))
        return capsule
    }

    private fun addCorruptNewerFiles(dir: File, count: Int = 24) {
        repeat(count) { index ->
            val file = dir.resolve("${UUID.randomUUID()}.json")
            file.writeText("{corrupted")
            assertTrue(file.setLastModified(10_000L + index * 1_000))
        }
    }

    @Test fun snapshotKeepsReadableOlderCapsuleWhenNewerFilesAreCorrupt() {
        val dir = folder.newFolder()
        val store = CrashEvidence(dir)
        store.prepare()
        val older = recordOlderCapsule(dir, store)
        addCorruptNewerFiles(dir)
        assertEquals(listOf(older), store.snapshot())
    }

    @Test fun prepareDoesNotDeleteOlderReadableCapsuleWhenNewerFilesAreCorrupt() {
        val dir = folder.newFolder()
        val store = CrashEvidence(dir)
        store.prepare()
        val older = recordOlderCapsule(dir, store)
        addCorruptNewerFiles(dir)
        val oldFile = dir.resolve("${older.eventId}.json")
        val originalBytes = oldFile.readBytes()
        store.prepare()
        assertTrue("A damaged newer file is not grounds to discard a readable older capsule", oldFile.isFile)
        assertArrayEquals(originalBytes, oldFile.readBytes())
        assertEquals(listOf(older), store.snapshot())
    }

    @Test fun retentionRemovesOnlyProvenOlderReadableCapsulesAndKeepsDamagedFiles() {
        val dir = folder.newFolder()
        val store = CrashEvidence(dir)
        store.prepare()
        val readable = List(26) { index ->
            capsule().also {
                assertTrue(store.record(it))
                assertTrue(dir.resolve("${it.eventId}.json").setLastModified(1_000L + index * 1_000))
            }
        }
        val invalid = dir.resolve("${UUID.randomUUID()}.json").apply {
            writeText("{broken")
            assertTrue(setLastModified(100_000))
        }
        val before = store.capture()
        assertEquals(readable.takeLast(24).reversed(), before.capsules)
        assertEquals(CrashStoreCoverage("READABLE", 27, 27, 1, 2, 0, 0), before.coverage)
        assertTrue(invalid.exists())
        assertTrue(dir.resolve("${readable.first().eventId}.json").exists())

        store.prepare()
        assertTrue(invalid.exists())
        assertFalse(dir.resolve("${readable[0].eventId}.json").exists())
        assertFalse(dir.resolve("${readable[1].eventId}.json").exists())
        val after = store.capture()
        assertEquals(readable.takeLast(24).reversed(), after.capsules)
        assertEquals(CrashStoreCoverage("READABLE", 25, 25, 1, 0, 0, 0), after.coverage)
    }

    @Test fun boundedScanDisclosesUninspectedTailAndDoesNotDeleteIt() {
        val dir = folder.newFolder()
        val store = CrashEvidence(dir)
        store.prepare()
        val older = recordOlderCapsule(dir, store)
        addCorruptNewerFiles(dir, 129)
        val pending = dir.resolve("${UUID.randomUUID()}.pending").apply { writeText("partial") }
        val captured = store.capture()
        assertTrue(captured.capsules.isEmpty())
        assertEquals(CrashStoreCoverage("READABLE", 130, 128, 128, 0, 2, 1), captured.coverage)
        val entries = unzip(archive(captured))
        val coverage = JsonParser.parseString(entries.getValue("manifest.json")).asJsonObject
            .getAsJsonObject("evidenceCoverage")
        assertEquals(0, coverage.get("crashCapsuleCount").asInt) // Exported count, not total crashes.
        assertEquals(2, coverage.getAsJsonObject("crashStore").get("uninspectedCapsuleFiles").asInt)
        val summary = coverage.get("summary").asString
        assertTrue(summary.contains("uninspected: 2"))
        assertTrue(summary.contains("zero crash capsules do not prove"))
        assertTrue(entries.getValue("ANALYSIS.md").contains(summary))

        store.prepare()
        assertTrue(dir.resolve("${older.eventId}.json").isFile)
        assertTrue(pending.isFile)
        assertEquals(131, dir.listFiles()?.size)
    }

    @Test fun fullReportUsesSameFrozenCrashPayloadAndCoverageEvenAfterFilesChange() {
        val dir = folder.newFolder()
        val store = CrashEvidence(dir)
        store.prepare()
        val older = recordOlderCapsule(dir, store)
        addCorruptNewerFiles(dir)
        val notYetPublished = capsule()
        val pending = dir.resolve("${notYetPublished.eventId}.pending").apply {
            writeText(benchmarkJson.toJson(notYetPublished))
        }
        val oversized = dir.resolve("${UUID.randomUUID()}.json").apply {
            writeBytes(ByteArray(64 * 1024 + 1))
            assertTrue(setLastModified(50_000))
        }
        val captured = store.capture()
        assertEquals(listOf(older), captured.capsules)
        assertEquals(CrashStoreCoverage("READABLE", 26, 26, 25, 0, 0, 1), captured.coverage)
        val prepared = archive(captured)
        assertTrue(pending.renameTo(dir.resolve("${notYetPublished.eventId}.json")))
        assertTrue(oversized.delete())
        assertTrue(dir.resolve("${older.eventId}.json").delete())
        val later = store.capture()
        assertEquals(listOf(notYetPublished), later.capsules)
        assertEquals(0, later.coverage.pendingCapsuleFiles)

        val entries = unzip(prepared)
        val manifest = JsonParser.parseString(entries.getValue("manifest.json")).asJsonObject
        val coverage = manifest.getAsJsonObject("evidenceCoverage")
        val crashStore = coverage.getAsJsonObject("crashStore")
        assertEquals("BOUNDED_STORE_SCAN", crashStore.get("scope").asString)
        assertEquals("READABLE", crashStore.get("status").asString)
        assertEquals(26, crashStore.get("indexedCapsuleFiles").asInt)
        assertEquals(26, crashStore.get("inspectedCapsuleFiles").asInt)
        assertEquals(25, crashStore.get("invalidOrUnreadableFiles").asInt)
        assertEquals(0, crashStore.get("omittedReadableCapsules").asInt)
        assertEquals(0, crashStore.get("uninspectedCapsuleFiles").asInt)
        assertEquals(1, crashStore.get("pendingCapsuleFiles").asInt)
        val caps = JsonParser.parseString(entries.getValue("reliability/crash-capsules.json")).asJsonArray
        assertEquals(1, caps.size())
        assertEquals(older.eventId, caps.single().asJsonObject.get("eventId").asString)
        assertEquals(caps.size(), coverage.get("crashCapsuleCount").asInt)
        val summary = checkNotNull(prepared.evidenceSummary)
        assertEquals(summary, coverage.get("summary").asString)
        assertTrue(summary.contains("invalid/unreadable: 25"))
        assertTrue(summary.contains("pending files: 1"))
        assertTrue(entries.getValue("ANALYSIS.md").contains(summary))
    }

    @Test fun unavailableStoreIsNotAnEmptyReadableStore() {
        val dir = folder.newFolder()
        val absent = CrashEvidence(dir.resolve("missing")).capture()
        val notDirectory = dir.resolve("file").apply { writeText("not a directory") }
        val unreadable = CrashEvidence(notDirectory).capture()
        val empty = CrashEvidence(dir).capture()
        assertEquals("NOT_PRESENT", absent.coverage.status)
        assertEquals("UNREADABLE", unreadable.coverage.status)
        assertEquals(CrashStoreCoverage("READABLE", 0, 0, 0, 0, 0, 0), empty.coverage)
        for (captured in listOf(absent, unreadable)) {
            assertTrue(captured.capsules.isEmpty())
            val manifest = JsonParser.parseString(unzip(archive(captured)).getValue("manifest.json")).asJsonObject
            val store = manifest.getAsJsonObject("evidenceCoverage").getAsJsonObject("crashStore")
            assertEquals(captured.coverage.status, store.get("status").asString)
            for (key in listOf("indexedCapsuleFiles", "inspectedCapsuleFiles", "invalidOrUnreadableFiles",
                "omittedReadableCapsules", "uninspectedCapsuleFiles", "pendingCapsuleFiles")) {
                assertTrue(store.get(key).isJsonNull)
            }
        }
    }


    @Test fun syntacticallyValidButIncompleteCapsulesDoNotConsumeReadableSlots() {
        val dir = folder.newFolder()
        val store = CrashEvidence(dir)
        store.prepare()
        val older = recordOlderCapsule(dir, store)
        repeat(24) { index ->
            val bad = capsule()
            val json = benchmarkJson.toJsonTree(bad).asJsonObject
            if (index % 2 == 0) json.getAsJsonArray("errors").first().asJsonObject
                .getAsJsonArray("frames").add(JsonNull.INSTANCE)
            else json.getAsJsonArray("errors").remove(0)
            dir.resolve("${bad.eventId}.json").apply {
                writeText(json.toString())
                assertTrue(setLastModified(10_000L + index * 1_000))
            }
        }
        val captured = store.capture()
        assertEquals(listOf(older), captured.capsules)
        assertEquals(CrashStoreCoverage("READABLE", 25, 25, 24, 0, 0, 0), captured.coverage)
        store.prepare()
        assertEquals(listOf(older), store.snapshot())
        assertEquals(25, dir.listFiles()?.size)
    }

    @Test fun unknownCaptureIsExplicitAndRunOrDeltaHaveNoCrashStoreCoverage() {
        val dir = folder.newFolder()
        val store = CrashEvidence(dir)
        store.prepare()
        val captured = store.capture()
        val device = DiagnosticSnapshot("wifi", "VPN", false, false)
        val unknown = FullDiagnostics.prepare(build, device, ResearchStatus(), emptyList(), 0, 1000, 100, 2048, 4096)
        val manifest = JsonParser.parseString(unzip(unknown).getValue("manifest.json")).asJsonObject
        val coverage = manifest.getAsJsonObject("evidenceCoverage").getAsJsonObject("crashStore")
        assertEquals("UNKNOWN", coverage.get("status").asString)
        assertTrue(coverage.get("indexedCapsuleFiles").isJsonNull)
        val output = ByteArrayOutputStream()
        unknown.writeTo(output)
        val baseline = DiagnosticArchiveBaseline.read(output.toByteArray().inputStream())
        val run = FullDiagnostics.prepare(build, device, ResearchStatus(), emptyList(), 0, 1000, 100, 2048, 4096,
            scopedRunId = UUID.randomUUID().toString(), crashStoreCoverage = captured.coverage)
        val delta = FullDiagnostics.prepare(build, device, ResearchStatus(), emptyList(), 0, 1000, 100, 2048, 4096,
            baseline = baseline, crashStoreCoverage = captured.coverage)
        for (prepared in listOf(run, delta)) {
            assertNull(prepared.evidenceSummary)
            assertFalse(JsonParser.parseString(unzip(prepared).getValue("manifest.json")).asJsonObject.has("evidenceCoverage"))
        }
    }


    @Test fun existingSyntheticBenchmarkSchemaOneRoundTripsWithoutAcceptingZeroProcessIdentity() {
        val dir = folder.newFolder()
        val store = CrashEvidence(dir)
        store.prepare()
        val controlled = capsule().copy(role = "BENCHMARK", pid = 0, timestampMs = 0, elapsedMs = 0,
            build = build.copy(versionName = "controlled", versionCode = 0, commit = null))
        assertTrue(store.record(controlled))
        val real = capsule().copy(pid = 0, build = build.copy(versionCode = 0))
        assertTrue(store.record(real))
        val captured = store.capture()
        assertEquals(listOf(controlled), captured.capsules)
        assertEquals(CrashStoreCoverage("READABLE", 2, 2, 1, 0, 0, 0), captured.coverage)
    }

    private fun archive(captured: CrashCapsuleSnapshot): PreparedDiagnosticArchive =
        FullDiagnostics.prepare(build, DiagnosticSnapshot("wifi", "VPN", false, false), ResearchStatus(),
            emptyList(), 0, 1000, 100, 2048, 4096,
            crashes = captured.capsules, crashStoreCoverage = captured.coverage)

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
