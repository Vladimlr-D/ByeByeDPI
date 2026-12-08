package io.github.romanvht.byedpi.lab

import kotlin.random.Random

internal data class Candidate(val args: StrategyArguments, val parent: String? = null)

internal class AdaptiveSearch(
    private val plan: ResearchPlan,
    private val algorithmVersion: Int = ResearchReport.CURRENT_ALGORITHM,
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
        val parents = screens.sortedWith(compareByDescending<ResearchMeasurement> {
            if (modern) assess(it).networkRating ?: 0.0 else it.score
        }.thenBy { it.medianMs ?: Long.MAX_VALUE }).take(expert.parentCount)
        for ((rank, parent) in parents.shuffled(random).withIndex()) {
            val parsed = StrategyArguments.parse(parent.command)
            val operation = (index + rank) % 5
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
        val slots = expert.generationSize ?: if (index == 1) 6 else 5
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
