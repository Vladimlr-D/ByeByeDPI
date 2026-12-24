package io.github.romanvht.byedpi.benchmark

import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipInputStream

class BenchmarkLocalObservationsTest {
    @get:Rule val folder = TemporaryFolder()

    private suspend fun runTransfer(): BenchmarkSnapshot {
        val assets = File("src/main/assets/benchmark")
        val entry = factoryBenchmarks.single { it.id == "BT21" }
        val scenario = BenchmarkScenarioCodec.decode(File(assets, checkNotNull(entry.asset)).inputStream())
        return BenchmarkRunner(BenchmarkTestLibrary({ File(assets, it).inputStream() }),
            { System.nanoTime() / 1_000_000 }, System::currentTimeMillis)
            .run(scenario, BenchmarkBuild("host", null, null, null, null, null, null),
                BenchmarkDisk(folder.newFolder()), BenchmarkControl())
    }

    @Test fun transferControlPassIsNotSixSuccessfulOperationsAndReportRetainsScope() = runBlocking {
        val snapshot = runTransfer()
        assertEquals(List(6) { Verdict.PASS }, snapshot.results.map(BenchmarkResult::status))
        val facts = snapshot.localFacts()
        assertEquals(6, facts.planned)
        assertEquals(6, facts.observed)
        assertEquals(2, facts.succeeded)
        assertEquals(4, facts.failed)
        assertEquals(0, facts.missing + facts.invalid + facts.blocked)
        assertEquals(listOf(16384, 16383, 16384, 24576, 24575, 24576), facts.rows.map { it.receivedBytes })
        assertEquals(listOf("COMPLETE", "TRUNCATED", "CORRUPTED", "COMPLETE", "TRUNCATED", "CORRUPTED"),
            facts.rows.map { it.observedOutcome })
        val archive = BenchmarkReport.archive(snapshot, compact = true)
        assertTrue(BenchmarkReport.verify(archive))
        val files = mutableMapOf<String, String>()
        ZipInputStream(archive.inputStream()).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                files[entry.name] = input.readBytes().decodeToString()
            }
        }
        val report = JsonParser.parseString(files.getValue("summary.json")).asJsonObject.getAsJsonObject("localFunctionalObservations")
        assertFalse(report.get("externalServiceVerified").asBoolean)
        assertEquals(6, report.get("observed").asInt)
        assertEquals(2, report.get("measuredSuccess").asInt)
        assertEquals(4, report.get("measuredFailure").asInt)
        val html = files.getValue("report.html")
        assertTrue(html.contains("App-owned fixtures only, not verification of an external service."))
        assertTrue(html.contains("Observed: 6/6; successful: 2; failed: 4;"))
        assertTrue(html.contains("24575 / 24576"))
        assertTrue(html.contains("Observed unsuccessfully"))
    }

    @Test fun missingBlockedAndInvalidEvidenceDoNotBecomeFailuresOrShrinkDenominator() = runBlocking {
        val snapshot = runTransfer()
        val steps = snapshot.plan.steps
        val valid = snapshot.results[0]
        val malformed = snapshot.raw[1].copy(fixture = snapshot.raw[1].fixture.deepCopy().asJsonObject.apply {
            addProperty("attemptId", "unrelated-attempt")
        })
        val inconsistent = snapshot.raw[5].copy(fixture = snapshot.raw[5].fixture.deepCopy().asJsonObject.apply {
            addProperty("receivedBytes", 1) // contradicts the recorded corrupted full body.
        })
        val incomplete = snapshot.copy(
            results = listOf(valid, snapshot.results[1], steps[2].result(Verdict.BLOCKED, "LOCAL_TRANSFER_UNOBSERVED"),
                steps[3].result(Verdict.ABORTED, "USER_STOP"), steps[4].result(Verdict.SKIPPED, "NOT_SELECTED"),
                snapshot.results[5]),
            raw = listOf(snapshot.raw[0], malformed, inconsistent),
        )
        val facts = incomplete.localFacts()
        assertEquals(6, facts.planned)
        assertEquals(1, facts.observed)
        assertEquals(1, facts.succeeded)
        assertEquals(0, facts.failed)
        assertEquals(2, facts.invalid)
        assertEquals(2, facts.missing)
        assertEquals(1, facts.blocked)
        assertNull(facts.rows[1].receivedBytes)
        assertNull(facts.rows[5].receivedBytes)
        assertEquals(LocalFactStatus.INVALID, facts.rows[1].status)
        assertEquals(LocalFactStatus.INVALID, facts.rows[5].status)
        assertEquals("LOCAL_TRANSFER_UNOBSERVED", facts.rows[2].reasonCode)
        assertEquals(6, snapshot.copy(results = emptyList(), raw = emptyList()).localFacts().missing)
        val missingRecord = snapshot.copy(raw = snapshot.raw.drop(1)).localFacts()
        assertEquals(LocalFactStatus.INVALID, missingRecord.rows.first().status)
        assertEquals(5, missingRecord.observed)
    }
}
