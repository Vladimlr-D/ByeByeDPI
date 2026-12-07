package io.github.romanvht.byedpi.lab

internal enum class ResearchPhase { CONTROL, SCREENING, VALIDATION, COMPARISON, MANUAL }
internal enum class ResearchOutcome { TARGET, MANUAL_COMPLETE, TIME, BUDGET, RESPONSE_BUDGET, EXHAUSTED, STOPPED, PAUSED, NETWORK_CHANGED, INFRASTRUCTURE, INTERRUPTED }
internal fun requireIsolatedProbeBatch(probes: List<ResearchProbe>, manual: Boolean) {
    val socksFailures = probes.count { it.failure == ProbeFailure.SOCKS }
    check(probes.isNotEmpty() && if (manual) socksFailures < probes.size else socksFailures == 0) {
        "Isolated worker SOCKS protocol failures: $socksFailures/${probes.size} probes"
    }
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
internal data class ResearchStopRules(val stabilityTenths: Int?, val timeSeconds: Int?)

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
) {
    val targetStability: Double? get() =
        if (stopRules == null) targetPercent.toDouble() else stopRules.stabilityTenths?.div(10.0)
    val timeLimitSeconds: Int? get() = if (stopRules == null) durationSeconds else stopRules.timeSeconds
}

internal data class ResearchContext(
    val targetPackage: String?,
    val networkProfileId: String?,
    val networkProfileName: String?,
    val carrierCode: String?,
    val selectedListIds: List<String>,
)

internal data class ResearchProbe(
    val url: String,
    val category: String,
    val elapsedMs: Long,
    val success: Boolean,
    val statusCode: Int? = null,
    val failure: ProbeFailure? = null,
    val bytes: Int = 0,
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
) {
    val successes: Int get() = probes.count { it.success }
    val total: Int get() = probes.size
    val score: Double get() = if (total == 0) 0.0 else successes * 100.0 / total
    // Each category must meet the selected contractual target in both independent validations.
    fun meets(goal: Int): Boolean = total > 0 && probes.groupBy { it.category }.values.all { group ->
        group.count { it.success } * 100L >= goal.toLong() * group.size
    }
    val completeResourceStability: Double? get() {
        val series = probes.groupBy { it.category to it.url }.values
        if (series.isEmpty() || series.any { it.size != profile.repeats }) return null
        return series.count { it.all(ResearchProbe::success) } * 100.0 / series.size
    }

    fun meetsTarget(plan: ResearchPlan): Boolean {
        if (plan.stopRules == null) return meets(plan.targetPercent)
        val target = plan.stopRules.stabilityTenths ?: return false
        return probes.isNotEmpty() && probes.groupBy { it.category }.values.all { category ->
            val series = category.groupBy { it.url }.values
            val stable = series.count { it.size == profile.repeats && it.all(ResearchProbe::success) }
            stable * 1000L >= target.toLong() * series.size
        }
    }

    val medianMs: Long? get() = probes.filter { it.success }.map { it.elapsedMs }.sorted()
        .let { durations -> durations.getOrNull((durations.size - 1) / 2) }
}

internal data class ResearchReport(
    val id: String,
    val createdAt: Long,
    val plan: ResearchPlan,
    val measurements: List<ResearchMeasurement> = emptyList(),
    val elapsedMs: Long = 0,
    val outcome: ResearchOutcome? = null,
    val issue: String? = null,
    val engineVersion: String = "ba53229",
    val algorithmVersion: Int = CURRENT_ALGORITHM,
    val reservedProbes: Int = 0,
    val reservedHttpBytes: Long = 0,
    val updatedAt: Long? = null,
    val manualPending: ResearchMeasurement? = null,
) {
    fun ranking(measurement: ResearchMeasurement): Double =
        if (algorithmVersion < MULTIFACTOR_ALGORITHM) measurement.score
        else measurement.assessment(plan.expert ?: ResearchExpert()).networkRating
            ?: measurement.weakestCategoryReachability() ?: 0.0

    val comparisonProfile: ResearchProfile get() = plan.profile ?: ResearchProfile.precise

    val isManual: Boolean get() = plan.manualCommands != null

    val confirmed: List<ResearchMeasurement> get() = measurements
        .filter { it.phase == ResearchPhase.VALIDATION &&
            (algorithmVersion < MULTIFACTOR_ALGORITHM || it.profile == comparisonProfile) }
        .groupBy { Triple(it.command, it.generation, it.profile) }.values.filter { it.size >= 2 }.map { attempts ->
            attempts.takeLast(2).minBy(::ranking)
        }.sortedWith(compareByDescending<ResearchMeasurement>(::ranking).thenBy { it.medianMs ?: Long.MAX_VALUE })
        .distinctBy { it.command }

    val probesUsed: Int get() = measurements.sumOf { it.total }
    val candidatesChecked: Int get() = measurements.filter { it.phase != ResearchPhase.CONTROL }
        .map { it.command }.distinct().size

    companion object {
        const val MULTIFACTOR_ALGORITHM = 4
        const val STRATIFIED_ALGORITHM = 5
        const val CURRENT_ALGORITHM = STRATIFIED_ALGORITHM
    }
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
)

internal val ResearchReport.canResume: Boolean get() = when (outcome) {
    null, ResearchOutcome.STOPPED, ResearchOutcome.PAUSED, ResearchOutcome.INTERRUPTED, ResearchOutcome.NETWORK_CHANGED -> true
    else -> false
}

internal fun ResearchReport.isExpired(now: Long, retentionDays: Int): Boolean =
    retentionDays > 0 && !canResume && now - (updatedAt ?: createdAt) >= retentionDays * 86_400_000L

internal fun ResearchReport.afterProcessRestart(): ResearchReport =
    if (outcome == null) copy(outcome = ResearchOutcome.INTERRUPTED) else this
