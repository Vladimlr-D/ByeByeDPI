package io.github.romanvht.byedpi.benchmark

import io.github.romanvht.byedpi.lab.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.net.InetAddress

class CatalogAuditTest {
    private val targets get() = catalogAuditTargets(File("src/main/assets/proxytest_youtube_universal.sites").readText())
    private fun sample(target: CatalogAuditTarget, round: Int, status: Int = 200) =
        catalogAuditSample(target, round, ResearchProbe(target.url, target.category, 25L, status == 200,
            statusCode = status, failure = if (status == 200) null else ProbeFailure.HTTP_STATUS, bytes = 500,
            transportDetail = if (status == 200) "HTTP_SAMPLE_VERIFIED" else "HTTP_STATUS_OUTSIDE_CONTRACT"))

    @Test fun exactPublicCatalogAndFunctionalCandidatesAreSeparate() {
        val list = targets
        assertEquals(32, list.size)
        assertEquals(29, list.count { it.kind == "FACTORY_ROOT" })
        assertEquals(3, list.count { it.kind == "PUBLIC_PATH_SAMPLE" })
        assertEquals(32, list.map { it.url }.distinct().size)
        assertEquals("video", list[21].category)
        assertEquals("morphe-support", list[28].category)
        val source = File("src/main/assets/proxytest_youtube_universal.sites").readText()
        assertTrue(runCatching { catalogAuditTargets(source.replaceFirst("youtube.com", "localhost")) }.exceptionOrNull() is BenchmarkBlocked)
    }

    @Test fun nonpublicAddressesAreRejected() {
        for (s in listOf("0.0.0.0", "10.1.2.3", "100.64.0.1", "127.0.0.1", "169.254.1.1",
            "172.16.0.1", "192.168.1.1", "192.0.2.1", "198.18.0.1", "198.51.100.1",
            "203.0.113.1", "224.1.2.3", "240.0.0.1", "::", "::1", "fc00::1", "fe80::1",
            "2001:db8::1", "2002::1", "ff00::1")) {
            assertFalse(s, catalogAuditPublicAddress(InetAddress.getByName(s)))
        }
        for (s in listOf("8.8.8.8", "1.1.1.1", "2606:4700::1111"))
            assertTrue(s, catalogAuditPublicAddress(InetAddress.getByName(s)))
    }

    @Test fun observationsDoNotTurnHttpErrorsIntoSuccess() {
        val target = targets.first()
        for (code in listOf(301, 400, 404, 405)) {
            val rows = listOf(sample(target, 1, code), sample(target, 2, code))
            assertTrue(rows.none { it.sampleObserved })
            assertEquals("REPEATABLE_HTTP_STATUS_REJECTION", catalogAuditClassification(rows))
        }
        val one = sample(target, 1)
        val two = sample(target, 2)
        assertEquals("REPEATABLE_HTTP_SAMPLE", catalogAuditClassification(listOf(one, two)))
        assertEquals("INCOMPLETE", catalogAuditClassification(listOf(one, one)))
        assertEquals("INVALID_EXECUTION", catalogAuditClassification(listOf(one, two.copy(executionValid = false))))
        assertEquals("MIXED_OBSERVATIONS", catalogAuditClassification(listOf(one, sample(target, 2, 404))))
    }

    @Test fun collectionHasBoundedWavesAndStopsOnContextOrExecutionFault() = runBlocking {
        val all = targets
        var calls = 0
        val complete = collectCatalogAudit(all, { true }) { target, round ->
            calls++
            sample(target, round, 404)
        }
        assertEquals(64, calls)
        val observation = catalogAuditObservation(all, complete, "FIXTURE")
        assertEquals(observation.expected, observation.actual)
        assertFalse(observation.input.asJsonObject.get("eligibleForStrategyEvidence").asBoolean)
        assertFalse(observation.input.asJsonObject.get("referenceRouteVerified").asBoolean)
        calls = 0
        val changed = collectCatalogAudit(all, { calls < 4 }) { target, round -> calls++; sample(target, round) }
        assertEquals(4, changed.samples.size)
        assertFalse(changed.routeChecksPassed)
        val fault = collectCatalogAudit(all, { true }) { target, round -> sample(target, round).copy(executionValid = false) }
        assertEquals(4, fault.samples.size)
        assertNotEquals(catalogAuditObservation(all, fault, "FIXTURE").expected,
            catalogAuditObservation(all, fault, "FIXTURE").actual)
    }

    @Test fun scenarioHasFixedBudgetAndNoImportedUrlParameter() {
        val raw = File("src/main/assets/benchmark/BT17_R10_Catalog_Audit.netest").readText()
        val decoded = BenchmarkScenarioCodec.decode(raw.byteInputStream())
        assertEquals(64, decoded.scenario.budgets.maxProbes)
        assertEquals(64, BenchmarkCapability.CATALOG_AUDIT.probeLimit)
        assertEquals(524288, BenchmarkCapability.CATALOG_AUDIT.trafficLimit)
        assertEquals(SafetyClass.RUNTIME_CONSENT, BenchmarkCapability.CATALOG_AUDIT.safetyClass)
        assertEquals("BT17_R10_Catalog_Audit.netest", factoryBenchmarks.single { it.id == "BT17" }.asset)
        assertTrue(runCatching { BenchmarkScenarioCodec.decode(raw.replace("\"params\": {}", "\"params\": {\"url\":\"https://example.com\"}").byteInputStream()) }.exceptionOrNull() is ScenarioRejected)
        val repeated = benchmarkJson.fromJson(raw, com.google.gson.JsonObject::class.java)
        val steps = repeated.getAsJsonArray("steps")
        steps.add(steps[0].deepCopy().asJsonObject.apply { addProperty("id", "catalog-audit-2") })
        assertTrue(runCatching { BenchmarkScenarioCodec.decode(benchmarkJson.toJson(repeated).byteInputStream()) }.exceptionOrNull() is ScenarioRejected)
    }
}
