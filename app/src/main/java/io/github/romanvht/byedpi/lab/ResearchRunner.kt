package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

internal class ResearchRunner(
    private val now: () -> Long,
    private val measure: suspend (Candidate, ResearchProfile, ResearchPhase, Int) -> ResearchMeasurement,
    private val save: suspend (ResearchReport) -> Unit,
) {
    var current: ResearchReport? = null
        private set

    private class Finished(val reason: ResearchOutcome) : RuntimeException()

    suspend fun run(checkpoint: ResearchReport): ResearchReport {
        val plan = checkpoint.plan
        val initialElapsed = checkpoint.elapsedMs
        val deadline = plan.durationSeconds * 1000L
        val started = now()
        val search = AdaptiveSearch(plan, checkpoint.algorithmVersion)
        var report = checkpoint.copy(outcome = null, issue = null)
        current = report
        val screen = plan.profile ?: ResearchProfile.quick
        val advanced = plan.profile ?: ResearchProfile.precise

        suspend fun record(candidate: Candidate, profile: ResearchProfile, phase: ResearchPhase, generation: Int): ResearchMeasurement {
            currentCoroutineContext().ensureActive()
            if (initialElapsed + now() - started >= deadline) throw Finished(ResearchOutcome.TIME)
            val planned = plan.resources.size * profile.repeats
            if (report.reservedProbes + planned > plan.maxProbes) throw Finished(ResearchOutcome.BUDGET)
            report = report.copy(reservedProbes = report.reservedProbes + planned,
                elapsedMs = initialElapsed + now() - started)
            current = report
            // Reserve the entire batch before starting it so cancellation cannot create a fresh budget.
            save(report)
            val result = measure(candidate, profile, phase, generation)
            require(result.probes.size == planned)
            report = report.copy(measurements = report.measurements + result, elapsedMs = initialElapsed + now() - started)
            current = report
            save(report)
            return result
        }

        suspend fun cached(candidate: Candidate, profile: ResearchProfile, phase: ResearchPhase, generation: Int): ResearchMeasurement =
            report.measurements.lastOrNull { it.command == candidate.args.original && it.profile == profile &&
                it.phase == phase && it.generation == generation } ?: record(candidate, profile, phase, generation)

        suspend fun searchUntilDone(): ResearchOutcome {
            val direct = Candidate(StrategyArguments.parse(""))
            val baseline = Candidate(StrategyArguments.parse(plan.baseline))
            cached(direct, screen, ResearchPhase.CONTROL, 0)
            if (plan.improve) cached(baseline, screen, ResearchPhase.CONTROL, 0)
            var generation = report.measurements.maxOfOrNull { it.generation }?.coerceAtLeast(1) ?: 1
            while (true) {
                currentCoroutineContext().ensureActive()
                val older = report.measurements.filter { it.generation < generation }
                val candidates = search.generation(generation, older)
                if (candidates.isEmpty()) return ResearchOutcome.EXHAUSTED
                val ranked = candidates.map { candidate ->
                    candidate to cached(candidate, screen, ResearchPhase.SCREENING, generation)
                }.sortedWith(compareByDescending<Pair<Candidate, ResearchMeasurement>> { it.second.score }
                    .thenBy { it.second.medianMs ?: Long.MAX_VALUE })
                // A zero score is a legitimate resource result; keep exploring once infrastructure is established.
                for ((rank, entry) in ranked.take(2).withIndex()) {
                    val (candidate, measured) = entry
                    if (measured.score <= 0) continue
                    val selection = plan.profile ?: ResearchProfile.balanced
                    val precheck = if (selection == screen) measured
                        else cached(candidate, selection, ResearchPhase.COMPARISON, generation)
                    if (precheck.score <= 0 ||
                        !precheck.meets(plan.targetPercent) && (rank != 0 || report.confirmed.isNotEmpty())
                    ) continue
                    val validations = report.measurements.filter { it.phase == ResearchPhase.VALIDATION &&
                        it.command == candidate.args.original && it.generation == generation }.toMutableList()
                    while (validations.size < 2) {
                        validations.add(record(candidate, advanced, ResearchPhase.VALIDATION, generation))
                    }
                    if (validations.all { it.meets(plan.targetPercent) }) {
                        if (!plan.improve) return ResearchOutcome.TARGET
                        val comparison = cached(baseline, advanced, ResearchPhase.COMPARISON, generation)
                        // A prior success must exceed the contemporaneous baseline, not just reach the target.
                        if (validations.minOf { it.score } > comparison.score) return ResearchOutcome.TARGET
                    }
                }
                generation++
            }
        }

        val outcome = try {
            withTimeoutOrNull((deadline - initialElapsed).coerceAtLeast(0L)) { searchUntilDone() } ?: ResearchOutcome.TIME
        } catch (done: Finished) {
            done.reason
        }
        return report.copy(outcome = outcome, elapsedMs = initialElapsed + now() - started).also {
            current = it
            save(it)
        }
    }
}
