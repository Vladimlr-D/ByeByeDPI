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
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.activities.TestActivity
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
    START_FAILED(R.string.r10_research_start_failed),
}

internal fun researchStartBlocker(plan: ResearchPlan, busy: Boolean, network: ResearchConnection?): ResearchStartResult? = when {
    plan.workerPolicy?.validRequest == false -> ResearchStartResult.INVALID_WORKER_POLICY
    busy -> ResearchStartResult.BUSY
    network == null -> ResearchStartResult.NETWORK_UNAVAILABLE
    !network.matches(plan) -> ResearchStartResult.NETWORK_CHANGED
    else -> null
}

/** Race a completed, attested batch against the exit signal of its own worker. */
internal suspend fun <T> measureUntilWorkerExit(
    awaitExitSignal: suspend () -> Unit,
    exitFault: () -> ResearchBatchFault,
    measure: suspend () -> T,
): T = supervisorScope {
    val exit = async { awaitExitSignal() }
    val measured = async { measure() }
    try {
        select {
            exit.onAwait { throw exitFault() }
            measured.onAwait { it }
        }
    } finally {
        exit.cancel()
        measured.cancel()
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

        internal fun startResearch(context: Context, report: ResearchReport): ResearchStartResult {
            // No production qualified-object catalog has been registered. Never
            // execute a controlled study restored from an arbitrary checkpoint.
            if (report.objectStudy != null) return ResearchStartResult.START_FAILED
            val busy = isRunning || NativeWorkerPool.occupied
            // Resume old creation/improvement checkpoints with the owner-approved fixed pool;
            // previous samples keep their original measurement identities.
            val scheduled = if (report.isManual) report else report.copy(
                plan = report.plan.copy(workerPolicy = ResearchWorkerPolicy.laboratory))
            researchStartBlocker(scheduled.plan, busy, if (busy) null else researchNetwork(context))?.let { return it }
            mutableResearch.value = ResearchStatus(report = scheduled, running = true)
            return try {
                ContextCompat.startForegroundService(context, Intent(context, TestService::class.java)
                    .setAction(START_ACTION).putExtra("research", true))
                ResearchStartResult.STARTED
            } catch (exception: Exception) {
                mutableResearch.value = ResearchStatus(report.copy(outcome = ResearchOutcome.INFRASTRUCTURE,
                    issue = exception.javaClass.simpleName))
                ResearchStartResult.START_FAILED
            }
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
                emptyList(), null, 90, 600, 1200, network.label, network.handle, emptyList(), emptyMap(), "google.com")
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
                if (requested.isManual || previous.resetting ||
                    previous.running && previous.report?.id != requested.id) return@withContext false
                mutableResearch.value = previous.copy(resetting = true, stopping = previous.running)
                try {
                    val stopped = withTimeoutOrNull(12_000) { research.first { !it.running } }
                        ?: return@withContext false
                    val current = stopped.report?.takeIf { it.id == requested.id } ?: requested
                    if (stopped.report?.id == current.id && !stopped.stopConfirmed) return@withContext false
                    ResearchStore(context.applicationContext).resetCurrent(current)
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
                    startForeground()
                    if (!isRunning) {
                        @Suppress("DEPRECATION")
                        stopForeground(true)
                        stopSelfResult(startId)
                    } else if (testJob == null) {
                        if (intent.getBooleanExtra("research", false)) startResearch()
                        else startTesting()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to show proxy test notification", e)
                    if (testJob == null) {
                        mutableState.value = state.value.copy(isRunning = false, isStopping = false, failed = true)
                        if (research.value.running) {
                            mutableResearch.value = ResearchStatus(research.value.report?.copy(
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
        val store = ResearchStore(this)
        val memory by lazy { AdaptiveMemoryStore(applicationContext) }
        val policy = if (initial.isManual) initial.plan.workerPolicy ?: ResearchWorkerPolicy(false, 1)
            else ResearchWorkerPolicy.laboratory
        testJob = scope.launch(start = CoroutineStart.LAZY) {
            var admission = WorkerAdmission(0, "WORKER_ADMISSION_PENDING")
            val owner = coroutineContext.job
            val startedAt = SystemClock.elapsedRealtime()
            var stoppedCleanly = true
            var recoveringWorkers = 0
            var latestIssue = initial.lastTransportIssue
            var localControlAt: Long? = null
            lateinit var lease: NativeWorkerPool.Lease
            val activeWorkers = linkedMapOf<String, Int>()
            val progressByAttempt = linkedMapOf<String, ResearchWorkerProgress>()
            var lastProgressPublished = 0L
            var lastResearchNotification = 0L
            fun publishWorkerProgress(force: Boolean = false) {
                val now = SystemClock.elapsedRealtime()
                if (!force && now - lastProgressPublished < 1_000L) return
                lastProgressPublished = now
                val rows = progressByAttempt.values.sortedWith(compareBy<ResearchWorkerProgress> { it.slot ?: Int.MAX_VALUE }
                    .thenBy { it.attemptId })
                mutableResearch.value = research.value.copy(workerProgress = rows, workerStatusAtMs = now,
                    liveElapsedMs = initial.elapsedMs + now - startedAt, preflighting = rows.onlyCheckingRoute())
            }
            val telemetryTicker = launch {
                while (isActive) {
                    delay(1_000L)
                    if (progressByAttempt.isNotEmpty()) publishWorkerProgress(force = true)
                }
            }
            val pendingRetries = mutableSetOf<String>()
            fun requireWorkerResources() {
                val resources = workerResources(this@TestService)
                val needed = if (policy.fixed) policy.requested else 1
                if (resources.hardLimit < needed) throw NativeWorkerUnavailable(resources.reason ?: "WORKER_HARD_LIMIT")
            }
            val sharedProbeBudget = Semaphore(initial.plan.profile?.parallelism?.coerceIn(1, 16) ?: ResearchProfile.quick.parallelism)
            // One reserved control lane per admitted slot; control evidence must not
            // wait behind target-resource probes from other workers.
            val controlProbeBudget = Semaphore(8)
            val diagnostics = DiagnosticRuntime.get(this@TestService)
            var diagnosticId: String? = null
            var memoryEpoch: String? = initial.memoryEpoch
            var epochRead: Deferred<Result<String>>? = null
            var epochUnavailableLogged = false
            var projection: MemoryProjectionSession? = null
            var projectionBusyLogged = false
            var discarded = false
            val diagnosticContext = UUID.randomUUID().toString()
            val measurementOrigin = ResearchMeasurementOrigin(BuildConfig.VERSION_CODE,
                BuildConfig.BENCHMARK_SOURCE_COMMIT, diagnosticContext)
            var externalControl: Result<ResearchExternalControl?> = Result.success(null)
            var configured = initial
            var standardEndpoint: ResearchControlEndpoint? = null
            val resourceIds = initial.plan.resources.associate { it.url to UUID.randomUUID().toString() }
            suspend fun recordDiagnostic(kind: DiagnosticKind, category: DiagnosticCategory, details: DiagnosticDetails) {
                val id = diagnosticId ?: return
                withContext(Dispatchers.IO + NonCancellable) {
                    runCatching { diagnostics.append(id, category, kind, details.copy(runId = initial.id, contextId = diagnosticContext)) }
                        .onFailure { Log.w(TAG, "Research diagnostic checkpoint unavailable", it) }
                }
            }
            suspend fun bindMemoryEpoch(checkpoint: ResearchReport): ResearchReport {
                if (configured.controlMode != ResearchControlMode.STRICT) return checkpoint
                if (memoryEpoch == null && initial.measurements.isEmpty() && checkpoint.measurements.isEmpty()) {
                    val read = epochRead
                    if (read?.isCompleted == true) {
                        memoryEpoch = read.await().getOrNull()
                        epochRead = null
                    }
                }
                if (memoryEpoch == null && checkpoint.measurements.isNotEmpty() && !epochUnavailableLogged) {
                    epochUnavailableLogged = true
                    epochRead = null
                    Log.w(TAG, "MEMORY_EPOCH_UNBOUND_JOURNAL_ONLY")
                }
                return checkpoint.copy(memoryEpoch = memoryEpoch)
            }
            fun offerProjection(checkpoint: ResearchReport) {
                val epoch = checkpoint.memoryEpoch ?: return
                if (checkpoint.controlMode != ResearchControlMode.STRICT || checkpoint.measurements.isEmpty()) return
                if (projection == null) {
                    projection = MemoryProjectionSession.start(ResearchMemoryLanes.projection, checkpoint.id, epoch,
                        record = { row, report, index -> memory.record(row, report, index, epoch) },
                        compare = { report, design -> memory.recordComparison(report, design, epoch) },
                        onUnavailable = { reason -> Log.w(TAG, reason) })
                    if (projection == null && !projectionBusyLogged) {
                        projectionBusyLogged = true
                        Log.w(TAG, "MEMORY_PROJECTION_BUSY_JOURNAL_RETAINED")
                    }
                }
                projection?.offer(checkpoint)
            }
            val stopWatcher = launch {
                research.first { it.stopping }
                owner.cancel()
            }
            val runner = ResearchRunner(
                now = SystemClock::elapsedRealtime,
                pauseRequested = { research.value.pausing },
                runRouteControl = true,
                currentMeasurementOrigin = measurementOrigin,
                controlProbesPerBatch = {
                    if (configured.controlMode == ResearchControlMode.STRICT) 2 else ResearchControlEndpoint.MAX_PROBES_PER_BATCH
                },
                recommendInShadow = { report, baseline, profile ->
                    val epoch = memoryEpoch
                    if (configured.controlMode != ResearchControlMode.STRICT) {
                        MemoryShadow(KnowledgeLevel.L0, ShadowReason.NO_CONFIRMED_ROUTE)
                    } else if (epoch == null) null else {
                        ResearchMemoryLanes.read.tryStart {
                            memory.shadow(report.copy(memoryEpoch = epoch), baseline, profile, System.currentTimeMillis())
                        }?.await()?.getOrThrow()
                    }
                },
                onShadowUnavailable = { reason -> Log.w(TAG, reason) },
                recoverTransport = { fault ->
                    withContext(Dispatchers.Main.immediate) {
                        if (!stoppedCleanly) throw ResearchBatchFault(fault.copy(stage = ResearchPathStage.CLEANUP,
                            reason = "WORKER_STOP_UNVERIFIED", retryable = false, isolatedConnectTimeout = false,
                            isolatedStandardControl = false, isolatedLocalControl = false))
                        recoveringWorkers++
                        mutableResearch.value = research.value.copy(recovering = true)
                        localControlAt = null
                        try {
                            recordDiagnostic(DiagnosticKind.RECOVERY, DiagnosticCategory.ENGINE,
                                DiagnosticDetails(stage = fault.stage.name, decision = "FRESH_WORKER_AFTER_BACKOFF",
                                    reason = fault.reason, completed = fault.completed, invalid = fault.invalid, planned = fault.planned))
                            delay(600)
                            if (!stoppedCleanly) throw ResearchBatchFault(fault.copy(stage = ResearchPathStage.CLEANUP,
                                reason = "WORKER_STOP_UNVERIFIED", retryable = false, isolatedConnectTimeout = false,
                                isolatedStandardControl = false, isolatedLocalControl = false))
                            if (researchNetwork(this@TestService)?.matches(initial.plan) != true) throw NetworkChanged()
                        } finally {
                            recoveringWorkers--
                            mutableResearch.value = research.value.copy(recovering = recoveringWorkers > 0)
                        }
                    }
                },
                save = { checkpoint ->
                    withContext(Dispatchers.Main.immediate) {
                        val bound = bindMemoryEpoch(checkpoint)
                        if (!store.write(bound)) throw CheckpointDiscarded()
                        mutableResearch.value = research.value.copy(report = bound, manualProgress = null)
                        offerProjection(bound)
                        val tick = SystemClock.elapsedRealtime()
                        if (!destroyed && (checkpoint.outcome != null || tick - lastResearchNotification >= 1_000L)) {
                            lastResearchNotification = tick
                            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, notification())
                        }
                    }
                },
                measure = { candidate, profile, phase, generation, resources ->
                    withContext(Dispatchers.Main.immediate) {
                        val task = "$generation:${phase.name}:${candidate.args.original}"
                        val retry = pendingRetries.remove(task)
                        val candidateId = UUID.nameUUIDFromBytes((diagnosticContext + task).toByteArray()).toString()
                        val attemptId = UUID.randomUUID().toString()
                        var workerId: String? = null
                        val planned = resources.size * profile.repeats
                        var pid: Int? = null
                        var cleanupFailed = false
                        var observed = 0
                        var workerSlot: Int? = null
                        fun updateProgress(stage: ResearchWorkerStage, force: Boolean = false) {
                            val previous = progressByAttempt[attemptId]
                            val now = SystemClock.elapsedRealtime()
                            progressByAttempt[attemptId] = ResearchWorkerProgress(attemptId, workerSlot, phase, stage,
                                observed, planned, previous?.takeIf { it.stage == stage }?.stageStartedMs ?: now)
                            publishWorkerProgress(force)
                        }
                        val observedProbes = mutableListOf<ResearchProbe>()
                        fun probeEvidence(): Pair<List<DiagnosticProbe>, Int> {
                            val indexed = observedProbes.withIndex()
                            val selected = if (observedProbes.size <= 24) indexed.toList()
                                else indexed.sortedByDescending {
                                    when (it.value.failure) {
                                        ProbeFailure.SOCKS, ProbeFailure.IO -> 2
                                        else -> if (it.value.success) 0 else 1
                                    }
                                }.take(24).sortedBy { it.index }
                            return selected.map { (index, probe) ->
                                DiagnosticProbe("$attemptId-${probe.plannedOrdinal ?: index + 1}", probe.pathStage?.name,
                                    probe.socksReplyCode, probe.elapsedMs, probe.statusCode,
                                    probe.failure?.name ?: if (probe.success) "SUCCESS" else "UNKNOWN",
                                    resourceId = resourceIds[probe.url], plannedOrdinal = probe.plannedOrdinal,
                                    completionOrdinal = index + 1, repeatOrdinal = probe.repeatOrdinal,
                                    deadlineMs = probe.deadlineMs, transportDetail = probe.transportDetail)
                            } to (observedProbes.size - selected.size)
                        }
                        var terminalStage = ResearchPathStage.WORKER_START
                        val preflight = admission.count > 1 ||
                            (localControlAt?.let { SystemClock.elapsedRealtime() - it >= 120_000L } ?: true)
                        var details = DiagnosticDetails(candidateId = candidateId, attemptId = attemptId,
                            phase = phase.name, planned = planned, retry = if (retry) 1 else 0,
                            researchMode = if (initial.isManual) "MANUAL" else if (initial.plan.improve) "IMPROVE" else "CREATE",
                            candidateRole = if (phase == ResearchPhase.CONTROL) {
                                if (candidate.args.original.isBlank()) "DIRECT_REFERENCE" else "ORIGINAL_STRATEGY"
                            } else "CANDIDATE",
                            profileRepeats = profile.repeats, profileParallelism = profile.parallelism,
                            profileTimeoutSeconds = profile.timeoutSeconds)
                        mutableResearch.value = research.value.copy(phase = phase, candidate = candidate.args.original,
                            generation = generation, manualProgress = null)
                        updateProgress(ResearchWorkerStage.STARTING)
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
                            }, onSlot = { slot ->
                                workerSlot = slot
                                updateProgress(ResearchWorkerStage.STARTING)
                            }) { worker ->
                                workerSlot = worker.slotNumber
                                updateProgress(if (preflight) ResearchWorkerStage.LOCAL_CONTROL else ResearchWorkerStage.BEFORE)
                                try {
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
                                if (preflight) {
                                    terminalStage = ResearchPathStage.LISTENER_TCP
                                    val local = localSocksProbe(port)
                                    val localProbe = local.probe
                                    val passed = local.matched && localProbe.success
                                    val localStage = localProbe.pathStage ?: terminalStage
                                    // Record the failed probe itself, not just the subsequent generic terminal event.
                                    // Do not export the random path, URL, request bytes or endpoint address.
                                    val localReason = localProbe.transportDetail ?: localProbe.failure?.name ?: "LOCAL_PROBE_UNKNOWN"
                                    recordDiagnostic(DiagnosticKind.PREFLIGHT, DiagnosticCategory.NETWORK, details.copy(pid = pid,
                                        stage = localStage.name, planned = 1, completed = 1, valid = if (passed) 1 else 0,
                                        invalid = if (passed) 0 else 1, successful = if (passed) 1 else 0,
                                        decision = if (passed) "LOCAL_SOCKS_CONFIRMED" else "LOCAL_SOCKS_REJECTED",
                                        reason = if (local.matched) localReason else "LOCAL_ENDPOINT_NOT_MATCHED_$localReason",
                                        endpointRxBytes = local.endpointRxBytes, endpointTxBytes = local.endpointTxBytes,
                                        stageCounts = mapOf(localStage.name to 1),
                                        replyCodes = localProbe.socksReplyCode?.let { mapOf(it to 1) },
                                        httpCodes = localProbe.statusCode?.let { mapOf(it to 1) },
                                        probes = listOf(DiagnosticProbe("$attemptId-local", localStage.name,
                                            localProbe.socksReplyCode, localProbe.elapsedMs, localProbe.statusCode,
                                            if (local.matched) "ENDPOINT_MATCHED" else "ENDPOINT_NOT_MATCHED",
                                            deadlineMs = localProbe.deadlineMs, transportDetail = localReason))))
                                    if (!passed) {
                                        // Only this candidate/worker attempt has failed. No target samples are
                                        // admitted. The scheduler retries once after verified native cleanup.
                                        throw ResearchBatchFault(ResearchTransportIssue(localStage,
                                            "LOCAL_CONTROL_FAILED", 1, 1, 1, retryable = true, isolatedLocalControl = true))
                                    }
                                    localControlAt = SystemClock.elapsedRealtime()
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
                                            probe.socksReplyCode, probe.elapsedMs, probe.statusCode, reason, deadlineMs = probe.deadlineMs))))
                                }
                                fun controlFault(label: String, probe: ResearchProbe? = null): ResearchBatchFault {
                                    val suffix = probe?.let { "_" + (it.transportDetail ?: it.failure?.name ?: "CONTROL_UNKNOWN") }.orEmpty()
                                    return ResearchBatchFault(ResearchTransportIssue(probe?.pathStage ?: ResearchPathStage.CONTEXT,
                                        label + suffix, observed, observed, planned, retryable = false))
                                }
                                suspend fun witness(boundary: String): ResearchControlWitness {
                                    if (researchNetwork(this@TestService)?.matches(plan) != true) throw NetworkChanged()
                                    val (proof, probe) = controlProbeBudget.withPermit {
                                        checkNotNull(contract).witness(boundary, workerTask, measurementOrigin, plan.networkHandle,
                                            appliedHash, deadlineMs, client, SystemClock::elapsedRealtime)
                                    }
                                    val label = "EXTERNAL_CONTROL_$boundary"
                                    controlDiagnostic(label, probe, proof != null)
                                    return proof ?: throw controlFault(label, probe)
                                }
                                suspend fun standardBoundary(endpoint: ResearchControlEndpoint, boundary: String):
                                        Pair<ResearchStandardObservation, ResearchStandardObservation> {
                                    val manager = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
                                    val network = manager.activeNetwork?.takeIf { it.networkHandle == plan.networkHandle }
                                        ?: throw NetworkChanged()
                                    return readStandardBoundary(endpoint, boundary, observed, planned, SystemClock::elapsedRealtime, { direct ->
                                        if (researchNetwork(this@TestService)?.matches(plan) != true) throw NetworkChanged()
                                        controlProbeBudget.withPermit {
                                            endpoint.measure(client, minOf(deadlineMs, 4000),
                                                if (direct) network.researchDirectConnection() else null)
                                        }
                                    }, ::controlDiagnostic)
                                }
                                val (probes, receipt) = measureUntilWorkerExit(
                                    awaitExitSignal = applied::awaitExitSignal,
                                    exitFault = {
                                        ResearchBatchFault(ResearchTransportIssue(ResearchPathStage.WORKER_START,
                                            "WORKER_EXITED_DURING_MEASUREMENT", observed, observed, planned, retryable = true))
                                    },
                                ) {
                                    updateProgress(ResearchWorkerStage.BEFORE)
                                    val signedBefore = if (contract != null) witness("BEFORE") else null
                                    val standardBefore = if (contract == null) {
                                        readStandardOpening(standardEndpoint) { standardBoundary(it, "BEFORE") }
                                            .also { standardEndpoint = it.endpoint }
                                    } else null
                                    val batchStarted = SystemClock.elapsedRealtime()
                                    updateProgress(ResearchWorkerStage.MEASURING)
                                    val partial = mutableListOf<ResearchProbe>()
                                    terminalStage = ResearchPathStage.DESTINATION_HTTP
                                    val samples = client.measure(resources, profile,
                                        sharedPermits = sharedProbeBudget.takeIf { admission.count > 1 }) { probe ->
                                        observed++
                                        observedProbes.add(probe)
                                        updateProgress(ResearchWorkerStage.MEASURING)
                                        if (researchNetwork(this@TestService)?.matches(plan) != true) throw NetworkChanged()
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
                                    updateProgress(ResearchWorkerStage.AFTER)
                                    terminalStage = ResearchPathStage.CONTEXT
                                    val receipt = ResearchRouteReceipt(workerTask, measurementOrigin, plan.networkHandle,
                                        UUID.randomUUID().toString(), appliedHash)
                                    val evidenced = if (contract != null) {
                                        val after = witness("AFTER")
                                        receipt.copy(control = ResearchControlTrail(contract.fingerprint, contract.response.bytes,
                                            contract.response.sha256, batchStarted, batchFinished, checkNotNull(signedBefore), after))
                                    } else {
                                        val (endpoint, directBefore, workerBefore) = checkNotNull(standardBefore)
                                        val (directAfter, workerAfter) = standardBoundary(endpoint, "AFTER")
                                        receipt.copy(standard = ResearchStandardControlTrail(endpoint.contractSha256,
                                            batchStarted, batchFinished, directBefore, workerBefore, directAfter, workerAfter))
                                    }
                                    if (evidenced.controlScope() == null) {
                                        // An aged boundary cannot qualify the batch. One whole-attempt retry is
                                        // safe, but a second failure still stops; never widen evidence age.
                                        val aged = evidenced.standard?.boundaryTimingValid() == false
                                        if (aged) throw ResearchBatchFault(ResearchTransportIssue(ResearchPathStage.CONTEXT,
                                            "STANDARD_CONTROL_CONTEXT_INVALID", observed, observed, planned, retryable = true))
                                        throw controlFault(if (contract == null) "STANDARD_CONTROL_CONTEXT_INVALID" else "EXTERNAL_CONTROL_ROUTE_DRIFT")
                                    }
                                    samples to evidenced
                                }
                                if (researchNetwork(this@TestService)?.matches(plan) != true) throw NetworkChanged()
                                val measurement = ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                                    probes, engine, applied.processId, expectedResources = resources,
                                    scoringVersion = ADAPTIVE_SCORING_VERSION, workerTask = workerTask, origin = measurementOrigin,
                                    routeReceipt = receipt, observedAtMs = System.currentTimeMillis())
                                measurement.batchTransportIssue(configured, resources)?.let { throw ResearchBatchFault(it) }
                                val evidence = measurement.evidenceOutcomes(configured)
                                if (EvidenceOutcome.INVALID in evidence || evidence.isEmpty()) {
                                    val reason = if (measurement.routeEvidence(configured) == null) "EXTERNAL_ROUTE_UNATTESTED"
                                        else "SERIES_EVIDENCE_INCOMPLETE"
                                    throw ResearchBatchFault(ResearchTransportIssue(ResearchPathStage.CONTEXT, reason,
                                        probes.size, probes.size, planned, retryable = false,
                                        stageCounts = probes.groupingBy { it.pathStage?.name ?: "UNKNOWN" }.eachCount(),
                                        replyCodes = probes.mapNotNull(ResearchProbe::socksReplyCode).groupingBy { it }.eachCount()))
                                }
                                val (records, omitted) = probeEvidence()
                                recordDiagnostic(DiagnosticKind.BATCH, DiagnosticCategory.ENGINE, details.copy(pid = pid,
                                    completed = probes.size, successful = evidence.count { it == EvidenceOutcome.VALID_SUCCESS },
                                    invalid = 0, valid = probes.size,
                                    decision = if (mode == ResearchControlMode.STRICT) "BATCH_ACCEPTED" else "STANDARD_BATCH_ACCEPTED",
                                    stageCounts = probes.groupingBy { it.pathStage?.name ?: "UNKNOWN" }.eachCount(),
                                    replyCodes = probes.mapNotNull(ResearchProbe::socksReplyCode).groupingBy { it }.eachCount(),
                                    httpCodes = probes.mapNotNull(ResearchProbe::statusCode).groupingBy { it }.eachCount(),
                                    probes = records, omittedProbeRecords = omitted))
                                measurement
                                } finally {
                                    updateProgress(ResearchWorkerStage.CLEANUP)
                                }
                            }
                        } catch (fault: ResearchBatchFault) {
                            cleanupFailed = fault.suppressed.any { it is NativeWorkerUnavailable && it.code == "WORKER_CLEANUP_UNVERIFIED" }
                            if (cleanupFailed) stoppedCleanly = false
                            val contextLost = fault.issue.localBatchFailure && researchNetwork(this@TestService)?.matches(plan) != true
                            val stats = when {
                                cleanupFailed -> fault.issue.copy(stage = ResearchPathStage.CLEANUP,
                                    reason = "WORKER_CLEANUP_UNVERIFIED", retryable = false, isolatedConnectTimeout = false,
                                    isolatedStandardControl = false, isolatedLocalControl = false)
                                contextLost -> fault.issue.copy(stage = ResearchPathStage.CONTEXT,
                                    reason = "NETWORK_CHANGED", retryable = false, isolatedConnectTimeout = false,
                                    isolatedStandardControl = false, isolatedLocalControl = false)
                                else -> fault.issue
                            }
                            if (stats.retryable && !retry) pendingRetries.add(task)
                            latestIssue = stats
                            val (records, omitted) = probeEvidence()
                            recordDiagnostic(DiagnosticKind.TERMINAL, DiagnosticCategory.ENGINE, details.copy(pid = pid,
                                stage = stats.stage.name, reason = stats.reason, planned = stats.planned, completed = stats.completed,
                                invalid = stats.completed, stageCounts = stats.stageCounts, replyCodes = stats.replyCodes,
                                httpCodes = observedProbes.mapNotNull(ResearchProbe::statusCode).groupingBy { it }.eachCount(),
                                probes = records, omittedProbeRecords = omitted,
                                decision = when {
                                    stats.retryable && !retry -> "STOP_WORKER_BEFORE_RETRY"
                                    stats.localBatchFailure -> "BATCH_EXCLUDED_AFTER_RETRY"
                                    else -> "STOP_RESEARCH"
                                }))
                            if (cleanupFailed) throw ResearchBatchFault(stats).also { it.addSuppressed(fault) }
                            if (contextLost) throw NetworkChanged()
                            throw fault
                        } catch (error: Exception) {
                            cleanupFailed = (error is NativeWorkerUnavailable && error.code == "WORKER_CLEANUP_UNVERIFIED") ||
                                error.suppressed.any { it is NativeWorkerUnavailable && it.code == "WORKER_CLEANUP_UNVERIFIED" }
                            if (cleanupFailed) stoppedCleanly = false
                            val reason = when (error) {
                                is NetworkChanged -> "NETWORK_CHANGED"
                                is CancellationException -> "CANCELLED"
                                else -> if (terminalStage == ResearchPathStage.WORKER_START) "WORKER_START_FAILED" else "WORKER_OR_PROBE_FAILED"
                            }
                            if (error !is CancellationException && error !is NetworkChanged) latestIssue =
                                ResearchTransportIssue(terminalStage, reason, observed, 0, planned, false)
                            val (records, omitted) = probeEvidence()
                            recordDiagnostic(DiagnosticKind.TERMINAL,
                                if (error is CancellationException || error is NetworkChanged) DiagnosticCategory.ENGINE else DiagnosticCategory.EXCEPTION,
                                details.copy(pid = pid, stage = terminalStage.name, reason = reason, completed = observed,
                                    invalid = observed, probes = records, omittedProbeRecords = omitted, exceptionType = error.javaClass.simpleName,
                                    exceptionData = "MESSAGE_WITHHELD_PRIVACY", decision = "STOP_RESEARCH",
                                    causes = error.diagnosticCauses().takeUnless { error is CancellationException || error is NetworkChanged }))
                            throw error
                        } finally {
                            workerId?.let(activeWorkers::remove)
                            recordDiagnostic(DiagnosticKind.CLEANUP, DiagnosticCategory.ENGINE, details.copy(pid = pid,
                                stage = ResearchPathStage.CLEANUP.name, workerStopped = !cleanupFailed))
                            progressByAttempt.remove(attemptId)
                            mutableResearch.value = research.value.copy(workerPid = activeWorkers.values.firstOrNull(),
                                recovering = recoveringWorkers > 0)
                            publishWorkerProgress(force = progressByAttempt.isEmpty())
                        }
                    }
                },
            )
            var outcome = ResearchOutcome.STOPPED
            var issue: String? = null
            try {
                ensureActive()
                // Acquire and publish the journal ID even if cancellation arrives while its file is being written.
                diagnosticId = withContext(NonCancellable) {
                    withContext(Dispatchers.IO) {
                        runCatching { diagnostics.begin(DiagnosticOrigin.RESEARCH, initial.id, DiagnosticLevel.RESEARCH).sessionId }
                            .onFailure { Log.w(TAG, "Research session journal unavailable", it) }.getOrNull()
                    }
                }
                ensureActive()
                val (mode, contract) = withContext(Dispatchers.IO) {
                    val settings = ResearchExternalControlSettings(this@TestService)
                    val selected = initial.controlMode ?: if (initial.measurements.any { it.routeReceipt?.control != null }) {
                        ResearchControlMode.STRICT
                    } else settings.mode()
                    selected to if (selected == ResearchControlMode.STRICT) runCatching { settings.load() }
                        else Result.success(null)
                }
                externalControl = contract
                configured = initial.copy(controlMode = mode)
                val certified = withContext(Dispatchers.IO) {
                    WorkerIsolationStore(this@TestService).availableLevels().lastOrNull()
                }
                admission = policy.admission(productionWorkerLimits(this@TestService, certified ?: 0))
                mutableResearch.value = research.value.copy(admittedWorkers = admission.count, workerAdmissionReason = admission.blocker ?: admission.notice)
                if (!admission.allowed) throw NativeWorkerUnavailable(admission.blocker.orEmpty())
                // Standard measurements are never eligible for Memory. Do not even open its database.
                // Strict runs can bind a fresh epoch only before accepting their first measurement.
                if (mode == ResearchControlMode.STRICT && initial.memoryEpoch == null && initial.measurements.isEmpty()) {
                    epochRead = ResearchMemoryLanes.read.tryStart { memory.epoch() }
                }
                val checkpoint = bindMemoryEpoch(configured.copy(outcome = null, issue = null))
                if (!store.write(checkpoint)) throw CheckpointDiscarded()
                offerProjection(checkpoint)
                outcome = NativeWorkerPool.use(this@TestService, admission.count, onState = { ready, busy ->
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
                    // Only the scheduler's Android callbacks return to Main; generation,
                    // evaluation and ranking have a serial background owner.
                    withContext(Dispatchers.Default.limitedParallelism(1)) {
                        runner.run(checkpoint, screeningWorkers = admission.count, currentScreeningLimit = {
                            requireWorkerResources()
                            if (policy.fixed) admission.count else ResearchWorkerPolicy.certificationLevels
                                .lastOrNull { level -> level <= minOf(admission.count, workerRuntimeLimit(this@TestService)) } ?: 0
                        }).outcome ?: ResearchOutcome.INFRASTRUCTURE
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
                issue = exception.message?.take(240) ?: exception.javaClass.simpleName
                val code = (exception as? NativeWorkerUnavailable)?.code
                if (code != null) {
                    if (code == "WORKER_CLEANUP_UNVERIFIED" ||
                        exception.suppressed.any { it is NativeWorkerUnavailable && it.code == "WORKER_CLEANUP_UNVERIFIED" }) stoppedCleanly = false
                    latestIssue = ResearchTransportIssue(ResearchPathStage.WORKER_START, code, 0, 0,
                        policy.requested, retryable = false)
                }
            } finally {
                stopWatcher.cancel()
                telemetryTicker.cancel()
                withContext(NonCancellable) {
                    stoppedCleanly = stoppedCleanly && NativeWorkerPool.cleanupConfirmed
                    val checkpoint = runner.current ?: configured
                    val report = checkpoint.copy(outcome = outcome,
                        memoryEpoch = memoryEpoch ?: checkpoint.memoryEpoch,
                        manualPending = checkpoint.manualPending.takeIf { initial.isManual },
                        elapsedMs = initial.elapsedMs + SystemClock.elapsedRealtime() - startedAt,
                        issue = issue, lastTransportIssue = latestIssue ?: checkpoint.lastTransportIssue,
                        lastWorkerStopConfirmed = stoppedCleanly)
                    val persisted = if (discarded) false else try {
                        store.write(report).also { written -> if (!written) discarded = true }
                    } catch (error: Exception) {
                        Log.e(TAG, "Checkpoint save failed", error)
                        false
                    }
                    if (persisted) offerProjection(report)
                    projection?.finish()
                    recordDiagnostic(DiagnosticKind.CHECKPOINT, DiagnosticCategory.ENGINE,
                        DiagnosticDetails(decision = outcome.name, checkpointSaved = persisted, workerStopped = stoppedCleanly,
                            completed = report.probesUsed))
                    diagnosticId?.let { id ->
                        withContext(Dispatchers.IO) { runCatching { diagnostics.close(id, outcome.name, endResearchRunning = false) } }
                    }
                    testJob = null
                    @Suppress("DEPRECATION")
                    stopForeground(true)
                    stopSelfResult(lastStartId)
                    mutableResearch.value = ResearchStatus(report = report.takeUnless { discarded },
                        resetting = research.value.resetting, stopConfirmed = stoppedCleanly,
                        admittedWorkers = admission.count, workerAdmissionReason = latestIssue?.reason ?: admission.blocker ?: admission.notice)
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

    private fun notification(): Notification {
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
