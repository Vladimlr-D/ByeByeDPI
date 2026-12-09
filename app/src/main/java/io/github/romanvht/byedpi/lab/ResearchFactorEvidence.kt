package io.github.romanvht.byedpi.lab

internal data class ResearchFactorChange(
    val position: Int,
    val flag: Char,
    val before: String?,
    val after: String?,
    val removal: Boolean = false,
)

internal data class ResearchParameterObservation(
    val comparison: PairedKnowledge,
    val change: ResearchFactorChange,
)

internal data class ResearchInteractionObservation(
    val changes: List<ResearchFactorChange>,
    val runIds: Set<String>,
    val contrasts: List<ScenarioEffect>,
)

internal data class ResearchFactorEvidence(
    val parameters: List<ResearchParameterObservation>,
    val interactions: List<ResearchInteractionObservation>,
)

/** Compare normalized native option sequences, preserving order and repeated occurrences. */
internal fun changedResearchFactors(before: String, after: String): List<ResearchFactorChange>? {
    fun options(value: String) = runCatching { StrategyArguments.parse(value) }.getOrNull()
        ?.takeIf { it.blockedFlags.isEmpty() }?.options?.filterNot { it.flag in "ip#" }
    val original = options(before) ?: return null
    val candidate = options(after) ?: return null
    if (original.size == candidate.size + 1) {
        val removed = original.indices.filter { index ->
            original.subList(0, index) + original.subList(index + 1, original.size) == candidate
        }.singleOrNull() ?: return null
        val option = original[removed]
        return listOf(ResearchFactorChange(removed, option.flag, option.value, null, removal = true))
    }
    if (original.size != candidate.size || original.map { it.flag } != candidate.map { it.flag }) return null
    return original.indices.filter { original[it] != candidate[it] }.map { index ->
        ResearchFactorChange(index, original[index].flag, original[index].value, candidate[index].value)
    }
}

/**
 * Derive observational contrasts from final signed comparisons. A two-factor contrast requires
 * one baseline, two separate single-factor arms and their combined arm in comparable contexts.
 */
internal fun researchFactorEvidence(history: List<PairedKnowledge>): ResearchFactorEvidence {
    val eligible = history.filter { it.assessedLook == ConfirmationLook.FINAL && it.observations >= 2 && it.effects.isNotEmpty() }
    val parameter = eligible.mapNotNull { comparison ->
        changedResearchFactors(comparison.baseline, comparison.candidate)?.singleOrNull()
            ?.let { ResearchParameterObservation(comparison, it) }
    }
    val byScope = parameter.groupBy { it.comparison.scope }
    val interactions = eligible.mapNotNull { combined ->
        val changes = changedResearchFactors(combined.baseline, combined.candidate)
            ?.takeIf { it.size == 2 && it.none(ResearchFactorChange::removal) } ?: return@mapNotNull null
        val matches = byScope[combined.scope].orEmpty()
        val left = matches.firstOrNull { it.change == changes[0] && it.comparison.runId != combined.runId }
            ?.comparison ?: return@mapNotNull null
        val right = matches.firstOrNull { it.change == changes[1] &&
            it.comparison.runId != combined.runId && it.comparison.runId != left.runId }?.comparison ?: return@mapNotNull null
        val byResource = listOf(combined, left, right).map { row ->
            row.effects.associateBy { it.resourceOrdinal to it.scenario }
        }
        val fields = byResource.first().keys
        if (byResource.any { it.keys != fields } || byResource.map { it.size } != listOf(combined, left, right).map { it.effects.size })
            return@mapNotNull null
        val contrasts = fields.map { key ->
            val observed = byResource[0].getValue(key)
            val a = byResource[1].getValue(key)
            val b = byResource[2].getValue(key)
            // Arithmetic envelopes of the observed intervals, not a simultaneous significance test.
            ScenarioEffect(observed.scenario, observed.resourceOrdinal,
                observed.mean - a.mean - b.mean, observed.lower - a.upper - b.upper, observed.upper - a.lower - b.lower)
        }
        ResearchInteractionObservation(changes, setOf(left.runId, right.runId, combined.runId), contrasts)
    }
    return ResearchFactorEvidence(parameter, interactions)
}
