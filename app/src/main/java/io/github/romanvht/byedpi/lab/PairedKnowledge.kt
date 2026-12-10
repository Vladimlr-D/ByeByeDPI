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
    val assessedLook: ConfirmationLook? = null,
    val hypothesisScope: String? = null,
    val networkIdentity: String? = null,
)

internal data class PairedKnowledgeEvidence(val value: PairedKnowledge, val claims: List<String>)

internal enum class ShadowReason {
    NO_CONFIRMED_ROUTE, NO_MATCHED_EVIDENCE, REVALIDATE, RECHECK_GAIN, RECHECK_REGRESSION, CROSS_NETWORK_HYPOTHESIS,
}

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
    if (!row.scoringVersion.isSupportedAdaptiveScoring()) return null
    val baseline = runCatching { StrategyArguments.parse(plan.baseline).key() }.getOrNull() ?: return null
    // Include only stable context. Android network handles and diagnostic segment IDs are per-session.
    return knowledgeDigest(scopeJson.toJson(listOf(
        scope, origin.buildCode, origin.commit, engineVersion, algorithmVersion, row.scoringVersion,
        StrategyArguments.LANGUAGE_VERSION, PAIRED_SCORING_METHOD, plan.networkLabel, plan.context, plan.resources,
        baseline, profile, plan.sni, plan.hostLists.toSortedMap(), plan.expert,
    )))
}

internal data class ResearchHypothesisContext(val scope: String, val network: String)

internal fun ResearchReport.hypothesisContext(row: ResearchMeasurement, profile: ResearchProfile): ResearchHypothesisContext? {
    val proof = row.attestedExternalRoute(this) ?: return null
    if (!row.scoringVersion.isSupportedAdaptiveScoring()) return null
    val context = plan.context ?: return null
    if (context.networkProfileId.isNullOrBlank() && context.carrierCode.isNullOrBlank()) return null
    val baseline = runCatching { StrategyArguments.parse(plan.baseline).key() }.getOrNull() ?: return null
    val scope = knowledgeDigest(scopeJson.toJson(listOf(
        proof.origin.buildCode, proof.origin.commit, engineVersion, algorithmVersion, row.scoringVersion,
        StrategyArguments.LANGUAGE_VERSION, PAIRED_SCORING_METHOD, plan.resources, plan.hostLists.toSortedMap(),
        context.targetPackage, context.selectedListIds, context.youtubeCatalogVersion, baseline, profile, plan.sni, plan.expert,
    )))
    val network = knowledgeDigest(scopeJson.toJson(listOf(plan.networkLabel, context.carrierCode, context.networkProfileId)))
    return ResearchHypothesisContext(scope, network)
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
    val transfer = hypothesisContext(probe, probe.profile)
    return PairedKnowledgeEvidence(
        PairedKnowledge(knowledgeDigest("$id:${design.comparisonOrdinal}"), id, scope, baseline.original, candidate.original,
            baseline.formatted(), candidate.formatted(), knowledgeDigest(candidate.key()), probe.parent, algorithmVersion,
            checkNotNull(probe.scoringVersion), StrategyArguments.LANGUAGE_VERSION, engineVersion,
            rows.mapNotNull(ResearchMeasurement::observedAtMs).maxOrNull() ?: updatedAt ?: createdAt,
            design.methodVersion, decision.verdict, decision.validBlocks, decision.effects,
            assessedLook = decision.assessedLook, hypothesisScope = transfer?.scope, networkIdentity = transfer?.network),
        seen,
    )
}
