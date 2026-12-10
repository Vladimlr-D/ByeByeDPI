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

internal const val ADAPTIVE_SCORING_VERSION = 4

internal fun ResearchMeasurement.scoredProbes(): List<ResearchProbe> = if ((scoringVersion ?: 0) >= 3) {
    probes.filterNot { it.category.isOptionalResearchCategory() }
} else probes

internal enum class MeasurementValidity { VALID, EMPTY, INCOMPLETE, INFRASTRUCTURE }
internal enum class EvidenceOutcome { VALID_SUCCESS, VALID_FAILURE, INVALID }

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
        receipt.controlScope()?.let { scope -> report.controlMode == null || report.controlMode == scope.mode } == true
}

internal fun ResearchMeasurement.routeEvidence(report: ResearchReport): ResearchRouteReceipt? =
    boundRouteReceipt(report)?.takeIf { probes.all { it.plannedOrdinal != null && it.socksReplyCode != null } }

/** Localizes a rejected attempt. Its samples remain unavailable to scoring and learning. */
internal fun ResearchMeasurement.batchTransportIssue(report: ResearchReport, resources: List<ResearchResource>): ResearchTransportIssue? {
    val issue = transportIssue(probes, resources.size * profile.repeats) ?: return null
    val repliesTimedOut = issue.stage == ResearchPathStage.SOCKS_CONNECT && probes.all { probe ->
        when (probe.failure) {
            ProbeFailure.SOCKS -> !probe.success && probe.pathStage == ResearchPathStage.SOCKS_CONNECT && probe.socksReplyCode == null &&
                probe.transportDetail in setOf("PROBE_DEADLINE", "SOCKET_TIMEOUT")
            ProbeFailure.IO -> false
            else -> probe.socksReplyCode?.let { it in 0..8 } == true && (!probe.success || probe.failure == null)
        } && probe.elapsedMs >= 0 && probe.plannedOrdinal != null
    }
    // A fully timed-out target series can still be isolated when both boundary
    // controls passed through the same worker, the context is bound and every
    // planned probe is accounted for. It remains invalid for scoring.
    val knownAttempt = probes.size == issue.planned && issue.planned > 0 &&
        profile.repeats > 0 && resources.toSet().size == resources.size &&
        repliesTimedOut && boundRouteReceipt(report) != null &&
        hasCompleteTrialIdentity(probes.groupBy { ResearchResource(it.url, it.category) }.values, resources)
    return issue.copy(retryable = issue.retryable || knownAttempt, isolatedConnectTimeout = knownAttempt)
}

internal fun ResearchMeasurement.attestedExternalRoute(report: ResearchReport): ResearchRouteReceipt? =
    routeEvidence(report)?.takeIf { it.controlScope()?.mode == ResearchControlMode.STRICT }

internal fun ResearchReport.matchesControlPair(rows: List<ResearchMeasurement>): Boolean {
    if (rows.size < 2) return false
    val proofs = rows.map { it.routeEvidence(this) ?: return false }
    val scopes = proofs.map { it.controlScope() }
    val evidence = proofs.flatMap(ResearchRouteReceipt::controlIds)
    return scopes.distinct().size == 1 && proofs.map { it.task.attemptId }.distinct().size == rows.size &&
        proofs.map { it.task.workerInstanceId }.distinct().size == rows.size &&
        evidence.distinct().size == evidence.size
}

internal fun ResearchMeasurement.evidenceOutcomes(report: ResearchReport): List<EvidenceOutcome> {
    val valid = routeEvidence(report) != null && report.assessment(this).validity == MeasurementValidity.VALID
    return probes.map {
        when {
            !valid -> EvidenceOutcome.INVALID
            it.success -> EvidenceOutcome.VALID_SUCCESS
            else -> EvidenceOutcome.VALID_FAILURE
        }
    }
}

/**
 * HTTP status-line observations are transport diagnostics, not functional successes.
 * In particular, V4 stops at the status line for an unexpected status. Do not claim
 * a verified payload or an application operation from these observations.
 */
internal enum class EndpointObservationKind { HTTP_STATUS, NO_HTTP_STATUS, INVALID }

/** Raw observation only. The caller must enforce the batch/context Evidence Gate. */
internal fun ResearchProbe.endpointObservationKind(): EndpointObservationKind = when {
    elapsedMs < 0 || success && failure != null ||
        failure in setOf(ProbeFailure.SOCKS, ProbeFailure.IO) ||
        pathStage in setOf(ResearchPathStage.UNKNOWN, ResearchPathStage.CONTEXT, ResearchPathStage.WORKER_START,
            ResearchPathStage.LISTENER_TCP, ResearchPathStage.SOCKS_GREETING, ResearchPathStage.CLEANUP) ||
        pathStage == null -> EndpointObservationKind.INVALID
    pathStage == ResearchPathStage.DESTINATION_HTTP &&
        socksReplyCode == 0 && statusCode?.let { it in 200..599 } == true &&
        failure != ProbeFailure.CERTIFICATE -> EndpointObservationKind.HTTP_STATUS
    else -> EndpointObservationKind.NO_HTTP_STATUS
}

internal data class EndpointRoleObservations(
    val role: String,
    val resources: Int,
    val httpStatusesObserved: Int,
    val totalProbes: Int,
)

/** Roles describe intended endpoint family, never a successful app operation.
 * Independent of editable list ID, and deliberately does not alter V4 scoring. */
internal fun ResearchResource.observedEndpointRole(): String {
    val host = runCatching { java.net.URI(url).host?.lowercase(java.util.Locale.ROOT) }.getOrNull()
    return when {
        host == "googlevideo.com" || host?.endsWith(".googlevideo.com") == true -> "video-endpoint"
        host in setOf("i.ytimg.com", "i9.ytimg.com", "yt3.ggpht.com", "yt4.ggpht.com", "yt3.googleusercontent.com") -> "image-endpoint"
        host in setOf("youtubei.googleapis.com", "jnn-pa.googleapis.com", "signaler-pa.youtube.com",
            "youtube.com", "www.youtube.com", "m.youtube.com", "youtu.be") -> "core-endpoint"
        host in setOf("returnyoutubedislikeapi.com", "sponsor.ajay.app", "dearrow-thumb.ajay.app") -> "extension-endpoint"
        else -> "other-endpoint"
    }
}

internal data class EndpointObservations(
    val totalProbes: Int,
    val httpStatusesObserved: Int,
    val outsideRequestContract: Int,
    val withoutHttpStatus: Int,
    val httpStatusCounts: Map<Int, Int>,
    val httpStatusLatencyP50Ms: Long?,
    val resourceCount: Int,
    val resourcesWithAnyStatus: Int,
    val resourcesWithAllStatuses: Int,
    val roles: List<EndpointRoleObservations>,
) {
    val responseRate: Double get() = httpStatusesObserved * 100.0 / totalProbes
    val resourceAvailability: Double get() = resourcesWithAnyStatus * 100.0 / resourceCount
    val resourceRepeatability: Double get() = resourcesWithAllStatuses * 100.0 / resourceCount
}

internal fun endpointObservations(probes: List<ResearchProbe>): EndpointObservations? {
    if (probes.isEmpty() || probes.any { it.endpointObservationKind() == EndpointObservationKind.INVALID }) return null
    fun observed(probe: ResearchProbe) = probe.endpointObservationKind() == EndpointObservationKind.HTTP_STATUS
    val responded = probes.filter(::observed)
    val durations = responded.map { it.elapsedMs }.sorted()
    val resources = probes.groupBy { ResearchResource(it.url, it.category) }
    val roles = resources.entries.groupBy { it.key.observedEndpointRole() }.toSortedMap().map { (role, entries) ->
        EndpointRoleObservations(role, entries.size, entries.sumOf { entry -> entry.value.count(::observed) },
            entries.sumOf { it.value.size })
    }
    return EndpointObservations(probes.size, responded.size,
        responded.count { it.failure == ProbeFailure.HTTP_STATUS &&
            it.transportDetail == "HTTP_STATUS_OUTSIDE_CONTRACT" },
        probes.size - responded.size, responded.mapNotNull { it.statusCode }.groupingBy { it }.eachCount().toSortedMap(),
        durations.getOrNull((durations.size + 1) / 2 - 1), resources.size,
        resources.values.count { it.any(::observed) }, resources.values.count { it.all(::observed) }, roles)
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
    val endpointObservations: EndpointObservations? = null,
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
): ResearchAssessment {
    val allResources = probes.groupBy { ResearchResource(it.url, it.category) }
    val core = scoredProbes()
    val resources = core.groupBy { ResearchResource(it.url, it.category) }
    val expectedSet = expected?.toSet()
    val validity = when {
        origin != null && routeReceipt == null ||
            probes.any { it.failure == ProbeFailure.SOCKS || it.failure == ProbeFailure.IO ||
            it.elapsedMs < 0 || it.success && it.failure != null } -> MeasurementValidity.INFRASTRUCTURE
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
    return ResearchAssessment(validity, resources.size, reached, stable, durations.size, core.size,
        p50, p95, receivedBytes, minOf(weakest, weighted), weakest, optionalServiceProbes = optionalCount,
        successfulOptionalServiceProbes = optionalSuccess, endpointObservations = endpointObservations(probes))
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
