package io.github.romanvht.byedpi.lab

import androidx.annotation.Keep
import com.google.gson.Gson

internal enum class KnowledgeLevel { L0, L1, L2, L3 }

@Keep
internal data class PairedKnowledge(
    val id: String,
    val runId: String,
    val scope: String,
    val baseline: String,
    val candidate: String,
    val normalizedBaseline: String,
    val normalizedCandidate: String,
    val candidateKey: String,
    val parent: String?,
    val algorithmVersion: Int,
    val scoringVersion: Int,
    val languageVersion: Int,
    val coreVersion: String,
    val capturedAtMs: Long,
    val methodVersion: Int,
    val verdict: PairedVerdict,
    val observations: Int,
    val effects: List<ScenarioEffect>,
)

internal data class PairedKnowledgeEvidence(val value: PairedKnowledge, val claims: List<String>)

internal enum class ShadowReason { NO_CONFIRMED_ROUTE, NO_MATCHED_EVIDENCE, REVALIDATE, RECHECK_GAIN, RECHECK_REGRESSION }

@Keep
internal data class MemoryShadow(
    val level: KnowledgeLevel,
    val reason: ShadowReason,
    val candidateKey: String? = null,
    val independentRuns: Int = 0,
)

internal data class PairedKnowledgeSummary(val comparisons: Int, val gains: Int, val regressions: Int, val undecided: Int)

private val scopeJson = Gson()

internal fun ResearchReport.knowledgeScope(row: ResearchMeasurement, profile: ResearchProfile = row.profile): String? {
    val scope = row.attestedExternalRoute(this)?.controlScope() ?: return null
    val origin = row.origin ?: return null
    if (row.scoringVersion != ADAPTIVE_SCORING_VERSION) return null
    val baseline = runCatching { StrategyArguments.parse(plan.baseline).key() }.getOrNull() ?: return null
    // Include only stable context. Android network handles and diagnostic segment IDs are per-session.
    return knowledgeDigest(scopeJson.toJson(listOf(
        scope, origin.buildCode, origin.commit, engineVersion, algorithmVersion, row.scoringVersion,
        StrategyArguments.LANGUAGE_VERSION, PAIRED_SCORING_METHOD, plan.networkLabel, plan.context, plan.resources,
        baseline, profile, plan.sni, plan.hostLists.toSortedMap(), plan.expert,
    )))
}

internal fun ResearchReport.pairedKnowledge(design: ResearchPairDesign): PairedKnowledgeEvidence? {
    if (!plan.improve || !isResearchUuid(id) || !design.isValid()) return null
    val rows = measurements.filter { it.pair?.design == design }
    val decision = evaluatePairs(design, rows)
    if (decision.excludedBlocks != 0 ||
        (decision.validBlocks != design.plannedBlocks &&
            !decision.earlyRejection)) return null
    val probe = rows.firstOrNull { it.pair?.baseline == false } ?: return null
    val scope = knowledgeScope(probe) ?: return null
    val candidate = runCatching { StrategyArguments.parse(design.candidate) }.getOrNull() ?: return null
    val baseline = runCatching { StrategyArguments.parse(plan.baseline) }.getOrNull() ?: return null
    val seen = rows.flatMap { row ->
        val proof = row.attestedExternalRoute(this) ?: return null
        listOf("attempt/${proof.task.attemptId}") + proof.controlIds().map { "control/$it" }
    }
    if (seen.distinct().size != seen.size) return null
    return PairedKnowledgeEvidence(
        PairedKnowledge(knowledgeDigest("$id:${design.comparisonOrdinal}"), id, scope, baseline.original, candidate.original,
            baseline.formatted(), candidate.formatted(), knowledgeDigest(candidate.key()), probe.parent, algorithmVersion,
            ADAPTIVE_SCORING_VERSION, StrategyArguments.LANGUAGE_VERSION, engineVersion,
            rows.mapNotNull(ResearchMeasurement::observedAtMs).maxOrNull() ?: updatedAt ?: createdAt,
            design.methodVersion, decision.verdict, decision.validBlocks, decision.effects),
        seen,
    )
}
