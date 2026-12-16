package io.github.romanvht.byedpi.lab

import com.google.gson.Gson
import java.util.IdentityHashMap

/** Local hypotheses are not externally attested knowledge and never attain L3. */
internal data class LocalHypothesis(
    val id: String,
    val runId: String,
    val scope: String,
    val candidateKey: String,
    val command: String,
    val level: Int,
    val kind: String,
    val positive: Boolean,
    val capturedAt: Long,
    val origin: ResearchMeasurementOrigin,
    val phase: ResearchPhase,
    val profile: ResearchProfile,
    val resources: List<ResearchResource>,
    val successfulProbes: Int,
    val totalProbes: Int,
    val attempts: List<String>,
    val stability: Double?,
    val pairedDecision: ResearchPairedDecision? = null,
)

private val localScopeJson = Gson()

private data class LocalEvidence(val proof: ResearchRouteReceipt, val score: ResearchAssessment)

private fun ResearchReport.localEvidence(row: ResearchMeasurement): LocalEvidence? {
    if (controlMode != ResearchControlMode.ADAPTIVE || !row.scoringVersion.isSupportedAdaptiveScoring() ||
        row.expectedResources == null || row.observedAtMs?.let { it > 0 } != true ||
        row.phase !in setOf(ResearchPhase.SCREENING, ResearchPhase.COMPARISON, ResearchPhase.VALIDATION)) return null
    val proof = row.routeEvidence(this) ?: return null
    val expected = if (row.phase == ResearchPhase.SCREENING) ResearchControlMode.ADAPTIVE else ResearchControlMode.STANDARD
    if (proof.controlScope()?.mode != expected || row.probes.isEmpty()) return null
    // Same predicates as evidenceOutcomes: bound receipt, nonempty valid series.
    // Avoid calculating the whole series again just to allocate a list of outcomes.
    val score = assessment(row)
    if (score.validity != MeasurementValidity.VALID) return null
    return LocalEvidence(proof, score)
}

/** Unidentified Wi-Fi is run-local: a familiar transport is not an operator identity. */
internal fun ResearchReport.localKnowledgeScope(row: ResearchMeasurement): String? {
    localEvidence(row) ?: return null
    return validatedLocalScope(row.scoringVersion)
}

private fun ResearchReport.validatedLocalScope(scoringVersion: Int?): String? {
    val context = plan.context
    val identity = context?.networkProfileId?.takeIf(String::isNotBlank)?.let { "profile:$it" }
        ?: context?.carrierCode?.takeIf { it.matches(Regex("[0-9]{5,6}")) }?.let { "plmn:$it" }
        ?: "run:$id"
    val baseline = runCatching { StrategyArguments.parse(plan.baseline).key() }.getOrNull() ?: return null
    return knowledgeDigest(localScopeJson.toJson(listOf(
        "local-hypothesis-v1", identity, plan.networkLabel, context?.carrierCode, context?.targetPackage,
        context?.selectedListIds, context?.youtubeCatalogVersion, plan.improve, engineVersion, algorithmVersion,
        scoringVersion, StrategyArguments.LANGUAGE_VERSION, baseline, plan.resources,
        plan.hostLists.toSortedMap(), plan.profile, plan.sni, plan.expert,
    )))
}

internal fun ResearchReport.localHypothesesAt(sequence: Int): List<LocalHypothesis> {
    val start = adaptiveFromSequence ?: return emptyList()
    if (!isResearchUuid(id) || start !in 0..measurements.size || sequence !in start until measurements.size) return emptyList()
    val row = measurements[sequence]
    // Immutable checkpoint: cache only within this projection, never across contexts or writes.
    val evidence = IdentityHashMap<ResearchMeasurement, LocalEvidence?>()
    fun validated(sample: ResearchMeasurement): LocalEvidence? {
        if (evidence.containsKey(sample)) return evidence[sample]
        return localEvidence(sample).also { evidence[sample] = it }
    }
    val current = validated(row) ?: return emptyList()
    val proof = current.proof
    val scope = validatedLocalScope(row.scoringVersion) ?: return emptyList()
    val scopes = mutableMapOf<Int?, String?>(row.scoringVersion to scope)
    fun scopeFor(sample: ResearchMeasurement): String? =
        if (scopes.containsKey(sample.scoringVersion)) scopes[sample.scoringVersion]
        else validatedLocalScope(sample.scoringVersion).also { scopes[sample.scoringVersion] = it }
    fun entry(command: String, rows: List<ResearchMeasurement>, level: Int, kind: String,
              positive: Boolean, decision: ResearchPairedDecision? = null): LocalHypothesis? {
        val parsed = runCatching { StrategyArguments.parse(command) }.getOrNull()
            ?.takeIf { it.original.isNotBlank() && it.blockedFlags.isEmpty() } ?: return null
        val accepted = rows.map { validated(it) ?: return null }
        val proofs = accepted.map { it.proof }
        val attempts = proofs.map { it.task.attemptId }.sorted()
        if (attempts.distinct().size != attempts.size || rows.any { scopeFor(it) != scope }) return null
        val scores = accepted.map { it.score }
        val candidate = rows.lastOrNull { it.command == command } ?: return null
        return LocalHypothesis(
            knowledgeDigest("local:$kind:${attempts.joinToString(":")}"), id, scope, knowledgeDigest(parsed.key()),
            parsed.formatted(), level, kind, positive, rows.maxOf { checkNotNull(it.observedAtMs) },
            proofs.first().origin, candidate.phase, candidate.profile, checkNotNull(candidate.expectedResources),
            scores.sumOf { it.successfulProbes }, scores.sumOf { it.totalProbes }, attempts,
            rows.indices.filter { rows[it].command == command }.mapNotNull { scores[it].stability }.minOrNull(), decision,
        )
    }

    val pair = row.pair
    if (pair != null) {
        if (!plan.improve || !pair.isValid() || pair.baseline == pair.design.baselineFirst(pair.block) ||
            pair.block != pair.design.plannedBlocks && pair.block != pair.design.rejectionLook) return emptyList()
        val rows = measurements.subList(start, sequence + 1).filter { it.pair?.design == pair.design }
        val decision = evaluatePairs(pair.design, rows)
        if (decision.excludedBlocks != 0 ||
            decision.assessedLook != ConfirmationLook.FINAL && !decision.earlyRejection) return emptyList()
        return listOfNotNull(entry(pair.design.candidate, rows, 2, "PAIRED_COMPARISON",
            decision.verdict == PairedVerdict.IMPROVED, decision))
    }

    val observations = mutableListOf<LocalHypothesis>()
    entry(row.command, listOf(row), 1, "OBSERVATION", current.score.successfulProbes > 0)?.let(observations::add)
    // Only independent full-resource validation pairs may earn L2. A single full check remains L1.
    if (!plan.improve && row.phase == ResearchPhase.VALIDATION && row.expectedResources == plan.resources) {
        val previous = measurements.subList(start, sequence).filter {
            it.pair == null && it.phase == ResearchPhase.VALIDATION && it.command == row.command &&
                it.generation == row.generation && it.profile == row.profile && it.expectedResources == plan.resources &&
                it.origin == row.origin && validated(it)?.proof?.controlScope() == proof.controlScope()
        }
        if (previous.size % 2 == 1) {
            val rows = listOf(previous.last(), row)
            if (matchesControlPair(rows)) entry(row.command, rows, 2, "REVALIDATION",
                rows.all { validated(it)?.score?.successfulProbes?.let { count -> count > 0 } == true })?.let(observations::add)
        }
    }
    return observations
}

@androidx.annotation.Keep
internal data class LocalMemorySummary(val observations: Int, val revalidated: Int)
