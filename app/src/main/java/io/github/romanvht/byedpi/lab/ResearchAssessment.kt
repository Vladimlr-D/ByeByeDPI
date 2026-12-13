package io.github.romanvht.byedpi.lab

internal data class ResearchExpert(
    val availabilityWeight: Int = 45,
    val repeatabilityWeight: Int = 40,
    val latencyWeight: Int = 15,
    val generationSize: Int? = null,
    val parentCount: Int = 3,
    val finalistCount: Int = 2,
    val fixedFlags: String = "",
    val responseBudgetKiB: Int? = null,
    val confirmationBlocks: Int? = null,
    val pairedMarginBasisPoints: Int? = null,
) {
    fun isValid(): Boolean =
        availabilityWeight in 1..100 && repeatabilityWeight in 1..100 && latencyWeight in 0..100 &&
            availabilityWeight + repeatabilityWeight + latencyWeight == 100 &&
            (generationSize == null || generationSize in 3..24) && parentCount in 1..8 &&
            finalistCount in 1..5 && fixedFlags.all { it in StrategyArguments.MUTABLE_POSITIONS } &&
            (responseBudgetKiB == null || responseBudgetKiB in 16..100_000) &&
            (confirmationBlocks == null || confirmationBlocks in 2..4096) &&
            (pairedMarginBasisPoints == null || pairedMarginBasisPoints in 1..9999)

    companion object {
        // This is a bound on application HTTP bytes inspected, including headers.
        // IP/TCP/TLS, SOCKS and other traffic are outside this accounting.
        const val MAX_HTTP_BYTES_PER_PROBE = 8192
    }
}

internal const val LEGACY_ADAPTIVE_SCORING_VERSION = 4
internal const val ADAPTIVE_SCORING_VERSION = 5
internal fun Int?.isSupportedAdaptiveScoring(): Boolean = this == LEGACY_ADAPTIVE_SCORING_VERSION || this == ADAPTIVE_SCORING_VERSION

internal fun ResearchMeasurement.scoredProbes(): List<ResearchProbe> = if ((scoringVersion ?: 0) >= 3) {
    probes.filterNot { it.category.isOptionalResearchCategory() }
} else probes

internal enum class MeasurementValidity { VALID, EMPTY, INCOMPLETE, INFRASTRUCTURE }
internal enum class EvidenceOutcome { VALID_SUCCESS, VALID_FAILURE, INVALID, PRELIMINARY }

internal fun ResearchMeasurement.appliedStrategyHash(): String = appliedStrategyHash(command, engine)

internal fun appliedStrategyHash(command: String, engine: String): String =
    knowledgeDigest("${command.length}:$command${engine.length}:$engine")

private fun ResearchMeasurement.boundRouteReceipt(report: ResearchReport): ResearchRouteReceipt? = routeReceipt?.takeIf { receipt ->
    val task: ResearchWorkerTask? = receipt.task
    val source: ResearchMeasurementOrigin? = receipt.origin
    val commit: String? = source?.commit
    task != null && source != null && origin == source && workerTask == task && task.runId == report.id &&
        receipt.appliedStrategySha256 == appliedStrategyHash() &&
        receipt.networkHandle == report.plan.networkHandle && receipt.networkHandle != 0L && activePid > 0 &&
        source.buildCode > 0 && commit?.matches(Regex("[a-f0-9]{7,40}")) == true &&
        listOf(source.contextId, receipt.evidenceId, task.taskId, task.attemptId, task.workerInstanceId).all(::isResearchUuid) &&
        (receipt.screening == null || receipt.screening.workerPid == activePid) &&
        receipt.controlScope()?.let { scope -> report.acceptsControlScope(scope, phase) } == true
}

internal fun ResearchMeasurement.routeEvidence(report: ResearchReport): ResearchRouteReceipt? =
    boundRouteReceipt(report)?.takeIf { probes.all {
        it.plannedOrdinal != null && it.socksReplyCode != null &&
            it.executionFault == null
    } }

private fun ResearchProbe.unresolvedOptionalConnect(): Boolean =
    category.isOptionalResearchCategory() && failure == ProbeFailure.SOCKS && !success &&
        statusCode == null && socksReplyCode == null && pathStage == ResearchPathStage.SOCKS_CONNECT &&
        transportDetail in setOf("PROBE_DEADLINE", "SOCKET_TIMEOUT")

/**
 * A separately scoped preliminary core observation, never a full route receipt.
 * Optional service CONNECT timeouts remain INVALID, not network failures or
 * successful probes. Every mandatory resource and every trial identity must be
 * present and technically valid. Only new algorithm runs opt into this scope.
 */
internal fun ResearchMeasurement.screeningCoreEvidence(report: ResearchReport): ResearchRouteReceipt? {
    if (report.algorithmVersion < ResearchReport.SCOPED_SCREENING_ALGORITHM ||
        report.controlMode != ResearchControlMode.ADAPTIVE || report.isManual ||
        phase != ResearchPhase.SCREENING || profile.repeats != 1 ||
        scoringVersion != ADAPTIVE_SCORING_VERSION) return null
    val resources = expectedResources ?: return null
    if (resources != report.plan.resources || resources.toSet().size != resources.size ||
        probes.size != resources.size || resources.none { !it.category.isOptionalResearchCategory() } ||
        probes.none { it.unresolvedOptionalConnect() }) return null
    val proof = boundRouteReceipt(report)?.takeIf { it.controlScope()?.mode == ResearchControlMode.ADAPTIVE }
        ?: return null
    if (!probes.all { probe ->
        probe.elapsedMs >= 0 && probe.plannedOrdinal != null &&
            probe.executionFault == null && (
            probe.unresolvedOptionalConnect() ||
                probe.failure !in setOf(ProbeFailure.SOCKS, ProbeFailure.IO) &&
                probe.socksReplyCode?.let { it in 0..8 } == true &&
                (!probe.success || probe.failure == null && probe.socksReplyCode == 0)
            )
        } || !hasCompleteTrialIdentity(probes.groupBy { ResearchResource(it.url, it.category) }.values, resources)) return null
    return proof
}

/** Ranking/ordinary search only. Never substitute this for full evidence in Memory or paired proof. */
internal fun ResearchMeasurement.rankingReceipt(report: ResearchReport): ResearchRouteReceipt? =
    routeEvidence(report) ?: screeningCoreEvidence(report)

internal fun ResearchMeasurement.acceptsEvidence(report: ResearchReport): Boolean {
    val outcomes = evidenceOutcomes(report)
    return outcomes.isNotEmpty() && (EvidenceOutcome.INVALID !in outcomes ||
        screeningCoreEvidence(report) != null && outcomes.any { it == EvidenceOutcome.PRELIMINARY })
}

/** Localizes a rejected attempt. Its samples remain unavailable to scoring and learning. */
internal fun ResearchMeasurement.batchTransportIssue(report: ResearchReport, resources: List<ResearchResource>): ResearchTransportIssue? {
    val executionFaults = probes.mapNotNull(ResearchProbe::executionFault)
    if (executionFaults.isNotEmpty()) return ResearchTransportIssue(ResearchPathStage.CONTEXT,
        executionFaults.first(), probes.size, probes.size, resources.size * profile.repeats,
        retryable = false)
    val issue = transportIssue(probes, resources.size * profile.repeats) ?: return null
    val repliesTimedOut = issue.stage == ResearchPathStage.SOCKS_CONNECT && probes.all { probe ->
        when (probe.failure) {
            ProbeFailure.SOCKS -> !probe.success && probe.pathStage == ResearchPathStage.SOCKS_CONNECT && probe.socksReplyCode == null &&
                probe.transportDetail in setOf("PROBE_DEADLINE", "SOCKET_TIMEOUT")
            ProbeFailure.IO -> false
            else -> probe.socksReplyCode?.let { it in 0..8 } == true && (!probe.success || probe.failure == null)
        } && probe.elapsedMs >= 0 && probe.plannedOrdinal != null
    }
    val knownAttempt = issue.retryable && profile.repeats > 0 && resources.toSet().size == resources.size &&
        repliesTimedOut && boundRouteReceipt(report)?.controlScope()?.let { it.mode != ResearchControlMode.ADAPTIVE } == true &&
        hasCompleteTrialIdentity(probes.groupBy { ResearchResource(it.url, it.category) }.values, resources)
    // Mixed timeout batches are rejected as full evidence. Scoped mandatory
    // screening eligibility is checked separately, before this fault is raised.
    // For adaptive screening,
    // a bound local preflight and unchanged network permit only a bounded fresh
    // attempt, just as a full comparison uses its independent standard controls.
    val adaptiveScope = boundRouteReceipt(report)?.controlScope()?.mode
    val timeoutScope = when (phase) {
        ResearchPhase.SCREENING -> adaptiveScope == ResearchControlMode.ADAPTIVE
        ResearchPhase.COMPARISON, ResearchPhase.VALIDATION -> adaptiveScope == ResearchControlMode.STANDARD
        else -> false
    }
    val adaptiveTimeout = report.controlMode == ResearchControlMode.ADAPTIVE &&
        !report.isManual && timeoutScope &&
        issue.retryable && profile.repeats > 0 && resources.toSet().size == resources.size &&
        probes.all { probe ->
            probe.elapsedMs >= 0 && probe.plannedOrdinal != null && when (probe.failure) {
                ProbeFailure.SOCKS -> !probe.success && probe.socksReplyCode == null &&
                    probe.pathStage in setOf(ResearchPathStage.SOCKS_GREETING, ResearchPathStage.SOCKS_CONNECT) &&
                    probe.transportDetail in setOf("PROBE_DEADLINE", "SOCKET_TIMEOUT")
                ProbeFailure.IO -> false
                else -> probe.socksReplyCode?.let { it in 0..8 } == true && (!probe.success || probe.failure == null)
            }
        } && hasCompleteTrialIdentity(probes.groupBy { ResearchResource(it.url, it.category) }.values, resources)
    return issue.copy(isolatedConnectTimeout = knownAttempt, isolatedAdaptiveSocksTimeout = adaptiveTimeout)
}

internal fun ResearchMeasurement.attestedExternalRoute(report: ResearchReport): ResearchRouteReceipt? =
    routeEvidence(report)?.takeIf { it.controlScope()?.mode == ResearchControlMode.STRICT }

internal fun ResearchReport.matchesControlPair(rows: List<ResearchMeasurement>): Boolean {
    if (rows.size < 2) return false
    val proofs = rows.map { it.routeEvidence(this) ?: return false }
    val scopes = proofs.map { it.controlScope() }
    val evidence = proofs.flatMap(ResearchRouteReceipt::controlIds)
    return scopes.none { it == null || it.mode == ResearchControlMode.ADAPTIVE } &&
        scopes.distinct().size == 1 && proofs.map { it.task.attemptId }.distinct().size == rows.size &&
        proofs.map { it.task.workerInstanceId }.distinct().size == rows.size &&
        evidence.distinct().size == evidence.size
}

internal fun ResearchMeasurement.evidenceOutcomes(report: ResearchReport): List<EvidenceOutcome> {
    val partial = screeningCoreEvidence(report)
    val proof = routeEvidence(report) ?: partial
    val valid = proof != null && report.assessment(this).validity == MeasurementValidity.VALID
    val screening = proof?.controlScope()?.mode == ResearchControlMode.ADAPTIVE
    return probes.map {
        when {
            !valid || partial != null && it.unresolvedOptionalConnect() -> EvidenceOutcome.INVALID
            screening -> EvidenceOutcome.PRELIMINARY
            it.success -> EvidenceOutcome.VALID_SUCCESS
            else -> EvidenceOutcome.VALID_FAILURE
        }
    }
}

internal data class ResearchAssessment(
    val validity: MeasurementValidity,
    val resourceCount: Int,
    val reachedResources: Int,
    val consistentlyReached: Int,
    val successfulProbes: Int,
    val totalProbes: Int,
    val latencyP50Ms: Long?,
    val latencyP95Ms: Long?,
    val inspectedHttpBytes: Long,
    val networkRating: Double?,
    val weakestCategoryStability: Double?,
    val latencyP95LowConfidence: Boolean = latencyP95Ms != null && successfulProbes < 20,
    val optionalServiceProbes: Int = 0,
    val successfulOptionalServiceProbes: Int = 0,
    val categoryScores: List<CategoryScoreV5> = emptyList(),
    val unresolvedOptionalProbes: Int = 0,
    val searchSignal: ResearchSearchSignal? = null,
    val contentCalibration: io.github.romanvht.byedpi.benchmark.ContentCalibrationAssessment? = null,
) {
    val availability: Double? get() =
        if (validity == MeasurementValidity.VALID) reachedResources * 100.0 / resourceCount else null

    val stability: Double? get() =
        if (validity == MeasurementValidity.VALID) consistentlyReached * 100.0 / resourceCount else null

    val successfulTrialRate: Double? get() =
        if (validity == MeasurementValidity.VALID) successfulProbes * 100.0 / totalProbes else null
}

/** Aggregate only complete resource series. Transport failure to the isolated listener is an invalid cycle. */
internal fun ResearchMeasurement.assessment(
    policy: ResearchExpert = ResearchExpert(),
    expected: List<ResearchResource>? = expectedResources,
    allowUnresolvedOptionalScreening: Boolean = false,
): ResearchAssessment {
    val allResources = probes.groupBy { ResearchResource(it.url, it.category) }
    val core = scoredProbes()
    val resources = core.groupBy { ResearchResource(it.url, it.category) }
    val expectedSet = expected?.toSet()
    val validity = when {
        origin != null && routeReceipt == null ||
            probes.any { probe ->
                !(allowUnresolvedOptionalScreening && probe.unresolvedOptionalConnect()) &&
                    (probe.failure == ProbeFailure.SOCKS || probe.failure == ProbeFailure.IO ||
                        probe.executionFault != null ||
                        probe.elapsedMs < 0 || probe.success && probe.failure != null)
            } -> MeasurementValidity.INFRASTRUCTURE
        probes.isEmpty() -> MeasurementValidity.EMPTY
        profile.repeats < 1 || allResources.values.any { it.size != profile.repeats } ||
            expectedSet != null && (allResources.keys != expectedSet || expectedSet.size != expected.size) ||
            !hasCompleteTrialIdentity(allResources.values, expected) ->
            MeasurementValidity.INCOMPLETE
        core.isEmpty() -> MeasurementValidity.EMPTY
        else -> MeasurementValidity.VALID
    }
    val durations = core.filter(ResearchProbe::success).map(ResearchProbe::elapsedMs).sorted()
    val receivedBytes = probes.sumOf { it.bytes.toLong() }
    val optionalCount = probes.size - core.size
    val optionalSuccess = probes.count(ResearchProbe::success) - durations.size
    if (validity != MeasurementValidity.VALID) {
        return ResearchAssessment(validity, resources.size, 0, 0, durations.size, core.size,
            null, null, receivedBytes, null, null, optionalServiceProbes = optionalCount,
            successfulOptionalServiceProbes = optionalSuccess)
    }

    val reached = resources.values.count { attempts -> attempts.any(ResearchProbe::success) }
    val stable = resources.values.count { attempts -> attempts.all(ResearchProbe::success) }
    fun percentile(percent: Int) = durations.getOrNull((durations.size * percent + 99) / 100 - 1)
    val p50 = percentile(50)
    val p95 = percentile(95)
    val weakest = resources.entries.groupBy { it.key.category }.values.minOf { group ->
        group.count { it.value.all(ResearchProbe::success) } * 100.0 / group.size
    }
    val latency = p50?.let { 100.0 * (1.0 - it.toDouble() / (profile.timeoutSeconds * 1000L)).coerceIn(0.0, 1.0) } ?: 0.0
    val availability = reached * 100.0 / resources.size
    val stability = stable * 100.0 / resources.size
    val weighted = (availability * policy.availabilityWeight + stability * policy.repeatabilityWeight +
        latency * policy.latencyWeight) / 100.0
    val categories = if (scoringVersion == ADAPTIVE_SCORING_VERSION) scoreCategoriesV5(resources, policy) else emptyList()
    val rating = if (categories.isNotEmpty()) ratingV5(categories) else minOf(weakest, weighted)
    return ResearchAssessment(validity, resources.size, reached, stable, durations.size, core.size,
        p50, p95, receivedBytes, rating, weakest, optionalServiceProbes = optionalCount,
        successfulOptionalServiceProbes = optionalSuccess, categoryScores = categories,
        unresolvedOptionalProbes = if (allowUnresolvedOptionalScreening) probes.count { it.unresolvedOptionalConnect() } else 0,
        searchSignal = measureSearchSignal(core, profile.timeoutSeconds * 1000L))
}

private fun ResearchMeasurement.hasCompleteTrialIdentity(series: Collection<List<ResearchProbe>>,
                                                         expected: List<ResearchResource>?): Boolean {
    // Historical measurements and fixture contracts predate per-probe identity.
    if (probes.none { it.plannedOrdinal != null || it.repeatOrdinal != null || it.deadlineMs != null }) return true
    val deadline = profile.timeoutSeconds * 1000L
    val slots = HashSet<Int>(probes.size)
    for (probe in probes) {
        val slot = probe.plannedOrdinal ?: return false
        if (slot !in 1..probes.size || !slots.add(slot) || probe.deadlineMs?.toLong() != deadline ||
            probe.success && probe.elapsedMs > deadline) return false
        if (expected != null) {
            val position = slot - 1
            if (expected.getOrNull(position / profile.repeats) != ResearchResource(probe.url, probe.category) ||
                probe.repeatOrdinal != position % profile.repeats + 1) return false
        }
    }
    return series.all { attempts ->
        val repeats = attempts.map { it.repeatOrdinal }.toSet()
        repeats.size == profile.repeats && repeats.all { it != null && it in 1..profile.repeats }
    }
}

internal fun ResearchMeasurement.weakestCategoryReachability(): Double? =
    scoredProbes().groupBy(ResearchProbe::category).values.minOfOrNull { attempts ->
        attempts.count(ResearchProbe::success) * 100.0 / attempts.size
    }
