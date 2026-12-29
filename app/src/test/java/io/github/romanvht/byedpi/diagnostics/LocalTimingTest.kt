package io.github.romanvht.byedpi.diagnostics

import com.google.gson.JsonParser
import io.github.romanvht.byedpi.lab.ResearchStatus
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.ZipInputStream

class LocalTimingTest {
    private val id = UUID.randomUUID()
    private val epoch = UUID.randomUUID()
    private val sample = TimingSeries(id, epoch, 1914, 0, List(9) {
        val start = 40_000_000L * (it + 1)
        TimingPoint(id, it, start, start + it * 100L, start + 20)
    })
    private fun inspect(row: TimingSeries = sample, now: Long = 400_000_000L) =
        LocalTiming.inspect(row, now, epoch)

    @Test fun intervalsAreMeasuredAndAgeStartsAtFirstObservation() {
        val snap = inspect()
        assertEquals("MEASURED", snap.status)
        assertEquals(9, snap.events.size)
        assertEquals(359L, snap.ageMs!!)
        assertNull(snap.events.first().elapsedDeltaNs)
        for (event in snap.events.drop(1)) {
            assertEquals(40_000_000L, event.elapsedDeltaNs!!)
            assertEquals(40_000_100L, event.nanoDeltaNs!!)
            assertEquals(-100L, event.differenceNs!!)
            assertEquals(20L, event.bracketNs)
        }
    }

    @Test fun staleAndOtherProcessAreNeverFresh() {
        val boundary = sample.points.first().center + LocalTiming.TTL_NS
        assertEquals("FRESH", inspect(now = boundary).freshness)
        assertEquals("STALE", inspect(now = boundary + 1).freshness)
        val old = LocalTiming.inspect(sample, 10, UUID.randomUUID())
        assertEquals("UNKNOWN", old.freshness)
        assertNull(old.ageMs)
        assertTrue(old.events.all { it.ageNs == null })
        assertEquals("CLOCK_REVERSED", inspect(now = 1).reason)
    }

    @Test fun wrongIdSequenceDuplicateAndClockFaultAreRejected() {
        val p = sample.points.last()
        for (bad in listOf(p.copy(capture = UUID.randomUUID()), p.copy(index = 7),
            p.copy(after = p.before - 1), p.copy(after = p.before + 6_000_000L),
            p.copy(nano = sample.points[7].nano), p.copy(nano = p.nano + 9_000_000L))) {
            val result = inspect(sample.copy(points = sample.points.dropLast(1) + bad))
            assertEquals("INCONSISTENT", result.status)
            assertTrue(result.events.isEmpty())
        }
    }

    @Test fun missingAndOverBudgetAreNotMeasurements() {
        assertEquals("INCOMPLETE", inspect(sample.copy(points = sample.points.take(8))).status)
        val late = sample.points.last().copy(before = 2_100_000_000L, after = 2_100_000_001L)
        assertEquals("TIME_BUDGET", inspect(sample.copy(points = sample.points.take(8) + late), late.after).reason)
        assertEquals("HEADER", inspect(sample.copy(points = sample.points + late)).reason)
    }

    @Test fun fixedStorageRejectsTruncationMutationAndExtraBytes() {
        val bytes = LocalTiming.encode(sample)
        assertEquals(452, bytes.size)
        assertEquals(sample, LocalTiming.decode(bytes))
        for (bad in listOf(bytes.copyOf(451), bytes.copyOf(453), bytes.clone().apply { this[15] = (this[15].toInt() xor 1).toByte() })) {
            assertTrue(runCatching { LocalTiming.decode(bad) }.isFailure)
        }
    }

    private fun prepare(run: String? = null, base: DiagnosticArchiveBaseline? = null) =
        FullDiagnostics.prepare(DiagnosticBuild("test", 1914, "source", "core", 2, 1),
            DiagnosticSnapshot("wifi", "VPN", false, false), ResearchStatus(),
            emptyList(), 0, 1000, 100, 2048, 4096, scopedRunId = run, baseline = base,
            localTiming = inspect() to "Frozen local events")

    private fun bytes(archive: PreparedDiagnosticArchive) =
        ByteArrayOutputStream().also { archive.writeTo(it) }.toByteArray()

    private fun read(data: ByteArray): Map<String, String> {
        val files = mutableMapOf<String, String>()
        ZipInputStream(data.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                files[entry.name] = zip.readBytes().decodeToString()
            }
        }
        return files
    }

    @Test fun fullIncludesMatchingSummaryIntervalsAndHashes() {
        val prepared = prepare()
        val entries = read(bytes(prepared))
        val summary = checkNotNull(prepared.timingSummary)
        val payload = JsonParser.parseString(entries.getValue(LocalTiming.PATH)).asJsonObject
        val manifest = JsonParser.parseString(entries.getValue("manifest.json")).asJsonObject
        val meta = manifest.getAsJsonObject("localTiming")
        assertEquals(summary, payload.get("summary").asString)
        assertEquals(summary, meta.get("summary").asString)
        assertEquals(id.toString(), meta.get("captureId").asString)
        assertEquals(9, payload.getAsJsonArray("events").size())
        assertFalse(payload.get("independenceEstablished").asBoolean)
        assertFalse(entries.getValue(LocalTiming.PATH).contains(epoch.toString()))
        assertTrue(entries.getValue("ANALYSIS.md").contains(summary))
        assertTrue(entries.getValue("SHA256SUMS.txt").contains("  " + LocalTiming.PATH))
    }

    @Test fun scopedExportsExcludeEvenExplicitlySuppliedTiming() {
        val baseline = DiagnosticArchiveBaseline.read(bytes(prepare()).inputStream())
        for (prepared in listOf(prepare(run = "historical"), prepare(base = baseline))) {
            val entries = read(bytes(prepared))
            assertNull(prepared.timingSummary)
            assertFalse(entries.containsKey(LocalTiming.PATH))
            assertFalse(entries.getValue("manifest.json").contains("localTiming"))
            assertFalse(entries.getValue("ANALYSIS.md").contains("Frozen local events"))
        }
    }
}
