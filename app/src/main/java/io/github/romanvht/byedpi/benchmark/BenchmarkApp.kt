package io.github.romanvht.byedpi.benchmark

import android.app.Application
import android.content.Intent
import android.os.BatteryManager
import android.net.Uri
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import androidx.core.content.FileProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import io.github.romanvht.byedpi.BuildConfig
import io.github.romanvht.byedpi.diagnostics.*
import io.github.romanvht.byedpi.lab.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.async
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.UUID

internal data class BenchmarkUiState(
    val imported: ImportedBenchmark? = null,
    val running: Boolean = false,
    val transition: String? = null,
    val notice: String? = null,
    val current: BenchmarkSnapshot? = null,
    val baseline: BenchmarkSnapshot? = null,
    val history: List<BenchmarkSnapshot> = emptyList(),
    val selected: Set<String>? = null,
    val manual: BenchmarkManualPrompt? = null,
    val includeOriginal: Boolean = false,
    val clearingHistory: Boolean = false,
)

internal data class BenchmarkManualPrompt(val attemptId: String, val windowSeconds: Int, val calibration: Boolean = false)

internal data class BenchmarkCoverage(val inherited: Int, val linked: Int, val witnessed: Int)

internal class BenchmarkApp(private val app: Application) {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val disk = BenchmarkDisk(File(app.noBackupFilesDir, "benchmark-v1"))
    private val model = MutableStateFlow(BenchmarkUiState())
    val state = model.asStateFlow()
    private var running: Job? = null
    private var importing: Job? = null
    private var historyMutation: Job? = null
    private var historyRevision = 0L
    private var control: BenchmarkControl? = null
    private var buildCache: BenchmarkBuild? = null
    private var manualResult: CompletableDeferred<MorpheOwnerObservation?>? = null
    private var manualCalibrationResult: CompletableDeferred<Map<String, OwnerObservationOutcome>?>? = null

    private val recovery = scope.async {
        val recovered = disk.history(reconcile = true)
        model.update { latest -> latest.copy(history = recovered, current = latest.current ?: recovered.firstOrNull()) }
    }

    private fun asset(name: String) = app.assets.open("benchmark/$name")

    fun useBuiltIn(profile: String) = load { BenchmarkRegistry.builtIn(profile, ::asset) }

    fun useFactory(entry: FactoryBenchmark) {
        val name = entry.asset ?: return
        load { BenchmarkScenarioCodec.decode(asset(name)).copy(locallyBuilt = true) }
    }

    suspend fun savedScenarios() = disk.savedScenarios()
    fun useSaved(scenario: ImportedBenchmark) = load { scenario }

    fun import(uri: Uri) = load {
        val input = app.contentResolver.openInputStream(uri) ?: throw ScenarioRejected("FILE_UNAVAILABLE")
        BenchmarkScenarioCodec.decode(input).also { disk.saveScenario(it) }
    }

    fun restoreScenario(report: BenchmarkSnapshot) {
        if (state.value.running) return
        scope.launch {
            try {
                val imported = disk.original(report.runId)
                check(imported.hash == report.scenarioHash)
                val selected = report.selectedStepIds?.let { saved ->
                    imported.scenario.steps.zip(imported.effectiveInput(report.originalScenarioUtf8 != null).steps)
                        .filter { (_, alias) -> alias.id in saved }.map { (original, _) -> original.id }.toSet()
                }
                model.update { if (it.running) it else it.copy(imported = imported, notice = null, selected = selected, includeOriginal = false) }
            } catch (_: Exception) {
                notice("FILE_UNAVAILABLE")
            }
        }
    }

    suspend fun coverage(report: BenchmarkSnapshot?): BenchmarkCoverage = withContext(Dispatchers.IO) {
        val inherited = asset("inherited-criteria.txt").bufferedReader().useLines { it.toSet() }
        val mapping = BenchmarkCapability.entries.filter { it.supported }.associate { action ->
            action.id to action.criterionIds.filter(inherited::contains)
        }
        val linked = mapping.values.flatten().toSet()
        val witnessed = report?.results.orEmpty().filter { it.assertions.isNotEmpty() }
            .flatMap { row -> mapping[row.action].orEmpty() }.toSet()
        BenchmarkCoverage(inherited.size, linked.size, witnessed.size)
    }

    private fun load(load: suspend () -> ImportedBenchmark) {
        if (state.value.running) return
        importing?.cancel()
        importing = scope.launch {
            try {
                val scenario = withContext(Dispatchers.IO) { load() }
                model.update { if (it.running) it else it.copy(imported = scenario, notice = null, selected = null, includeOriginal = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: ScenarioRejected) {
                model.update { it.copy(imported = null, selected = null, notice = error.code) }
            } catch (_: Exception) {
                model.update { it.copy(imported = null, selected = null, notice = "FILE_UNAVAILABLE") }
            }
        }
    }

    fun selection(ids: Set<String>?) {
        model.update { if (it.running) it else it.copy(selected = ids?.toSet()) }
    }

    fun approveOriginal() {
        model.update { if (it.running) it else it.copy(includeOriginal = true) }
    }

    private suspend fun diagnostic(point: BenchmarkSnapshot, knownPublic: Boolean) = withContext(Dispatchers.IO) {
        val sessionId = point.diagnosticSessionId ?: return@withContext
        runCatching {
            val journal = DiagnosticRuntime.get(app)
            val event = point.events.lastOrNull() ?: return@withContext
            if (event.eventType == "start") journal.begin(DiagnosticOrigin.BENCHMARK, point.runId, sessionId = sessionId)
            val step = if (knownPublic) event.stepId else event.stepId?.toByteArray()?.benchmarkHash()?.take(16)
            val result = point.results.lastOrNull { it.stepId == event.stepId }
            val category = when (result?.action?.substringBefore('.')) {
                "scoring" -> DiagnosticCategory.SCORING
                "memory" -> DiagnosticCategory.MEMORY
                "engine" -> DiagnosticCategory.ENGINE
                "dns", "monitor", "whitelist" -> DiagnosticCategory.NETWORK
                else -> DiagnosticCategory.GENERAL
            }
            journal.append(sessionId, category, if (point.terminal) DiagnosticKind.TERMINAL else DiagnosticKind.RUN_STATE,
                DiagnosticDetails(runId = point.runId, stepId = step, attemptId = event.attemptId,
                    phase = event.eventType, decision = result?.status?.name ?: point.state.name,
                    reason = event.payload["reason"], planned = point.plan.steps.size, completed = point.results.size))
            if (point.terminal) journal.close(sessionId, point.state.name)
        }.onFailure { android.util.Log.w("NetEvolve", "Benchmark diagnostic checkpoint unavailable", it) }
    }

    fun start(foreground: Boolean = true, catalogAuditConsent: Boolean = false) {
        val displayed = state.value
        val scenario = displayed.imported ?: return
        if (displayed.running || displayed.clearingHistory || running?.isActive == true ||
            importing?.isActive == true || historyMutation?.isActive == true) return
        val decision = BenchmarkControl()
        control = decision
        model.update { it.copy(running = true, current = null, transition = "PREFLIGHT", notice = null) }
        if (foreground) {
            try {
                ContextCompat.startForegroundService(app, Intent(app, BenchmarkForegroundService::class.java))
            } catch (_: Exception) {
                noticeForegroundUnavailable()
            }
        }
        running = scope.launch {
            try {
                recovery.await()
                val startCpu = Process.getElapsedCpuTime()
                val runner = BenchmarkRunner(BenchmarkTestLibrary(::asset, { verifyBenchmarkListener(app) }, ::observeMorphe,
                    verifyCheckpoint = ::checkpointRecovery, verifyWorkers = { verifyWorkerPool(app, it) },
                    verifyManualWorkers = { verifyWorkerPool(app, it, manual = true) }, verifyMemory = ::memory,
                    verifyPairedMemory = ::pairedMemory, verifyResearchModes = { verifyResearchLoopback(app, it) },
                    verifyLocalNonce = { level, profile -> verifyNativeLocalNonce(app, level, profile) },
                    observeMorpheCalibration = ::observeMorpheCalibration,
                    auditCatalog = { profile ->
                        if (!catalogAuditConsent) throw BenchmarkBlocked("CATALOG_AUDIT_CONSENT_REQUIRED")
                        verifyCatalogAudit(app, profile)
                    }),
                    SystemClock::elapsedRealtime, System::currentTimeMillis,
                    checkRuntime = { if (scenario.scenario.profile == "load") unsafeForLoad() else null },
                    measureResources = { resources(startCpu) },
                )
                val snapshot = withContext(Dispatchers.IO) { DiagnosticRuntime.snapshot(app) }
                val report = runner.run(scenario, build(), disk, decision, displayed.selected, displayed.includeOriginal,
                    snapshot, diagnostic = { point -> diagnostic(point, scenario.verifiedPublicContract) }) { point ->
                    model.update {
                        val transition = when {
                            it.transition == "STOPPING" && !point.terminal -> it.transition
                            it.transition == "PAUSING" && !point.terminal && point.state != BenchmarkState.PAUSED -> it.transition
                            else -> null
                        }
                        it.copy(current = point, transition = transition)
                    }
                }
                model.update { it.copy(current = report) }
            } catch (stopped: BenchmarkBlocked) {
                notice(stopped.code)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                notice("RUN_UNAVAILABLE")
            } finally {
                control = null
                running = null
                model.update { it.copy(running = false, transition = null) }
                refresh()
            }
        }
    }

    fun submitManual(attemptId: String, playback: Boolean?, previews: Boolean?,
                     stallFree: Boolean? = null, startupFeed: Boolean? = null, seekSwitch: Boolean? = null) {
        if (state.value.manual?.attemptId != attemptId) return
        manualResult?.complete(if (playback != null && previews != null)
            MorpheOwnerObservation(playback, previews, stallFree, startupFeed, seekSwitch) else null)
    }

    fun submitMorpheCalibration(attemptId: String, observations: Map<String, OwnerObservationOutcome>?) {
        val prompt = state.value.manual ?: return
        if (!prompt.calibration || prompt.attemptId != attemptId) return
        manualCalibrationResult?.complete(observations?.toMap())
    }

    private suspend fun observeMorpheCalibration(step: BenchmarkStep): Observation {
        val window = step.params.int("windowSeconds", 240..600)
        val attempt = checkNotNull(state.value.current?.activeAttempt)
        val pending = CompletableDeferred<Map<String, OwnerObservationOutcome>?>()
        manualCalibrationResult = pending
        model.update { it.copy(manual = BenchmarkManualPrompt(attempt, window, calibration = true)) }
        try {
            val observations = withTimeoutOrNull(window * 1000L) { pending.await() }
                ?: throw BenchmarkBlocked("USER_OBSERVATION_UNAVAILABLE")
            return ownerPlaybackObservation(attempt, observations)
        } finally {
            manualCalibrationResult = null
            model.update { it.copy(manual = null) }
        }
    }

    private suspend fun observeMorphe(step: BenchmarkStep): Observation {
        val duration = step.params.int("durationSeconds", 1..900)
        val pending = CompletableDeferred<MorpheOwnerObservation?>()
        manualResult = pending
        val began = SystemClock.elapsedRealtime()
        val attempt = checkNotNull(state.value.current?.activeAttempt)
        model.update { it.copy(manual = BenchmarkManualPrompt(attempt, duration)) }
        try {
            val result = withTimeoutOrNull(duration * 1000L) { pending.await() }
                ?: throw BenchmarkBlocked("USER_OBSERVATION_UNAVAILABLE")
            val expected = mapOf("observed4KPlayback" to true, "observedPreviews" to true)
            // Preserve the historical manual v1 assertion. The extended
            // profile is separately versioned calibration, not automated proof.
            val actual = mapOf("observed4KPlayback" to result.playback4k, "observedPreviews" to result.previews)
            val assessed = result.assessment()
            return Observation("manual.morphe.user-observation.v1", benchmarkJson.toJsonTree(expected),
                benchmarkJson.toJsonTree(actual), benchmarkJson.toJsonTree(mapOf("source" to "user_observation",
                    "observationWindowSeconds" to duration, "elapsedMs" to (SystemClock.elapsedRealtime() - began),
                    "networkTelemetryRecorded" to false, "observed4KPlayback" to result.playback4k,
                    "observedPreviews" to result.previews,
                    "functionalProfileId" to MORPHE_FUNCTIONAL_PROFILE_ID,
                    "functionalProfileRevision" to MORPHE_FUNCTIONAL_PROFILE_REVISION,
                    "functionalObservations" to result.observations(),
                    "functionalObservedCount" to assessed.observedFunctions,
                    "functionalRequiredCount" to assessed.requiredFunctions,
                    "ownerReportedQualityPercent" to assessed.reportedQualityPercent,
                    "ownerAllRequiredPassed" to assessed.allRequiredPassed,
                    "strategyBound" to false, "qualifiedAutomatedEvidence" to false,
                    "eligibleForMemory" to false)))
        } finally {
            manualResult = null
            model.update { it.copy(manual = null) }
        }
    }

    fun pauseOrResume() {
        val value = state.value
        val decision = control ?: return
        if (value.transition == "STOPPING") return
        if (decision.paused) {
            decision.resume()
            model.update { it.copy(transition = null) }
        } else {
            decision.pause()
            model.update { it.copy(transition = "PAUSING") }
        }
    }

    fun stop() {
        val decision = control ?: return
        decision.stop()
        model.update { it.copy(transition = "STOPPING") }
        // Let the runner close the active attempt and persist it at a bounded cancellation boundary.
        running?.cancel()
    }

    suspend fun evolutionHistory(): List<BenchmarkSnapshot> = disk.history().filter(BenchmarkSnapshot::hasEvolutionEvidence)

    fun showHistory(entry: BenchmarkSnapshot) {
        model.update { if (it.running || it.clearingHistory || it.history.none { row -> row.runId == entry.runId }) it
            else it.copy(current = entry, notice = null) }
    }

    fun selectBaseline(entry: BenchmarkSnapshot?) {
        model.update { if (it.clearingHistory) it else it.copy(baseline = entry?.takeIf { selected ->
            it.history.any { row -> row.runId == selected.runId }
        }) }
    }

    fun delete(entry: BenchmarkSnapshot) {
        if (state.value.running || state.value.clearingHistory || historyMutation?.isActive == true) return
        historyMutation = scope.launch {
            val deleted = disk.delete(entry.runId)
            if (deleted) model.update { it.copy(
                current = it.current?.takeUnless { row -> row.runId == entry.runId },
                baseline = it.baseline?.takeUnless { row -> row.runId == entry.runId },
            ) } else notice("DELETE_UNAVAILABLE")
            refresh()
        }
    }

    fun clearHistory() {
        if (state.value.running || state.value.clearingHistory || historyMutation?.isActive == true) {
            notice("CLEAR_HISTORY_BUSY")
            return
        }
        historyRevision++
        model.update { it.copy(clearingHistory = true, notice = null) }
        historyMutation = scope.launch {
            try {
                recovery.await()
                val result = disk.clearHistory()
                val remaining = disk.history()
                val ids = remaining.map(BenchmarkSnapshot::runId).toSet()
                model.update { it.copy(history = remaining,
                    current = it.current?.takeIf { row -> row.runId in ids },
                    baseline = it.baseline?.takeIf { row -> row.runId in ids },
                    notice = if (result.retained == 0) "CLEAR_HISTORY_DONE" else "CLEAR_HISTORY_PARTIAL") }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                notice("CLEAR_HISTORY_FAILED")
                refresh()
            } finally {
                model.update { it.copy(clearingHistory = false) }
            }
        }
    }

    private fun refresh() {
        val revision = historyRevision
        scope.launch {
            val saved = disk.history()
            if (revision == historyRevision) model.update { it.copy(history = saved) }
        }
    }

    private fun notice(code: String) { model.update { it.copy(notice = code) } }

    suspend fun capabilities() = BenchmarkRegistry.export(build())

    suspend fun report(entry: BenchmarkSnapshot, compact: Boolean) = withContext(Dispatchers.Default) {
        BenchmarkReport.archive(entry, compact, state.value.baseline)
    }

    suspend fun shareFile(entry: BenchmarkSnapshot): Uri {
        val archive = report(entry, compact = false)
        return withContext(Dispatchers.IO) {
            val root = File(app.cacheDir, "benchmark-share")
            check(root.isDirectory || root.mkdirs())
            val file = File(root, "NetEvolve-Benchmark-${entry.runId}.zip")
            writeAtomic(file, archive)
            FileProvider.getUriForFile(app, "${app.packageName}.knowledge-files", file)
        }
    }

    suspend fun write(uri: Uri, bytes: ByteArray) = withContext(Dispatchers.IO) {
        checkNotNull(app.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
    }

    suspend fun build(): BenchmarkBuild {
        buildCache?.let { return it }
        val value = withContext(Dispatchers.IO) {
            val apkHash = if (app.applicationInfo.splitSourceDirs.isNullOrEmpty()) runCatching {
                val digest = MessageDigest.getInstance("SHA-256")
                File(app.applicationInfo.sourceDir).inputStream().use { input ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            }.getOrNull() else null
            val version = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull()
            BenchmarkBuild(version ?: BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE,
                BuildConfig.BENCHMARK_SOURCE_COMMIT.ifBlank { null }, apkHash, RESEARCH_CORE_VERSION,
                ADAPTIVE_SCORING_VERSION.toString(), KnowledgePackageCodec.SCHEMA.toString())
        }
        buildCache = value
        return value
    }

    fun noticeForegroundUnavailable() = notice("ANDROID_BACKGROUND_UNAVAILABLE")

    private fun unsafeForLoad(): String? {
        val battery = app.getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (battery != null && battery in 0..10) return "BATTERY_TOO_LOW"
        val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            app.getSystemService(PowerManager::class.java)?.currentThermalStatus else null
        return if (thermal != null && thermal >= PowerManager.THERMAL_STATUS_SEVERE) "THERMAL_LIMIT" else null
    }

    private fun resources(startCpu: Long): List<BenchmarkMetric> {
        val heap = Runtime.getRuntime()
        val pss = Debug.getPss().takeIf { it > 0 }
        val therm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            app.getSystemService(PowerManager::class.java)?.currentThermalStatus else null
        return listOf(
            BenchmarkMetric("process_cpu", (Process.getElapsedCpuTime() - startCpu).coerceAtLeast(0L), "ms",
                "android_process_cpu_time", "app_process_all_threads", null),
            BenchmarkMetric("java_heap", heap.totalMemory() - heap.freeMemory(), "bytes", "java_runtime", "app_process_heap", null),
            BenchmarkMetric("pss", pss, "KiB", "android_debug_pss", "app_process_pss", if (pss == null) "UNAVAILABLE" else null),
            BenchmarkMetric("thermal", therm, "android_status", "android_power_manager", "system",
                if (therm == null) "API_UNAVAILABLE" else null),
        )
    }

    internal suspend fun memory(sandbox: BenchmarkSandbox): Observation {
        val store = AdaptiveMemoryStore.benchmark(app, sandbox.memoryFile())
        val productionRejected = runCatching {
            AdaptiveMemoryStore.benchmark(app, File(app.noBackupFilesDir, "adaptive-memory-v1.db"))
        }.isFailure
        val record = StrategyKnowledge("1".repeat(64), UUID.randomUUID().toString(), "2".repeat(64),
            RESEARCH_CORE_VERSION, ADAPTIVE_SCORING_VERSION, ResearchPhase.VALIDATION.name, "wifi", "mixed",
            2, 1, 1, 1, 2, 2, 10, 15, 0)
        val external = KnowledgePackageCodec.decode(KnowledgePackageCodec.encode(listOf(record)).inputStream())
        val expected = mapOf("pathGuard" to true, "added" to 1, "duplicateAdded" to 0, "rolledBack" to true, "remaining" to 0)
        val inserted = store.importPackage(external, KnowledgeImportMode.MERGE)
        val duplicate = store.importPackage(external, KnowledgeImportMode.MERGE)
        val rollback = store.rollback()
        val actual = mapOf("pathGuard" to productionRejected, "added" to inserted, "duplicateAdded" to duplicate,
            "rolledBack" to rollback, "remaining" to store.summary().observations)
        return Observation("memory.rollback.v1", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
            benchmarkJson.toJsonTree(mapOf("testDatabase" to "test-adaptive-memory.db", "observationsSupplied" to 1)))
    }

    internal suspend fun pairedMemory(sandbox: BenchmarkSandbox): Observation {
        val file = sandbox.memoryFile()
        val store = AdaptiveMemoryStore.benchmark(app, file)
        val now = 2_000_000L
        fun knownContext(report: ResearchReport, profile: String) = report.copy(
            plan = report.plan.copy(context = ResearchContext(null, profile, null, null, emptyList())))
        val first = knownContext(controlledPairReport(now - 200L), "fixture-network-a")
        val second = knownContext(controlledPairReport(now - 100L), "fixture-network-a")
        val current = knownContext(controlledPairReport(now), "fixture-network-a")
        val unrelated = knownContext(controlledPairReport(now, routeName = "other-fixture-route"), "fixture-network-a")
        val foreign = knownContext(controlledPairReport(now, routeName = "other-fixture-route"), "fixture-network-b")
        val design = checkNotNull(first.measurements.first().pair).design
        val epoch = store.epoch()
        val initial = store.recordComparison(first, design, epoch)
        val replayRun = UUID.randomUUID().toString()
        val replay = first.copy(id = replayRun, measurements = first.measurements.map { measurement ->
            val task = checkNotNull(measurement.workerTask).copy(runId = replayRun)
            measurement.copy(workerTask = task, routeReceipt = checkNotNull(measurement.routeReceipt).copy(task = task))
        })
        val repeated = store.recordComparison(replay, design, epoch)
        val partial = store.recordComparison(second.copy(measurements = second.measurements.dropLast(1)), design, epoch)
        val one = store.shadow(current, current.measurements.first(), current.comparisonProfile, now)
        val saved = store.recordComparison(second, design, epoch)
        val reopened = AdaptiveMemoryStore.benchmark(app, file)
        val two = reopened.shadow(current, current.measurements.first(), current.comparisonProfile, now)
        val other = reopened.shadow(unrelated, unrelated.measurements.first(), unrelated.comparisonProfile, now)
        val crossNetwork = reopened.shadow(foreign, foreign.measurements.first(), foreign.comparisonProfile, now)
        val aged = reopened.shadow(current, current.measurements.first(), current.comparisonProfile, now + 31L * 24 * 60 * 60 * 1000)
        val intact = reopened.pairedSummary()
        reopened.clear()
        val stale = reopened.recordComparison(first, design, epoch)
        val actual = mapOf("first" to initial.name, "replay" to repeated.name, "partial" to partial.name, "second" to saved.name,
            "firstLevel" to one.level.name, "secondLevel" to two.level.name, "independentRuns" to two.independentRuns,
            "otherRoute" to other.reason.name, "foreignContext" to crossNetwork.reason.name,
            "foreignLevel" to crossNetwork.level.name, "foreignRuns" to crossNetwork.independentRuns, "aged" to aged.level.name, "retained" to intact.comparisons,
            "stale" to stale.name, "remaining" to reopened.pairedSummary().comparisons)
        val expected = mapOf("first" to "RECORDED", "replay" to "DUPLICATE", "partial" to "SERIES_INELIGIBLE",
            "second" to "RECORDED", "firstLevel" to "L2", "secondLevel" to "L3", "independentRuns" to 2,
            "otherRoute" to "NO_MATCHED_EVIDENCE", "foreignContext" to "CROSS_NETWORK_HYPOTHESIS",
            "foreignLevel" to "L1", "foreignRuns" to 0, "aged" to "L1", "retained" to 2, "stale" to "STALE_EPOCH", "remaining" to 0)
        return Observation("memory.paired-projection.v1", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
            benchmarkJson.toJsonTree(mapOf("source" to "controlled-route-fixture", "database" to "benchmark-sandbox")))
    }

    internal suspend fun checkpointRecovery(sandbox: BenchmarkSandbox): Observation = withContext(Dispatchers.IO) {
        val directory = sandbox.researchDirectory()
        val store = ResearchStore.benchmark(app, directory)
        val productionRejected = runCatching { ResearchStore.benchmark(app, File(app.filesDir, "research_v2")) }.isFailure
        val plan = ResearchPlan(false, "", 1, emptyList(), emptyList(), null, 90, 60, 12,
            "controlled", 0L, emptyList(), emptyMap(), "fixture.example")
        val first = ResearchReport(UUID.randomUUID().toString(), System.currentTimeMillis(), plan, outcome = ResearchOutcome.STOPPED)
        val second = first.copy(id = UUID.randomUUID().toString())
        val firstWritten = store.write(first)
        store.resetCurrent(first)
        val secondWritten = store.write(second)
        store.resetCurrent(second)
        val reloaded = ResearchStore.benchmark(app, directory)
        val staleRejected = !reloaded.write(first) && !directory.resolve("${first.id}.json").exists()
        val valid = first.copy(id = UUID.randomUUID().toString(), outcome = ResearchOutcome.STOPPED)
        val validWritten = reloaded.write(valid)
        val malformed = """{"measurements":null}"""
        val badFile = directory.resolve("${UUID.randomUUID()}.json")
        badFile.writeText(malformed)
        val history = reloaded.readHistory(false, currentOnly = true)
        val expected = mapOf("pathGuard" to true, "validWrites" to true, "staleRejected" to true,
            "restoredOnlyValid" to true, "invalidPreserved" to true)
        val actual = mapOf("pathGuard" to productionRejected, "validWrites" to (firstWritten && secondWritten && validWritten),
            "staleRejected" to staleRejected, "restoredOnlyValid" to (history.reports.singleOrNull()?.id == valid.id),
            "invalidPreserved" to (history.unreadableCount == 1 && badFile.readText() == malformed))
        Observation("reliability.checkpoint-recovery.v1", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
            benchmarkJson.toJsonTree(mapOf("resetCount" to 2, "scope" to "BENCHMARK_SCRATCH")))
    }

    companion object {
        @Volatile private var instance: BenchmarkApp? = null
        fun get(app: Application): BenchmarkApp = instance ?: synchronized(this) {
            instance ?: BenchmarkApp(app).also { instance = it }
        }
    }
}

internal class BenchmarkViewModel(app: Application) : AndroidViewModel(app) {
    val benchmark = BenchmarkApp.get(app)
    var pendingFile: ByteArray? = null
}
