package io.github.romanvht.byedpi

import android.os.Looper
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.progressindicator.LinearProgressIndicator
import io.github.romanvht.byedpi.activities.AppBenchmarkActivity
import io.github.romanvht.byedpi.activities.LabDashboardActivity
import io.github.romanvht.byedpi.benchmark.*
import io.github.romanvht.byedpi.lab.FunctionalEvidenceSource
import io.github.romanvht.byedpi.lab.FunctionalFixtureExecution
import io.github.romanvht.byedpi.lab.FunctionalGoalStatus
import io.github.romanvht.byedpi.lab.FunctionalScenario
import io.github.romanvht.byedpi.lab.FunctionalScope
import io.github.romanvht.byedpi.lab.FunctionalTrial
import io.github.romanvht.byedpi.lab.FunctionalTrialOutcome
import io.github.romanvht.byedpi.lab.FunctionalTrialPlan
import io.github.romanvht.byedpi.lab.assessFunctionalGoal
import io.github.romanvht.byedpi.lab.OwnerObservationOutcome
import io.github.romanvht.byedpi.lab.WorkerIsolationCertificate
import io.github.romanvht.byedpi.lab.WorkerIsolationStore
import io.github.romanvht.byedpi.ui.benchmarkEvidence
import io.github.romanvht.byedpi.ui.benchmarkTitle
import io.github.romanvht.byedpi.ui.InlineOperationFeedback
import io.github.romanvht.byedpi.ui.R2Ui
import io.github.romanvht.byedpi.ui.ResearchResultsPane
import io.github.romanvht.byedpi.ui.ResultsItem
import io.github.romanvht.byedpi.ui.ResultsState
import io.github.romanvht.byedpi.ui.displayExistingRating
import io.github.romanvht.byedpi.ui.renderOperationProgress
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.io.File
import java.util.Locale
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [AndroidUiSnapshotTest.SnapshotEnvironment::class])
@LooperMode(LooperMode.Mode.PAUSED)
class AndroidBenchmarkFlowTest {

    @Test fun resultScreensShowExistingRatingWithoutConfusingZeroAndUnknown() {
        val locale = Locale.US
        assertEquals("0%", displayExistingRating(0.0, locale))
        assertEquals("100%", displayExistingRating(100.0, locale))
        assertEquals("72.5%", displayExistingRating(72.5, locale))
        assertEquals("—", displayExistingRating(null, locale))
        assertEquals("—", displayExistingRating(Double.NaN, locale))
        assertEquals("—", displayExistingRating(100.1, locale))
        assertEquals("—", displayExistingRating(-1.0, locale))
        assertEquals("<0.1%", displayExistingRating(0.001, locale))
        assertEquals(">99.9%", displayExistingRating(99.999, locale))

        val context = android.view.ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_Lab)
        val pane = ResearchResultsPane(context, R2Ui(context), {}, {}, {}, {}, {}, {}, {})
        val first = ResultsItem("alpha", 1, true, false, "local fixture", "43%", "5/5",
            "Details", "Probes", rating = displayExistingRating(72.5, locale))
        val zero = first.copy(key = "zero", rank = 2, confirmed = false, rating = displayExistingRating(0.0, locale))
        val missing = first.copy(key = "missing", rank = 3, confirmed = false, rating = displayExistingRating(null, locale))
        val rows = listOf(first, zero, missing)
        fun labels(root: View) = descendants(root).filterIsInstance<TextView>().map { it.text.toString() }.toList()
        val title = context.getText(R.string.r10_table_rating).toString()
        pane.render(rows, expert = false, focus = null, state = ResultsState.RESULTS,
            columns = false, compact = true, showFullTable = false)
        val simple = labels(pane.root)
        assertTrue("72.5%" in simple)
        assertTrue("$title · 0%" in simple)
        assertTrue("$title · —" in simple)
        pane.render(rows, expert = true, focus = "alpha", state = ResultsState.RESULTS,
            columns = true, compact = false, showFullTable = false)
        val expert = labels(pane.root)
        assertTrue("72.5%" in expert)
        assertTrue("0%" in expert)
        assertTrue("—" in expert)
        assertTrue("$title · 72.5%" in expert)
    }

    @Test fun feedbackUsesOnlyTheControllerBudgetAndClearsOnCancellation() = runBlocking {
        val context = android.view.ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_Lab)
        val progress = LinearProgressIndicator(context)
        progress.renderOperationProgress(true, 5, 10)
        assertEquals(5, progress.progress)
        assertEquals(10, progress.max)
        assertFalse(progress.isIndeterminate)
        progress.renderOperationProgress(true, 15, 10)
        assertTrue(progress.visibility != View.VISIBLE || progress.isIndeterminate)
        progress.renderOperationProgress(false, 5, 10)
        assertEquals(View.GONE, progress.visibility)

        val feedback = InlineOperationFeedback(context)
        val pending = launch(start = CoroutineStart.UNDISPATCHED) {
            feedback.during(R.string.r10_feedback_diagnostics) { CompletableDeferred<Unit>().await() }
        }
        assertEquals(View.VISIBLE, feedback.visibility)
        pending.cancelAndJoin()
        assertEquals(View.GONE, feedback.visibility)
    }

    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun bt19ReadsLoopbackBytesAndChecksIndependentRasterForBothControls() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val asset = checkNotNull(factoryBenchmarks.single { it.id == "BT19" }.asset)
        val plan = BenchmarkScenarioCodec.decode(context.assets.open("benchmark/$asset"))
        val library = BenchmarkTestLibrary({ context.assets.open("benchmark/$it") })
        val result = BenchmarkRunner(library, { System.nanoTime() / 1_000_000 }, System::currentTimeMillis)
            .run(plan, BenchmarkApp(context).build(), BenchmarkDisk(File(context.noBackupFilesDir, "bt19-test")),
                BenchmarkControl())
        assertEquals(result.results.map { it.reasonCode }.toString(), listOf(Verdict.PASS, Verdict.PASS),
            result.results.map { it.status })
        assertEquals(listOf("MATCHED_PIXELS", "DIFFERENT_PIXELS"),
            result.results.map { it.assertions.single().actual.asString })
        assertEquals(2, result.raw.map { it.fixture.asJsonObject.string("sessionId") }.distinct().size)
        for ((step, record) in result.results.zip(result.raw)) {
            val proof = record.fixture.asJsonObject
            assertEquals(result.runId, proof.string("runId"))
            assertEquals(plan.hash, proof.string("scenarioHash"))
            assertEquals(step.stepId, proof.string("stepId"))
            assertEquals(step.attempts.single().attemptId, proof.string("attemptId"))
            assertTrue(proof.flag("challengeVisible"))
            val expectedPixels = if (proof.string("control") == "MATCH") "referencePixels" else "negativePixels"
            assertEquals(proof.string(expectedPixels), proof.string("observedPixels"))
            assertNotEquals(proof.string("referencePixels"), proof.string("negativePixels"))
            assertEquals(proof["serverWitness"], proof["readerEvidence"])
            assertEquals(false, record.metadata["qualifiedApplicationSession"])
        }
        val facts = result.localFacts()
        assertEquals(2, facts.observed)
        assertEquals(1, facts.succeeded)
        assertEquals(1, facts.failed)
        assertSyntheticReadbackScore(result, "local-readonly-text", 50.0)
        assertRetrospectiveReadbackRejectsStaleWitness(result)
        val evidence = File(System.getProperty("netevolve.snapshot.dir", "build/round2-snapshots"))
        evidence.mkdirs()
        File(evidence, "BT19-host-text-readback.zip").writeBytes(BenchmarkReport.archive(result))
    }

    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun bt20RejectsWrongPixelsAndInvalidPngThroughFactoryRunner() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val entry = factoryBenchmarks.singleOrNull { it.id == "BT20" }
        assertNotNull("Factory is missing the local image operation control", entry)
        val asset = checkNotNull(checkNotNull(entry).asset)
        val plan = BenchmarkScenarioCodec.decode(context.assets.open("benchmark/$asset"))
        val result = BenchmarkRunner(BenchmarkTestLibrary({ context.assets.open("benchmark/$it") }),
            { System.nanoTime() / 1_000_000 }, System::currentTimeMillis)
            .run(plan, BenchmarkApp(context).build(), BenchmarkDisk(File(context.noBackupFilesDir, "bt20-test")),
                BenchmarkControl())
        assertEquals(result.results.map { it.reasonCode }.toString(), List(3) { Verdict.PASS },
            result.results.map { it.status })
        assertEquals(listOf("MATCHED_PIXELS", "DIFFERENT_PIXELS", "DECODE_FAILED"),
            result.results.map { it.assertions.single().actual.asString })
        assertEquals(3, result.raw.map { it.fixture.asJsonObject.string("sessionId") }.distinct().size)
        for ((step, record) in result.results.zip(result.raw)) {
            val proof = record.fixture.asJsonObject
            assertEquals(result.runId, proof.string("runId"))
            assertEquals(plan.hash, proof.string("scenarioHash"))
            assertEquals(step.stepId, proof.string("stepId"))
            assertEquals(step.attempts.single().attemptId, proof.string("attemptId"))
            assertEquals(proof["serverWitness"], proof["readerEvidence"])
            assertEquals("LOCAL_IMAGE_DECODE_FIXTURE", record.metadata["scope"])
            assertEquals(false, record.metadata["qualifiedApplicationSession"])
            if (proof.string("control") == "TRUNCATED") {
                assertEquals(8, proof["payloadBytes"].asInt)
                assertTrue(proof["observedPixels"] == null || proof["observedPixels"].isJsonNull)
            } else {
                val expectedPixels = if (proof.string("control") == "MATCH") "referencePixels" else "negativePixels"
                assertEquals(proof.string(expectedPixels), proof.string("observedPixels"))
                assertNotEquals(proof.string("referencePixels"), proof.string("negativePixels"))
            }
        }
        val facts = result.localFacts()
        assertEquals(3, facts.observed)
        assertEquals(1, facts.succeeded)
        assertEquals(2, facts.failed)
        assertSyntheticReadbackScore(result, "local-readonly-image", 100.0 / 3)
        assertRetrospectiveReadbackRejectsStaleWitness(result)
        val evidence = File(System.getProperty("netevolve.snapshot.dir", "build/round2-snapshots"))
        evidence.mkdirs()
        File(evidence, "BT20-host-image-readback.zip").writeBytes(BenchmarkReport.archive(result))
    }

    /** A pair of matching receipts is insufficient if it belongs to a different local attempt. */
    private fun assertRetrospectiveReadbackRejectsStaleWitness(result: BenchmarkSnapshot) {
        val original = result.localFacts()
        val first = result.raw.first()
        val stale = result.raw[1].fixture.asJsonObject.getAsJsonObject("serverWitness")
        assertNotEquals(first.fixture.asJsonObject.getAsJsonObject("serverWitness")["binding"], stale["binding"])
        assertEquals(LocalFactStatus.MEASURED_SUCCESS, original.rows.first().status)
        val substituted = first.copy(fixture = first.fixture.deepCopy().asJsonObject.apply {
            add("serverWitness", stale.deepCopy())
            add("readerEvidence", stale.deepCopy())
        })
        val changed = result.copy(raw = listOf(substituted) + result.raw.drop(1))
        val facts = changed.localFacts()
        assertEquals(original.planned, facts.planned)
        assertEquals(original.rows.drop(1), facts.rows.drop(1))
        assertEquals(LocalFactStatus.INVALID, facts.rows.first().status)
        assertEquals("LOCAL_EVIDENCE_INCONSISTENT", facts.rows.first().reasonCode)
        assertEquals(original.observed - 1, facts.observed)
        assertEquals(0, facts.succeeded)
        assertEquals(1, facts.invalid)
        // The affected report is still exportable: the observation is invalid, not an operation failure.
        val archive = BenchmarkReport.archive(changed, compact = true)
        assertTrue(BenchmarkReport.verify(archive))
        val summary = java.util.zip.ZipInputStream(archive.inputStream()).use { input ->
            while (checkNotNull(input.nextEntry).name != "summary.json") Unit
            com.google.gson.JsonParser.parseString(input.readBytes().decodeToString()).asJsonObject
        }.getAsJsonObject("localFunctionalObservations")
        assertFalse(summary.get("externalServiceVerified").asBoolean)
        assertEquals(original.planned, summary.get("planned").asInt)
        assertEquals(0, summary.get("measuredSuccess").asInt)
        assertEquals(1, summary.get("invalid").asInt)
        assertEquals(original.failed, summary.get("measuredFailure").asInt)
    }

    /** Test-only projection. A controlled fixture is not a production strategy result. */
    private fun assertSyntheticReadbackScore(result: BenchmarkSnapshot, profile: String, expected: Double) {
        val scope = FunctionalScope(profile, 1, "owned-loopback", "fixture-arm")
        val operations = listOf(FunctionalScenario("read", true, result.results.size, result.results.size))
        val frozen = FunctionalTrialPlan(operations)
        val fixtures = result.results.zip(result.raw).mapIndexed { index, (step, record) ->
            val proof = record.fixture.asJsonObject
            assertEquals(profile, proof.string("profile"))
            assertEquals(false, record.metadata["qualifiedApplicationSession"])
            val outcome = when (step.assertions.single().actual.asString) {
                "MATCHED_PIXELS" -> FunctionalTrialOutcome.PASS
                "DIFFERENT_PIXELS", "DECODE_FAILED" -> FunctionalTrialOutcome.FAIL
                else -> FunctionalTrialOutcome.INVALID
            }
            FunctionalTrial(scope, "read", index + 1, proof.string("sessionId"), record.recordId,
                FunctionalEvidenceSource.SYNTHETIC_FIXTURE, outcome, frozen,
                FunctionalFixtureExecution(result.runId, step.stepId,
                    step.attempts.single().attemptId, "owned-loopback"))
        }
        val score = assessFunctionalGoal(scope, operations, fixtures)
        assertEquals(FunctionalGoalStatus.SHADOW_FAIL, score.status)
        assertEquals(expected, checkNotNull(score.simulatedQualityPercent), 0.0001)
        val unqualified = assessFunctionalGoal(scope, operations, fixtures.map {
            it.copy(source = FunctionalEvidenceSource.DIAGNOSTIC_ONLY)
        })
        assertEquals(FunctionalGoalStatus.UNQUALIFIED, unqualified.status)
        assertNull(unqualified.simulatedQualityPercent)
    }

    @Test fun playbackObservationV2IsAvailableInTheFactoryWithoutChangingLegacy() {
        val context = RuntimeEnvironment.getApplication()
        val entry = factoryBenchmarks.singleOrNull { it.id == "MORPHE-CAL" }
        assertNotNull("Factory is missing manual playback calibration revision 2", entry)
        val current = BenchmarkScenarioCodec.decode(context.assets.open("benchmark/${checkNotNull(checkNotNull(entry).asset)}")).scenario
        val legacy = BenchmarkScenarioCodec.decode(context.assets.open("benchmark/04_Morphe_Manual.netest")).scenario
        assertEquals("manual.morphe_observe", legacy.steps.single().action)
        assertEquals("manual.morphe_calibration", current.steps.single().action)
        assertEquals(0, current.budgets.maxProbes)
        assertEquals(0L, current.budgets.maxTrafficBytes.toLong())
        assertFalse(current.writeToAdaptiveMemory)
    }

    @Test fun playbackObservationV2KeepsPartialAndMissedOperationsInTheArchive() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val entry = factoryBenchmarks.single { it.id == "MORPHE-CAL" }
        val assets = { id: String -> app.assets.open("benchmark/$id") }
        val plan = BenchmarkScenarioCodec.decode(assets(checkNotNull(entry.asset))).copy(locallyBuilt = true)
        val answers = mapOf("playback_4k_start" to OwnerObservationOutcome.PASS,
            "continuity_180s" to OwnerObservationOutcome.PARTIAL, "thumbnails" to OwnerObservationOutcome.FAIL)
        data class Case(val outcome: OwnerObservationOutcome, val submitted: OwnerContinuityDetail?,
            val exported: OwnerContinuityDetail)
        val cases = listOf(
            Case(OwnerObservationOutcome.PARTIAL, null, OwnerContinuityDetail.UNSPECIFIED),
            Case(OwnerObservationOutcome.PARTIAL, OwnerContinuityDetail.STALLED, OwnerContinuityDetail.STALLED),
            Case(OwnerObservationOutcome.UNOBSERVED, OwnerContinuityDetail.WINDOW_NOT_COMPLETED,
                OwnerContinuityDetail.WINDOW_NOT_COMPLETED),
            Case(OwnerObservationOutcome.PARTIAL, OwnerContinuityDetail.WINDOW_NOT_COMPLETED,
                OwnerContinuityDetail.UNSPECIFIED),
            Case(OwnerObservationOutcome.PASS, OwnerContinuityDetail.STALLED, OwnerContinuityDetail.UNSPECIFIED),
            Case(OwnerObservationOutcome.FAIL, OwnerContinuityDetail.QUALITY_DROPPED, OwnerContinuityDetail.QUALITY_DROPPED),
        )
        cases.forEachIndexed { index, case ->
            val values = answers + (OWNER_CONTINUITY_ID to case.outcome)
            val submission = case.submitted?.let { OwnerPlaybackAnswers(values, it) } ?: OwnerPlaybackAnswers(values)
            val runtime = BenchmarkTestLibrary(assets, observeMorpheCalibration = {
                ownerPlaybackObservation("recorded-form", submission)
            })
            val result = BenchmarkRunner(runtime, { System.nanoTime() / 1_000_000 }, System::currentTimeMillis)
                .run(plan, BenchmarkApp(app).build(), BenchmarkDisk(File(app.noBackupFilesDir, "owner-v2-test-$index")),
                    BenchmarkControl())
            val step = result.results.single()
            assertEquals(Verdict.PASS, step.status)
            assertNull(step.contextId)
            val assertion = step.assertions.single()
            assertEquals(OWNER_PLAYBACK_TEST_ID, assertion.testId)
            assertTrue(assertion.actual.asJsonObject.flag("ownerObservationRecorded"))
            val archive = BenchmarkReport.archive(result)
            assertTrue(BenchmarkReport.verify(archive))
            val row = java.util.zip.ZipInputStream(archive.inputStream()).use { zip ->
                while (checkNotNull(zip.nextEntry) { "evidence.json missing" }.name != "evidence.json") Unit
                com.google.gson.JsonParser.parseString(zip.readBytes().decodeToString()).asJsonArray
                    .single().asJsonObject["fixture"].asJsonObject
            }
            assertEquals("OBSERVED_FAILURE", row.string("observationStatus"))
            val recorded = row["ownerObservations"].asJsonObject
            assertEquals("PASS", recorded.string("playback_4k_start"))
            assertEquals(case.outcome.name, recorded.string(OWNER_CONTINUITY_ID))
            assertEquals(case.exported.name, row["continuityObservation"].asJsonObject.string("detail"))
            assertEquals("FAIL", recorded.string("thumbnails"))
            assertEquals("UNOBSERVED", recorded.string("startup_feed"))
            assertEquals("UNOBSERVED", recorded.string("sponsorblock"))
            assertEquals("user_observation", row.string("source"))
            assertFalse(row.has("ownerReportedQualityPercent"))
            assertFalse(row.flag("strategyBound"))
            assertFalse(row.flag("networkTelemetryRecorded"))
            assertFalse(row.flag("qualifiedAutomatedEvidence"))
            assertFalse(row.flag("eligibleForMemory"))
            if (index == 0) {
                val out = File(System.getProperty("netevolve.snapshot.dir", "build/round2-snapshots")).apply { mkdirs() }
                File(out, "owner-playback-v2-host.zip").writeBytes(archive)
            }
        }
    }

    @Test fun bt07ExercisesEvidenceGateAndSandboxMemoryWithoutWritingWorkingMemory() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val app = BenchmarkApp(context)
        val plan = BenchmarkScenarioCodec.decode(context.assets.open("benchmark/BT07_R10_Adaptive_Memory.netest"))
        val working = File(context.noBackupFilesDir, "adaptive-memory-v1.db")
        val original = working.takeIf(File::isFile)?.readBytes()
        val library = BenchmarkTestLibrary({ context.assets.open("benchmark/$it") }, verifyMemory = app::memory,
            verifyPairedMemory = app::pairedMemory)
        val result = BenchmarkRunner(library, { System.nanoTime() / 1_000_000 }, System::currentTimeMillis)
            .run(plan, app.build().copy(apkSha256 = null),
            BenchmarkDisk(File(context.noBackupFilesDir, "benchmark-v1")), BenchmarkControl())
        assertEquals(result.results.map { "${it.action}: ${it.reasonCode}" }.toString(),
            List(3) { Verdict.PASS }, result.results.map { it.status })
        if (original == null) assertFalse(working.exists()) else assertArrayEquals(original, working.readBytes())
        val evidence = File("build/benchmark-r6-evidence").apply { mkdirs() }
        File(evidence, "host-bt07-evidence-gate-report.zip").writeBytes(BenchmarkReport.archive(result))
    }
    @Test fun bt14WithoutAndroidHandlerRemainsBlockedAndCannotCreateACertificate() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val asset = { name: String -> context.assets.open("benchmark/$name") }
        val input = BenchmarkScenarioCodec.decode(asset("BT14_R9_Worker_Isolation.netest"))
        val result = BenchmarkRunner(BenchmarkTestLibrary(asset), { System.nanoTime() / 1_000_000 }, System::currentTimeMillis)
            .run(input, BenchmarkApp(context).build().copy(apkSha256 = null),
                BenchmarkDisk(File(context.noBackupFilesDir, "bt14-host")), BenchmarkControl())
        assertEquals(4, result.results.size)
        assertEquals(listOf("ANDROID_WORKER_REQUIRED") + List(3) { "PREREQUISITE_NOT_PASSED" },
            result.results.map { it.reasonCode })
        assertTrue(result.results.all { it.status == Verdict.BLOCKED })
        assertTrue(WorkerIsolationStore(context).availableLevels().isEmpty())
    }

    @Test fun bt10AndBt15ExerciseControlledScoringWithoutWritingWorkingMemory() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val asset = { name: String -> context.assets.open("benchmark/$name") }
        val working = File(context.noBackupFilesDir, "adaptive-memory-v1.db")
        val original = working.takeIf(File::isFile)?.readBytes()
        val runner = BenchmarkRunner(BenchmarkTestLibrary(asset), { System.nanoTime() / 1_000_000 }, System::currentTimeMillis)
        val disk = BenchmarkDisk(File(context.noBackupFilesDir, "benchmark-v1"))
        val build = BenchmarkApp(context).build().copy(apkSha256 = null)
        val evidence = File("build/benchmark-r6-evidence").apply { mkdirs() }
        for ((file, steps) in listOf("BT10_R10_Paired_Contract.netest" to 1, "BT15_R10_Evolution_Execution.netest" to 8)) {
            val result = runner.run(BenchmarkScenarioCodec.decode(asset(file)), build, disk, BenchmarkControl())
            assertEquals(List(steps) { Verdict.PASS }, result.results.map { it.status })
            assertTrue(result.results.flatMap(BenchmarkResult::assertions).all { it.level == EvidenceLevel.FIXTURE })
            val archive = BenchmarkReport.archive(result)
            assertTrue(BenchmarkReport.verify(archive))
            File(evidence, "host-${file.substringBefore('_')}-controlled-report.zip").writeBytes(archive)
        }
        val analytics = BenchmarkApp(context).evolutionHistory().single()
        assertEquals(4, analytics.results.count { it.action == BenchmarkCapability.EVOLUTION_CONTRACT.id })
        assertEquals(4, analytics.results.count { it.action == BenchmarkCapability.EVOLUTION_EXECUTION.id })
        val executed = analytics.raw.filter { it.testId == "evolution.research-holdout.v1" }
        assertEquals(4, executed.size)
        assertTrue(executed.all {
            it.metadata["scope"] == "OFFLINE_ORACLE_FIXTURE" &&
                it.metadata["networkProbePerformed"] == false && it.metadata["workingMemoryWritten"] == false
        })
        assertTrue(executed.all {
            val evaluation = it.fixture.asJsonObject.getAsJsonObject("evaluation")
            evaluation.get("trendVersion").asInt == 1 &&
                evaluation.get("trend").asString != EvolutionTrend.STABLE.name &&
                !evaluation.get("eligibleForLiveClaim").asBoolean
        })
        val contractId = BenchmarkCapability.EVOLUTION_CONTRACT.id
        val variants = analytics.plan.steps.filter { it.action == contractId }
        val localized = listOf("ru", "en").map { language ->
            val localeContext = context.createConfigurationContext(Configuration(context.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(language))
            })
            variants.map { localeContext.benchmarkTitle(it) }.also { titles ->
                assertEquals(4, titles.distinct().size)
                assertTrue(titles.none { it.contains(contractId) })
            }
        }
        assertTrue(localized.first().zip(localized.last()).all { (russian, english) -> russian != english })
        assertTrue(analytics.results.all { context.benchmarkEvidence(it).contains("(FIXTURE)") })
        assertFalse(analytics.copy(state = BenchmarkState.RUNNING).hasEvolutionEvidence())
        if (original == null) assertFalse(working.exists()) else assertArrayEquals(original, working.readBytes())
    }

    @Test fun bt14CertificateStoreRequiresAnUnbrokenChainAndFailsClosedOnRevocationOrDamage() {
        val context = RuntimeEnvironment.getApplication()
        val store = WorkerIsolationStore(context)
        val now = System.currentTimeMillis()
        fun cert(level: Int, passed: Boolean = true) = WorkerIsolationCertificate(level, UUID.randomUUID().toString(),
            now, passed, if (passed) null else "CONTROLLED_FAILURE")
        assertThrows(IllegalArgumentException::class.java) { store.record(cert(2)) }
        for (level in listOf(1, 2, 4, 8)) store.record(cert(level))
        assertEquals(listOf(1, 2, 4, 8), WorkerIsolationStore(context).availableLevels(now))
        assertTrue(store.availableLevels(now + 31L * 24 * 60 * 60 * 1000).isEmpty())
        store.record(cert(2, false))
        assertEquals(listOf(1), store.availableLevels(now))
        File(context.noBackupFilesDir, "bt14-isolation-v1.json").writeText("{broken")
        assertTrue(WorkerIsolationStore(context).availableLevels(now).isEmpty())
    }

    @Test fun factoryCatalogKeepsOriginalContractsAndPersistsOnlyValidatedScenarios() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val connected = factoryBenchmarks.filter { it.asset != null }
        val expectedIds = (1..21).map { "BT" + it.toString().padStart(2, '0') }.toSet() + setOf("BT01B", "BT14-M", "BT17-T", "BT17-D", "MORPHE-CAL")
        assertEquals(expectedIds, factoryBenchmarks.map { it.id }.toSet())
        assertEquals(expectedIds.size, factoryBenchmarks.size)
        assertEquals("BT17_R10_Catalog_Audit.netest", connected.single { it.id == "BT17" }.asset)
        assertEquals("BT18_R10_Local_Nonce.netest", connected.single { it.id == "BT18" }.asset)
        assertEquals("BT21_Local_Transfer.netest", connected.single { it.id == "BT21" }.asset)
        assertTrue(factoryBenchmarks.filter { it.asset == null }.all { it.gap != null })
        val originals = connected.associate { entry -> entry.id to BenchmarkScenarioCodec.decode(
            context.assets.open("benchmark/${entry.asset}")) }
        val transfer = originals.getValue("BT21").scenario.steps
        assertEquals(6, transfer.size)
        assertEquals(context.getString(R.string.local_transfer_complete, 16), context.benchmarkTitle(transfer.first()))
        assertEquals(context.getString(R.string.local_transfer_corrupted, 24), context.benchmarkTitle(transfer.last()))
        assertEquals("2efac40cbc4f3a08374e82d751aad432877c86b44111ae37d35bcead601f9528", originals.getValue("BT01").hash)
        assertEquals("b3a44cf6083de93f2283842910dc9e46122df7b19c21220abd4e3bbb5cfb4c1b", originals.getValue("BT01B").hash)
        val root = File(context.noBackupFilesDir, "benchmark-v1")
        val imported = originals.getValue("BT01")
        repeat(2) { BenchmarkDisk(root).saveScenario(imported) }
        val persisted = BenchmarkDisk(root).savedScenarios().single()
        assertArrayEquals(imported.original, persisted.original)
        assertTrue(BenchmarkDisk(root).history().isEmpty())
    }

    @Test fun benchmarkIsAccessibleFromToolsAndKeepsFiveTabs() {
        Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val navigation = activity.findViewById<BottomNavigationView>(R.id.lab_navigation)
            assertEquals(5, navigation.menu.size())
            navigation.selectedItemId = R.id.lab_data
            val label = descendants(activity.window.decorView).filterIsInstance<TextView>()
                .first { it.text == activity.getText(R.string.r6_benchmark) }
            val row = generateSequence<View>(label) { it.parent as? View }.first { it.isClickable }
            assertTrue(row.performClick())
            assertEquals(AppBenchmarkActivity::class.java.name, shadowOf(activity).nextStartedActivity.component?.className)
        }
    }

    @Test fun productionMemoryAdapterAndSmokeReportRunWithoutChangingWorkingMemory() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val production = File(app.noBackupFilesDir, "adaptive-memory-v1.db")
        val sentinel = "protected-control".toByteArray()
        assertFalse(production.exists())
        production.writeBytes(sentinel)
        val adapter = BenchmarkApp(app)
        val asset = { name: String -> app.assets.open("benchmark/$name") }
        val disk = BenchmarkDisk(File(app.noBackupFilesDir, "benchmark-v1"))
        val source = BenchmarkRegistry.builtIn("standard", asset)
        val actualBuild = adapter.build()
        val hostBuild = actualBuild.copy(apkSha256 = null)
        val runner = BenchmarkRunner(BenchmarkTestLibrary(asset, verifyMemory = adapter::memory,
            verifyCheckpoint = adapter::checkpointRecovery),
            { System.nanoTime() / 1_000_000 }, System::currentTimeMillis)
        val report = runner.run(source, hostBuild, disk, BenchmarkControl())
        assertEquals(8, report.results.size)
        val coverage = adapter.coverage(report)
        assertEquals(162, coverage.inherited)
        assertTrue(coverage.linked > 0 && coverage.witnessed > 0)
        assertTrue(report.results.map { "${it.action}: ${it.reasonCode}" }.toString(),
            report.results.all { it.status == Verdict.PASS })
        assertArrayEquals(sentinel, production.readBytes())
        assertFalse(File(app.noBackupFilesDir, "benchmark-v1/runs/${report.runId}/scratch").exists())
        val archive = BenchmarkReport.archive(report)
        assertTrue(BenchmarkReport.verify(archive))
        val out = File("build/benchmark-r6-evidence").apply { mkdirs() }
        File(out, "host-standard-report.zip").writeBytes(archive)
        File(out, "host-capabilities.json").writeBytes(BenchmarkRegistry.export(hostBuild))
        for (profile in BenchmarkScenarioCodec.profiles) {
            val plan = BenchmarkRegistry.builtIn(profile, asset)
            File(out, "builtin-$profile.netest").writeBytes(plan.original)
        }
        val onlyCritical = source.scenario.copy(
            scenarioId = "r6-targeted-storage-and-invalid-v1", name = "R6 — invalid scoring and isolated rollback",
            profile = "regression", steps = source.scenario.steps.filter {
                it.id in setOf("T002", "isolation", "memory", "report")
            },
        )
        val targeted = BenchmarkScenarioCodec.decode(benchmarkJson.toJson(onlyCritical).byteInputStream())
        val regression = runner.run(targeted, hostBuild, disk, BenchmarkControl())
        assertEquals(4, regression.counts().getValue("PASS"))
        File(out, "targeted-storage-and-invalid.netest").writeBytes(targeted.original)
        File(out, "host-targeted-report.zip").writeBytes(BenchmarkReport.archive(regression))
        val recovery = runner.run(BenchmarkScenarioCodec.decode(asset("BT12_R7_1_Recovery.netest")), hostBuild,
            disk, BenchmarkControl())
        assertEquals(5, recovery.counts().getValue("PASS"))
        val recoveryArchive = BenchmarkReport.archive(recovery)
        assertTrue(BenchmarkReport.verify(recoveryArchive))
        File(out, "host-bt12-recovery-report.zip").writeBytes(recoveryArchive)
        val originalBt16 = BenchmarkScenarioCodec.decode(asset("BT16_1831_Diagnostic_Regression.netest"))
        val revisedBt16 = BenchmarkScenarioCodec.decode(asset("BT16_R9_Stability.netest"))
        assertEquals("970773bb6bff99131db9e6cdf406d3ec7b0bb338b7c8b2ac0812398620780b73", originalBt16.hash)
        assertEquals(originalBt16.scenario.steps + revisedBt16.scenario.steps.last(), revisedBt16.scenario.steps)
        val targetedCrash = revisedBt16.scenario.copy(steps = revisedBt16.scenario.steps.filter {
            it.action == BenchmarkCapability.CRASH_CAPSULE.id
        })
        val crashScenario = BenchmarkScenarioCodec.decode(benchmarkJson.toJson(targetedCrash).byteInputStream())
        val checkedCrash = runner.run(crashScenario, hostBuild, disk, BenchmarkControl())
        assertEquals(1, checkedCrash.counts().getValue("PASS"))
        assertArrayEquals(sentinel, production.readBytes())
        val crashArchive = BenchmarkReport.archive(checkedCrash)
        assertTrue(BenchmarkReport.verify(crashArchive))
        File(out, "host-r9-crash-capsule-report.zip").writeBytes(crashArchive)
        val revisionThree = BenchmarkScenarioCodec.decode(asset("BT16_R9_Checkpoint.netest"))
        assertEquals(revisedBt16.scenario.steps + revisionThree.scenario.steps.last(), revisionThree.scenario.steps)
        val checkpointOnly = revisionThree.scenario.copy(steps = revisionThree.scenario.steps.filter {
            it.action == BenchmarkCapability.CHECKPOINT.id
        })
        val checkpointScenario = BenchmarkScenarioCodec.decode(benchmarkJson.toJson(checkpointOnly).byteInputStream())
        val productionResearch = File(app.filesDir, "research_v2").apply { mkdirs() }.resolve("guard")
        productionResearch.writeBytes(sentinel)
        val checkedCheckpoint = runner.run(checkpointScenario, hostBuild, disk, BenchmarkControl())
        assertEquals(1, checkedCheckpoint.counts().getValue("PASS"))
        assertArrayEquals(sentinel, productionResearch.readBytes())
        assertArrayEquals(sentinel, production.readBytes())
        val checkpointArchive = BenchmarkReport.archive(checkedCheckpoint)
        assertTrue(BenchmarkReport.verify(checkpointArchive))
        File(out, "host-r9-checkpoint-report.zip").writeBytes(checkpointArchive)
        val revisionFour = BenchmarkScenarioCodec.decode(asset("BT16_R9_Journal.netest"))
        assertEquals(revisionThree.scenario.steps + revisionFour.scenario.steps.last(), revisionFour.scenario.steps)
        val journalOnly = revisionFour.scenario.copy(steps = revisionFour.scenario.steps.filter {
            it.action == BenchmarkCapability.JOURNAL.id
        })
        val journalScenario = BenchmarkScenarioCodec.decode(benchmarkJson.toJson(journalOnly).byteInputStream())
        val journalControl = File(app.noBackupFilesDir, "diagnostic-sessions-v1").apply { mkdirs() }.resolve("guard")
        journalControl.writeBytes(sentinel)
        val checkedJournal = runner.run(journalScenario, hostBuild, disk, BenchmarkControl())
        assertEquals(1, checkedJournal.counts().getValue("PASS"))
        assertArrayEquals(sentinel, journalControl.readBytes())
        assertArrayEquals(sentinel, productionResearch.readBytes())
        assertArrayEquals(sentinel, production.readBytes())
        val journalArchive = BenchmarkReport.archive(checkedJournal)
        assertTrue(BenchmarkReport.verify(journalArchive))
        File(out, "host-r9-journal-recovery-report.zip").writeBytes(journalArchive)
        assertEquals(setOf(report.runId, regression.runId, recovery.runId, checkedCrash.runId, checkedCheckpoint.runId, checkedJournal.runId),
            disk.history().map { it.runId }.toSet())
    }

    @Test fun appBenchmarkShowsLocalFactsAndCoverageForBt21() {
        val app = RuntimeEnvironment.getApplication()
        Robolectric.buildActivity(AppBenchmarkActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val benchmark = BenchmarkApp.get(app)
            val entry = factoryBenchmarks.single { it.id == "BT21" }
            benchmark.useFactory(entry)
            fun waitUntil(timeoutMs: Long, condition: () -> Boolean) {
                val deadline = System.nanoTime() + timeoutMs * 1_000_000L
                while (!condition() && System.nanoTime() < deadline) {
                    shadowOf(Looper.getMainLooper()).idle()
                    Thread.sleep(8)
                }
                shadowOf(Looper.getMainLooper()).idle()
                assertTrue(condition())
            }
            waitUntil(5000) { benchmark.state.value.imported?.scenario?.scenarioId == "BT21-local-transfer-integrity" }
            benchmark.start(foreground = false)
            waitUntil(25_000) {
                val state = benchmark.state.value
                state.current?.terminal == true && !state.running
            }
            val facts = checkNotNull(benchmark.state.value.current).localFacts()
            assertEquals(6, facts.observed)
            assertEquals(2, facts.succeeded)
            assertEquals(4, facts.failed)
            val labels = descendants(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }.toList()
            assertTrue(activity.getString(R.string.local_facts_scope) in labels)
            assertTrue(activity.getString(R.string.local_facts_coverage, 6, 6) in labels)
            assertTrue(activity.getString(R.string.local_facts_counts, 2, 4, 0, 0, 0) in labels)
            assertTrue(labels.any {
                it.contains(activity.getString(R.string.local_transfer_truncated, 24)) &&
                    it.contains(activity.getString(R.string.local_facts_failure)) &&
                    it.contains(activity.getString(R.string.local_facts_bytes, "24575", 24576))
            })
        }
    }

    @Test fun activityRetainsSelectedPlanThroughRecreation() {
        val app = RuntimeEnvironment.getApplication()
        Robolectric.buildActivity(AppBenchmarkActivity::class.java).setup().use { controller ->
            val benchmark = BenchmarkApp.get(app)
            benchmark.useBuiltIn("quick")
            val deadline = System.nanoTime() + 5_000_000_000L
            while (benchmark.state.value.imported?.scenario?.scenarioId != "r6-builtin-quick-v1" && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(8)
            }
            assertEquals("r6-builtin-quick-v1", benchmark.state.value.imported?.scenario?.scenarioId)
            benchmark.selection(setOf("T002"))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(setOf("T002"), benchmark.state.value.selected)
            controller.recreate()
            assertEquals(setOf("T002"), benchmark.state.value.selected)
            val root = controller.get().window.decorView
            assertTrue(descendants(root).filterIsInstance<TextView>().any {
                it.text == controller.get().getText(R.string.r6_start)
            })
        }
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(descendants(view.getChildAt(index)))
    }
}
