package io.github.romanvht.byedpi.lab

/** Quality is distinct from coverage and evidence. These are engineering utility
 * anchors for HTTP reachability, not streaming QoE or calibrated probabilities.
 * Equal weight per mandatory category prevents a large catalog from hiding failures
 * in another category. The old strict per-resource stability remains the stop gate.
 */
internal data class CategoryScoreV5(
    val category: String,
    val resources: Int,
    val successes: Int,
    val trials: Int,
    val availability: Double,
    val reliability: Double,
    val p50Ms: Long?,
    val p95Ms: Long?,
    val tailSampleLimited: Boolean,
    val score: Double,
)

private data class ScoringWeights(val availability: Int, val reliability: Int, val latency: Int, val anchorMs: Double)

private fun categoryWeights(category: String, expert: ResearchExpert): ScoringWeights {
    val defaults = when (category) {
        "video" -> ScoringWeights(25, 55, 20, 2000.0)
        "images" -> ScoringWeights(30, 45, 25, 1000.0)
        "telegram_universal", "discord_universal" -> ScoringWeights(30, 45, 25, 1000.0)
        else -> ScoringWeights(35, 50, 15, 1500.0)
    }
    // A non-default explicit professional weight selection takes precedence.
    return if (expert.availabilityWeight == 45 && expert.repeatabilityWeight == 40 && expert.latencyWeight == 15)
        defaults else defaults.copy(availability = expert.availabilityWeight,
            reliability = expert.repeatabilityWeight, latency = expert.latencyWeight)
}

internal fun scoreCategoriesV5(
    resources: Map<ResearchResource, List<ResearchProbe>>,
    expert: ResearchExpert,
): List<CategoryScoreV5> = resources.entries.groupBy { it.key.category }.map { (category, entries) ->
    val weights = categoryWeights(category, expert)
    val rows = entries.flatMap { it.value }
    val durations = rows.filter(ResearchProbe::success).map(ResearchProbe::elapsedMs).sorted()
    fun quantile(percent: Int): Long? = durations.getOrNull((durations.size * percent + 99) / 100 - 1)
    val p50 = quantile(50)
    val p95 = quantile(95)
    val availability = 100.0 * entries.count { entry -> entry.value.any(ResearchProbe::success) } / entries.size
    val reliability = 100.0 * entries.map { entry ->
        entry.value.count(ResearchProbe::success).toDouble() / entry.value.size
    }.average()
    fun utility(ms: Long?) = ms?.let { 100.0 / (1.0 + it / weights.anchorMs) } ?: 0.0
    // P95 is descriptive even with a small sample; do not call it a reliable tail estimate.
    val latency = 0.6 * utility(p50) + 0.4 * utility(p95)
    val quality = (weights.availability * availability + weights.reliability * reliability +
        weights.latency * latency) / 100.0
    CategoryScoreV5(category, entries.size, durations.size, rows.size, availability, reliability, p50, p95,
        durations.size < 20, quality.coerceIn(0.0, 100.0))
}.sortedBy(CategoryScoreV5::category)

/** Soft cap gives partial credit to a candidate while preventing an entirely
 * broken mandatory category from ranking above 15. Full final validation remains required.
 */
internal fun ratingV5(categories: List<CategoryScoreV5>): Double {
    require(categories.isNotEmpty())
    val weakest = categories.minOf(CategoryScoreV5::reliability)
    return minOf(categories.map(CategoryScoreV5::score).average(), weakest + 15.0).coerceIn(0.0, 100.0)
}
