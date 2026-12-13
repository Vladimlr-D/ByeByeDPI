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

    @Test fun exactTargetRoundsRejectEqualSizedSubstitutionsAndDuplicates() {
        val list = targets.take(2)
        val rows = list.flatMap { target -> (1..2).map { sample(target, it, 404) } }
        fun observation(values: List<CatalogAuditSample>) =
            catalogAuditObservation(list, CatalogAuditCollection(values, true), "FIXTURE")
        val complete = observation(rows)
        assertEquals(complete.expected, complete.actual)
        for (invalid in listOf(
            rows.dropLast(1) + rows.last().copy(targetId = "unexpected"),
            rows.dropLast(1) + rows.last().copy(round = 3),
            rows.dropLast(1) + rows.first(),
            rows.dropLast(1),
        )) {
            val result = observation(invalid)
            assertNotEquals(result.expected, result.actual)
            assertFalse(result.actual.asJsonObject.get("exactTargetRoundCoverage").asBoolean)
            val summary = result.input.asJsonObject.getAsJsonObject("summary")
            assertEquals(1, summary.get("missingTargetRounds").asInt)
            assertFalse(summary.get("exactCoverage").asBoolean)
        }
        assertEquals("INCOMPLETE", catalogAuditClassification(listOf(rows[0], rows[3])))
    }

    @Test fun summarySeparatesHttpRejectionsTransportAndInvalidExecution() {
        val list = targets.take(2)
        val rows = listOf(
            sample(list[0], 1),
            sample(list[0], 2, 404),
            sample(list[1], 1).copy(status = null, sampleObserved = false,
                failure = "TIMEOUT", httpOutcome = ResourceHttpOutcome.TRANSPORT_FAILURE),
            sample(list[1], 2).copy(executionValid = false),
        )
        val observation = catalogAuditObservation(list, CatalogAuditCollection(rows, true), "FIXTURE")
        assertNotEquals(observation.expected, observation.actual)
        val input = observation.input.asJsonObject
        val summary = input.getAsJsonObject("summary")
        assertEquals(4, input.get("auditContractRevision").asInt)
        assertEquals(4, summary.get("plannedSamples").asInt)
        assertEquals(4, summary.get("receivedSamples").asInt)
        assertEquals(3, summary.get("validExecutionSamples").asInt)
        assertEquals(1, summary.get("invalidExecutionSamples").asInt)
        assertTrue(summary.get("exactCoverage").asBoolean)
        assertEquals(2, summary.get("httpStatusObserved").asInt)
        assertEquals(1, summary.get("httpSamplesObserved").asInt)
        assertEquals(1, summary.getAsJsonObject("httpOutcomeCounts").get("HTTP_STATUS_REJECTED").asInt)
        assertEquals(1, summary.getAsJsonObject("httpOutcomeCounts").get("TRANSPORT_FAILURE").asInt)
        assertEquals("UNDETERMINED", summary.get("networkFailureAttribution").asString)
        assertFalse(input.get("eligibleForStrategyEvidence").asBoolean)
    }

    @Test fun documentedVotesSchemaIsNotEquivalentToHttpSuccess() {
        val valid = """{"id":"kxOuG8jMIgI","likes":20,"dislikes":1,"viewCount":100,"deleted":false}"""
        fun check(body: String = valid, type: String? = "application/json; charset=utf-8",
                  complete: Boolean = true, status: Int = 200) =
            catalogVotesContent(ResearchDirectHttpSample(status, type, body.toByteArray(), complete))
        assertEquals("RYD_RESPONSE_SCHEMA_VERIFIED", check())
        assertEquals("BODY_UNVERIFIED", check(complete = false))
        assertEquals("STATUS_UNVERIFIED", check(status = 206))
        assertEquals("CONTENT_TYPE_MISMATCH", check(type = "text/html"))
        assertEquals("CONTENT_TYPE_MISMATCH", check(type = null))
        assertEquals("VIDEO_ID_MISMATCH", check(valid.replace("kxOuG8jMIgI", "aaaaaaaaaaa")))
        for (invalid in listOf(valid.replace("\"likes\":20", "\"likes\":\"20\""),
            valid.replace("\"likes\":20", "\"likes\":-1"), valid.replace("\"likes\":20", "\"likes\":1.5"),
            valid.replace("\"likes\":20", "\"likes\":9223372036854775808"),
            valid.replace("\"deleted\":false", "\"deleted\":true"),
            valid.replace("\"deleted\":false", "\"deleted\":\"false\""),
            valid.replace(",\"deleted\":false", ""))) assertEquals(invalid, "INVALID_FIELDS", check(invalid))
        for (invalid in listOf(valid.dropLast(1), valid + "{}", valid.replace("\"likes\":20", "\"likes\":20,\"likes\":21"),
            valid.replace("\"likes\"", "likes"), "<html>error</html>"))
            assertEquals(invalid, "INVALID_JSON", check(invalid))
        assertEquals("BODY_UNVERIFIED", check("x".repeat(2049)))
        val target = targets.single { it.id == "candidate-votes" }
        val raw = ResearchProbe(target.url, target.category, 25L, true, statusCode = 200,
            bytes = 1000, transportDetail = "HTTP_SAMPLE_VERIFIED")
        val verified = catalogAuditSample(target, 1, raw, httpSample = ResearchDirectHttpSample(
            200, "application/json", valid.toByteArray(), true))
        assertTrue(verified.sampleObserved)
        assertEquals("RYD_RESPONSE_SCHEMA_VERIFIED", verified.contentCheck)
        val rejected = catalogAuditSample(target, 2, raw.copy(success = false, failure = ProbeFailure.TIMEOUT),
            httpSample = ResearchDirectHttpSample(200, "application/json", valid.toByteArray(), true))
        assertEquals("NO_VERIFIED_HTTP_SAMPLE", rejected.contentCheck)
        assertFalse(rejected.sampleObserved)
        assertFalse(benchmarkJson.toJson(verified).contains("\"viewCount\""))
    }

    @Test fun timeoutMechanismDoesNotMakeIdenticalNetworkPhaseMixed() {
        val target = targets.first()
        val raw = ResearchProbe(target.url, target.category, 3009L, false, failure = ProbeFailure.TIMEOUT,
            pathStage = ResearchPathStage.DESTINATION_TLS, transportDetail = "PROBE_DEADLINE")
        val first = catalogAuditSample(target, 1, raw)
        val second = catalogAuditSample(target, 2, raw.copy(transportDetail = "SOCKET_TIMEOUT"))
        assertEquals("REPEATABLE_FAILURE", catalogAuditClassification(listOf(first, second)))
        assertEquals("MIXED_OBSERVATIONS", catalogAuditClassification(listOf(first,
            second.copy(stage = "CONTEXT"))))
        assertEquals("JPEG_PREFIX_VERIFIED", catalogThumbnailContent(ResearchDirectHttpSample(
            206, "image/jpeg", byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte()), false)))
        assertEquals("IMAGE_PREFIX_UNVERIFIED", catalogThumbnailContent(ResearchDirectHttpSample(
            200, "image/jpeg", "<html>".toByteArray(), true)))
    }

    @Test fun serviceContractsNeverLeakAcrossProfilesOrChangedTargets() {
        val votes = targets.single { it.id == "candidate-votes" }
        val thumbnail = targets.single { it.id == "candidate-thumbnail" }
        assertEquals("youtube-morphe.ryd.v1", catalogResourceContentContract(votes)?.id)
        assertEquals("youtube.thumbnail.jpeg-prefix.v1", catalogResourceContentContract(thumbnail)?.id)
        for (original in listOf(votes, thumbnail)) {
            for (changed in listOf(original.copy(profile = null),
                original.copy(profile = CatalogServiceProfile.TELEGRAM),
                original.copy(profile = CatalogServiceProfile.DISCORD),
                original.copy(url = "https://example.org/"),
                original.copy(url = original.url + "&changed=1"),
                original.copy(category = "generic"),
                original.copy(kind = "FACTORY_ROOT"))) {
                assertNull(catalogResourceContentContract(changed))
            }
        }
        for (profile in listOf(CatalogServiceProfile.TELEGRAM, CatalogServiceProfile.DISCORD)) {
            val text = File("src/main/assets/" + profile.asset).readText()
            val list = catalogAuditTargets(text, profile)
            assertEquals(if (profile == CatalogServiceProfile.TELEGRAM) 19 else 10, list.size)
            assertTrue(list.all { it.profile == profile && it.category == profile.genericCategory &&
                catalogResourceContentContract(it) == null && it.kind == "FACTORY_ROOT" })
            assertTrue(runCatching { catalogAuditTargets(text, CatalogServiceProfile.YOUTUBE_MORPHE) }.exceptionOrNull() is BenchmarkBlocked)
        }
    }

    @Test fun sameGenericEvaluatorKeepsOtherServiceHttpSamplesSeparateFromFunctionProof() = runBlocking {
        for (profile in listOf(CatalogServiceProfile.TELEGRAM, CatalogServiceProfile.DISCORD)) {
            val list = catalogAuditTargets(File("src/main/assets/" + profile.asset).readText(), profile)
            val result = collectCatalogAudit(list, { true }) { target, round -> sample(target, round) }
            assertEquals(list.size * 2, result.samples.size)
            assertTrue(result.samples.all { it.httpOutcome == ResourceHttpOutcome.HTTP_SAMPLE_ONLY &&
                it.contractId == null && it.contentCheck == "NOT_CHECKED" })
            val observation = catalogAuditObservation(list, result, "FIXTURE")
            assertEquals(observation.expected, observation.actual)
            assertEquals(profile.name, observation.input.asJsonObject.get("serviceProfile").asString)
            assertFalse(observation.input.asJsonObject.get("eligibleForStrategyEvidence").asBoolean)
            assertEquals(0, observation.input.asJsonObject.getAsJsonObject("attribution").size())
        }
        val generic = CatalogAuditTarget("candidate-votes", "https://example.org/", "generic", "PUBLIC_PATH_SAMPLE")
        val row = sample(generic, 1)
        assertEquals(ResourceHttpOutcome.HTTP_SAMPLE_ONLY, row.httpOutcome)
        assertEquals("NOT_CHECKED", row.contentCheck)
        val rejected = sample(generic, 2, 404)
        assertEquals(ResourceHttpOutcome.HTTP_STATUS_REJECTED, rejected.httpOutcome)
        assertFalse(rejected.sampleObserved)
    }

    @Test fun explicitProfileActionsKeepIndependentBudgetsAndRejectMixedOrArbitraryTargets() {
        val actions = listOf(Triple("BT17", BenchmarkCapability.CATALOG_AUDIT, 64),
            Triple("BT17-T", BenchmarkCapability.CATALOG_TELEGRAM, 38),
            Triple("BT17-D", BenchmarkCapability.CATALOG_DISCORD, 20))
        for ((id, action, count) in actions) {
            val asset = checkNotNull(factoryBenchmarks.single { it.id == id }.asset)
            val raw = File("src/main/assets/benchmark/" + asset).readText()
            val decoded = BenchmarkScenarioCodec.decode(raw.byteInputStream()).scenario
            assertEquals(action.id, decoded.steps.single().action)
            assertNotNull(action.catalogProfile)
            assertEquals(count, action.probeLimit)
            assertEquals(count, decoded.budgets.maxProbes)
            assertEquals(count * 8192, action.trafficLimit)
            assertEquals(count * 8192, decoded.budgets.maxTrafficBytes)
            assertEquals(SafetyClass.RUNTIME_CONSENT, action.safetyClass)
            assertTrue(runCatching { BenchmarkScenarioCodec.decode(raw.replace("\"params\": {}", "\"params\": {\"profile\":\"other\"}").byteInputStream()) }.exceptionOrNull() is ScenarioRejected)
            val mixed = benchmarkJson.fromJson(raw, com.google.gson.JsonObject::class.java)
            val steps = mixed.getAsJsonArray("steps")
            steps.add(steps[0].deepCopy().asJsonObject.apply {
                addProperty("id", "other-audit")
                addProperty("action", if (action == BenchmarkCapability.CATALOG_DISCORD)
                    BenchmarkCapability.CATALOG_TELEGRAM.id else BenchmarkCapability.CATALOG_DISCORD.id)
            })
            assertTrue(runCatching { BenchmarkScenarioCodec.decode(benchmarkJson.toJson(mixed).byteInputStream()) }.exceptionOrNull() is ScenarioRejected)
        }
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

    @Test fun candidateCalibrationIsExactExplicitAndManualOnly() {
        val resources = contentCalibrationResources()
        assertEquals(2, resources.size)
        val plan = ResearchPlan(false, "", 0, resources, listOf("calibration"), ResearchProfile.balanced,
            100, 60, 100, "fixture", 1, emptyList(), emptyMap(), "fixture.test",
            context = ResearchContext(null, null, null, null, listOf(CONTENT_CALIBRATION_ID)),
            manualCommands = listOf("-s2"), contentCalibrationRevision = CONTENT_CALIBRATION_REVISION)
        assertTrue(validContentCalibration(plan))
        val contracts = contentCalibrationContracts(plan)
        assertEquals(1, contracts.size)
        assertEquals("youtube.thumbnail.jpeg-prefix.v1", contracts.values.single().id)
        for (changed in listOf(plan.copy(resources = resources.reversed()),
            plan.copy(resources = resources.map { it.copy(url = it.url + "?other=1") }),
            plan.copy(manualCommands = null), plan.copy(contentCalibrationRevision = 2),
            plan.copy(context = plan.context?.copy(selectedListIds = listOf("custom"))))) {
            assertFalse(validContentCalibration(changed))
            assertTrue(contentCalibrationContracts(changed).isEmpty())
        }
        val legacy = plan.copy(contentCalibrationRevision = null)
        assertTrue(validContentCalibration(legacy))
        assertTrue(contentCalibrationContracts(legacy).isEmpty())
    }

    @Test fun candidateContentCheckRequiresCorrectPathAndSampleAndNeverChangesHttpSuccess() {
        val target = youtubePublicPathTargets().single { it.id == "candidate-thumbnail" }
        val contract = catalogResourceContentContract(target)!!
        val resource = target.resource()
        val probe = ResearchProbe(resource.url, resource.category, 25, true, statusCode = 206, bytes = 100,
            pathStage = ResearchPathStage.DESTINATION_HTTP, socksReplyCode = 0, transportDetail = "HTTP_SAMPLE_VERIFIED")
        val jpeg = ResearchDirectHttpSample(206, "image/jpeg",
            byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte()), false)
        fun check(p: ResearchProbe = probe, sample: ResearchDirectHttpSample? = jpeg) =
            assessCandidateHttpContent(resource, p, 5000, sample, contract)
        assertEquals(ResourceHttpOutcome.CONTENT_PREFIX_VERIFIED, check().outcome)
        assertEquals(ResourceHttpOutcome.CONTENT_NOT_VERIFIED, check(sample = jpeg.copy(body = "<html>".toByteArray())).outcome)
        assertEquals(ResourceHttpOutcome.CONTENT_NOT_VERIFIED, check(sample = null).outcome)
        assertEquals(ResourceHttpOutcome.INVALID_EXECUTION, check(probe.copy(socksReplyCode = null)).outcome)
        assertEquals(ResourceHttpOutcome.INVALID_EXECUTION, check(probe.copy(transportDetail = PROBE_EXECUTION_DEADLINE_OVERRUN)).outcome)
        assertEquals(ResourceHttpOutcome.HTTP_STATUS_REJECTED, check(probe.copy(success = false, statusCode = 404,
            failure = ProbeFailure.HTTP_STATUS)).outcome)
        assertTrue(probe.success)
        assertFalse(benchmarkJson.toJson(check()).contains("body"))
    }
}
