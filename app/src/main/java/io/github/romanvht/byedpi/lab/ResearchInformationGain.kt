package io.github.romanvht.byedpi.lab

import androidx.annotation.Keep
import kotlin.math.ln

@Keep
internal data class InformationGainAdvice(
    val generation: Int,
    val candidateKey: String,
    val resourceOrdinal: Int,
    val scenario: String,
    val priorObservations: Int,
    val expectedBits: Double,
    val methodVersion: Int = 1,
)

private fun entropy(probability: Double): Double =
    -(probability * ln(probability) + (1 - probability) * ln(1 - probability)) / ln(2.0)

/** Expected reduction of binary predictive entropy after one observation under a uniform beta prior. */
internal fun expectedProbeInformation(successes: Double, independentBlocks: Int): Double {
    require(independentBlocks >= 0 && successes in 0.0..independentBlocks.toDouble())
    val probability = (successes + 1.0) / (independentBlocks + 2.0)
    val nextIfSuccessful = (successes + 2.0) / (independentBlocks + 3.0)
    val nextIfFailed = (successes + 1.0) / (independentBlocks + 3.0)
    return (entropy(probability) - probability * entropy(nextIfSuccessful) -
        (1 - probability) * entropy(nextIfFailed)).coerceAtLeast(0.0)
}

internal fun ResearchReport.informationGainAdvice(screened: List<ResearchMeasurement>, generation: Int): InformationGainAdvice? {
    val mandatory = plan.resources.withIndex().filterNot { it.value.category.isOptionalResearchCategory() }
    var suggested: InformationGainAdvice? = null
    for (row in screened) {
        if (row.generation != generation || row.phase != ResearchPhase.SCREENING) continue
        val outcomes = row.evidenceOutcomes(this)
        if (outcomes.isEmpty() || EvidenceOutcome.INVALID in outcomes) continue
        val strategy = runCatching { StrategyArguments.parse(row.command).key() }.getOrNull() ?: continue
        val groups = row.probes.groupBy { ResearchResource(it.url, it.category) }
        for ((index, resource) in mandatory) {
            val attempts = groups[resource].orEmpty()
            // Repeats with the same worker and control remain one evidence block.
            val blocks = if (attempts.isEmpty()) 0 else 1
            val successes = if (blocks == 0) 0.0 else attempts.count(ResearchProbe::success).toDouble() / attempts.size
            val bits = expectedProbeInformation(successes, blocks)
            if (bits > (suggested?.expectedBits ?: 0.0)) {
                suggested = InformationGainAdvice(generation, knowledgeDigest(strategy), index + 1, resource.category,
                    attempts.size, bits)
            }
        }
    }
    return suggested
}
