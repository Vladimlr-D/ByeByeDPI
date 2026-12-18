package io.github.romanvht.byedpi.services

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.AtomicFile
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.activities.TestActivity
import io.github.romanvht.byedpi.benchmark.validContentCalibration
import io.github.romanvht.byedpi.benchmark.contentCalibrationContracts
import io.github.romanvht.byedpi.data.*
import io.github.romanvht.byedpi.diagnostics.*
import io.github.romanvht.byedpi.utility.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.io.File

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import io.github.romanvht.byedpi.BuildConfig
import io.github.romanvht.byedpi.activities.LabResearchActivity
import io.github.romanvht.byedpi.lab.*
import kotlinx.coroutines.flow.combine
import io.github.romanvht.byedpi.lab.dnsBenchmarkDomain
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.UUID

internal enum class ResearchStartResult(val message: Int?) {
    STARTED(null),
    BUSY(R.string.r10_research_start_busy),
    NETWORK_UNAVAILABLE(R.string.ne_trial_busy),
    NETWORK_CHANGED(R.string.r2_resume_network),
    INVALID_WORKER_POLICY(R.string.r10_research_start_workers),
    INVALID_PLAN(R.string.r2_invalid),
    START_FAILED(R.string.r10_research_start_failed),
}

internal fun researchStartBlocker(plan: ResearchPlan, busy: Boolean, network: ResearchConnection?): ResearchStartResult? = when {
    plan.workerPolicy?.validRequest == false -> ResearchStartResult.INVALID_WORKER_POLICY
    plan.stopRules?.validExtraLimits() == false || !validContentCalibration(plan) -> ResearchStartResult.INVALID_PLAN
    busy -> ResearchStartResult.BUSY
    network == null -> ResearchStartResult.NETWORK_UNAVAILABLE
    !network.matches(plan) -> ResearchStartResult.NETWORK_CHANGED
    else -> null
}

/**
 * Legacy standard research does not open Memory. Strict/adaptive segments bind only
 * to the current original epoch, or a fresh segment with no eligible observations.
 * Historical unbound measurements cannot be enrolled retroactively.
 */
internal suspend fun resolveResearchMemoryEpoch(
    mode: ResearchControlMode,
    checkpointEpoch: String?,
    hasMeasurements: Boolean,
    loadEpoch: suspend () -> String,
): String? {
    if (mode == ResearchControlMode.STANDARD) return null
    val activeEpoch = loadEpoch()
    return activeEpoch.takeIf {
        checkpointEpoch == it || (checkpointEpoch == null && !hasMeasurements)
    }
}

class TestService : Service() {

    companion object {
        private const val TAG = "TestService"
        private const val CHANNEL = "Proxy test"
        private const val RESULTS_FILE = "proxy_test_results.json"
        private const val NOTIFICATION_ID = 4
        private val mutableState = MutableStateFlow(TestState())
        private val resultsLock = Any()
        val state: StateFlow<TestState> = mutableState.asStateFlow()
        private val mutableResearch = MutableStateFlow(ResearchStatus())
        internal val research = mutableResearch.asStateFlow()
        private val displayedRating = MutableStateFlow<DisplayedHttpRating?>(null)

        /** Read only the projection already rendered by a live report or the dashboard. */
        internal fun publishDisplayedRating(report: ResearchReport, rows: List<ResearchRankedEvidence>) {
            val state = research.value
            if (!state.running || state.restoredFromDisk || state.resetting ||
                state.report?.samePresentationEvidence(report) != true) return
            val next = DisplayedHttpRating.from(report, rows)
            if (next == null || displayedRating.value?.forReport(report) != next.forReport(report)) {
                displayedRating.value = next
            }
        }
        val isRunning: Boolean
            get() = state.value.isRunning || research.value.running || research.value.resetting

        internal fun researchNetwork(context: Context): ResearchConnection? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
            val manager = context.getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = manager.activeNetwork ?: return null
            val caps = manager.getNetworkCapabilities(network) ?: return null
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                appStatus.first == AppStatus.Running || NativeEngine.running(context) != null) return null
            val name = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "LTE/5G"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "IP"
            }
            val carrier = if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) runCatching {
                val telephony = context.getSystemService(TelephonyManager::class.java)
                val subscription = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
                    SubscriptionManager.getDefaultDataSubscriptionId() else -1
                val operator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && subscription >= 0)
                    telephony?.createForSubscriptionId(subscription)?.networkOperator else telephony?.networkOperator
                operator?.takeIf { it.matches(Regex("[0-9]{5,6}")) }
            }.getOrNull() else null
            return ResearchConnection(network.networkHandle, name, carrier)
        }

        internal fun startResearch(context: Context, report: ResearchReport, userInitiated: Boolean = false): ResearchStartResult {
            val busy = isRunning || NativeWorkerPool.occupied
            researchStartBlocker(report.plan, busy, if (busy) null else researchNetwork(context))?.let { return it }
            displayedRating.value = null
            mutableResearch.value = ResearchStatus(report = report, running = true,
                elapsedClock = ResearchElapsedClock(report.id, report.elapsedMs, SystemClock.elapsedRealtime()))
            return try {
                ContextCompat.startForegroundService(context, Intent(context, TestService::class.java)
                    .setAction(START_ACTION).putExtra("research", true)
                    .putExtra("userLabNotice", userInitiated))
                ResearchStartResult.STARTED
            } catch (exception: Exception) {
                mutableResearch.value = ResearchStatus(report.copy(outcome = ResearchOutcome.INFRASTRUCTURE,
                    elapsedMs = research.value.displayElapsedMs(SystemClock.elapsedRealtime()),
                    issue = exception.javaClass.simpleName))
                ResearchStartResult.START_FAILED
            }
        }

        /** Admission of a saved run is checked again at the owner boundary, not just in the UI. */
        internal fun resumeResearch(context: Context, saved: ResearchReport): ResearchStartResult {
            if (!research.value.canResumeSavedLaboratory(saved)) return ResearchStartResult.BUSY
            return startResearch(context, saved, userInitiated = context is LabResearchActivity)
        }

        internal suspend fun restoreResearch(context: Context) {
            if (isRunning || research.value.report != null) return
            val store = ResearchStore(context.applicationContext)
            val latest = listOf(false, true).mapNotNull { improve ->
                try {
                    store.history(improve, currentOnly = true).maxByOrNull { it.updatedAt ?: it.createdAt }
                } catch (failure: ResearchStore.ResetMarkerUnavailable) {
                    DiagnosticRuntime.researchDependencyUnavailable(context, "RESTORE_RESEARCH",
                        if (improve) "IMPROVE_RESET_MARKER" else "CREATE_RESET_MARKER", failure)
                    null
                }
            }
                .maxByOrNull { it.updatedAt ?: it.createdAt } ?: return
            if (!isRunning && research.value.report == null) {
                mutableResearch.value = ResearchStatus(latest.afterProcessRestart(), restoredFromDisk = true)
            }
        }

        fun start(context: Context) = startService(context, Intent(context, TestService::class.java))

        internal fun startTrial(context: Context, seed: Long, baseline: String, hosts: List<String>, improvement: Boolean) {
            val network = researchNetwork(context) ?: return
            val plan = ResearchPlan(improvement, baseline, seed, hosts.map { ResearchResource("https://$it/", "custom") },
                emptyList(), null, 90, 600, 1200, network.label, network.handle, emptyList(), emptyMap(), "google.com",
                workerPolicy = ResearchWorkerPolicy.laboratory)
            startResearch(context, ResearchReport(java.util.UUID.randomUUID().toString(), System.currentTimeMillis(), plan))
        }

        private fun startService(context: Context, intent: Intent) {
            if (isRunning || NativeWorkerPool.occupied) return
            ServiceManager.refresh(context)
            val previous = state.value
            mutableState.value = previous.copy(
                runId = previous.runId + 1,
                isRunning = true,
                isStopping = false,
                currentStrategy = 0,
                failed = false,
                wasInterrupted = false,
            )
            try {
                ContextCompat.startForegroundService(context, intent.setAction(START_ACTION))
            } catch (e: Exception) {
                mutableState.value = previous.copy(failed = true)
                Log.e(TAG, "Failed to start proxy tests", e)
            }
        }

        fun stop() {
            if (!isRunning) return
            if (research.value.running) mutableResearch.value = research.value.copy(stopping = true)
            else mutableState.value = state.value.copy(isStopping = true)
        }

        internal fun pauseResearch() {
            val current = research.value
            if (current.running && !current.stopping && current.report?.isManual == false) {
                mutableResearch.value = current.copy(pausing = true)
            }
        }

        internal suspend fun resetResearch(context: Context, requested: ResearchReport): Boolean =
            withContext(Dispatchers.Main.immediate + NonCancellable) {
                val previous = research.value
                if (!previous.canResetLaboratory(requested)) return@withContext false
                mutableResearch.value = previous.copy(resetting = true, stopping = previous.running)
                try {
                    val stopped = withTimeoutOrNull(12_000) { research.first { !it.running } }
                        ?: return@withContext false
                    val current = stopped.report?.takeIf { it.id == requested.id } ?: requested
                    if (stopped.report?.id == current.id && !stopped.stopConfirmed) return@withContext false
                    val ownsCurrent = stopped.report?.id == current.id && !stopped.restoredFromDisk
                    if (!ResearchStore(context.applicationContext).resetCurrent(current,
                            requireCurrentOnDisk = !ownsCurrent)) return@withContext false
                    mutableResearch.value = if (stopped.report?.id == current.id) {
                        ResearchStatus(lastResetId = current.id)
                    } else stopped.copy(resetting = false, lastResetId = current.id)
                    true
                } catch (error: Exception) {
                    Log.e(TAG, "Checkpoint reset failed", error)
                    false
                } finally {
                    if (research.value.resetting) mutableResearch.value = research.value.copy(resetting = false)
                }
            }

        suspend fun awaitStopped() {
            state.combine(research) { manual, lab -> manual.isRunning || lab.running }.first { !it }
        }

        suspend fun loadResults(context: Context) {
            val previous = state.value
            if (previous.isLoaded || previous.isRunning) return
            val app = context.applicationContext
            val loaded = withContext(Dispatchers.IO) {
                val results = try {
                    synchronized(resultsLock) {
                        AtomicFile(File(app.filesDir, RESULTS_FILE)).openRead().bufferedReader().use { reader ->
                            val type = object : TypeToken<List<StrategyResult>>() {}.type
                            Gson().fromJson<List<StrategyResult>>(reader, type) ?: emptyList()
                        }
                    }
                } catch (_: Exception) {
                    emptyList()
                }
                previous.copy(
                    isLoaded = true,
                    strategies = results,
                    wasInterrupted = app.getPreferences().getBoolean("is_test_running", false),
                )
            }
            withContext(Dispatchers.Main.immediate) {
                if (mutableState.compareAndSet(previous, loaded)) {
                    app.getPreferences().edit { putBoolean("is_test_running", false) }
                }
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val gson = Gson()
    private val engineMutex = Mutex()
    private var engine: NativeEngine? = null
    private var testJob: Job? = null
    private var lastStartId = 0
    private var destroyed = false
    private var researchNotice: ResearchNotice? = null
    private var noticeUpdates: Job? = null
    private var noticeStartMs = 0L

    private var notifiedStrategy = -1
    private var notifiedCompleted = -1

    override fun onCreate() {
        super.onCreate()
        registerNotificationChannel(this, CHANNEL, R.string.title_test)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        when (intent?.action) {
            START_ACTION -> {
                try {
                    if (testJob == null && intent.getBooleanExtra("research", false)) {
                        val status = research.value
                        val report = status.report
                        if (report != null && status.running && !report.isManual) {
                            // A completed card must never route to a subsequent run.
                            runCatching { notificationManager().cancel("research-result", NOTIFICATION_ID) }
                            if (ResearchNotice.eligible(intent.getBooleanExtra("userLabNotice", false),
                                    report.isManual, report.plan.timeLimitSeconds)) {
                                noticeStartMs = System.currentTimeMillis() - status.displayElapsedMs(SystemClock.elapsedRealtime())
                                researchNotice = ResearchNotice.active(status, report.id)
                            }
                        }
                    }
                    startForeground()
                    if (!isRunning) {
                        @Suppress("DEPRECATION")
                        stopForeground(true)
                        stopSelfResult(startId)
                    } else if (testJob == null) {
                        if (intent.getBooleanExtra("research", false)) {
                            if (researchNotice != null) observeResearchNotice()
                            startResearch()
                        } else startTesting()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to show proxy test notification", e)
                    if (testJob == null) {
                        mutableState.value = state.value.copy(isRunning = false, isStopping = false, failed = true)
                        if (research.value.running) {
                            mutableResearch.value = ResearchStatus(research.value.report?.copy(
                                elapsedMs = research.value.displayElapsedMs(SystemClock.elapsedRealtime()),
                                outcome = ResearchOutcome.INFRASTRUCTURE, issue = e.javaClass.simpleName))
                        }
                        stopSelfResult(startId)
                    } else {
                        stop()
                    }
                }
            }
            STOP_ACTION -> {
                stop()
                if (testJob == null) stopSelfResult(startId)
            }
            else -> if (testJob == null) stopSelfResult(startId)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        destroyed = true
        displayedRating.value = null
        if (testJob != null) stop()
        scope.cancel()
        super.onDestroy()
    }

    private fun startTesting() {
        val previous = state.value.copy(isRunning = false, isStopping = false)
        testJob = scope.launch(start = CoroutineStart.LAZY) {
            val testingJob = coroutineContext.job
            var settings: TestSettings? = null
            var currentStrategy: StrategyResult? = null
            var prepared = false
            var failed = false
            val strategies = mutableListOf<StrategyResult>()
            val stopWatcher = launch {
                try {
                    state.first { it.isStopping }
                    testingJob.cancel()
                } finally {
                    stopEngine()
                }
            }

            try {
                if (state.value.isStopping) {
                    throw CancellationException("Proxy test stopped")
                }
                val network = researchNetwork(this@TestService)?.handle
                    ?: throw IllegalStateException("Active VPN, proxy or missing network")
                val options = withContext(Dispatchers.IO) { loadSettings().copy(host = "127.0.0.1", port = unusedLoopbackPort()) }
                settings = options
                if (options.sites.isEmpty()) {
                    Toast.makeText(this@TestService, R.string.test_settings_domain_empty, Toast.LENGTH_LONG).show()
                    return@launch
                }
                strategies.addAll(options.commands.map { StrategyResult(command = it) })
                prepared = true
                getPreferences().edit(commit = true) { putBoolean("is_test_running", true) }
                publish(strategies, 0)
                for ((index, strategy) in strategies.withIndex()) {
                    ensureActive()
                    if (researchNetwork(this@TestService)?.handle != network) break
                    currentStrategy = strategy
                    strategy.totalRequests = options.sites.size * options.requestsCount
                    publish(strategies, index + 1)
                    val configuration = withContext(Dispatchers.IO) {
                        runCatching {
                            val args = StrategyArguments.parse(strategy.command)
                            Configuration(args.isolatedArgv(options.port, "google.com") { name ->
                                DomainListUtils.resolveHostList(
                                    DomainListUtils.hostListReferences(DomainListUtils.getLists(this@TestService)), name,
                                )
                            }, options.host, options.port)
                        }.getOrNull()
                    }
                    if (configuration == null || !checkStrategy(strategy, strategies, configuration, options) ||
                        researchNetwork(this@TestService)?.handle != network) {
                        resetStrategyResult(strategy, options)
                    }
                    strategy.isCompleted = true
                    publish(strategies)
                    saveResults(strategies)
                    stopEngine()
                    currentStrategy = null
                    delay(options.delaySec * 500L)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to run proxy tests", e)
                failed = true
            } finally {
                stopWatcher.cancel()
                withContext(NonCancellable) {
                    mutableState.value = state.value.copy(isStopping = true)
                    settings?.let { options ->
                        currentStrategy?.takeIf { !it.isCompleted }?.let {
                            resetStrategyResult(it, options)
                            it.isCompleted = true
                        }
                    }
                    stopEngine()
                    if (prepared) {
                        try {
                            saveResults(strategies)
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed to save proxy test results", e)
                            failed = true
                        }
                        getPreferences().edit(commit = true) { putBoolean("is_test_running", false) }
                    }
                    testJob = null
                    @Suppress("DEPRECATION")
                    stopForeground(true)
                    stopSelfResult(lastStartId)
                    mutableState.value = if (prepared) TestState(
                        runId = previous.runId,
                        isLoaded = true,
                        strategies = snapshot(strategies),
                        failed = failed,
                    ) else previous.copy(failed = failed)
                }
            }
        }
        testJob?.start()
    }

    private class NetworkChanged : IllegalStateException()
    private class CheckpointDiscarded : IllegalStateException("CHECKPOINT_DISCARDED")

    private fun startResearch() {
        val initial = research.value.report ?: return
        val elapsedClock = research.value.elapsedClock?.takeIf { it.runId == initial.id }
            ?: ResearchElapsedClock(initial.id, initial.elapsedMs, SystemClock.elapsedRealtime())
        val store = ResearchStore(this)
        val memory = AdaptiveMemoryStore(this)
        var recorded = initial.measurements.size
        val policy = initial.plan.executionWorkerPolicy
        testJob = scope.launch(start = CoroutineStart.LAZY) {
            var admission = WorkerAdmission(0, "WORKER_ADMISSION_PENDING")
            val owner = coroutineContext.job
            val startedAt = SystemClock.elapsedRealtime()
            val startedUptime = SystemClock.uptimeMillis()
            var stoppedCleanly = true
            var latestIssue = initial.lastTransportIssue
            var localControlAt: Long? = null
            // Local-only integrity checks are bounded independently of target
            // probe reservations. Never add native slots beyond the fixed pool.
            var shapeReferenceChecks = 0
            val shapeReferenceMutex = Mutex()
            lateinit var lease: NativeWorkerPool.Lease
            val activeWorkers = linkedMapOf<String, Int>()
            val progressTracker = ResearchAttemptProgressTracker(initial.measurements.sumOf { it.total.toLong() },
                initial.reservedProbes.toLong())
            var lastLivePublishedAt = Long.MIN_VALUE
            fun publishLiveProgress(force: Boolean = false) {
                val now = SystemClock.elapsedRealtime()
                if (!force && lastLivePublishedAt != Long.MIN_VALUE && now - lastLivePublishedAt < 500L) return
                lastLivePublishedAt = now
                val live = progressTracker.snapshot()
                mutableResearch.value = research.value.copy(liveProgress = live, preflighting = live.checkingOnly)
            }
            // Only the scheduler can authorize an actual retry, after durable reservation.
            val startingRetries = mutableSetOf<String>()
            fun taskKey(candidate: Candidate, phase: ResearchPhase, generation: Int) =
                "$generation:${phase.name}:${candidate.args.original}"
            fun requireWorkerResources() {
                if (researchSocketExecutor.hasUnverifiedCleanup) throw ResearchBatchFault(
                    ResearchTransportIssue(ResearchPathStage.CONTEXT, PROBE_IO_CLEANUP_UNVERIFIED,
                        0, 0, 0, retryable = false))
                val resources = workerResources(this@TestService)
                val needed = if (policy.fixed) policy.requested else 1
                if (resources.hardLimit < needed) throw NativeWorkerUnavailable(resources.reason ?: "WORKER_HARD_LIMIT")
            }
            val sharedProbeBudget = Semaphore(initial.plan.profile?.parallelism?.coerceIn(1, 16) ?: ResearchProfile.quick.parallelism)
            val diagnostics = DiagnosticRuntime.get(this@TestService)
            var diagnosticId: String? = null
            var memoryEpoch: String? = null
            var pendingMemoryEpoch: Deferred<String?>? = null
            val localMemoryQueue = kotlinx.coroutines.channels.Channel<ResearchReport>(kotlinx.coroutines.channels.Channel.CONFLATED)
            var localMemoryWriter: Job? = null
            var discarded = false
            val diagnosticContext = UUID.randomUUID().toString()
            val measurementOrigin = ResearchMeasurementOrigin(BuildConfig.VERSION_CODE,
                BuildConfig.BENCHMARK_SOURCE_COMMIT, diagnosticContext)
            var externalControl: Result<ResearchExternalControl?> = Result.success(null)
            var configured = initial
            var standardEndpoint: ResearchControlEndpoint? = null
            val resourceIds = initial.plan.resources.associateWith { UUID.randomUUID().toString() }
            var resourceIdentities = diagnosticResourceIdentities(initial.plan.resources, emptyMap())
            var catalogApplied = false
            // Read only exact shipped public catalog entries, off the worker startup path.
            // This optional diagnostic must not fail the research coroutine.
            val publicCatalog = async(Dispatchers.IO) {
                try {
                    buildMap<ResearchResource, String> {
                        // Match against the small shipped public catalog, even when a frozen or custom
                        // selection has no factory list IDs. Exact resource matching below preserves privacy.
                        for (id in DomainListUtils.factoryNames.keys) {
                            val entries = try {
                                assets.open("proxytest_$id.sites").bufferedReader().useLines { lines ->
                                    lines.map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                continue
                            }
                            val list = io.github.romanvht.byedpi.data.DomainList(id, id, entries, isBuiltIn = true)
                            // Ordinal in the normalized factory list, not the selected run.
                            entries.forEachIndexed { index, entry ->
                                list.copy(domains = listOf(entry)).researchResources().forEach { resource ->
                                    putIfAbsent(resource, "$id-${index + 1}")
                                }
                            }
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    emptyMap()
                }
            }
            suspend fun applyCatalogIfReady() {
                if (!catalogApplied && publicCatalog.isCompleted && !publicCatalog.isCancelled) {
                    // Already completed; never wait for optional catalog work,
                    // including in cancellation cleanup.
                    val catalog = withContext(NonCancellable) { publicCatalog.await() }
                    resourceIdentities = diagnosticResourceIdentities(initial.plan.resources, catalog)
                    catalogApplied = true
                }
            }
            suspend fun recordDiagnostic(kind: DiagnosticKind, category: DiagnosticCategory, details: DiagnosticDetails) {
                val id = diagnosticId ?: return
                val suspendMs = researchCpuSuspendMs(SystemClock.elapsedRealtime() - startedAt,
                    SystemClock.uptimeMillis() - startedUptime)
                // Switching back from IO must not rethrow the cancelled caller's
                // job before its cleanup/final-state bookkeeping has completed.
                withContext(NonCancellable) {
                    withContext(Dispatchers.IO) {
                        runCatching { diagnostics.append(id, category, kind, details.copy(runId = initial.id,
                            contextId = diagnosticContext, cpuSuspendSinceRunStartMs = suspendMs)) }
                            .onFailure { Log.w(TAG, "Research diagnostic checkpoint unavailable", it) }
                            .onSuccess { saved ->
                                if (saved) TimerFaultTraceCapture.onRecorded(this@TestService, kind, details.reason)
                            }
                    }
                }
            }
            suspend fun attachReadyMemoryEpoch(checkpoint: ResearchReport): ResearchReport {
                if (checkpoint.plan.contentSearchRevision != null) return checkpoint.copy(memoryEpoch = null)
                if (checkpoint.controlMode != ResearchControlMode.ADAPTIVE) return checkpoint
                val pending = pendingMemoryEpoch
                if (pending?.isCompleted == true) {
                    pendingMemoryEpoch = null
                    memoryEpoch = if (pending.isCancelled) null else pending.await()
                }
                return checkpoint.copy(memoryEpoch = initial.memoryEpoch ?: memoryEpoch)
            }
            val stopWatcher = launch {
                research.first { it.stopping }
                owner.cancel()
            }
            suspend fun finalizationBoundary(state: String) {
                recordDiagnostic(DiagnosticKind.RUN_STATE, DiagnosticCategory.PERFORMANCE,
                    DiagnosticDetails(stage = "FINALIZATION", decision = state,
                        boundaryElapsedMs = (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0)))
            }
            val batchJournal = BatchStopJournal()
            val runner = ResearchRunner(
                now = SystemClock::elapsedRealtime,
                onExitBoundary = { finalizationBoundary("RUNNER_SCOPE_EXIT_REQUESTED") },
                pauseRequested = { research.value.pausing },
                runRouteControl = true,
                currentMeasurementOrigin = measurementOrigin,
                prepareCheckpoint = ::attachReadyMemoryEpoch,
                controlProbesPerBatch = { phase ->
                    checkNotNull(configured.controlMode).controlProbeReserve(phase)
                },
                recommendInShadow = { report, baseline, profile ->
                    try {
                        if (report.plan.contentSearchRevision != null || report.controlMode == ResearchControlMode.STANDARD)
                            MemoryShadow(KnowledgeLevel.L0, ShadowReason.NO_CONFIRMED_ROUTE)
                        else memory.shadowForResearch(report, baseline, profile, System.currentTimeMillis())
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Log.w(TAG, "Adaptive memory shadow reading failed", error)
                        null
                    }
                },
                shadowContextCurrent = { report ->
                    report.id == initial.id &&
                        (report.controlMode == ResearchControlMode.STANDARD ||
                            (report.memoryEpoch != null && report.memoryEpoch == memoryEpoch)) &&
                        researchNetwork(this@TestService)?.matches(report.plan) == true
                },
                recoverTransport = { fault ->
                    if (!stoppedCleanly) throw ResearchBatchFault(fault.copy(stage = ResearchPathStage.CLEANUP,
                        reason = "WORKER_STOP_UNVERIFIED", retryable = false, isolatedConnectTimeout = false,
                        isolatedStandardControl = false, isolatedAdaptiveSocksTimeout = false))
                    mutableResearch.value = research.value.copy(recovering = true)
                    localControlAt = null
                    recordDiagnostic(DiagnosticKind.RECOVERY, DiagnosticCategory.ENGINE,
                        DiagnosticDetails(stage = fault.stage.name, decision = "FRESH_WORKER_AFTER_BACKOFF",
                            reason = fault.reason, completed = fault.completed, invalid = fault.invalid, planned = fault.planned))
                    delay(600)
                    if (researchNetwork(this@TestService)?.matches(initial.plan) != true) throw NetworkChanged()
                },
                save = { checkpoint ->
                    if (!store.write(checkpoint)) throw CheckpointDiscarded()
                    mutableResearch.value = research.value.copy(report = checkpoint, manualProgress = null)
                    val epoch = memoryEpoch
                    if (checkpoint.controlMode == ResearchControlMode.ADAPTIVE && epoch != null) {
                        localMemoryQueue.trySend(checkpoint)
                    }
                    while (checkpoint.controlMode == ResearchControlMode.STRICT && epoch != null && recorded < checkpoint.measurements.size) {
                        val index = recorded++
                        val measurement = checkpoint.measurements[index]
                        if (measurement.workerTask?.runId != checkpoint.id) continue
                        try {
                            val pair = measurement.pair
                            if (pair == null) memory.record(measurement, checkpoint, index, epoch)
                            else if (pair.baseline != pair.design.baselineFirst(pair.block) &&
                                (pair.block == pair.design.plannedBlocks || pair.block == pair.design.rejectionLook)) {
                                memory.recordComparison(checkpoint, pair.design, epoch)
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            Log.w(TAG, "Adaptive memory write failed", error)
                            Toast.makeText(this@TestService, R.string.r5_memory_failed, Toast.LENGTH_SHORT).show()
                        }
                    }
                    if (!destroyed && researchNotice == null) notificationManager().notify(NOTIFICATION_ID, notification())
                },
                onRetryStarted = { candidate, phase, generation ->
                    check(startingRetries.add(taskKey(candidate, phase, generation)))
                },
                measure = { candidate, profile, phase, generation, resources ->
                    val task = taskKey(candidate, phase, generation)
                    val retry = startingRetries.remove(task)
                    val candidateId = UUID.nameUUIDFromBytes((diagnosticContext + task).toByteArray()).toString()
                    val attemptId = UUID.randomUUID().toString()
                    var workerId: String? = null
                    val planned = resources.size * profile.repeats
                    var pid: Int? = null
                    var cleanupFailed = false
                    var shapeReferenceEligible = false
                    var observed = 0
                    val observedProbes = mutableListOf<ResearchProbe>()
                    fun probeEvidence(): Pair<List<DiagnosticProbe>, Int> {
                        val selected = selectResearchDiagnosticProbes(observedProbes)
                        return selected.map { (index, probe) ->
                            DiagnosticProbe("$attemptId-${probe.plannedOrdinal ?: index + 1}", probe.pathStage?.name,
                                probe.socksReplyCode, probe.elapsedMs, probe.statusCode,
                                probe.failure?.name ?: if (probe.success) "SUCCESS" else "UNKNOWN",
                                resourceId = resourceIds[ResearchResource(probe.url, probe.category)], plannedOrdinal = probe.plannedOrdinal,
                                completionOrdinal = index + 1, repeatOrdinal = probe.repeatOrdinal,
                                deadlineMs = probe.deadlineMs, transportDetail = probe.transportDetail,
                                resourceOrdinal = resourceIdentities[ResearchResource(probe.url, probe.category)]?.ordinal,
                                executionTiming = probe.executionTiming,
                                contentContractId = probe.contentObservation?.contractId,
                                contentOutcome = probe.contentObservation?.outcome?.name,
                                contentCheck = probe.contentObservation?.contentCheck)
                        } to (observedProbes.size - selected.size)
                    }
                    var terminalStage = ResearchPathStage.WORKER_START
                    val lightweight = configured.controlMode?.usesLocalScreening(phase) == true
                    val preflight = lightweight || admission.count > 1 ||
                        (localControlAt?.let { SystemClock.elapsedRealtime() - it >= 120_000L } ?: true)
                    var details = DiagnosticDetails(candidateId = candidateId, attemptId = attemptId,
                        phase = phase.name, planned = planned, retry = if (retry) 1 else 0)
                    progressTracker.begin(attemptId, planned)
                    mutableResearch.value = research.value.copy(phase = phase, candidate = candidate.args.original,
                        generation = generation, manualProgress = null)
                    publishLiveProgress(force = true)
                    val plan = initial.plan
                    try {
                        requireWorkerResources()
                        if (researchNetwork(this@TestService)?.matches(plan) != true) throw NetworkChanged()
                        recordDiagnostic(DiagnosticKind.ATTEMPT, DiagnosticCategory.ENGINE, details)
                        lease.runAvailable(configuration = { port ->
                            val argv = candidate.args.isolatedArgv(port, profile.sni) { name ->
                                DomainListUtils.resolveHostList(plan.hostLists, name)
                            }
                            Configuration(argv, "127.0.0.1", port)
                        }) { worker ->
                            val port = worker.port
                            val argv = worker.configuration.args
                            val applied = worker.native
                            val id = worker.id
                            workerId = id
                            pid = worker.pid
                            activeWorkers[id] = worker.pid
                            details = details.copy(workerId = id)
                            mutableResearch.value = research.value.copy(workerPid = worker.pid)
                            recordDiagnostic(DiagnosticKind.WORKER_READY, DiagnosticCategory.ENGINE, details.copy(pid = pid))
                            var screeningLocal: Pair<LocalSocksResult, Long>? = null
                            if (preflight) {
                                terminalStage = ResearchPathStage.LISTENER_TCP
                                val local = localSocksProbe(port)
                                val localIssue = local.preflightIssue(configured.controlMode == ResearchControlMode.ADAPTIVE && policy.fixed)
                                val localProbe = local.probe
                                val localEvidence = io.github.romanvht.byedpi.diagnostics.DiagnosticLocalControl(
                                    local.endpointState.name, local.matched, local.endpointRxBytes, local.endpointTxBytes,
                                    local.endpointError?.name, localProbe.bytes, localIssue?.retryable == true,
                                    requestShape = local.requestShape?.name,
                                    mismatchWitness = local.mismatchEvidence?.witness,
                                    mismatchTarget = local.mismatchEvidence?.target,
                                    builtinTemplate = local.mismatchEvidence?.builtinTemplate,
                                    writtenStartLine = local.writtenStartLine, receivedStartLine = local.receivedStartLine,
                                    readOrder = local.readOrder)
                                val controlRecord = DiagnosticProbe("$attemptId-local-control", localProbe.pathStage?.name,
                                    localProbe.socksReplyCode, localProbe.elapsedMs, localProbe.statusCode,
                                    localProbe.failure?.name ?: if (localProbe.success) "SUCCESS" else "UNKNOWN",
                                    deadlineMs = localProbe.deadlineMs, transportDetail = localProbe.transportDetail,
                                    executionTiming = localProbe.executionTiming)
                                if (localIssue != null) {
                                    shapeReferenceEligible = lightweight && policy.fixed && local.mayVerifyShapeRejection()
                                    recordDiagnostic(DiagnosticKind.PREFLIGHT, DiagnosticCategory.NETWORK, details.copy(pid = pid,
                                        stage = localIssue.stage.name, planned = 1, completed = 1, invalid = 1, valid = 0,
                                        decision = "LOCAL_SOCKS_REJECTED", reason = localProbe.transportDetail ?: localIssue.reason,
                                        localControl = localEvidence, probes = listOf(controlRecord)))
                                    throw ResearchBatchFault(localIssue, diagnosticLocalControl = localEvidence)
                                }
                                localControlAt = SystemClock.elapsedRealtime()
                                if (lightweight) screeningLocal = local to checkNotNull(localControlAt)
                                recordDiagnostic(DiagnosticKind.PREFLIGHT, DiagnosticCategory.NETWORK, details.copy(pid = pid,
                                    planned = 1, completed = 1, valid = 1, successful = 1, decision = "LOCAL_SOCKS_CONFIRMED",
                                    reason = localProbe.transportDetail, localControl = localEvidence,
                                    probes = listOf(controlRecord)))
                            }
                            terminalStage = ResearchPathStage.CONTEXT
                            val mode = checkNotNull(configured.controlMode)
                            val contract = if (mode == ResearchControlMode.STRICT) {
                                externalControl.getOrNull() ?: throw ResearchBatchFault(ResearchTransportIssue(terminalStage,
                                    if (externalControl.isFailure) "EXTERNAL_CONTROL_INVALID" else "EXTERNAL_CONTROL_NOT_CONFIGURED",
                                    0, 0, planned, retryable = false))
                            } else null
                            val client = ResearchProbeClient(port)
                            val workerTask = ResearchWorkerTask(initial.id, candidateId, attemptId, id)
                            val engine = argv.joinToString(" ")
                            val appliedHash = appliedStrategyHash(candidate.args.original, engine)
                            val deadlineMs = profile.timeoutSeconds * 1000
                            suspend fun controlDiagnostic(label: String, probe: ResearchProbe, valid: Boolean) {
                                if (researchNetwork(this@TestService)?.matches(plan) != true) throw NetworkChanged()
                                val stage = probe.pathStage ?: ResearchPathStage.CONTEXT
                                val reason = probe.transportDetail ?: probe.failure?.name ?: "CONTROL_UNKNOWN"
                                recordDiagnostic(DiagnosticKind.PREFLIGHT, DiagnosticCategory.NETWORK, details.copy(
                                    pid = pid, stage = stage.name, decision = label,
                                    reason = reason, planned = 1, completed = 1, valid = if (valid) 1 else 0,
                                    invalid = if (valid) 0 else 1,
                                    probes = listOf(DiagnosticProbe("$attemptId-control-$label", stage.name,
                                        probe.socksReplyCode, probe.elapsedMs, probe.statusCode, reason, deadlineMs = probe.deadlineMs,
                                        executionTiming = probe.executionTiming))))
                            }
                            fun controlFault(label: String, probe: ResearchProbe? = null): ResearchBatchFault {
                                val suffix = probe?.let { "_" + (it.transportDetail ?: it.failure?.name ?: "CONTROL_UNKNOWN") }.orEmpty()
                                val executionFault = probe?.executionFault
                                return ResearchBatchFault(ResearchTransportIssue(
                                    if (executionFault != null) ResearchPathStage.CONTEXT else probe?.pathStage ?: ResearchPathStage.CONTEXT,
                                    executionFault ?: label + suffix, observed, observed, planned, retryable = false))
                            }
                            suspend fun witness(boundary: String): ResearchControlWitness {
                                if (researchNetwork(this@TestService)?.matches(plan) != true) throw NetworkChanged()
                                val (proof, probe) = sharedProbeBudget.withPermit {
                                    checkNotNull(contract).witness(boundary, workerTask, measurementOrigin, plan.networkHandle,
                                        appliedHash, deadlineMs, client, SystemClock::elapsedRealtime)
                                }
                                val label = "EXTERNAL_CONTROL_$boundary"
                                controlDiagnostic(label, probe, proof != null)
                                return proof ?: throw controlFault(label, probe)
                            }
                            suspend fun standardBoundary(endpoint: ResearchControlEndpoint, boundary: String,
                                                         closingStarted: Long? = null):
                                    Pair<ResearchStandardObservation, ResearchStandardObservation> {
                                val manager = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
                                val network = manager.activeNetwork?.takeIf { it.networkHandle == plan.networkHandle }
                                    ?: throw NetworkChanged()
                                var directProgress: DirectControlProgress? = null
                                return readStandardBoundary(endpoint, boundary, observed, planned, SystemClock::elapsedRealtime, { direct ->
                                    directProgress = if (direct) DirectControlProgress() else null
                                    if (researchNetwork(this@TestService)?.matches(plan) != true) throw NetworkChanged()
                                    sharedProbeBudget.withPermit {
                                        if (researchNetwork(this@TestService)?.matches(plan) != true) throw NetworkChanged()
                                        val remaining = closingStarted?.let {
                                            STANDARD_CONTROL_MAX_AGE_MS - (SystemClock.elapsedRealtime() - it)
                                        } ?: 4000L
                                        if (remaining <= 0L) throw controlFault("STANDARD_CONTROL_AFTER_WINDOW_EXPIRED")
                                        endpoint.measure(client, minOf(deadlineMs.toLong(), 4000L, remaining).toInt(),
                                            directProgress?.let { network.researchDirectConnection(it) })
                                    }
                                }, ::controlDiagnostic, retryClosingDirect = closingStarted != null,
                                    directStep = { directProgress?.lastObserved }, diagnosticPhase = phase.name)
                            }
                            val (probes, receipt) = supervisorScope {
                                val exit = async { awaitWorkerExitSignal { applied.awaitExit() } }
                                val measured = async {
                                    val signedBefore = if (contract != null) witness("BEFORE") else null
                                    val standardBefore = if (contract == null && !lightweight) {
                                        readStandardOpening(standardEndpoint) { standardBoundary(it, "BEFORE") }
                                            .also { standardEndpoint = it.endpoint }
                                    } else null
                                    val batchStarted = SystemClock.elapsedRealtime()
                                    progressTracker.stage(attemptId, LiveAttemptStage.MEASURING)
                                    publishLiveProgress(force = true)
                                    val partial = mutableListOf<ResearchProbe>()
                                    terminalStage = ResearchPathStage.DESTINATION_HTTP
                                    val samples = client.measureWithContent(resources, profile,
                                        sharedPermits = sharedProbeBudget.takeIf { admission.count > 1 },
                                        contentContracts = contentCalibrationContracts(plan)) { probe ->
                                        observed++
                                        observedProbes.add(probe)
                                        progressTracker.observed(attemptId)
                                        publishLiveProgress()
                                        if (researchNetwork(this@TestService)?.matches(plan) != true) throw NetworkChanged()
                                        // Loss of execution timing integrity is a shared infrastructure
                                        // fault, not a bad strategy. Keep the observed probe in diagnostics
                                        // and abort the affected research without spending a fresh batch.
                                        probe.executionFault?.let { reason ->
                                            throw ResearchBatchFault(ResearchTransportIssue(ResearchPathStage.CONTEXT,
                                                reason, observed, observed, planned, retryable = false))
                                        }
                                        if (phase == ResearchPhase.MANUAL) {
                                            partial.add(probe)
                                            val progress = ResearchMeasurement(candidate.args.original, null, generation, phase,
                                                profile, partial.toList(), engine, applied.processId,
                                                expectedResources = resources, scoringVersion = ADAPTIVE_SCORING_VERSION,
                                                origin = measurementOrigin)
                                            mutableResearch.value = research.value.copy(manualProgress = progress)
                                        }
                                    }
                                    val batchFinished = SystemClock.elapsedRealtime()
                                    progressTracker.stage(attemptId, LiveAttemptStage.CLOSING)
                                    publishLiveProgress(force = true)
                                    terminalStage = ResearchPathStage.CONTEXT
                                    val receipt = ResearchRouteReceipt(workerTask, measurementOrigin, plan.networkHandle,
                                        UUID.randomUUID().toString(), appliedHash)
                                    val evidenced = if (lightweight) {
                                        val (local, checkedAt) = checkNotNull(screeningLocal)
                                        val closing = researchNetwork(this@TestService)?.takeIf { it.matches(plan) }
                                            ?: throw NetworkChanged()
                                        receipt.copy(screening = ResearchScreeningControlTrail(
                                            UUID.randomUUID().toString(), id, worker.pid, checkedAt,
                                            batchStarted, batchFinished, closing.handle, local.matched,
                                            local.probe.statusCode, local.probe.socksReplyCode, local.probe.transportDetail))
                                    } else if (contract != null) {
                                        val after = witness("AFTER")
                                        receipt.copy(control = ResearchControlTrail(contract.fingerprint, contract.response.bytes,
                                            contract.response.sha256, batchStarted, batchFinished, checkNotNull(signedBefore), after))
                                    } else {
                                        val (endpoint, directBefore, workerBefore) = checkNotNull(standardBefore)
                                        val (directAfter, workerAfter) = standardBoundary(endpoint, "AFTER",
                                            batchFinished.takeIf { mode == ResearchControlMode.ADAPTIVE })
                                        receipt.copy(standard = ResearchStandardControlTrail(endpoint.contractSha256,
                                            batchStarted, batchFinished, directBefore, workerBefore, directAfter, workerAfter))
                                    }
                                    if (evidenced.controlScope() == null) throw controlFault(
                                        when {
                                            lightweight -> "SCREENING_CONTROL_CONTEXT_INVALID"
                                            contract == null -> "STANDARD_CONTROL_CONTEXT_INVALID"
                                            else -> "EXTERNAL_CONTROL_ROUTE_DRIFT"
                                        })
                                    samples to evidenced
                                }
                                try {
                                    select {
                                        exit.onAwait {
                                            throw ResearchBatchFault(ResearchTransportIssue(ResearchPathStage.WORKER_START,
                                                "WORKER_EXITED_DURING_MEASUREMENT", observed, observed, planned, retryable = true))
                                        }
                                        measured.onAwait { it }
                                    }
                                } finally {
                                    exit.cancel()
                                    measured.cancel()
                                }
                            }
                            if (researchNetwork(this@TestService)?.matches(plan) != true) throw NetworkChanged()
                            val measurement = ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                                probes, engine, applied.processId, expectedResources = resources,
                                scoringVersion = ADAPTIVE_SCORING_VERSION, workerTask = workerTask, origin = measurementOrigin,
                                routeReceipt = receipt, observedAtMs = System.currentTimeMillis())
                            val scopedCore = measurement.screeningCoreEvidence(configured) != null
                            if (!scopedCore) measurement.batchTransportIssue(configured, resources)?.let { throw ResearchBatchFault(it) }
                            val evidence = measurement.evidenceOutcomes(configured)
                            if (!measurement.acceptsEvidence(configured)) {
                                val reason = if (measurement.routeEvidence(configured) == null) "EXTERNAL_ROUTE_UNATTESTED"
                                    else "SERIES_EVIDENCE_INCOMPLETE"
                                throw ResearchBatchFault(ResearchTransportIssue(ResearchPathStage.CONTEXT, reason,
                                    probes.size, probes.size, planned, retryable = false,
                                    stageCounts = probes.groupingBy { it.pathStage?.name ?: "UNKNOWN" }.eachCount(),
                                    replyCodes = probes.mapNotNull(ResearchProbe::socksReplyCode).groupingBy { it }.eachCount()))
                            }
                            // A completed optional catalog lookup never delays a batch or worker.
                            applyCatalogIfReady()
                            val (records, omitted) = probeEvidence()
                            recordDiagnostic(DiagnosticKind.BATCH, DiagnosticCategory.ENGINE, details.copy(pid = pid,
                                completed = probes.size, successful = probes.count(ResearchProbe::success),
                                invalid = evidence.count { it == EvidenceOutcome.INVALID },
                                valid = evidence.count { it != EvidenceOutcome.INVALID },
                                decision = when {
                                    scopedCore -> "SCREENING_CORE_PRELIMINARY_OPTIONAL_UNRESOLVED"
                                    lightweight -> "SCREENING_PRELIMINARY_ACCEPTED"
                                    mode == ResearchControlMode.STRICT -> "BATCH_ACCEPTED"
                                    else -> "STANDARD_BATCH_ACCEPTED"
                                },
                                stageCounts = probes.groupingBy { it.pathStage?.name ?: "UNKNOWN" }.eachCount(),
                                replyCodes = probes.mapNotNull(ResearchProbe::socksReplyCode).groupingBy { it }.eachCount(),
                                httpCodes = probes.mapNotNull(ResearchProbe::statusCode).groupingBy { it }.eachCount(),
                                probes = records, omittedProbeRecords = omitted,
                                resourceCounts = diagnosticResourceCounts(probes, resourceIdentities)))
                            measurement
                        }
                    } catch (fault: ResearchBatchFault) {
                        cleanupFailed = fault.suppressed.any { it is NativeWorkerUnavailable && it.code == "WORKER_CLEANUP_UNVERIFIED" }
                        if (cleanupFailed) stoppedCleanly = false
                        var shapeVerified = false
                        // runAvailable has unwound here: the rejected worker
                        // has stopped and released its slot. Prove a new neutral
                        // worker independently before permitting a candidate skip.
                        if (shapeReferenceEligible && !cleanupFailed && stoppedCleanly &&
                            fault.issue.reason == "LOCAL_CONTROL_FAILED" && observedProbes.isEmpty()) {
                            shapeReferenceMutex.withLock {
                                if (shapeReferenceChecks < 4 && NativeWorkerPool.cleanupConfirmed &&
                                    !researchSocketExecutor.hasUnverifiedCleanup &&
                                    researchNetwork(this@TestService)?.matches(plan) == true) {
                                    shapeReferenceChecks++
                                    val verified = try {
                                        withTimeoutOrNull(12_000) {
                                            requireWorkerResources()
                                            lease.runAvailable(configuration = { port ->
                                                Configuration(StrategyArguments.parse("").isolatedArgv(port, profile.sni),
                                                    "127.0.0.1", port)
                                            }) { reference ->
                                                val result = localSocksProbe(reference.port)
                                                val probe = result.probe
                                                val ok = reference.id != workerId && reference.pid != pid &&
                                                    result.preflightIssue(false) == null &&
                                                    result.endpointState == LocalControlEndpointState.RESPONSE_SENT &&
                                                    result.requestShape == LocalControlRequestShape.EXACT &&
                                                    probe.statusCode == 200 && probe.socksReplyCode == 0 &&
                                                    probe.transportDetail == "CONTROL_BODY_VERIFIED"
                                                recordDiagnostic(DiagnosticKind.PREFLIGHT, DiagnosticCategory.NETWORK,
                                                    details.copy(workerId = reference.id, pid = reference.pid,
                                                        stage = probe.pathStage?.name, planned = 1, completed = 1,
                                                        valid = if (ok) 1 else 0, invalid = if (ok) 0 else 1,
                                                        successful = if (ok) 1 else 0,
                                                        decision = if (ok) "NEUTRAL_SHAPE_REFERENCE_OK" else "NEUTRAL_SHAPE_REFERENCE_FAILED",
                                                        reason = probe.transportDetail,
                                                        localControl = DiagnosticLocalControl(result.endpointState.name,
                                                            result.matched, result.endpointRxBytes, result.endpointTxBytes,
                                                            result.endpointError?.name, probe.bytes, false, result.requestShape?.name),
                                                        probes = listOf(DiagnosticProbe("$attemptId-shape-reference",
                                                            probe.pathStage?.name, probe.socksReplyCode, probe.elapsedMs,
                                                            probe.statusCode, probe.failure?.name ?: if (probe.success) "SUCCESS" else "UNKNOWN",
                                                            deadlineMs = probe.deadlineMs, transportDetail = probe.transportDetail,
                                                            executionTiming = probe.executionTiming))))
                                                ok
                                            }
                                        } == true
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        false
                                    }
                                    cleanupFailed = !NativeWorkerPool.cleanupConfirmed
                                    if (cleanupFailed) stoppedCleanly = false
                                    shapeVerified = verified && !cleanupFailed && stoppedCleanly &&
                                        !researchSocketExecutor.hasUnverifiedCleanup &&
                                        researchNetwork(this@TestService)?.matches(plan) == true
                                }
                            }
                            recordDiagnostic(DiagnosticKind.RECOVERY, DiagnosticCategory.ENGINE,
                                details.copy(pid = pid, stage = ResearchPathStage.CONTEXT.name,
                                    decision = if (shapeVerified) "SHAPE_REJECTION_REFERENCE_CONFIRMED" else "SHAPE_REFERENCE_UNVERIFIED",
                                    reason = fault.issue.reason))
                        }
                        val contextLost = researchNetwork(this@TestService)?.matches(plan) != true
                        val stats = when {
                            cleanupFailed -> fault.issue.copy(stage = ResearchPathStage.CLEANUP,
                                reason = "WORKER_CLEANUP_UNVERIFIED", retryable = false, isolatedConnectTimeout = false,
                                isolatedStandardControl = false, isolatedAdaptiveSocksTimeout = false)
                            contextLost -> fault.issue.copy(stage = ResearchPathStage.CONTEXT,
                                reason = "NETWORK_CHANGED", retryable = false, isolatedConnectTimeout = false,
                                isolatedStandardControl = false, isolatedAdaptiveSocksTimeout = false)
                            shapeVerified -> fault.issue.copy(reason = "LOCAL_CONTROL_SHAPE_REJECTED",
                                retryable = false, isolatedRequestShapeRejected = true)
                            // Parallel callbacks may have completed after the first
                            // failing sample but before the batch has unwound.
                            // Freeze counts at terminal publication, not first throw.
                            isProbeExecutionFault(fault.issue.reason) ->
                                fault.issue.copy(completed = observedProbes.size, invalid = observedProbes.size)
                            else -> fault.issue
                        }
                        latestIssue = stats
                        applyCatalogIfReady()
                        val (records, omitted) = probeEvidence()
                        if (stats === fault.issue) batchJournal.record(fault, attemptId, phase, observedProbes)
                        recordDiagnostic(DiagnosticKind.TERMINAL, DiagnosticCategory.ENGINE, details.copy(pid = pid,
                            stage = stats.stage.name, reason = stats.reason, planned = planned, completed = observedProbes.size,
                            invalid = observedProbes.size, faultPlanned = stats.planned, faultCompleted = stats.completed,
                            faultInvalid = stats.invalid, stageCounts = stats.stageCounts, replyCodes = stats.replyCodes,
                            httpCodes = observedProbes.mapNotNull(ResearchProbe::statusCode).groupingBy { it }.eachCount(),
                            probes = records, omittedProbeRecords = omitted,
                            resourceCounts = diagnosticResourceCounts(observedProbes, resourceIdentities),
                            decision = when {
                                stats.retryable && !retry -> "ATTEMPT_REJECTED_RETRY_ELIGIBLE"
                                stats.localBatchFailure || stats.screeningShapeRejected -> "LOCAL_ATTEMPT_REJECTED"
                                else -> "ATTEMPT_REJECTED"
                            }))
                        if (cleanupFailed) throw fault.withIssue(stats)
                        if (contextLost) throw NetworkChanged()
                        if (stats != fault.issue) throw fault.withIssue(stats)
                        throw fault
                    } catch (error: Exception) {
                        cleanupFailed = (error is NativeWorkerUnavailable && error.code == "WORKER_CLEANUP_UNVERIFIED") ||
                            error.suppressed.any { it is NativeWorkerUnavailable && it.code == "WORKER_CLEANUP_UNVERIFIED" }
                        if (cleanupFailed) stoppedCleanly = false
                        val reason = when (error) {
                            is NetworkChanged -> "NETWORK_CHANGED"
                            is CancellationException -> "CANCELLED"
                            is NativeWorkerUnavailable -> error.code
                            else -> if (terminalStage == ResearchPathStage.WORKER_START) "WORKER_START_FAILED" else "WORKER_OR_PROBE_FAILED"
                        }
                        if (error !is CancellationException && error !is NetworkChanged) latestIssue =
                            ResearchTransportIssue(terminalStage, reason, observed, 0, planned, false)
                        applyCatalogIfReady()
                        val (records, omitted) = probeEvidence()
                        recordDiagnostic(DiagnosticKind.TERMINAL,
                            if (error is CancellationException || error is NetworkChanged) DiagnosticCategory.ENGINE else DiagnosticCategory.EXCEPTION,
                            details.copy(pid = pid, stage = terminalStage.name, reason = reason, completed = observed,
                                invalid = observed, probes = records, omittedProbeRecords = omitted,
                                resourceCounts = diagnosticResourceCounts(observedProbes, resourceIdentities),
                                exceptionType = error.javaClass.simpleName,
                                exceptionData = "MESSAGE_WITHHELD_PRIVACY", decision = "STOP_RESEARCH",
                                causes = error.diagnosticCauses().takeUnless { error is CancellationException || error is NetworkChanged }))
                        throw error
                    } finally {
                        workerId?.let(activeWorkers::remove)
                        // No suspension before removal from transient active counters.
                        progressTracker.finish(attemptId)
                        mutableResearch.value = research.value.copy(workerPid = activeWorkers.values.firstOrNull(),
                            recovering = false)
                        publishLiveProgress(force = true)
                        recordDiagnostic(DiagnosticKind.CLEANUP, DiagnosticCategory.ENGINE, details.copy(pid = pid,
                            stage = ResearchPathStage.CLEANUP.name, workerStopped = !cleanupFailed))
                    }
                },
            )
            var outcome = ResearchOutcome.STOPPED
            var issue: String? = null
            // Only set for a fault caught by this run's finalization path, never from earlier attempts.
            var finalCheckpointReason: String? = null
            var finalBatchDiagnostic: ResearchTransportIssue? = null
            var selectedBatch: SelectedBatch? = null
            var finalLocalControlDiagnostic: DiagnosticLocalControl? = null
            var finalStandardControlDiagnostic: DiagnosticStandardControl? = null
            var finalExceptionType: String? = null
            var finalExceptionCauses: List<DiagnosticCause>? = null
            var finalExceptionAtMs: Long? = null
            var finalOutcomeSource: CheckpointOutcomeSource? = null
            try {
                ensureActive()
                // Acquire and publish the journal ID even if cancellation arrives while its file is being written.
                diagnosticId = withContext(NonCancellable) {
                    withContext(Dispatchers.IO) {
                        runCatching { diagnostics.begin(DiagnosticOrigin.RESEARCH, initial.id, DiagnosticLevel.RESEARCH,
                                ownerPid = android.os.Process.myPid()).sessionId }
                            .onFailure { Log.w(TAG, "Research session journal unavailable", it) }.getOrNull()
                    }
                }
                ensureActive()
                val (mode, contract) = withContext(Dispatchers.IO) {
                    val settings = ResearchExternalControlSettings(this@TestService)
                    // Laboratory creation/improvement have one automatic policy. Historical
                    // signed receipts remain intact, but a resumed lab no longer needs the stand.
                    val selected = if (!initial.isManual) ResearchControlMode.ADAPTIVE
                        else initial.controlMode ?: ResearchControlMode.STANDARD
                    selected to if (selected == ResearchControlMode.STRICT) runCatching { settings.load() }
                        else Result.success(null)
                }
                externalControl = contract
                configured = initial.copy(controlMode = mode,
                    adaptiveFromSequence = if (mode == ResearchControlMode.ADAPTIVE)
                        initial.adaptiveFromSequence ?: initial.measurements.size else initial.adaptiveFromSequence)
                val certified = withContext(Dispatchers.IO) {
                    WorkerIsolationStore(this@TestService).availableLevels().lastOrNull()
                }
                admission = policy.admission(productionWorkerLimits(this@TestService, certified ?: 0))
                mutableResearch.value = research.value.copy(admittedWorkers = admission.count, workerAdmissionReason = admission.blocker ?: admission.notice)
                if (!admission.allowed) throw NativeWorkerUnavailable(admission.blocker.orEmpty())
                suspend fun loadMemoryEpoch(hasEligibleMeasurements: Boolean): String? = try {
                    resolveResearchMemoryEpoch(mode, initial.memoryEpoch, hasEligibleMeasurements, memory::epoch)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.w(TAG, "Adaptive memory unavailable at startup", error)
                    null
                }
                if (mode == ResearchControlMode.ADAPTIVE && initial.plan.contentSearchRevision == null) {
                    val hasLocalRows = initial.adaptiveFromSequence?.let { it < initial.measurements.size } == true
                    // No DB wait before worker admission or the first screening result.
                    pendingMemoryEpoch = async(Dispatchers.IO) { loadMemoryEpoch(hasLocalRows) }
                    localMemoryWriter = launch(Dispatchers.IO) {
                        var replayed = false
                        for (snapshot in localMemoryQueue) {
                            val epoch = snapshot.memoryEpoch ?: continue
                            try {
                                if (!memory.ingestLocal(snapshot, epoch)) continue
                                if (!replayed) {
                                    replayed = true
                                    // Only previously bound, durable adaptive journals are replayable.
                                    for (past in store.history(null, activeId = initial.id)) {
                                        ensureActive()
                                        if (past.id != initial.id && past.memoryEpoch == epoch &&
                                            past.controlMode == ResearchControlMode.ADAPTIVE) memory.ingestLocal(past, epoch)
                                    }
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                Log.w(TAG, "Local hypothesis ingestion failed; journal remains replayable", error)
                            }
                        }
                    }
                } else if (initial.plan.contentSearchRevision == null) memoryEpoch = loadMemoryEpoch(initial.measurements.isNotEmpty())
                val checkpoint = attachReadyMemoryEpoch(configured.copy(outcome = null, issue = null,
                    elapsedMs = elapsedClock.elapsedAt(SystemClock.elapsedRealtime()),
                    memoryEpoch = initial.memoryEpoch ?: memoryEpoch))
                if (!store.write(checkpoint)) throw CheckpointDiscarded()
                configured = checkpoint
                if (mode == ResearchControlMode.ADAPTIVE && memoryEpoch != null) localMemoryQueue.trySend(checkpoint)
                memoryEpoch?.takeIf { mode == ResearchControlMode.STRICT }?.let { epoch ->
                    for (design in checkpoint.measurements.mapNotNull { it.pair?.design }.distinct()) {
                        try {
                            memory.recordComparison(checkpoint, design, epoch)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            Log.w(TAG, "Adaptive memory checkpoint recovery failed", error)
                        }
                    }
                }
                requireWorkerResources()
                outcome = withResearchCpuWakeLease(this@TestService, onState = { state ->
                    recordDiagnostic(DiagnosticKind.RUN_STATE, DiagnosticCategory.PERFORMANCE,
                        DiagnosticDetails(stage = "CONTEXT", decision = state))
                }, onFinalizeStep = ::finalizationBoundary) {
                    NativeWorkerPool.use(this@TestService, admission.count, onState = { ready, busy ->
                        mutableResearch.value = research.value.copy(readyWorkers = ready, busyWorkers = busy, activeWorkers = ready)
                    }) {
                    lease = it
                    if (policy.fixed) {
                        mutableResearch.value = research.value.copy(preflighting = true)
                        val trial = withTimeoutOrNull(35_000) {
                            lease.verifyLocalIsolation {
                                requireWorkerResources()
                                if (researchNetwork(this@TestService)?.matches(initial.plan) != true) throw NetworkChanged()
                            }
                        } ?: throw NativeWorkerUnavailable("WORKER_MANUAL_PREFLIGHT_TIMEOUT")
                        recordDiagnostic(DiagnosticKind.PREFLIGHT, DiagnosticCategory.ENGINE,
                            DiagnosticDetails(stage = "MANUAL_POOL", planned = admission.count, completed = trial.workers.size,
                                decision = if (trial.passed) "LOCAL_ISOLATION_CONFIRMED" else "WORKER_LOCAL_ISOLATION_FAILED"))
                        if (!trial.passed) throw NativeWorkerUnavailable("WORKER_LOCAL_ISOLATION_FAILED")
                        mutableResearch.value = research.value.copy(preflighting = false)
                    }
                    // The stop budget and displayed duration include the same admitted startup/preflight.
                    try {
                        runner.run(checkpoint.copy(elapsedMs = elapsedClock.elapsedAt(SystemClock.elapsedRealtime())),
                            screeningWorkers = admission.count, currentScreeningLimit = {
                            requireWorkerResources()
                            if (policy.fixed) admission.count else ResearchWorkerPolicy.certificationLevels
                                .lastOrNull { level -> level <= minOf(admission.count, workerRuntimeLimit(this@TestService)) } ?: 0
                        }).outcome.let { reportedOutcome ->
                            finalOutcomeSource = when (reportedOutcome) {
                                null -> CheckpointOutcomeSource.NO_REPORTED_OUTCOME
                                ResearchOutcome.INFRASTRUCTURE -> CheckpointOutcomeSource.REPORTED_OUTCOME
                                else -> null
                            }
                            reportedOutcome ?: ResearchOutcome.INFRASTRUCTURE
                        }
                    } finally {
                        finalizationBoundary("RUNNER_SCOPE_EXITED")
                    }
                    }
                }
            } catch (_: CheckpointDiscarded) {
                discarded = true
                outcome = ResearchOutcome.INTERRUPTED
            } catch (_: NetworkChanged) {
                outcome = ResearchOutcome.NETWORK_CHANGED
            } catch (exception: CancellationException) {
                if (!research.value.stopping) outcome = ResearchOutcome.INTERRUPTED
                throw exception
            } catch (exception: Exception) {
                outcome = ResearchOutcome.INFRASTRUCTURE
                finalOutcomeSource = CheckpointOutcomeSource.CAUGHT_EXCEPTION
                finalExceptionAtMs = (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L)
                finalExceptionType = exception.javaClass.simpleName
                // Keep bounded symbols only, never messages, targets or arguments.
                finalExceptionCauses = exception.diagnosticCauses()
                issue = exception.message?.take(240) ?: exception.javaClass.simpleName
                // Preserve the fatal selected fault; later sibling terminal
                // events must not replace the cause of the run's stop.
                if (exception is ResearchBatchFault) {
                    latestIssue = exception.issue
                    finalBatchDiagnostic = exception.issue
                    selectedBatch = batchJournal.selected(exception)
                    finalLocalControlDiagnostic = exception.diagnosticLocalControl
                    finalStandardControlDiagnostic = exception.diagnosticStandardControl
                }
                val code = (exception as? NativeWorkerUnavailable)?.code
                finalCheckpointReason = checkpointDiagnosticCode(code ?: (exception as? ResearchBatchFault)?.issue?.reason)
                if (code != null) {
                    if (code == "WORKER_CLEANUP_UNVERIFIED" ||
                        exception.suppressed.any { it is NativeWorkerUnavailable && it.code == "WORKER_CLEANUP_UNVERIFIED" }) stoppedCleanly = false
                    latestIssue = ResearchTransportIssue(ResearchPathStage.WORKER_START, code, 0, 0,
                        policy.requested, retryable = false)
                }
            } finally {
                stopWatcher.cancel()
                withContext(NonCancellable) {
                    stoppedCleanly = stoppedCleanly && NativeWorkerPool.cleanupConfirmed
                    val finalClock = elapsedClock.freeze(SystemClock.elapsedRealtime())
                    mutableResearch.value = research.value.copy(elapsedClock = finalClock)
                    val checkpoint = attachReadyMemoryEpoch(runner.current ?: configured)
                    val report = checkpoint.copy(outcome = outcome,
                        manualPending = checkpoint.manualPending.takeIf { initial.isManual },
                        elapsedMs = finalClock.baseMs,
                        issue = issue, lastTransportIssue = latestIssue ?: checkpoint.lastTransportIssue,
                        lastWorkerStopConfirmed = stoppedCleanly)
                    finalizationBoundary("FINAL_CHECKPOINT_BEGIN")
                    val persisted = if (discarded) false else try {
                        store.write(report).also { written -> if (!written) discarded = true }
                    } catch (error: Exception) {
                        Log.e(TAG, "Checkpoint save failed", error)
                        false
                    }
                    finalizationBoundary("FINAL_CHECKPOINT_END")
                    if (persisted && report.controlMode == ResearchControlMode.ADAPTIVE && memoryEpoch != null)
                        localMemoryQueue.trySend(report)
                    localMemoryQueue.close()
                    // Do not wait indefinitely for optional storage after stopping the native workers.
                    finalizationBoundary("OPTIONAL_MEMORY_JOIN_BEGIN")
                    withTimeoutOrNull(500L) { localMemoryWriter?.join() }
                    finalizationBoundary("OPTIONAL_MEMORY_JOIN_END")
                    localMemoryWriter?.cancel()
                    pendingMemoryEpoch?.cancel()
                    publicCatalog.cancel()
                    recordDiagnostic(DiagnosticKind.CHECKPOINT, DiagnosticCategory.ENGINE,
                        DiagnosticDetails(decision = outcome.name, checkpointSaved = persisted, workerStopped = stoppedCleanly,
                            reason = finalCheckpointReason,
                            phase = selectedBatch?.phase?.name, attemptId = selectedBatch?.attemptId,
                            batchTiming = selectedBatch?.timing,
                            stage = finalOutcomeSource?.name.takeIf { outcome == ResearchOutcome.INFRASTRUCTURE },
                            faultPlanned = finalBatchDiagnostic?.planned, faultCompleted = finalBatchDiagnostic?.completed,
                            faultInvalid = finalBatchDiagnostic?.invalid,
                            faultStage = finalBatchDiagnostic?.stage?.name,
                            localControl = finalLocalControlDiagnostic,
                            standardControl = finalStandardControlDiagnostic,
                            exceptionType = finalExceptionType,
                            causes = finalExceptionCauses,
                            boundaryElapsedMs = finalExceptionAtMs,
                            stageCounts = finalBatchDiagnostic?.stageCounts,
                            replyCodes = finalBatchDiagnostic?.replyCodes,
                            completed = report.probesUsed,
                            probeAccounting = report.probeAccounting(progressTracker.snapshot())))
                    diagnosticId?.let { id ->
                        withContext(Dispatchers.IO) { runCatching { diagnostics.close(id, outcome.name, endResearchRunning = false) } }
                    }
                    noticeUpdates?.cancel()
                    noticeUpdates = null
                    val showResult = researchNotice != null && !destroyed && !research.value.resetting
                    researchNotice = null
                    testJob = null
                    @Suppress("DEPRECATION")
                    stopForeground(true)
                    if (showResult) {
                        val finished = ResearchNotice.finished(report, persisted, stoppedCleanly, displayedRating.value)
                        postResearchNotice(finished)
                    }
                    displayedRating.value = null
                    stopSelfResult(lastStartId)
                    mutableResearch.value = ResearchStatus(report = report.takeUnless { discarded },
                        resetting = research.value.resetting, stopConfirmed = stoppedCleanly,
                        admittedWorkers = admission.count, workerAdmissionReason = latestIssue?.reason ?: admission.blocker ?: admission.notice,
                        liveProgress = progressTracker.snapshot())
                }
            }
        }
        testJob?.start()
    }

    private fun unusedLoopbackPort(): Int = ServerSocket().use {
        it.bind(InetSocketAddress("127.0.0.1", 0))
        it.localPort
    }

    private suspend fun checkStrategy(
        strategy: StrategyResult,
        strategies: List<StrategyResult>,
        configuration: Configuration,
        settings: TestSettings,
    ): Boolean {
        return try {
            val current = startEngine(configuration)
            supervisorScope {
                val engineExit = async { current.awaitExit() }
                val check = async {
                    delay(settings.delaySec * 500L)
                    val host = when (configuration.host) {
                        "0.0.0.0" -> "127.0.0.1"
                        "::", "[::]" -> "::1"
                        else -> configuration.host
                    }
                    SiteCheckUtils(host, configuration.port).checkSitesAsync(
                        sites = settings.sites,
                        requestsCount = settings.requestsCount,
                        requestTimeout = settings.requestTimeout,
                        concurrentRequests = settings.requestLimit,
                        fullLog = true,
                        requireSuccessStatus = settings.requireSuccessStatus,
                        onSiteChecked = { site, successCount, countRequests ->
                            withContext(Dispatchers.Main.immediate) {
                                strategy.currentProgress += countRequests
                                strategy.successCount += successCount
                                strategy.siteResults.add(SiteResult(site, successCount, countRequests))
                                publish(strategies)
                            }
                        }
                    )
                    true
                }
                try {
                    select {
                        engineExit.onAwait { false }
                        check.onAwait { it }
                    }
                } finally {
                    engineExit.cancel()
                    check.cancel()
                }
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            if (state.value.isStopping) throw CancellationException("Proxy test stopped")
            Log.e(TAG, "Proxy test engine failed", e)
            Toast.makeText(this, getString(R.string.failed_to_start, Sender.Proxy.name), Toast.LENGTH_SHORT).show()
            false
        }
    }

    private suspend fun startEngine(configuration: Configuration): NativeEngine {
        if (state.value.isStopping || research.value.stopping) throw CancellationException("Proxy test stopped")
        check(engine == null) { "Previous test executor stop was not verified" }
        val current = NativeEngine(applicationContext, Mode.Proxy, foreground = false)
        engine = current
        current.start(configuration)
        return current
    }

    private suspend fun stopEngine(): Boolean = withContext(NonCancellable) {
        engineMutex.withLock {
            val current = engine ?: return@withLock true
            val stopped = try {
                current.stop()
                true
            } catch (exception: Exception) {
                Log.e(TAG, "Failed to stop proxy test engine", exception)
                runCatching { current.abort() }
                runCatching { withTimeout(1_500) { current.awaitStopped() } }.isSuccess
            }
            if (stopped) engine = null
            stopped
        }
    }

    private fun loadSettings(): TestSettings {
        val prefs = getPreferences()
        val userCommands = prefs.getBoolean("byedpi_proxytest_usercommands", false)
        val sniValue = prefs.getStringNotNull("byedpi_proxytest_sni", "google.com")
        val content = if (userCommands) prefs.getStringNotNull("byedpi_proxytest_commands", "")
        else assets.open("proxytest_strategies.list").bufferedReader().use { it.readText() }
        val commands = content.replace("{sni}", "\"${sniValue}\"").lines().map { it.trim() }.filter { it.isNotEmpty() }
        val host = prefs.getStringNotNull("byedpi_proxy_ip", "127.0.0.1")
        val port = prefs.getIntStringNotNull("byedpi_proxy_port", 1080)
        val delaySec = prefs.getIntStringNotNull("byedpi_proxytest_delay", 1).coerceAtLeast(0)
        val requestsCount = prefs.getIntStringNotNull("byedpi_proxytest_requests", 1).coerceAtLeast(1)
        val requestTimeout = prefs.getLongStringNotNull("byedpi_proxytest_timeout", 5).coerceAtLeast(1)
        val requestLimit = prefs.getIntStringNotNull("byedpi_proxytest_limit", 20).coerceAtLeast(1)
        DomainListUtils.syncLists(this)
        return TestSettings(DomainListUtils.getActiveDomains(this).toList(), commands, host, port,
            delaySec, requestsCount, requestTimeout, requestLimit)
    }

    private fun resetStrategyResult(strategy: StrategyResult, settings: TestSettings) {
        strategy.successCount = 0
        strategy.currentProgress = 0
        strategy.siteResults.clear()
        strategy.siteResults.addAll(settings.sites.map { SiteResult(it, 0, settings.requestsCount) })
    }

    private fun snapshot(strategies: List<StrategyResult>): List<StrategyResult> =
        strategies.map { it.copy(siteResults = it.siteResults.toMutableList()) }

    private suspend fun saveResults(strategies: List<StrategyResult>) {
        val results = snapshot(strategies)
        withContext(Dispatchers.IO) {
            synchronized(resultsLock) {
                val file = AtomicFile(File(filesDir, RESULTS_FILE))
                val output = file.startWrite()
                try {
                    output.write(gson.toJson(results).toByteArray(Charsets.UTF_8))
                    file.finishWrite(output)
                } catch (e: Exception) {
                    file.failWrite(output)
                    throw e
                }
            }
        }
    }

    private fun publish(strategies: List<StrategyResult>, currentStrategy: Int = state.value.currentStrategy) {
        mutableState.value = state.value.copy(isLoaded = true, strategies = snapshot(strategies), currentStrategy = currentStrategy)
        val completed = strategies.count { it.isCompleted }
        if (!destroyed && (notifiedStrategy != currentStrategy || notifiedCompleted != completed)) {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, notification())
            notifiedStrategy = currentStrategy
            notifiedCompleted = completed
        }
    }

    private fun notificationManager() = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

    private fun buildResearchNotice(card: ResearchNotice): Notification {
        val sdk = Build.VERSION.SDK_INT
        val allowed = card.ongoing && sdk >= 36 && runCatching {
            NotificationManagerCompat.from(this).canPostPromotedNotifications()
        }.getOrDefault(false)
        return card.build(this, CHANNEL, noticeStartMs, sdk, allowed)
    }

    private fun postResearchNotice(card: ResearchNotice) {
        // A disabled shade or OEM notification failure must not change the run outcome.
        try {
            val tag = if (card.ongoing) null else "research-result"
            notificationManager().notify(tag, NOTIFICATION_ID, buildResearchNotice(card))
        } catch (_: RuntimeException) {
            Log.w(TAG, "Research notification unavailable")
        }
    }

    private fun observeResearchNotice() {
        noticeUpdates = scope.launch {
            var lastPosted = SystemClock.elapsedRealtime()
            val runId = research.value.report?.id ?: return@launch
            var last = research.value
            var lastRating: DisplayedHttpRating? = null
            research.combine(displayedRating) { state, rating -> state to rating }.collect { (state, rating) ->
                if (!state.running || destroyed || state.report?.id != runId) return@collect
                // Worker status churn does not require rescanning the saved report.
                if (lastRating === rating && last.report === state.report && last.phase == state.phase && last.stopping == state.stopping &&
                    last.pausing == state.pausing && last.recovering == state.recovering) return@collect
                last = state
                // StateFlow conflates intermediate changes. Read the latest checkpoint after the wait.
                delay(ResearchNotice.INTERVAL_MS - (SystemClock.elapsedRealtime() - lastPosted))
                val latest = research.value
                if (destroyed) return@collect
                last = latest
                lastRating = displayedRating.value
                val card = ResearchNotice.active(latest, runId, lastRating) ?: return@collect
                if (card != researchNotice) {
                    researchNotice = card
                    postResearchNotice(card)
                    lastPosted = SystemClock.elapsedRealtime()
                }
            }
        }
    }

    private fun notification(): Notification {
        researchNotice?.let { card ->
            try {
                return buildResearchNotice(card)
            } catch (_: RuntimeException) {
                Log.w(TAG, "Using standard foreground notification")
            }
        }
        val value = state.value
        val active = research.value.takeIf { it.running }?.report
        val timeLimit = active?.plan?.timeLimitSeconds
        val destination = if (active == null || active.isManual) TestActivity::class.java else LabResearchActivity::class.java
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(if (active == null || active.isManual) R.string.r3_manual_title else R.string.r2_research_title))
            .setContentText(if (active == null) getString(R.string.test_process, value.currentStrategy, value.strategies.size)
                else getString(R.string.r2_research_notification, active.candidatesChecked, active.probesUsed))
            .setProgress(if (active == null) value.strategies.size else timeLimit ?: 0,
                if (active == null) value.strategies.count { it.isCompleted }
                else timeLimit?.let { (active.elapsedMs / 1000L).coerceIn(0, it.toLong()).toInt() } ?: 0,
                if (active == null) value.currentStrategy == 0 else timeLimit == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, destination).putExtra("improve", active?.plan?.improve ?: false),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .addAction(0, getString(R.string.test_stop), PendingIntent.getService(this, 0,
                Intent(this, TestService::class.java).setAction(STOP_ACTION), PendingIntent.FLAG_IMMUTABLE))
            .build()
    }

    private fun startForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification())
        }
        notifiedStrategy = state.value.currentStrategy
        notifiedCompleted = state.value.strategies.count { it.isCompleted }
    }
}
