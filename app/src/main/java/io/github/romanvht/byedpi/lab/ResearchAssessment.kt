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

internal data class ResearchAssessment(
    val resourceCount: Int,
    val reachedResources: Int,
    val repeatedResources: Int,
    val consistentlyReached: Int,
    val latencyP50Ms: Long?,
    val latencyP95Ms: Long?,
    val inspectedHttpBytes: Long,
    val networkRating: Double?,
) {
    val availability: Double? get() =
        if (resourceCount == 0) null else reachedResources * 100.0 / resourceCount

    val repeatability: Double? get() =
        if (repeatedResources == 0) null else consistentlyReached * 100.0 / repeatedResources
}

internal fun ResearchMeasurement.assessment(policy: ResearchExpert = ResearchExpert()): ResearchAssessment {
    val resources = probes.groupBy { it.category to it.url }.values
    val repeated = resources.filter { it.size > 1 }
    val completeRepeats = repeated.size == resources.size && repeated.isNotEmpty()
    val reached = resources.count { attempts -> attempts.any(ResearchProbe::success) }
    val consistentlyReached = repeated.count { attempts -> attempts.all(ResearchProbe::success) }
    val durations = probes.filter(ResearchProbe::success).map(ResearchProbe::elapsedMs).sorted()
    fun percentile(percent: Int) = durations.getOrNull((durations.size * percent + 99) / 100 - 1)
    val p50 = percentile(50)
    val p95 = percentile(95)
    val rating = if (completeRepeats && p50 != null) {
        val lowestCategory = resources.groupBy { it.first().category }.values.minOf { group ->
            group.count { attempts -> attempts.all(ResearchProbe::success) } * 100.0 / group.size
        }
        val latency = 100.0 * (1.0 - p50.toDouble() / (profile.timeoutSeconds * 1000L)).coerceIn(0.0, 1.0)
        val availability = reached * 100.0 / resources.size
        val repeatability = consistentlyReached * 100.0 / repeated.size
        val weighted = (availability * policy.availabilityWeight + repeatability * policy.repeatabilityWeight +
            latency * policy.latencyWeight) / 100.0
        minOf(lowestCategory, weighted)
    } else null
    return ResearchAssessment(resources.size, reached, repeated.size, consistentlyReached,
        p50, p95, probes.sumOf { it.bytes.toLong() }, rating)
}

internal fun ResearchMeasurement.weakestCategoryReachability(): Double? =
    probes.groupBy(ResearchProbe::category).values.minOfOrNull { attempts ->
        attempts.count(ResearchProbe::success) * 100.0 / attempts.size
    }
