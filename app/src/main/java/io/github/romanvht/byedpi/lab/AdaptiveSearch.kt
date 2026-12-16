package io.github.romanvht.byedpi.lab

import kotlin.random.Random

internal data class Candidate(val args: StrategyArguments, val parent: String? = null)

internal class AdaptiveSearch(
    private val plan: ResearchPlan,
    private val algorithmVersion: Int = ResearchReport.CURRENT_ALGORITHM,
    private val trialAdaptiveMutation: Boolean = false,
    private val creationSlots: Int? = null,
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
        val seen = measured.asSequence().map(ResearchMeasurement::command).distinct()
            .mapNotNull { runCatching { StrategyArguments.parse(it).key() }.getOrNull() }.toMutableSet()
        seen.add(baseline.key())
        val candidates = mutableListOf<Candidate>()
        fun add(args: StrategyArguments, ancestor: String?) {
            if (args.blockedFlags.isEmpty() && seen.add(args.key())) candidates.add(Candidate(args, ancestor))
        }
        if (index == 1 && !plan.improve) {
            for (known in plan.priorCommands.orEmpty().take(2)) {
                val parsed = runCatching { StrategyArguments.parse(known) }.getOrNull()
                if (parsed != null && parsed.blockedFlags.isEmpty()) add(parsed, null)
            }
        }
        val assessed = assessedSearchScreening(measured, latestOnly = creationSlots != null && !trialAdaptiveMutation, assess = assess)
        val widenMutation = trialAdaptiveMutation && researchSearchPlateau(assessed.map { it.first }, assess)
        // Different resource subsets are not directly comparable. Select parents
        // from the latest comparable usable cohort for both production workflows.
        val latest = assessed.maxByOrNull { it.first.generation }?.first
        val comparable = if (creationSlots != null && latest != null)
            assessed.filter { it.first.generation == latest.generation &&
                it.first.profile == latest.profile && it.first.expectedResources == latest.expectedResources &&
                it.first.scoringVersion == latest.scoringVersion && it.first.origin == latest.origin }
        else assessed
        val orderedParents = comparable.filter { plan.contentSearchRevision == null || it.second.contentCalibration != null }.sortedWith(compareByDescending<Pair<ResearchMeasurement, ResearchAssessment>> {
            if (modern) screeningSearchPriority(plan, it.second) ?: Double.NEGATIVE_INFINITY else it.first.score
        }.thenBy { it.second.latencyP50Ms ?: Long.MAX_VALUE })
        val parents = selectScreeningCohort(plan, orderedParents, expert.parentCount) { it.second }.map { it.first }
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
            val offset = random.nextInt(1, 96)
            val probes = listOf(
                "-s$offset+s", "-d$offset+s", "-o$offset+s", "-q$offset+s",
                "-r${offset % 32 + 1}+s -s$offset+s", "-d1 -s$offset+s",
                "-f-${offset + 8} -t${random.nextInt(2, 12)} -s$offset+s",
            )
            probes.shuffled(random).forEach { add(StrategyArguments.parse(it), null) }
        }
        val slots = expert.generationSize ?: creationSlots ?: if (index == 1) 6 else 5
        // Fill a production generation from bounded existing operators in both workflows,
        // never pad with duplicate or invalid candidates.
        if (creationSlots != null && candidates.size < slots) {
            for (seed in candidates.toList()) {
                for (operation in 0..4) {
                    seed.args.variations(random, operation, expert.fixedFlags, !modern)
                        .take(4).forEach { add(it, seed.args.original) }
                    if (candidates.size >= slots) break
                }
                if (candidates.size >= slots) break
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
}

/**
 * Production fixed-slot search chooses parents from the latest usable cohort.
 * Avoid reassessing every older screening on every generation in that path.
 * Preserve original row order within a generation (including equal-score ties),
 * fall back through invalid cohorts, and keep the full-history trial/legacy path.
 */
internal fun assessedSearchScreening(
    measured: List<ResearchMeasurement>, latestOnly: Boolean,
    assess: (ResearchMeasurement) -> ResearchAssessment,
): List<Pair<ResearchMeasurement, ResearchAssessment>> {
    fun valid(rows: Iterable<ResearchMeasurement>) = rows.asSequence()
        .map { it to assess(it) }.filter { it.second.validity == MeasurementValidity.VALID }.toList()
    val screening = measured.filter { it.phase == ResearchPhase.SCREENING }
    if (!latestOnly) return valid(screening)
    val cohorts = screening.groupBy(ResearchMeasurement::generation)
    for (generation in cohorts.keys.sortedDescending()) {
        val cohort = valid(cohorts.getValue(generation))
        if (cohort.isNotEmpty()) return cohort
    }
    return emptyList()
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
