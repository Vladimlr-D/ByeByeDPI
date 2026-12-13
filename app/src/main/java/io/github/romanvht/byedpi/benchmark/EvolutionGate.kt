package io.github.romanvht.byedpi.benchmark

import io.github.romanvht.byedpi.lab.boundedMeanInterval

internal enum class EvolutionComparisonMode { VERSION, LEARNED, CROSS_NETWORK, ABLATION }
internal enum class EvolutionResolution { CORRECT, FALSE_WIN, MISSED_REGRESSION, UNRESOLVED }
internal enum class EvolutionVerdict { IMPROVED, REGRESSION, NO_PROVEN_GAIN, INSUFFICIENT_EVIDENCE }
internal enum class EvolutionTrend { IMPROVING, STABLE, REGRESSION, INSUFFICIENT_EVIDENCE }

private const val EVOLUTION_TREND_VERSION = 1

internal data class EvolutionFingerprint(
    val algorithm: String,
    val core: String,
    val scoring: String,
    val dataset: String,
    val memory: String,
    val network: String,
    val intervention: String,
)

internal data class EvolutionArm(
    val runId: String,
    val valid: Boolean,
    val resolution: EvolutionResolution,
    val probes: Int,
    val elapsedMs: Long,
)

internal data class EvolutionCase(
    val caseId: String,
    val oracleId: String,
    val startedAtMs: Long,
    val reference: EvolutionArm,
    val candidate: EvolutionArm,
)

internal data class EvolutionDesign(
    val mode: EvolutionComparisonMode,
    val reference: EvolutionFingerprint,
    val candidate: EvolutionFingerprint,
    val expectedCases: Set<String>,
    val trainingCases: Set<String>,
    val frozenAtMs: Long,
    val probeBudget: Int,
    val timeBudgetMs: Long,
    val usefulProbeSaving: Double = 0.05,
)

internal data class EvolutionQuality(
    val correct: Int,
    val falseWins: Int,
    val missedRegressions: Int,
    val unresolved: Int,
    val probesIncludingUnresolved: Long,
    val timeIncludingUnresolvedMs: Long,
)

internal data class EvolutionEvaluation(
    val verdict: EvolutionVerdict,
    val eligibleForLiveClaim: Boolean,
    val reason: String?,
    val heldOutPairs: Int,
    val reference: EvolutionQuality? = null,
    val candidate: EvolutionQuality? = null,
    val saving: Double? = null,
    val lower: Double? = null,
    val upper: Double? = null,
    val learningEfficiencyPercent: Double? = null,
    val trend: EvolutionTrend = EvolutionTrend.INSUFFICIENT_EVIDENCE,
    val trendVersion: Int = EVOLUTION_TREND_VERSION,
)

/** One registered final look over independent, matched holdout tasks. */
internal fun evaluateEvolution(design: EvolutionDesign, rows: List<EvolutionCase>): EvolutionEvaluation {
    fun insufficient(reason: String) = EvolutionEvaluation(EvolutionVerdict.INSUFFICIENT_EVIDENCE, false, reason, rows.size)
    val a = design.reference
    val b = design.candidate
    if (design.probeBudget <= 0 || design.timeBudgetMs <= 0 ||
        design.usefulProbeSaving !in 0.0..1.0 || design.frozenAtMs < 0 ||
        a.core != b.core || a.scoring != b.scoring || a.dataset != b.dataset || a.network != b.network)
        return insufficient("UNMATCHED_CONDITIONS")
    if (listOf(a, b).any { fingerprint ->
            listOf(fingerprint.algorithm, fingerprint.core, fingerprint.scoring, fingerprint.dataset,
                fingerprint.memory, fingerprint.network, fingerprint.intervention).any(String::isBlank)
        }) return insufficient("INCOMPLETE_FINGERPRINT")
    val oneChange = when (design.mode) {
        EvolutionComparisonMode.VERSION -> a.algorithm != b.algorithm && a.memory == b.memory && a.intervention == b.intervention
        EvolutionComparisonMode.LEARNED -> a.algorithm == b.algorithm && a.memory != b.memory && a.intervention == b.intervention
        EvolutionComparisonMode.CROSS_NETWORK -> a.algorithm == b.algorithm && a.memory != b.memory && a.intervention != b.intervention
        EvolutionComparisonMode.ABLATION -> a.algorithm == b.algorithm && a.memory == b.memory && a.intervention != b.intervention
    }
    if (!oneChange) return insufficient("INTERVENTION_NOT_ISOLATED")
    val caseIds = rows.map(EvolutionCase::caseId)
    if (caseIds.any { it in design.trainingCases } || rows.any { it.startedAtMs <= design.frozenAtMs })
        return insufficient("HOLDOUT_CONTAMINATED")
    val runIds = rows.flatMap { listOf(it.reference.runId, it.candidate.runId) }
    if (rows.size < 2 || caseIds.any(String::isBlank) || caseIds.toSet() != design.expectedCases ||
        caseIds.size != caseIds.toSet().size ||
        runIds.any(String::isBlank) || runIds.size != runIds.toSet().size ||
        rows.any { it.oracleId.isBlank() } || rows.map(EvolutionCase::oracleId).toSet().size != rows.size)
        return insufficient("INCOMPLETE_OR_REUSED_EVIDENCE")

    fun valid(arm: EvolutionArm): Boolean =
        arm.valid && arm.probes in 0..design.probeBudget && arm.elapsedMs in 0..design.timeBudgetMs &&
            (arm.resolution != EvolutionResolution.CORRECT || arm.probes > 0)
    if (rows.any { !valid(it.reference) || !valid(it.candidate) }) return insufficient("INVALID_MEASUREMENT")
    fun chargedProbes(arm: EvolutionArm): Int =
        if (arm.resolution == EvolutionResolution.CORRECT) arm.probes else design.probeBudget
    fun quality(arms: List<EvolutionArm>): EvolutionQuality? {
        var chargedTimeMs = 0L
        for (arm in arms) {
            val time = if (arm.resolution == EvolutionResolution.CORRECT) arm.elapsedMs else design.timeBudgetMs
            if (time > Long.MAX_VALUE - chargedTimeMs) return null
            chargedTimeMs += time
        }
        return EvolutionQuality(
            arms.count { it.resolution == EvolutionResolution.CORRECT },
            arms.count { it.resolution == EvolutionResolution.FALSE_WIN },
            arms.count { it.resolution == EvolutionResolution.MISSED_REGRESSION },
            arms.count { it.resolution == EvolutionResolution.UNRESOLVED },
            arms.sumOf { chargedProbes(it).toLong() },
            chargedTimeMs,
        )
    }
    val reference = quality(rows.map(EvolutionCase::reference)) ?: return insufficient("AGGREGATE_COST_OVERFLOW")
    val candidate = quality(rows.map(EvolutionCase::candidate)) ?: return insufficient("AGGREGATE_COST_OVERFLOW")
    val effects = rows.map { (chargedProbes(it.reference) - chargedProbes(it.candidate)).toDouble() / design.probeBudget }
    val interval = boundedMeanInterval(effects, 0.05)
    val regression = rows.any { row ->
        val before = row.reference.resolution
        val after = row.candidate.resolution
        before != after && (before == EvolutionResolution.CORRECT || after == EvolutionResolution.FALSE_WIN ||
            after == EvolutionResolution.MISSED_REGRESSION)
    }
    val verdict = when {
        regression -> EvolutionVerdict.REGRESSION
        interval.lower > design.usefulProbeSaving && candidate.correct > 0 -> EvolutionVerdict.IMPROVED
        else -> EvolutionVerdict.NO_PROVEN_GAIN
    }
    // A wide interval is inconclusive even when its mean is zero. Count every registered task
    // before assessing equivalence, including cases neither arm could resolve.
    val allCorrect = reference.correct == rows.size && candidate.correct == rows.size
    val usefulSaving = design.usefulProbeSaving
    val trend = when {
        regression -> EvolutionTrend.REGRESSION
        !allCorrect -> EvolutionTrend.INSUFFICIENT_EVIDENCE
        interval.lower > usefulSaving -> EvolutionTrend.IMPROVING
        interval.upper < -usefulSaving -> EvolutionTrend.REGRESSION
        interval.lower >= -usefulSaving && interval.upper <= usefulSaving -> EvolutionTrend.STABLE
        else -> EvolutionTrend.INSUFFICIENT_EVIDENCE
    }
    val lei = if (design.mode == EvolutionComparisonMode.LEARNED && !regression && reference.correct == candidate.correct &&
        candidate.correct > 0 && reference.probesIncludingUnresolved > 0) {
        100.0 * (1.0 - candidate.probesIncludingUnresolved.toDouble() / reference.probesIncludingUnresolved)
    } else null
    // This evaluator is registered only for isolated contract verification. Live release qualification has a separate gate.
    return EvolutionEvaluation(verdict, false,
        if (regression) "DECISION_QUALITY_REGRESSION" else "LIVE_QUALIFICATION_REQUIRED",
        rows.size, reference, candidate, interval.mean, interval.lower, interval.upper, lei, trend)
}

/** Read actual benchmark outcomes from the existing checkpoint history. Fixtures never qualify a live score. */
internal fun BenchmarkSnapshot.hasEvolutionEvidence(): Boolean = terminal &&
    results.any { result -> result.action == BenchmarkCapability.EVOLUTION_CONTRACT.id ||
        result.action == BenchmarkCapability.EVOLUTION_EXECUTION.id ||
        result.action == BenchmarkCapability.EVOLUTION_EXPANDED.id }
