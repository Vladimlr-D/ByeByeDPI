package io.github.romanvht.byedpi.diagnostics

import com.google.gson.JsonParser
import io.github.romanvht.byedpi.lab.ResearchStatus
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class OpticalEventsTest {
    private val sample = OpticalSeries(0xABCDEF1234L, 91L, 1915, 0L, 7_100_000_000L,
        List(7) { i ->
            val start = i * 1_000_000_000L + i * 4000L
            OpticalDraw(0xABCDEF1234L, i, start, start + 1300)
        })

    private fun inspect(row: OpticalSeries = sample, now: Long = 8_000_000_000L) =
        OpticalEvents.inspect(row, now, 91L)

    @Test fun measuredDrawsAreBoundToVisibleCodeAndActualIntervals() {
        val snap = inspect()
        assertEquals("MEASURED", snap.status)
        assertEquals("ABCDE-F1234", snap.seriesCode)
        assertEquals("00000-00001", OpticalEvents.code(1L))
        assertEquals("START", snap.markers.first().phase)
        assertEquals("END", snap.markers.last().phase)
        assertNull(snap.markers.first().intervalNs)
        snap.markers.forEachIndexed { i, m ->
            assertEquals("0$i", m.digits)
            assertEquals(snap.seriesCode, m.seriesCode)
            assertEquals(i * 1_000_004_000L, m.offsetNs)
            assertEquals(1300L, m.drawDurationNs)
            if (i > 0) assertEquals(1_000_004_000L, m.intervalNs!!)
            assertEquals(8_000_000_000L - m.offsetNs, m.ageNs!!)
        }
    }

    @Test fun missingOrDoubleDrawIsNotComplete() {
        for (n in 0..6) {
            assertEquals("INCOMPLETE", inspect(sample.copy(draws = sample.draws.take(n))).status)
        }
        assertEquals("INCONSISTENT", inspect(sample.copy(draws = sample.draws + sample.draws.last())).status)
        assertEquals("INCOMPLETE", inspect(sample.copy(finished = 0L)).status)
    }

    @Test fun mismatchedSeriesDuplicateIndexClockAndShortHoldAreRejected() {
        val last = sample.draws.last()
        for (bad in listOf(last.copy(index = 5), last.copy(series = 1L),
            last.copy(end = last.begin - 1), last.copy(begin = 5_100_000_000L))) {
            val snap = inspect(sample.copy(draws = sample.draws.take(6) + bad))
            assertEquals("INCONSISTENT", snap.status)
            assertTrue(snap.markers.isEmpty())
        }
        assertEquals("CLOCK", inspect(now = 1L).reason)
        assertEquals("FINAL_HOLD", inspect(sample.copy(finished = last.end + 1)).reason)
        assertEquals("TIME_BUDGET", inspect(sample.copy(finished = 15_000_000_001L), 20_000_000_000L).reason)
    }

    @Test fun expiryFromFirstDrawAndUnknownAfterRestart() {
        assertEquals("FRESH", inspect(now = OpticalEvents.TTL).freshness)
        assertEquals("STALE", inspect(now = OpticalEvents.TTL + 1).freshness)
        val restarted = OpticalEvents.inspect(sample, 5L, 92L)
        assertEquals("UNKNOWN", restarted.freshness)
        assertNull(restarted.oldestAgeMs)
        assertTrue(restarted.markers.all { it.ageNs == null })
        assertEquals(7, restarted.markers.size)
    }

    @Test fun boundedRecordRejectsMutationAndTruncation() {
        val bytes = OpticalEvents.encode(sample)
        assertEquals(244, bytes.size)
        assertEquals(sample, OpticalEvents.decode(bytes))
        for (bad in listOf(bytes.copyOf(243), bytes.copyOf(245),
            bytes.clone().apply { this[38] = (this[38].toInt() xor 1).toByte() })) {
            assertTrue(runCatching { OpticalEvents.decode(bad) }.isFailure)
        }
    }

    private fun prepare(run: String? = null, base: DiagnosticArchiveBaseline? = null) =
        FullDiagnostics.prepare(DiagnosticBuild("test", 1915, "source", "core", 2, 1),
            DiagnosticSnapshot("wifi", "VPN", false, false), ResearchStatus(),
            emptyList(), 0, 1000, 100, 2048, 4096, scopedRunId = run, baseline = base,
            opticalEvents = inspect() to "Frozen optical draws")

    private fun bytes(archive: PreparedDiagnosticArchive) =
        ByteArrayOutputStream().also { archive.writeTo(it) }.toByteArray()

    private fun read(archive: PreparedDiagnosticArchive): Map<String, String> {
        val files = mutableMapOf<String, String>()
        ZipInputStream(bytes(archive).inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                files[entry.name] = zip.readBytes().decodeToString()
            }
        }
        return files
    }

    @Test fun fullReportsDrawCallsAndNoOpticalCertificate() {
        val archive = prepare()
        val files = read(archive)
        val data = JsonParser.parseString(files.getValue(OpticalEvents.PATH)).asJsonObject
        val meta = JsonParser.parseString(files.getValue("manifest.json")).asJsonObject.getAsJsonObject("opticalEvents")
        assertEquals("FIRST_VIEW_ON_DRAW_PER_MARKER", data.get("source").asString)
        assertEquals("NOT_MEASURED", data.get("externalObservation").asString)
        for (key in listOf("framePresented", "callbackToPhoton", "cameraTimeScale", "independence", "absoluteAccuracy"))
            assertEquals("UNKNOWN", data.get(key).asString)
        for (key in listOf("seriesCode", "status", "freshness", "summary", "path"))
            assertEquals(data.get(key), meta.get(key))
        assertEquals(7, data.getAsJsonArray("markers").size())
        assertEquals(archive.opticalSummary, data.get("summary").asString)
        assertTrue(files.getValue("ANALYSIS.md").contains(checkNotNull(archive.opticalSummary)))
        assertTrue(files.getValue("SHA256SUMS.txt").contains("  " + OpticalEvents.PATH))
        assertFalse(data.has("process"))
    }

    @Test fun runAndDeltaExcludeEvenExplicitlySuppliedOpticalSeries() {
        val baseline = DiagnosticArchiveBaseline.read(bytes(prepare()).inputStream())
        for (archive in listOf(prepare(run = "old"), prepare(base = baseline))) {
            val files = read(archive)
            assertNull(archive.opticalSummary)
            assertFalse(files.containsKey(OpticalEvents.PATH))
            assertFalse(files.getValue("ANALYSIS.md").contains("Frozen optical draws"))
            assertFalse(files.getValue("manifest.json").contains("opticalEvents"))
        }
    }
}
