package io.github.romanvht.byedpi.benchmark

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import io.github.romanvht.byedpi.lab.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class BenchmarkProtocolTest {
    @get:Rule val folder = TemporaryFolder()

    private val assets = File("src/main/assets/benchmark")
    private val build = BenchmarkBuild("developer-host", null, null, null, "ba53229", "2", "1")
    private fun asset(name: String): InputStream = File(assets, name).inputStream()
    private fun fixture(name: String = "01_Fixture_Smoke.netest") =
        BenchmarkScenarioCodec.decode(asset(name))

    private fun runner(library: BenchmarkTestLibrary = BenchmarkTestLibrary(::asset)) =
        BenchmarkRunner(library, { System.nanoTime() / 1_000_000 }, System::currentTimeMillis)

    @Test fun textReadbackRejectsMissingSubstitutedAndReplayedEvidence() {
        val identity = BenchmarkAttemptIdentity("run", "attempt", "plan", "step")
        fun session() = TextReadbackSession(identity, TextControl.MATCH)
        fun proof(s: TextReadbackSession) = TextFixtureEvidence(s.binding, TextFixtureRoute(41000, 42000), "body")
        val original = session()
        val receipt = proof(original)
        val frame = TextFixtureFrame(receipt, "reference")
        fun finish(s: TextReadbackSession, w: TextFixtureEvidence?, f: TextFixtureFrame?) =
            s.finish(w, f, "reference", "negative", "blank")
        assertEquals(TextReadbackStatus.MATCHED_PIXELS, finish(original, receipt, frame))
        assertEquals(TextReadbackStatus.REPLAY, finish(original, receipt, frame))
        assertEquals(TextReadbackStatus.INVALID, finish(session(), receipt, frame))
        for (change in listOf<(TextFixtureEvidence) -> TextFixtureEvidence>(
            { it.copy(route = it.route.copy(serverPort = 42001)) }, { it.copy(payloadHash = "other") },
            { it.copy(binding = receipt.binding) })) {
            val s = session()
            val w = proof(s)
            assertEquals(TextReadbackStatus.INVALID, finish(s, w, TextFixtureFrame(change(w), "reference")))
        }
        assertEquals(TextReadbackStatus.MISSING, finish(session(), receipt, null))
        assertEquals(TextReadbackStatus.MISSING, finish(session(), null, frame))
        val s = session()
        assertEquals(TextReadbackStatus.INVALID, finish(s, proof(s), TextFixtureFrame(proof(s), "blank")))
    }

    @Test fun bulkHistoryCleanupRemovesRunNamespacesButPreservesScenarioLibrary() = runBlocking {
        val root = folder.newFolder()
        val disk = BenchmarkDisk(root)
        val scenario = fixture()
        disk.saveScenario(scenario)
        val runId = UUID.randomUUID().toString()
        disk.create(runId, scenario.original, 1024 * 1024)
        val unrelated = root.resolve("runs/unrelated").apply { mkdirs() }
        val result = disk.clearHistory()
        assertEquals(1, result.removed)
        assertEquals(1, result.retained)
        assertFalse(root.resolve("runs/$runId").exists())
        assertTrue(unrelated.isDirectory)
        assertTrue(disk.history().isEmpty())
        assertEquals(scenario.hash, disk.savedScenarios().single().hash)
    }

    @Test fun packageExamplesAndEveryBuiltInProfilePassStrictValidation() {
        for (scenario in assets.listFiles().orEmpty().filter { it.extension == "netest" }) {
            val parsed = BenchmarkScenarioCodec.decode(scenario.inputStream())
            assertArrayEquals(scenario.readBytes(), parsed.original)
            assertTrue(parsed.scenario.steps.isNotEmpty())
        }
        for (profile in BenchmarkScenarioCodec.profiles) {
            assertEquals(profile, BenchmarkRegistry.builtIn(profile, ::asset).scenario.profile)
        }
        val export = benchmarkJson.fromJson(BenchmarkRegistry.export(build).decodeToString(), JsonObject::class.java)
        val actions = export.getAsJsonArray("actions").map { it.asJsonObject }
        assertEquals(actions.size, actions.map { it.string("id") }.distinct().size)
        assertTrue(actions.all {
            it.flag("supported") && it.getAsJsonArray("testIds").size() > 0 ||
                !it.flag("supported") && it.string("unavailableReason").isNotBlank()
        })
    }

    @Test fun researchLoopbackRunsOnlyTheRegisteredModesAndRequiresAndroidEvidence() = runBlocking<Unit> {
        val scenario = fixture("BT04_R10_Research_Loopback.netest")
        val selected = mutableListOf<ResearchLoopbackMode>()
        val library = BenchmarkTestLibrary(::asset, verifyResearchModes = { mode ->
            selected.add(mode)
            throw BenchmarkBlocked("ANDROID_WORKER_REQUIRED")
        })
        val result = runner(library).run(scenario, build, BenchmarkDisk(folder.newFolder()), BenchmarkControl())
        assertEquals(ResearchLoopbackMode.entries.toList(), selected)
        assertEquals(listOf(Verdict.PASS, Verdict.BLOCKED, Verdict.BLOCKED, Verdict.BLOCKED), result.results.map { it.status })
        assertTrue(result.raw.none { it.testId == "engine.research-loopback.v2" })
        val original = scenario.original.decodeToString()
        assertThrows(ScenarioRejected::class.java) {
            BenchmarkScenarioCodec.decode(original.replace("\"mode\":\"ANALYZE\"", "\"mode\":\"OTHER\"").byteInputStream())
        }
        assertThrows(ScenarioRejected::class.java) {
            BenchmarkScenarioCodec.decode(original.replace("\"mode\":\"ANALYZE\"", "\"mode\":\"ANALYZE\",\"host\":\"example.org\"").byteInputStream())
        }
    }


    @Test fun nativeNonceBenchmarkIsBoundedExplicitAndBlockedWithoutDeviceAdapter() = runBlocking<Unit> {
        val scenario = fixture("BT18_R10_Local_Nonce.netest")
        assertEquals("BT18_R10_Local_Nonce.netest", factoryBenchmarks.single { it.id == "BT18" }.asset)
        val requested = mutableListOf<Pair<Int, LocalNonceBenchmarkProfile>>()
        val library = BenchmarkTestLibrary(::asset, verifyLocalNonce = { level, profile ->
            requested.add(level to profile)
            throw BenchmarkBlocked("ANDROID_WORKER_REQUIRED")
        })
        val result = runner(library).run(scenario, build, BenchmarkDisk(folder.newFolder()), BenchmarkControl())
        assertEquals(listOf(1 to LocalNonceBenchmarkProfile.NEUTRAL, 1 to LocalNonceBenchmarkProfile.SPLIT,
            8 to LocalNonceBenchmarkProfile.NEUTRAL, 8 to LocalNonceBenchmarkProfile.SPLIT), requested)
        assertEquals(List(4) { Verdict.BLOCKED }, result.results.map { it.status })
        assertTrue(result.raw.none { it.testId == "engine.local-nonce.v1" })
        val original = scenario.original.decodeToString()
        assertThrows(ScenarioRejected::class.java) {
            BenchmarkScenarioCodec.decode(original.replace("\"levelId\":\"1\"", "\"levelId\":\"9\"").byteInputStream())
        }
        assertThrows(ScenarioRejected::class.java) {
            BenchmarkScenarioCodec.decode(original.replace("\"profileId\":\"NEUTRAL\"", "\"profileId\":\"CUSTOM\"").byteInputStream())
        }
        assertThrows(ScenarioRejected::class.java) {
            BenchmarkScenarioCodec.decode(original.replace("\"profileId\":\"NEUTRAL\"", "\"profileId\":\"NEUTRAL\",\"host\":\"example.org\"").byteInputStream())
        }
    }

    @Test fun loopbackBenchmarkProvidesBothTrialOrdinalsWithoutChangingTheWireEvidence() {
        val resource = ResearchResource("http://127.0.0.1/", "web")
        val actual = ResearchProbe("http://127.0.0.1:1234/control", "core", 17, true, 200,
            socksReplyCode = 0, deadlineMs = 3000, transportDetail = "CONTROL_BODY_VERIFIED")
        val result = ResearchMeasurement("", null, 0, ResearchPhase.CONTROL, ResearchProfile.quick,
            listOf(actual.copy(url = resource.url, category = resource.category)), "android-loopback", 100,
            expectedResources = listOf(resource))
        assertEquals(MeasurementValidity.INCOMPLETE, result.assessment().validity)
        assertNull(result.medianMs)
        val fixed = result.copy(probes = listOf(actual.asSingleResourceTrial(resource)))
        assertEquals(MeasurementValidity.VALID, fixed.assessment().validity)
        assertEquals(17L, checkNotNull(fixed.medianMs))
    }

    @Test fun evolutionRevisionExecutesBothSearchArmsAgainstHeldOutOfflineTasks() = runBlocking {
        val temp = java.nio.file.Files.createTempDirectory("netevolve-evolution-test").toFile()
        try {
            val plan = fixture("BT15_R10_Evolution_Execution.netest")
            assertEquals(2, plan.scenario.revision)
            val snapshot = runner().run(plan, build, BenchmarkDisk(temp), BenchmarkControl())
            assertEquals(List(8) { Verdict.PASS }, snapshot.results.map(BenchmarkResult::status))
            val raw = snapshot.raw.filter { it.testId == "evolution.research-holdout.v1" }
            assertEquals(4, raw.size)
            for (record in raw) {
                val input = record.fixture.asJsonObject
                assertEquals(false, input.getAsJsonObject("evaluation").get("eligibleForLiveClaim").asBoolean)
                val design = input.getAsJsonObject("design")
                val training = design.getAsJsonArray("trainingCases").map { it.asString }.toSet()
                for (pair in input.getAsJsonArray("records").map { it.asJsonObject }) {
                    assertFalse(pair.getAsJsonObject("pair").get("caseId").asString in training)
                    for (arm in listOf(pair.getAsJsonObject("reference"), pair.getAsJsonObject("candidate"))) {
                        assertTrue(arm.get("measuredBatches").asInt > 0)
                        assertTrue(arm.get("reservedProbes").asInt <= design.get("probeBudget").asInt)
                    }
                }
            }
        } finally {
            temp.deleteRecursively()
        }
    }

    @Test(timeout = 480000) fun defaultExpandedBT15ExecutesSixComparisonsAndExportsBoundedEvidence() = runBlocking {
        val plan = fixture("BT15_R10_Evolution_Expanded.netest")
        assertEquals(3, plan.scenario.revision)
        assertEquals("BT15_R10_Evolution_Expanded.netest", factoryBenchmarks.single { it.id == "BT15" }.asset)
        val snapshot = runner().run(plan, build, BenchmarkDisk(folder.newFolder()), BenchmarkControl())
        assertEquals(List(10) { Verdict.PASS }, snapshot.results.map { it.status })
        val raw = snapshot.raw.filter { it.testId == "evolution.research-holdout.v2" }
        assertEquals(6, raw.size)
        val allRunIds = mutableSetOf<String>()
        for (record in raw) {
            val evidence = record.fixture.asJsonObject
            assertFalse(evidence.getAsJsonObject("evaluation").get("eligibleForLiveClaim").asBoolean)
            assertEquals(64, evidence.getAsJsonArray("tasks").size())
            val rows = evidence.getAsJsonArray("records").map { it.asJsonObject }
            assertEquals(64, rows.size)
            assertEquals(64, rows.map { it.get("seed").asLong }.toSet().size)
            for (row in rows) for (key in listOf("reference", "candidate")) {
                val arm = row.getAsJsonObject(key)
                assertTrue(allRunIds.add(arm.getAsJsonObject("arm").get("runId").asString))
                assertTrue(arm.get("reservedProbes").asInt <= 120)
            }
        }
        assertEquals(768, allRunIds.size)
        assertTrue(snapshot.hasEvolutionEvidence())
        assertTrue(BenchmarkReport.verify(BenchmarkReport.archive(snapshot)))
    }

    @Test fun malformedOversizeUnsupportedAndUnsafeInputsNeverReachExecution() {
        val original = fixture().original.decodeToString()
        val invalid = listOf(
            original.replaceFirst("\"schemaVersion\": 1", "\"schemaVersion\": 1, \"schemaVersion\": 1"),
            original.replaceFirst("\"schemaVersion\": 1", "\"schemaVersion\": 2"),
            original.replaceFirst("\"revision\": 1", "\"revision\": NaN"),
            original.replaceFirst("\"isolation\": true", "\"isolation\": false"),
            original.replaceFirst("\"writeToAdaptiveMemory\": false", "\"writeToAdaptiveMemory\": true"),
            original.replaceFirst("scoring.verify_fixture", "android.run.command"),
            original.replaceFirst("\"actionVersion\": 1", "\"actionVersion\": 2"),
            original.replaceFirst("scoring-mixed-01", "https://example.test/x.sh"),
            original.replaceFirst("\"fixtureId\":", "\"path\":\"../../db\", \"fixtureId\":"),
            original.replaceFirst("\"dependsOn\": []", "\"dependsOn\": [\"T001\"]"),
            original.replaceFirst("\"dependsOn\": []", "\"dependsOn\": [\"T003\"]"),
            original.replaceFirst("\"maxProbes\": 0", "\"maxProbes\": -1"),
            original.replaceFirst("\"timeoutSeconds\": 30", "\"timeoutSeconds\": 3600"),
            original.replaceFirst("\"revision\": 1", "\"revision\": " + "[".repeat(18) + "0" + "]".repeat(18)),
            original + "x",
            original + " ".repeat(BenchmarkScenarioCodec.MAX_BYTES),
        )
        invalid.forEachIndexed { index, candidate ->
            assertNotEquals("Invalid fixture $index", original, candidate)
            assertTrue("Invalid input accepted at index $index", runCatching {
                BenchmarkScenarioCodec.decode(candidate.byteInputStream())
            }.exceptionOrNull() is ScenarioRejected)
        }
        val invalidUtf8 = byteArrayOf(123, 34, 0xC0.toByte(), 0xAF.toByte(), 34, 125)
        assertTrue(runCatching { BenchmarkScenarioCodec.decode(invalidUtf8.inputStream()) }.exceptionOrNull() is ScenarioRejected)
    }

    @Test fun smokeRunsProductionFunctionsAndExportsIndependentRecomputableEvidence() = runBlocking {
        val disk = BenchmarkDisk(folder.newFolder())
        val input = fixture()
        val result = runner().run(input, build, disk, BenchmarkControl())
        assertEquals(listOf(Verdict.PASS, Verdict.PASS, Verdict.PASS), result.results.map { it.status })
        assertEquals(3, result.raw.size)
        assertEquals(input.hash, disk.original(result.runId).hash)
        assertEquals(result.runId, disk.history().single().runId)
        val packed = BenchmarkReport.archive(result)
        assertTrue(BenchmarkReport.verify(packed))
        assertFalse(BenchmarkReport.verify(packed.copyOf(packed.size / 2)))
        assertTrue(BenchmarkReport.verify(BenchmarkReport.archive(result, compact = true)))
        fun repack(tamper: String): ByteArray = ByteArrayOutputStream().also { bytes ->
            ZipOutputStream(bytes).use { zip ->
                readArchive(packed).forEach { (name, data) ->
                    val path = if (tamper == "path" && name == "summary.json") "../summary.json" else name
                    zip.putNextEntry(ZipEntry(path))
                    zip.write((if (tamper == "payload" && name == "summary.json") "$data " else data).toByteArray())
                    zip.closeEntry()
                }
            }
        }.toByteArray()
        assertFalse(BenchmarkReport.verify(repack("path")))
        assertFalse(BenchmarkReport.verify(repack("payload")))
    }

    @Test fun winningFixtureMetricsAreRecomputedFromExportedTrials() = runBlocking {
        val result = runner().run(fixture(), build, BenchmarkDisk(folder.newFolder()), BenchmarkControl())
        val archive = BenchmarkReport.archive(result)
        val files = readArchive(archive)
        val evidence = com.google.gson.JsonParser.parseString(files.getValue("evidence.json")).asJsonArray
            .single { it.asJsonObject.string("testId") == "scoring.mixed.v1" }.asJsonObject
        val trials = evidence.getAsJsonObject("fixture").getAsJsonArray("resources").map { row ->
            row.asJsonObject.getAsJsonArray("probes").map { probe ->
                val sample = probe.asJsonObject
                if (sample.string("status") == "success") sample.get("latencyMs").asInt else null
            }
        }
        val successes = trials.flatten().filterNotNull().sorted()
        val actual = result.results.flatMap(BenchmarkResult::assertions)
            .single { it.testId == "scoring.mixed.v1" }.actual.asJsonObject
        assertEquals(40, trials.count { group -> group.none { it == null } } * 100 / trials.size)
        assertEquals(80, trials.count { group -> group.any { it != null } } * 100 / trials.size)
        assertEquals(60, successes.size * 100 / trials.sumOf(List<Int?>::size))
        assertEquals(50, successes[successes.size / 2])
        assertEquals(90, successes[kotlin.math.ceil(successes.size * 0.95).toInt() - 1])
        assertEquals(40, actual.get("stabilityPercent").asInt)
        assertEquals(80, actual.get("availabilityPercent").asInt)
        assertEquals(60, actual.get("probeSuccessPercent").asInt)
        assertEquals(50, actual.get("p50Ms").asInt)
        assertEquals(90, actual.get("p95Ms").asInt)
    }

    @Test fun wrongOracleFailsAndBlocksDependentsWhileIndependentStepsStillRun() = runBlocking {
        val precondition = fixture().scenario.steps.first()
        val links = listOf(precondition, BenchmarkStep("needs-proof", BenchmarkCapability.REPORT.id, 1, JsonObject(),
            30, listOf(precondition.id)), fixture().scenario.steps.last())
        val original = fixture().scenario.copy(steps = links)
        val altered = BenchmarkTestLibrary({ name ->
            if (name == "scoring-mixed-01.json") asset(name).bufferedReader().use {
                it.readText().replace("\"stabilityPercent\": 40", "\"stabilityPercent\": 41").byteInputStream()
            } else asset(name)
        })
        val result = runner(altered).run(BenchmarkScenarioCodec.decode(benchmarkJson.toJson(original).byteInputStream()),
            build, BenchmarkDisk(folder.newFolder()), BenchmarkControl())
        assertEquals(listOf(Verdict.FAIL, Verdict.BLOCKED, Verdict.PASS), result.results.map { it.status })
        assertEquals("ORACLE_MISMATCH", result.results.first().reasonCode)
        assertEquals("PREREQUISITE_NOT_PASSED", result.results[1].reasonCode)
    }

    @Test fun unresolvedLiveActionsAndSelectedDependenciesHaveExplicitResults() = runBlocking {
        val disk = BenchmarkDisk(folder.newFolder())
        val live = fixture("03_Monitor_Live.netest")
        val result = runner().run(live, build, disk, BenchmarkControl(), selected = setOf("T002"))
        assertEquals(listOf(Verdict.BLOCKED, Verdict.BLOCKED, Verdict.SKIPPED), result.results.map { it.status })
        assertEquals(setOf("step-1", "step-2"), result.selectedStepIds)
        assertTrue(result.raw.isEmpty())
        assertTrue(BenchmarkReport.verify(BenchmarkReport.archive(result)))
        val doq = live.scenario.copy(steps = listOf(
            BenchmarkStep("quic", BenchmarkCapability.DOQ.id, 1, JsonObject(), 20, emptyList()),
            BenchmarkStep("dependent", BenchmarkCapability.REPORT.id, 1, JsonObject(), 20, listOf("quic")),
        ))
        val blocked = runner().run(BenchmarkScenarioCodec.decode(benchmarkJson.toJson(doq).byteInputStream()),
            build, disk, BenchmarkControl())
        assertEquals(listOf(Verdict.BLOCKED, Verdict.BLOCKED), blocked.results.map { it.status })
        assertEquals(listOf("DOQ_TRANSPORT_UNAVAILABLE", "PREREQUISITE_NOT_PASSED"), blocked.results.map { it.reasonCode })
        assertTrue(blocked.raw.isEmpty())
    }

    @Test fun pauseStopsAtBoundaryAndCancellationKeepsTheAttempt() = runBlocking {
        val disk = BenchmarkDisk(folder.newFolder())
        val step = BenchmarkStep("slow", BenchmarkCapability.MEMORY.id, 1, JsonObject(), 20, emptyList())
        val input = fixture().scenario.copy(steps = listOf(step, fixture().scenario.steps.first()))
        val control = BenchmarkControl().apply { pause() }
        val started = CompletableDeferred<Unit>()
        val paused = CompletableDeferred<Unit>()
        val library = BenchmarkTestLibrary(::asset, verifyMemory = {
            started.complete(Unit)
            delay(100_000)
            error("Cancelled action must never publish an observation")
        })
        val task = async {
            runner(library).run(BenchmarkScenarioCodec.decode(benchmarkJson.toJson(input).byteInputStream()),
                build, disk, control) {
                if (it.state == BenchmarkState.PAUSED) paused.complete(Unit)
            }
        }
        withTimeout(3_000) { paused.await() }
        assertFalse(started.isCompleted)
        control.resume()
        withTimeout(3_000) { started.await() }
        task.cancel()
        task.join()
        val partial = disk.history().single()
        assertEquals(BenchmarkState.ABORTED, partial.state)
        assertEquals(listOf(Verdict.ABORTED, Verdict.SKIPPED), partial.results.map { it.status })
        assertEquals(1, partial.results.first().attempts.size)
        assertTrue(BenchmarkReport.verify(BenchmarkReport.archive(partial)))
    }

    @Test fun restartRetainsPriorAttemptsAndMarksTheStartedStepInterrupted() = runBlocking {
        val disk = BenchmarkDisk(folder.newFolder())
        val imported = fixture()
        val values = imported.sanitized()
        val runId = UUID.randomUUID().toString()
        disk.create(runId, imported.original, BenchmarkRunner.REPORT_HARD_LIMIT)
        val active = values.steps[1]
        disk.write(BenchmarkSnapshot(runId, BenchmarkState.RUNNING, values, imported.hash, build, benchmarkUtc(0),
            results = listOf(values.steps.first().result(Verdict.BLOCKED, "CONTROL")),
            activeStep = active, activeAttempt = "old-attempt"))
        val recovered = disk.history(reconcile = true).single()
        assertEquals(BenchmarkState.INTERRUPTED, recovered.state)
        assertEquals(listOf(Verdict.BLOCKED, Verdict.ABORTED, Verdict.SKIPPED), recovered.results.map { it.status })
        assertEquals("old-attempt", recovered.results[1].attempts.single().attemptId)
        assertEquals(recovered.events, disk.history(reconcile = true).single().events)
        assertTrue(BenchmarkReport.verify(BenchmarkReport.archive(recovered)))
    }

    @Test fun exportedReportHidesImportedFieldsAndComparisonRejectsDifferentBuildContexts() = runBlocking {
        val plan = fixture().scenario.copy(name = "example token sk-never-export", scenarioId = "sensitive-private-id")
        val bytes = benchmarkJson.toJson(plan).toByteArray()
        val imported = BenchmarkScenarioCodec.decode(bytes.inputStream())
        val disk = BenchmarkDisk(folder.newFolder())
        val before = runner().run(imported, build, disk, BenchmarkControl())
        val after = runner().run(imported, build.copy(scoringVersion = "changing"), disk, BenchmarkControl())
        val archive = BenchmarkReport.archive(after, baseline = before)
        val content = readArchive(archive)
        assertTrue(content.values.none { "sk-never-export" in it || "sensitive-private-id" in it })
        assertTrue("SCORING" in content.getValue("comparison.json"))
        assertTrue(bytes.contentEquals(disk.original(after.runId).original))
    }

    @Test fun catalogAuditRequiresSeparateAdapterAndExportsDiagnosticEvidenceOnly() = runBlocking {
        val plan = fixture("BT17_R10_Catalog_Audit.netest")
        val disk = BenchmarkDisk(folder.newFolder())
        var memoryCalls = 0
        var auditCalls = 0
        val defaultLibrary = BenchmarkTestLibrary(::asset) {
            memoryCalls++
            error("Catalog must not invoke the Memory adapter")
        }
        val blocked = runner(defaultLibrary).run(plan, build, disk, BenchmarkControl())
        assertEquals(Verdict.BLOCKED, blocked.results.single().status)
        assertEquals("CATALOG_AUDIT_CONSENT_REQUIRED", blocked.results.single().reasonCode)
        assertTrue(blocked.raw.isEmpty())
        assertEquals(0, memoryCalls)
        val library = BenchmarkTestLibrary(::asset, auditCatalog = {
            auditCalls++
            val targets = catalogAuditTargets(File("src/main/assets/proxytest_youtube_universal.sites").readText())
            val observations = collectCatalogAudit(targets, { true }) { target, round ->
                catalogAuditSample(target, round, ResearchProbe(target.url, target.category, 25L, false,
                    statusCode = 404, failure = ProbeFailure.HTTP_STATUS, bytes = 128,
                    transportDetail = "HTTP_STATUS_OUTSIDE_CONTRACT"))
            }
            catalogAuditObservation(targets, observations, "FIXTURE")
        }, verifyMemory = {
            memoryCalls++
            error("Catalog must not invoke the Memory adapter")
        })
        val result = runner(library).run(plan, build, disk, BenchmarkControl())
        assertEquals(1, auditCalls)
        assertEquals(0, memoryCalls)
        assertEquals(Verdict.PASS, result.results.single().status)
        val evidence = result.raw.single().fixture.asJsonObject
        assertFalse(evidence.get("referenceRouteVerified").asBoolean)
        assertFalse(evidence.get("eligibleForStrategyEvidence").asBoolean)
        assertEquals(32, evidence.getAsJsonArray("targets").size())
        for (row in evidence.getAsJsonArray("targets")) {
            assertEquals("UNQUALIFIED", row.asJsonObject.get("functionalQualification").asString)
            assertEquals("REPEATABLE_HTTP_STATUS_REJECTION", row.asJsonObject.get("classification").asString)
        }
        assertEquals(64L, result.metrics.single { it.metricId == "catalog_probe_observations" }.value)
        assertEquals(0L, result.metrics.single { it.metricId == "catalog_http_samples" }.value)
        assertEquals(8192L, result.metrics.single { it.metricId == "catalog_http_read_bytes" }.value)
        val wire = result.metrics.single { it.metricId == "wire_traffic" }
        assertNull(wire.value)
        assertEquals("DIRECT_NETWORK_WIRE_COUNTER_UNAVAILABLE", wire.missingReason)
        val archive = BenchmarkReport.archive(result)
        assertTrue(BenchmarkReport.verify(archive))
        val manifest = benchmarkJson.fromJson(readArchive(archive).getValue("manifest.json"), JsonObject::class.java)
        assertEquals("DIRECT_CATALOG_OBSERVATIONS_IN_EVIDENCE",
            manifest.getAsJsonObject("unavailable").get("measurements.csv").asString)
    }

    @Test fun otherServiceCatalogActionsSelectOnlyTheirOwnDiagnosticProfile() = runBlocking {
        for ((assetName, profile, count) in listOf(
            Triple("BT17_T_R10_Catalog_Audit.netest", CatalogServiceProfile.TELEGRAM, 38),
            Triple("BT17_D_R10_Catalog_Audit.netest", CatalogServiceProfile.DISCORD, 20))) {
            val plan = fixture(assetName)
            val blocked = runner().run(plan, build, BenchmarkDisk(folder.newFolder()), BenchmarkControl())
            assertEquals(Verdict.BLOCKED, blocked.results.single().status)
            assertEquals("CATALOG_AUDIT_CONSENT_REQUIRED", blocked.results.single().reasonCode)
            assertTrue(blocked.raw.isEmpty())
            var calls = 0
            val library = BenchmarkTestLibrary(::asset, auditCatalog = { requested ->
                assertEquals(profile, requested)
                calls++
                val targets = catalogAuditTargets(File("src/main/assets/" + requested.asset).readText(), requested)
                val result = collectCatalogAudit(targets, { true }) { target, round ->
                    catalogAuditSample(target, round, ResearchProbe(target.url, target.category, 25L, false,
                        statusCode = 404, failure = ProbeFailure.HTTP_STATUS, bytes = 128,
                        transportDetail = "HTTP_STATUS_OUTSIDE_CONTRACT"))
                }
                catalogAuditObservation(targets, result, "FIXTURE")
            }, verifyMemory = { error("Diagnostic audit must not call Memory") })
            val run = runner(library).run(plan, build, BenchmarkDisk(folder.newFolder()), BenchmarkControl())
            assertEquals(1, calls)
            assertEquals(Verdict.PASS, run.results.single().status)
            val raw = run.raw.single().fixture.asJsonObject
            assertEquals(profile.name, raw.get("serviceProfile").asString)
            assertFalse(raw.get("eligibleForStrategyEvidence").asBoolean)
            assertEquals(count / 2, raw.getAsJsonArray("targets").size())
            assertEquals(count.toLong(), run.metrics.single { it.metricId == "catalog_probe_observations" }.value)
            assertTrue(BenchmarkReport.verify(BenchmarkReport.archive(run)))
        }
    }

    @Test fun expiredWatchdogAttemptNeverProducesAReportAssertion() = runBlocking {
        val step = BenchmarkStep("hung", BenchmarkCapability.MEMORY.id, 1, JsonObject(), 1, emptyList())
        val scenario = fixture().scenario.copy(steps = listOf(step, fixture().scenario.steps.last()))
        val library = BenchmarkTestLibrary(::asset, verifyMemory = {
            delay(10_000)
            error("A timed-out check cannot complete")
        })
        val result = runner(library).run(BenchmarkScenarioCodec.decode(benchmarkJson.toJson(scenario).byteInputStream()),
            build, BenchmarkDisk(folder.newFolder()), BenchmarkControl())
        assertEquals(listOf(Verdict.ABORTED, Verdict.PASS), result.results.map { it.status })
        assertEquals("STEP_DEADLINE", result.results.first().reasonCode)
        assertTrue(result.results.first().assertions.isEmpty())
        assertTrue(BenchmarkReport.verify(BenchmarkReport.archive(result)))
    }

    @Test fun manualObservationIsDistinctFromUnsupportedCombinedMonitoring() = runBlocking {
        val manual = fixture("04_Morphe_Manual.netest")
        val facts = benchmarkJson.toJsonTree(mapOf("playback" to true, "previews" to false))
        val expected = benchmarkJson.toJsonTree(mapOf("playback" to true, "previews" to true))
        var prompts = 0
        val library = BenchmarkTestLibrary(::asset, observeMorphe = {
            prompts++
            Observation("manual.morphe.user-observation.v1", expected, facts, facts)
        })
        val disk = BenchmarkDisk(folder.newFolder())
        val result = runner(library).run(manual, build, disk, BenchmarkControl())
        val assertion = result.results.single().assertions.single()
        assertEquals(EvidenceLevel.MANUAL, assertion.level)
        assertEquals(Verdict.FAIL, assertion.status)
        val combined = manual.scenario.copy(steps = manual.scenario.steps.map { step ->
            step.copy(params = step.params.deepCopy().apply { addProperty("collectMonitor", true) })
        })
        val prereq = runner(library).run(BenchmarkScenarioCodec.decode(benchmarkJson.toJson(combined).byteInputStream()),
            build, disk, BenchmarkControl())
        assertEquals(1, prompts)
        assertEquals(Verdict.BLOCKED, prereq.results.single().status)
        assertEquals("MANUAL_MONITOR_ADAPTER_UNAVAILABLE", prereq.results.single().reasonCode)
    }

    @Test fun regressionCanAddOneExplicitlyPlannedDiagnosticWithoutHidingFailure() = runBlocking {
        val template = BenchmarkStep("report", BenchmarkCapability.REPORT.id, 1, JsonObject(), 20, emptyList())
        val scenario = fixture().scenario.copy(profile = "regression", steps = fixture().scenario.steps + template)
        val library = BenchmarkTestLibrary({ name ->
            if (name == "scoring-mixed-01.json") asset(name).bufferedReader().use {
                it.readText().replace("\"stabilityPercent\": 40", "\"stabilityPercent\": 39").byteInputStream()
            } else asset(name)
        })
        val result = runner(library).run(BenchmarkScenarioCodec.decode(benchmarkJson.toJson(scenario).byteInputStream()),
            build, BenchmarkDisk(folder.newFolder()), BenchmarkControl())
        assertEquals(Verdict.FAIL, result.results.first().status)
        assertEquals(5, result.results.size)
        assertEquals("diagnostic-1", result.results.last().stepId)
        assertEquals(Verdict.PASS, result.results.last().status)
        assertEquals(BenchmarkDiagnostic("diagnostic-1", "step-1", "ORACLE_MISMATCH"), result.adaptiveDiagnostics.single())
        val archive = BenchmarkReport.archive(result)
        assertTrue(BenchmarkReport.verify(archive))
        val redacted = BenchmarkScenarioCodec.decode(readArchive(archive).getValue("scenario.netest").byteInputStream())
        assertEquals(4, redacted.scenario.steps.size)
        assertFalse(redacted.scenario.steps.any { it.id == "diagnostic-1" })
    }

    @Test fun originalPublicScenarioBytesAndIdsSurviveEffectiveBudgetClamp() = runBlocking {
        val source = File("../docs/updates/NE-R7-001-005/evidence/BT01B_1829_Capability_Guard.netest")
        val supplied = BenchmarkScenarioCodec.decode(source.inputStream())
        val result = runner().run(supplied, build, BenchmarkDisk(folder.newFolder()), BenchmarkControl())
        val archive = BenchmarkReport.archive(result)
        val files = readArchive(archive)
        assertEquals(supplied.original.decodeToString(), files.getValue("scenario.netest"))
        assertEquals(listOf("BT01B-T01", "BT01B-T02", "BT01B-T03"), result.results.map(BenchmarkResult::stepId))
        assertEquals(listOf(Verdict.BLOCKED, Verdict.BLOCKED, Verdict.PASS), result.results.map(BenchmarkResult::status))
        assertTrue(BenchmarkReport.verify(archive))
    }

    @Test fun recoveryFixturesExerciseTheProductionRunnerWithoutScoringInvalidData() = runBlocking {
        val plan = fixture("BT12_R7_1_Recovery.netest")
        val result = runner().run(plan, build, BenchmarkDisk(folder.newFolder()), BenchmarkControl())
        assertEquals(5, result.results.size)
        assertTrue(result.results.all { it.status == Verdict.PASS })
        assertEquals(2, result.results[1].assertions.single().actual.asJsonObject.get("attempts").asInt)
        assertEquals(0, result.results[2].assertions.single().actual.asJsonObject.get("scored").asInt)
        assertEquals(0, result.results[3].assertions.single().actual.asJsonObject.get("recoveries").asInt)
    }

    private fun readArchive(bytes: ByteArray): Map<String, String> = ZipInputStream(bytes.inputStream()).use { input ->
        buildMap {
            while (true) {
                val row = input.nextEntry ?: break
                put(row.name, input.readBytes().decodeToString())
                input.closeEntry()
            }
        }
    }
}
