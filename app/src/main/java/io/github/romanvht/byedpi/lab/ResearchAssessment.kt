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
) {
    fun isValid(): Boolean =
        availabilityWeight in 1..100 && repeatabilityWeight in 1..100 && latencyWeight in 0..100 &&
            availabilityWeight + repeatabilityWeight + latencyWeight == 100 &&
            (generationSize == null || generationSize in 3..24) && parentCount in 1..8 &&
            finalistCount in 1..5 && fixedFlags.all { it in StrategyArguments.MUTABLE_POSITIONS } &&
            (responseBudgetKiB == null || responseBudgetKiB in 16..100_000)

    companion object {
        // This is a bound on application HTTP bytes inspected, including headers.
        // IP/TCP/TLS, SOCKS and other traffic are outside this accounting.
        const val MAX_HTTP_BYTES_PER_PROBE = 8192
    }
}

internal const val ADAPTIVE_SCORING_VERSION = 2

internal enum class MeasurementValidity { VALID, EMPTY, INCOMPLETE, INFRASTRUCTURE }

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
    val resources = probes.groupBy { ResearchResource(it.url, it.category) }
    val expectedSet = expected?.toSet()
    val validity = when {
        probes.isEmpty() -> MeasurementValidity.EMPTY
        probes.any { it.failure == ProbeFailure.SOCKS || it.failure == ProbeFailure.IO ||
            it.elapsedMs < 0 || it.success && it.failure != null } -> MeasurementValidity.INFRASTRUCTURE
        profile.repeats < 1 || resources.values.any { it.size != profile.repeats } ||
            expectedSet != null && (resources.keys != expectedSet || expectedSet.size != expected.size) ->
            MeasurementValidity.INCOMPLETE
        else -> MeasurementValidity.VALID
    }
    val durations = probes.filter(ResearchProbe::success).map(ResearchProbe::elapsedMs).sorted()
    val receivedBytes = probes.sumOf { it.bytes.toLong() }
    if (validity != MeasurementValidity.VALID) {
        return ResearchAssessment(validity, resources.size, 0, 0, durations.size, probes.size,
            null, null, receivedBytes, null, null)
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
    return ResearchAssessment(validity, resources.size, reached, stable, durations.size, probes.size,
        p50, p95, receivedBytes, minOf(weakest, weighted), weakest)
}

internal fun ResearchMeasurement.weakestCategoryReachability(): Double? =
    probes.groupBy(ResearchProbe::category).values.minOfOrNull { attempts ->
        attempts.count(ResearchProbe::success) * 100.0 / attempts.size
    }
