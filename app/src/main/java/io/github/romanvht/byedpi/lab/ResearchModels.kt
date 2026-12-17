package io.github.romanvht.byedpi.lab

import io.github.romanvht.byedpi.BuildConfig
import io.github.romanvht.byedpi.benchmark.assessContentCalibration
import io.github.romanvht.byedpi.diagnostics.DiagnosticLocalControl

internal const val RESEARCH_CORE_VERSION = "ba53229"

internal enum class ResearchPhase { CONTROL, SCREENING, VALIDATION, COMPARISON, MANUAL }
internal enum class ResearchOutcome { TARGET, MANUAL_COMPLETE, TIME, BUDGET, RESPONSE_BUDGET, EXHAUSTED, STOPPED, PAUSED, NETWORK_CHANGED, INFRASTRUCTURE, INTERRUPTED, MANUAL_PARTIAL }
internal enum class ResearchPathStage { UNKNOWN, WORKER_START, LISTENER_TCP, SOCKS_GREETING, SOCKS_CONNECT, DESTINATION_TLS, DESTINATION_HTTP, CLEANUP, CONTEXT }

internal data class ResearchTransportIssue(
    val stage: ResearchPathStage,
    val reason: String,
    val completed: Int,
    val invalid: Int,
    val planned: Int,
    val retryable: Boolean,
    val stageCounts: Map<String, Int> = emptyMap(),
    val replyCodes: Map<Int, Int> = emptyMap(),
    val isolatedConnectTimeout: Boolean = false,
    val isolatedStandardControl: Boolean = false,
    val isolatedLocalPreflight: Boolean = false,
    val isolatedAdaptiveSocksTimeout: Boolean = false,
    val isolatedRequestShapeRejected: Boolean = false,
) {
    val technicalMessage get() =
        if (reason == "SOCKS_BATCH") "Isolated worker SOCKS protocol failures: $invalid/$completed probes" else reason
    val workerExited get() = stage == ResearchPathStage.WORKER_START && reason == "WORKER_EXITED_DURING_MEASUREMENT"
    val screeningShapeRejected get() = isolatedRequestShapeRejected && !retryable &&
        stage == ResearchPathStage.DESTINATION_HTTP && reason == "LOCAL_CONTROL_SHAPE_REJECTED"
    val localBatchFailure get() = retryable && (isolatedConnectTimeout || isolatedStandardControl || isolatedLocalPreflight ||
        isolatedAdaptiveSocksTimeout || workerExited)
}
internal class ResearchBatchFault(
    val issue: ResearchTransportIssue,
    /** Sanitized diagnostic metadata for this exact failure; never affects retry or admission. */
    val diagnosticLocalControl: DiagnosticLocalControl? = null,
    val diagnosticStandardControl: io.github.romanvht.byedpi.diagnostics.DiagnosticStandardControl? = null,
) : IllegalStateException(issue.technicalMessage) {
    fun withIssue(replacement: ResearchTransportIssue): ResearchBatchFault {
        val same = replacement.reason == issue.reason && replacement.stage == issue.stage
        return ResearchBatchFault(replacement, diagnosticLocalControl.takeIf { same },
            diagnosticStandardControl.takeIf { same }).also { it.addSuppressed(this) }
    }

    fun withStandardControl(evidence: io.github.romanvht.byedpi.diagnostics.DiagnosticStandardControl) =
        ResearchBatchFault(issue, diagnosticLocalControl, diagnosticStandardControl ?: evidence)
            .also { it.addSuppressed(this) }
}

internal fun transportIssue(probes: List<ResearchProbe>, planned: Int): ResearchTransportIssue? {
    val failed = probes.filter { it.failure == ProbeFailure.SOCKS }
    if (failed.isEmpty() && probes.size == planned && planned > 0) return null
    if (failed.isEmpty()) return ResearchTransportIssue(ResearchPathStage.UNKNOWN, "INCOMPLETE_BATCH",
        probes.size, 0, planned, false)
    val stages = failed.groupingBy { it.pathStage ?: ResearchPathStage.UNKNOWN }.eachCount()
    val replies = probes.mapNotNull(ResearchProbe::socksReplyCode).groupingBy { it }.eachCount()
    return ResearchTransportIssue(stages.maxByOrNull { it.value }?.key ?: ResearchPathStage.UNKNOWN, "SOCKS_BATCH",
        probes.size, failed.size, planned, probes.size == planned && failed.size < planned,
        stages.mapKeys { it.key.name }, replies)
}

internal fun requireIsolatedProbeBatch(probes: List<ResearchProbe>, manual: Boolean) {
    val fault = transportIssue(probes, probes.size) ?: return
    if (manual && fault.retryable) return
    throw ResearchBatchFault(fault)
}

internal enum class ProbeFailure { SOCKS, CONNECT, DNS, TLS, CERTIFICATE, TIMEOUT, HTTP_STATUS, RESPONSE, IO }

internal data class ResearchResource(val url: String, val category: String)

internal data class ResearchProfile(
    val name: String,
    val delaySeconds: Int,
    val repeats: Int,
    val parallelism: Int,
    val timeoutSeconds: Int,
    val sni: String = "google.com",
) {
    companion object {
        val quick = ResearchProfile("quick", 1, 1, 12, 3)
        val balanced = ResearchProfile("balanced", 1, 3, 8, 5)
        val precise = ResearchProfile("precise", 2, 5, 4, 10)
        val exploratory = ResearchProfile("exploratory", 3, 10, 2, 15)
        val builtIns = listOf(quick, balanced, precise, exploratory)
    }
}

internal fun localizedResearchPercent(percent: Double): String = java.text.NumberFormat.getPercentInstance().apply {
    maximumFractionDigits = 1
}.format(percent / 100.0)

/** An absent object identifies pre-R4 plans and preserves their saved limits. */
internal data class ResearchStopRules(
    val stabilityTenths: Int?, val timeSeconds: Int?,
    val probeLimit: Int? = null, val generationLimit: Int? = null,
) {
    fun validExtraLimits(): Boolean = (probeLimit == null || probeLimit in 1..100_000_000) &&
        (generationLimit == null || generationLimit in 1..100_000)
}

internal data class ResearchWorkerPolicy(val fixed: Boolean, val requested: Int) {
    val validRequest: Boolean get() = requested in levels

    companion object {
        val levels = (1..8).toList()
        val certificationLevels = listOf(1, 2, 4, 8)
        // Owner policy: creation and improvement use eight requested slots.
        val laboratory = ResearchWorkerPolicy(fixed = true, requested = 8)

        fun fromPreference(value: Any?): ResearchWorkerPolicy {
            if (value == null) return ResearchWorkerPolicy(false, 1)
            val saved = value as? String ?: return ResearchWorkerPolicy(false, 0)
            val mode = saved.substringBefore('-')
            val count = if (mode == "auto" || mode == "manual") saved.substringAfter('-', "").toIntOrNull() else null
            return ResearchWorkerPolicy(mode == "manual", count ?: 0)
        }
    }
}

internal data class ResearchPlan(
    val improve: Boolean,
    val baseline: String,
    val seed: Long,
    val resources: List<ResearchResource>,
    val listNames: List<String>,
    val profile: ResearchProfile?, // null selects staged profiles.
    val targetPercent: Int,
    val durationSeconds: Int,
    val maxProbes: Int,
    val networkLabel: String,
    val networkHandle: Long,
    val templates: List<String>,
    val hostLists: Map<String, List<String>>,
    val sni: String,
    val expert: ResearchExpert? = null,
    val context: ResearchContext? = null,
    val manualCommands: List<String>? = null,
    val priorCommands: List<String>? = null,
    val stopRules: ResearchStopRules? = null,
    val workerPolicy: ResearchWorkerPolicy? = null,
    // Frozen search policy only; HTTP evidence and historical V5 scores are unchanged.
    val searchSignalVersion: Int? = null,
    val contentCalibrationRevision: Int? = null,
    val contentSearchRevision: Int? = null,
) {
    val targetStability: Double? get() =
        if (stopRules == null) targetPercent.toDouble() else stopRules.stabilityTenths?.div(10.0)
    val timeLimitSeconds: Int? get() = if (stopRules == null) durationSeconds else stopRules.timeSeconds

    /** Frozen research identity, never the active connection at save time. */
    fun operatorFolderName(): String? {
        val profile = context?.networkProfileName?.trim()
        if (!profile.isNullOrEmpty() && profile.length <= 64 && profile.none(Char::isISOControl)) return profile
        val code = context?.carrierCode?.takeIf { it.matches(Regex("[0-9]{5,6}")) }
        return code?.let { "PLMN $it" }
    }

    // Execution policy, not a rewrite of the historical frozen plan.
    // The manual tester and benchmark policy remain independent.
    val executionWorkerPolicy: ResearchWorkerPolicy get() =
        if (manualCommands == null) ResearchWorkerPolicy.laboratory
        else workerPolicy ?: ResearchWorkerPolicy(false, 1)
}

internal data class ResearchContext(
    val targetPackage: String?,
    val networkProfileId: String?,
    val networkProfileName: String?,
    val carrierCode: String?,
    val selectedListIds: List<String>,
    val youtubeCatalogVersion: Int? = null,
)

internal data class ResearchProbe(
    val url: String,
    val category: String,
    val elapsedMs: Long,
    val success: Boolean,
    val statusCode: Int? = null,
    val failure: ProbeFailure? = null,
    val bytes: Int = 0,
    val pathStage: ResearchPathStage? = null,
    val socksReplyCode: Int? = null,
    val plannedOrdinal: Int? = null,
    val repeatOrdinal: Int? = null,
    val deadlineMs: Int? = null,
    val transportDetail: String? = null,
    val executionTiming: ResearchSocketTiming? = null,
    val contentObservation: ResearchContentObservation? = null,
)

internal data class ResearchWorkerTask(val runId: String, val taskId: String, val attemptId: String, val workerInstanceId: String)

internal data class ResearchMeasurementOrigin(val buildCode: Int, val commit: String, val contextId: String)

/** Binds batch observations to their worker, network and applied strategy. */
internal data class ResearchRouteReceipt(
    val task: ResearchWorkerTask,
    val origin: ResearchMeasurementOrigin,
    val networkHandle: Long,
    val evidenceId: String,
    val appliedStrategySha256: String,
    val control: ResearchControlTrail? = null,
    val standard: ResearchStandardControlTrail? = null,
    val screening: ResearchScreeningControlTrail? = null,
)

internal data class ResearchMeasurement(
    val command: String,
    val parent: String?,
    val generation: Int,
    val phase: ResearchPhase,
    val profile: ResearchProfile,
    val probes: List<ResearchProbe>,
    val engine: String,
    val activePid: Int,
    val expectedResources: List<ResearchResource>? = null,
    val scoringVersion: Int? = null,
    val workerTask: ResearchWorkerTask? = null,
    val origin: ResearchMeasurementOrigin? = null,
    val routeReceipt: ResearchRouteReceipt? = null,
    val pair: ResearchPairMember? = null,
    val observedAtMs: Long? = null,
) {
    val successes: Int get() = probes.count { it.success }
    val total: Int get() = probes.size
    val score: Double get() = if (total == 0) 0.0 else successes * 100.0 / total
    // Each category must meet the selected contractual target in both independent validations.
    fun meets(goal: Int): Boolean = scoredProbes().groupBy { it.category }.values.let { groups ->
        groups.isNotEmpty() && groups.all { group ->
            group.count { it.success } * 100L >= goal.toLong() * group.size
        }
    }
    val completeResourceStability: Double? get() = assessment().stability

    fun meetsTarget(plan: ResearchPlan): Boolean {
        if (plan.contentSearchRevision != null) return false
        val expected = expectedResources ?: plan.resources
        val weakest = assessment(expected = expected).weakestCategoryStability ?: return false
        if (plan.stopRules == null) return meets(plan.targetPercent)
        val threshold = plan.stopRules.stabilityTenths ?: return false
        return weakest * 10 >= threshold
    }

    val medianMs: Long? get() = assessment().latencyP50Ms
}

internal data class ResearchReport(
    val id: String,
    val createdAt: Long,
    val plan: ResearchPlan,
    val measurements: List<ResearchMeasurement> = emptyList(),
    val elapsedMs: Long = 0,
    val outcome: ResearchOutcome? = null,
    val issue: String? = null,
    val engineVersion: String = RESEARCH_CORE_VERSION,
    val algorithmVersion: Int = CURRENT_ALGORITHM,
    val reservedProbes: Int = 0,
    val reservedHttpBytes: Long = 0,
    val updatedAt: Long? = null,
    val manualPending: ResearchMeasurement? = null,
    val lastTransportIssue: ResearchTransportIssue? = null,
    val lastWorkerStopConfirmed: Boolean? = null,
    val memoryEpoch: String? = null,
    val memoryShadow: MemoryShadow? = null,
    val informationGainShadow: InformationGainAdvice? = null,
    val controlMode: ResearchControlMode? = null,
    // Historical rows preceding the first adaptive segment must not be enrolled retroactively.
    val adaptiveFromSequence: Int? = null,
    val pairedFutilityShadow: PairedFutilityAdvice? = null,
) {
    fun assessment(measurement: ResearchMeasurement): ResearchAssessment {
        val expected = measurement.expectedResources ?: if (
            measurement.phase == ResearchPhase.SCREENING && algorithmVersion in STRATIFIED_ALGORITHM until FULL_COVERAGE_ALGORITHM && plan.stopRules != null
        ) {
            screeningResources(plan.resources, plan.seed, measurement.generation)
        } else plan.resources
        val coreOnly = measurement.screeningCoreEvidence(this) != null
        val scoped = if (measurement.origin != null && measurement.routeEvidence(this) == null && !coreOnly)
            measurement.copy(routeReceipt = null) else measurement
        val result = scoped.assessment(plan.expert ?: ResearchExpert(), expected, allowUnresolvedOptionalScreening = coreOnly)
        if (plan.contentCalibrationRevision == null && plan.contentSearchRevision == null) return result
        return result.copy(contentCalibration = assessContentCalibration(plan, scoped, result.validity))
    }

    fun ranking(measurement: ResearchMeasurement): Double {
        val result = assessment(measurement)
        if (result.validity != MeasurementValidity.VALID) return Double.NEGATIVE_INFINITY
        if (plan.contentSearchRevision != null) return result.contentCalibration?.rating ?: Double.NEGATIVE_INFINITY
        return if (algorithmVersion < MULTIFACTOR_ALGORITHM) measurement.score
        else if (measurement.phase == ResearchPhase.SCREENING) screeningSearchPriority(plan, result)
            ?: Double.NEGATIVE_INFINITY
        else result.networkRating ?: Double.NEGATIVE_INFINITY
    }

    fun improves(result: ResearchMeasurement, baseline: ResearchMeasurement): Boolean {
        if (result.origin != null || baseline.origin != null) return false
        val resultScore = assessment(result).networkRating ?: return false
        val baselineScore = assessment(baseline).networkRating ?: return false
        if (result.profile != baseline.profile || result.generation != baseline.generation ||
            result.scoringVersion != baseline.scoringVersion ||
            (result.expectedResources ?: plan.resources) != (baseline.expectedResources ?: plan.resources) ||
            resultScore - baselineScore < 0.5
        ) return false
        val originals = baseline.scoredProbes().groupBy { ResearchResource(it.url, it.category) }
        val candidates = result.scoredProbes().groupBy { ResearchResource(it.url, it.category) }
        return originals.keys == candidates.keys && originals.all { (resource, before) ->
            val after = candidates.getValue(resource)
            after.size == before.size && after.count(ResearchProbe::success) >= before.count(ResearchProbe::success)
        }
    }

    private fun passingPair(attempts: List<ResearchMeasurement>): Boolean {
        if (attempts.size < 2) return false
        val pair = attempts.takeLast(2)
        if (pair.map { it.scoringVersion }.distinct().size != 1 ||
            pair.map { it.expectedResources ?: plan.resources }.distinct().size != 1 ||
            pair.map { it.origin }.distinct().size != 1) return false
        val identities = pair.mapNotNull(ResearchMeasurement::workerTask)
        if (identities.any { it.runId != id } || identities.map { it.attemptId }.distinct().size != identities.size) return false
        if (pair.any { it.origin != null } && !matchesControlPair(pair)) return false
        if (!plan.improve || algorithmVersion < CONFIRMED_IMPROVEMENT_ALGORITHM) return true
        val entry = attempts.last()
        val baseline = measurements.lastOrNull {
            it.phase == ResearchPhase.COMPARISON && it.command == plan.baseline && it.generation == entry.generation &&
                it.profile == entry.profile && assessment(it).validity == MeasurementValidity.VALID
        } ?: return false
        return attempts.takeLast(2).all { improves(it, baseline) }
    }

    val comparisonProfile: ResearchProfile get() = plan.profile ?: ResearchProfile.precise

    val isManual: Boolean get() = plan.manualCommands != null

    /** One comparable screening cohort, scoped to the latest usable observation. */
    fun preliminaryCandidates(limit: Int, excluded: Set<String> = emptySet()): List<ResearchMeasurement> {
        require(limit in 0..10)
        if (limit == 0) return emptyList()
        val latest = measurements.lastOrNull { it.phase == ResearchPhase.SCREENING && ranking(it).isFinite() }
            ?: return emptyList()
        val scope = latest.rankingReceipt(this)?.controlScope()
        val resources = latest.expectedResources ?: plan.resources
        return measurements.asSequence().filter {
            it.phase == ResearchPhase.SCREENING && it.origin == latest.origin && it.profile == latest.profile &&
                it.scoringVersion == latest.scoringVersion && (it.expectedResources ?: plan.resources) == resources &&
                it.rankingReceipt(this)?.controlScope() == scope
        }.map { it to ranking(it) }.filter { (_, score) -> score.isFinite() }
            .sortedWith(compareByDescending<Pair<ResearchMeasurement, Double>> { it.second }
                .thenBy { it.first.medianMs ?: Long.MAX_VALUE }.thenBy { it.first.command })
            .map { it.first to it.first.presentationStrategyKey() }.filter { (_, key) -> key !in excluded }
            .distinctBy { (_, key) -> key }.take(limit).map { (measurement, _) -> measurement }.toList()
    }

    val confirmed: List<ResearchMeasurement> get() {
        // Pilot data are diagnostics, never confirmed service strategies.
        if (plan.contentSearchRevision != null) return emptyList()
        val paired = if (plan.improve) measurements.filter { it.pair?.isValid() == true }
            .groupBy { checkNotNull(it.pair).design }.mapNotNull { (design, rows) ->
                if (rows.size < design.plannedBlocks * 2) null else confirmedPairedCandidate(design, rows)
            } else emptyList()
        val previous = measurements
            .filter { it.pair == null && (!plan.improve || it.origin == null) && it.phase == ResearchPhase.VALIDATION &&
                (algorithmVersion < MULTIFACTOR_ALGORITHM || it.profile == comparisonProfile) &&
                assessment(it).validity == MeasurementValidity.VALID }
            .groupBy { listOf(it.command, it.generation, it.profile, it.scoringVersion) }.values.filter(::passingPair).map { attempts ->
                attempts.takeLast(2).minBy(::ranking)
            }
        val eligible = paired + previous
        // Never order historical v4 and v5 utility scores as if they were the same scale.
        val latestScoring = eligible.maxOfOrNull { it.scoringVersion ?: 0 }
        return eligible.filter { (it.scoringVersion ?: 0) == latestScoring }
            .map { it to ranking(it) }
            .sortedWith(compareByDescending<Pair<ResearchMeasurement, Double>> { it.second }
                .thenBy { it.first.medianMs ?: Long.MAX_VALUE })
            .map { it.first }.distinctBy { it.command }
    }

    fun pairedDecisions(): List<Pair<ResearchPairDesign, ResearchPairedDecision>> = measurements.filter { it.pair?.isValid() == true }
        .groupBy { checkNotNull(it.pair).design }.map { (design, rows) -> design to evaluatePairs(design, rows) }

    val probesUsed: Int get() = measurements.sumOf { it.total }
    val candidatesChecked: Int get() = measurements.filter { it.phase != ResearchPhase.CONTROL }
        .map { it.command }.distinct().size

    companion object {
        const val MULTIFACTOR_ALGORITHM = 4
        const val STRATIFIED_ALGORITHM = 5
        const val CONFIRMED_IMPROVEMENT_ALGORITHM = 7
        const val CREATION_POOL_ALGORITHM = 8
        const val FULL_COVERAGE_ALGORITHM = 9
        const val PROGRESSIVE_DEPTH_ALGORITHM = 10
        const val SCOPED_SCREENING_ALGORITHM = 11
        const val CURRENT_ALGORITHM = BuildConfig.NAE_ALGORITHM
    }
}

internal fun ResearchMeasurement.presentationStrategyKey(): String =
    runCatching { StrategyArguments.parse(command).key() }.getOrDefault(command)

/** Process-local monotonic clock. Only the accumulated elapsed time is persisted in the report. */
internal data class ResearchElapsedClock(
    val runId: String,
    val baseMs: Long,
    val startedAtMs: Long?,
) {
    fun elapsedAt(nowMs: Long): Long =
        baseMs.coerceAtLeast(0L) + (startedAtMs?.let { (nowMs - it).coerceAtLeast(0L) } ?: 0L)

    fun freeze(nowMs: Long): ResearchElapsedClock =
        copy(baseMs = elapsedAt(nowMs), startedAtMs = null)
}

internal data class ResearchStatus(
    val report: ResearchReport? = null,
    val running: Boolean = false,
    val stopping: Boolean = false,
    val phase: ResearchPhase? = null,
    val candidate: String? = null,
    val generation: Int = 0,
    val manualProgress: ResearchMeasurement? = null,
    val workerPid: Int? = null,
    val pausing: Boolean = false,
    val resetting: Boolean = false,
    val lastResetId: String? = null,
    val stopConfirmed: Boolean = true,
    val recovering: Boolean = false,
    val preflighting: Boolean = false,
    val restoredFromDisk: Boolean = false,
    val activeWorkers: Int = 0,
    val readyWorkers: Int = 0,
    val busyWorkers: Int = 0,
    val admittedWorkers: Int? = null,
    val workerAdmissionReason: String? = null,
    val liveProgress: ResearchLiveProgress? = null,
    val elapsedClock: ResearchElapsedClock? = null,
)

internal fun ResearchStatus.displayElapsedMs(nowMs: Long): Long {
    val current = report ?: return 0L
    return elapsedClock?.takeIf { it.runId == current.id }?.elapsedAt(nowMs)
        ?: current.elapsedMs.coerceAtLeast(0L)
}

/** Only fields consumed by creation/improvement screens. Raw worker events remain in the controller. */
internal fun ResearchStatus.laboratoryPresentation(): ResearchStatus = copy(
    candidate = null, manualProgress = null, workerPid = null,
    activeWorkers = 0, readyWorkers = 0, busyWorkers = 0, admittedWorkers = null,
    workerAdmissionReason = null,
)

internal val ResearchReport.canResume: Boolean get() = when (outcome) {
    ResearchOutcome.INFRASTRUCTURE -> lastTransportIssue?.stage?.let { it != ResearchPathStage.UNKNOWN } == true &&
        lastWorkerStopConfirmed == true
    null, ResearchOutcome.STOPPED, ResearchOutcome.PAUSED, ResearchOutcome.INTERRUPTED, ResearchOutcome.NETWORK_CHANGED -> true
    else -> false
}

/** Display an inactive mode without inventing global readiness or copying another mode's phase. */
internal fun ResearchStatus.forInactiveLaboratory(saved: ResearchReport?): ResearchStatus =
    ResearchStatus(report = saved?.takeUnless { it.id == lastResetId }, running = running,
        stopping = stopping, pausing = pausing, resetting = resetting, lastResetId = lastResetId,
        stopConfirmed = stopConfirmed, recovering = recovering, preflighting = preflighting)

/** Reject stale same-mode reset requests before the store advances its reset marker. */
internal fun ResearchStatus.canResetLaboratory(requested: ResearchReport): Boolean {
    if (requested.isManual || requested.id == lastResetId || resetting || running && report?.id != requested.id) return false
    val current = report
    return current == null || current.isManual || current.plan.improve != requested.plan.improve ||
        current.id == requested.id
}

/** A stopped laboratory may resume only its own recoverable, safely stopped report. */
internal fun ResearchStatus.canResumeLaboratory(improve: Boolean): Boolean =
    !running && !stopping && !resetting && !pausing && !recovering && !preflighting && stopConfirmed &&
        report?.let { it.id != lastResetId && !it.isManual && it.plan.improve == improve && it.canResume &&
            it.lastWorkerStopConfirmed != false } == true

/** Revalidate a durable checkpoint against the authoritative controller immediately before admission. */
internal fun ResearchStatus.canResumeSavedLaboratory(saved: ResearchReport): Boolean {
    if (!canResetLaboratory(saved)) return false
    val current = report?.takeIf { !it.isManual && it.plan.improve == saved.plan.improve }
    if (current != null && !canResumeLaboratory(saved.plan.improve)) return false
    return forInactiveLaboratory(saved).canResumeLaboratory(saved.plan.improve)
}

internal fun ResearchReport.isExpired(now: Long, retentionDays: Int): Boolean =
    retentionDays > 0 && !canResume && now - (updatedAt ?: createdAt) >= retentionDays * 86_400_000L

internal fun ResearchReport.afterProcessRestart(): ResearchReport =
    if (outcome == null) copy(outcome = ResearchOutcome.INTERRUPTED) else this
