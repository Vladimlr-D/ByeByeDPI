package io.github.romanvht.byedpi.lab

import kotlin.random.Random

internal data class Candidate(val args: StrategyArguments, val parent: String? = null)

internal class AdaptiveSearch(
    private val plan: ResearchPlan,
    private val algorithmVersion: Int = ResearchReport.CURRENT_ALGORITHM,
    private val trialAdaptiveMutation: Boolean = false,
    private val minimumCandidates: Int = 1,
) {
    private val expert = plan.expert ?: ResearchExpert()
    private val modern = algorithmVersion >= ResearchReport.MULTIFACTOR_ALGORITHM
    private val baseline = StrategyArguments.parse(plan.baseline)
    private val templatePool = plan.templates.distinct().mapNotNull { template ->
        runCatching { StrategyArguments.parse(template) }.getOrNull()?.takeIf { it.blockedFlags.isEmpty() }
    }.filterNot { it.key() == baseline.key() }

    fun generation(
        index: Int,
        measured: List<ResearchMeasurement>,
        assess: (ResearchMeasurement) -> ResearchAssessment = { it.assessment(expert) },
    ): List<Candidate> {
        val random = Random(plan.seed xor (index.toLong() * 0x517cc1b727220a95))
        val defaultSlots = if (index == 1) 6 else 5
        val slots = expert.generationSize ?: maxOf(defaultSlots, minimumCandidates.coerceIn(1, 8))
        val seen = measured.mapNotNull { runCatching { StrategyArguments.parse(it.command).key() }.getOrNull() }
            .toMutableSet()
        seen.add(baseline.key())
        val candidates = mutableListOf<Candidate>()
        fun add(args: StrategyArguments, ancestor: String?) {
            if (seen.add(args.key())) candidates.add(Candidate(args, ancestor))
        }
        if (index == 1 && !plan.improve) {
            for (known in plan.priorCommands.orEmpty().take(2)) {
                val parsed = runCatching { StrategyArguments.parse(known) }.getOrNull()
                if (parsed != null && parsed.blockedFlags.isEmpty()) add(parsed, null)
            }
        }
        val screens = measured.filter {
            it.phase == ResearchPhase.SCREENING && assess(it).validity == MeasurementValidity.VALID
        }
        val widenMutation = trialAdaptiveMutation && researchSearchPlateau(screens, assess)
        val parents = screens.sortedWith(compareByDescending<ResearchMeasurement> {
            if (modern) assess(it).networkRating ?: 0.0 else it.score
        }.thenBy { it.medianMs ?: Long.MAX_VALUE }).take(expert.parentCount)
        for ((rank, parent) in parents.shuffled(random).withIndex()) {
            val parsed = StrategyArguments.parse(parent.command)
            val ordinaryOperation = (index + rank) % 5
            val operation = if (widenMutation && ordinaryOperation in setOf(0, 4)) 3 else ordinaryOperation
            parsed.variations(random, operation, expert.fixedFlags, !modern).take(4).forEach { add(it, parsed.original) }
        }
        val localCount = candidates.size
        val templateCount: Int
        if (plan.improve) {
            for (step in 0..4) baseline.variations(random, (index + step) % 5, expert.fixedFlags, !modern).forEach { add(it, baseline.original) }
            templateCount = localCount
        } else {
            templatePool.shuffled(random).take(if (index == 1) 16 else 5).forEach { add(it, null) }
            templateCount = candidates.size
            addExploration(random, ::add)
        }
        // The default generation used to cap Manual 8 at 6/5 tasks. Refill only when
        // the requested cohort exceeds that historical size, and never override explicit limits.
        // Reuse existing operators; fixed flags and canonical dedup remain enforced.
        if (slots > defaultSlots && candidates.size < slots) {
            for (pass in 0 until 16) {
                if (candidates.size >= slots) break
                if (plan.improve) {
                    baseline.variations(random, (index + pass) % 5, expert.fixedFlags, !modern)
                        .forEach { add(it, baseline.original) }
                } else {
                    addExploration(random, ::add)
                }
            }
        }
        if (algorithmVersion < 3) return candidates.take(slots)

        // Keep room for exploration even when the strongest parents produce enough variants.
        val local = candidates.subList(0, localCount)
        val templates = candidates.subList(localCount, templateCount)
        val exploratory = candidates.subList(templateCount, candidates.size)
        val primary = local.take(3) + templates.take(if (index == 1) 3 else 1) +
            exploratory.take(if (index == 1) 3 else 1)
        return (primary + candidates).distinct().take(slots)
    }

    private fun addExploration(random: Random, add: (StrategyArguments, String?) -> Unit) {
        val offset = random.nextInt(1, 96)
        val probes = listOf(
            "-s$offset+s", "-d$offset+s", "-o$offset+s", "-q$offset+s",
            "-r${offset % 32 + 1}+s -s$offset+s", "-d1 -s$offset+s",
            "-f-${offset + 8} -t${random.nextInt(2, 12)} -s$offset+s",
        )
        probes.shuffled(random).forEach { add(StrategyArguments.parse(it), null) }
    }
}

/** Only compare consecutive screened generations measured against the same profile and resources. */
internal fun researchSearchPlateau(
    screened: List<ResearchMeasurement>,
    assess: (ResearchMeasurement) -> ResearchAssessment,
): Boolean {
    val generations = screened.groupBy(ResearchMeasurement::generation).toSortedMap().entries.toList().takeLast(3)
    if (generations.size != 3 || generations.zipWithNext().any { (a, b) -> b.key != a.key + 1 }) return false
    val current = generations.last().value.first()
    val resources = current.expectedResources ?: return false
    if (generations.any { (_, rows) -> rows.any { it.expectedResources != resources || it.profile != current.profile } }) return false
    val best = generations.map { (_, rows) -> rows.mapNotNull { assess(it).networkRating }.maxOrNull() ?: return false }
    val observedChange = best.max() - best.min()
    return observedChange <= 1.0
}
