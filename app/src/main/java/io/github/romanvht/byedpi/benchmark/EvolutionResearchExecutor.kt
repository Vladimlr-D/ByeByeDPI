package io.github.romanvht.byedpi.benchmark

import io.github.romanvht.byedpi.lab.*
import java.util.UUID

private const val PROBE_BUDGET = 72
private const val MODEL_TIME_BUDGET_MS = 60_000L
private const val DATASET = "research-holdout-fixture-v1"

private data class HoldoutTask(val id: String, val seed: Long, val expected: String)
private data class EvolutionTreatment(val version: Int, val seeds: List<String>, val adaptiveMutation: Boolean = false)
private data class ExecutedArm(
    val arm: EvolutionArm,
    val outcome: ResearchOutcome?,
    val measuredBatches: Int,
    val selectedStrategy: String?,
    val reservedProbes: Int,
)

/** Executes search and confirmation using a registered offline oracle. Only transport outcomes are simulated. */
internal suspend fun executeEvolutionHoldout(mode: EvolutionComparisonMode): Observation {
    val training = listOf(HoldoutTask("train-1", 41L, "-T2"), HoldoutTask("train-2", 73L, "-T4"))
    val holdout = listOf(
        HoldoutTask("holdout-1", 991L, "-T2"), HoldoutTask("holdout-2", 993L, "-T4"),
        HoldoutTask("holdout-3", 997L, "-T7"), HoldoutTask("holdout-4", 1009L, "-T8"),
    )
    val cold = EvolutionTreatment(ResearchReport.CURRENT_ALGORITHM, emptyList())
    val learned = if (mode == EvolutionComparisonMode.LEARNED || mode == EvolutionComparisonMode.CROSS_NETWORK) {
        training.mapNotNull { executeArm(it, cold).takeIf { arm -> arm.arm.resolution == EvolutionResolution.CORRECT }?.selectedStrategy }
            .distinct().toList()
    } else emptyList()
    if (mode in setOf(EvolutionComparisonMode.LEARNED, EvolutionComparisonMode.CROSS_NETWORK) && learned.isEmpty())
        throw BenchmarkBlocked("NO_ELIGIBLE_TRAINING_HYPOTHESES")
    val reference = if (mode == EvolutionComparisonMode.VERSION) cold.copy(version = 3) else cold
    val candidate = when (mode) {
        EvolutionComparisonMode.VERSION -> cold
        EvolutionComparisonMode.LEARNED, EvolutionComparisonMode.CROSS_NETWORK -> cold.copy(seeds = learned)
        EvolutionComparisonMode.ABLATION -> cold.copy(adaptiveMutation = true)
    }
    fun fingerprint(arm: EvolutionTreatment, transferred: Boolean = false) = EvolutionFingerprint(
        algorithm = "search-${arm.version}", core = RESEARCH_CORE_VERSION,
        scoring = "scoring-$ADAPTIVE_SCORING_VERSION", dataset = DATASET,
        memory = knowledgeDigest(arm.seeds.joinToString("\n")),
        network = "controlled-holdout-transport",
        intervention = if (transferred) "transfer-fixture-hypotheses" else "adaptive-mutation-${arm.adaptiveMutation}",
    )
    val design = EvolutionDesign(mode, fingerprint(reference),
        fingerprint(candidate, mode == EvolutionComparisonMode.CROSS_NETWORK),
        holdout.map(HoldoutTask::id).toSet(), training.map(HoldoutTask::id).toSet(),
        frozenAtMs = training.size.toLong(), probeBudget = PROBE_BUDGET, timeBudgetMs = MODEL_TIME_BUDGET_MS)
    val records = holdout.mapIndexed { index, task ->
        val referenceFirst = index % 2 == 0
        val before: ExecutedArm
        val after: ExecutedArm
        if (referenceFirst) {
            before = executeArm(task, reference)
            after = executeArm(task, candidate)
        } else {
            after = executeArm(task, candidate)
            before = executeArm(task, reference)
        }
        EvolutionExecution(EvolutionCase(task.id, "oracle:$DATASET:${task.id}", design.frozenAtMs + index + 1,
            before.arm, after.arm), before, after, referenceFirst, task.seed)
    }
    val rows = records.map(EvolutionExecution::pair)
    val evaluation = evaluateEvolution(design, rows)
    val expected = mapOf("pairs" to holdout.size, "measuredArms" to holdout.size * 2,
        "distinctRunIds" to holdout.size * 2, "comparable" to true, "eligibleForLiveClaim" to false)
    val allArms = records.flatMap { listOf(it.reference, it.candidate) }
    val actual = mapOf("pairs" to rows.size, "measuredArms" to allArms.count { it.measuredBatches > 0 },
        "distinctRunIds" to allArms.map { it.arm.runId }.distinct().size,
        "comparable" to (evaluation.verdict != EvolutionVerdict.INSUFFICIENT_EVIDENCE),
        "eligibleForLiveClaim" to evaluation.eligibleForLiveClaim)
    return Observation("evolution.research-holdout.v1", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
        benchmarkJson.toJsonTree(mapOf("design" to design, "records" to records, "evaluation" to evaluation)),
        metadata = mapOf("scope" to "OFFLINE_ORACLE_FIXTURE", "networkProbePerformed" to false,
            "workingMemoryWritten" to false, "elapsedTime" to "MODEL_COST_MS"))
}

private data class EvolutionExecution(
    val pair: EvolutionCase, val reference: ExecutedArm, val candidate: ExecutedArm, val referenceFirst: Boolean, val seed: Long,
)

private suspend fun executeArm(task: HoldoutTask, treatment: EvolutionTreatment): ExecutedArm {
    val resources = listOf(ResearchResource("https://${task.id}.invalid/", "core"))
    val profile = ResearchProfile.quick
    val templates = (1..8).map { "-T$it" }
    val plan = ResearchPlan(false, "", task.seed, resources, emptyList(), profile, 100,
        (MODEL_TIME_BUDGET_MS / 1000).toInt(), PROBE_BUDGET, "fixture", 0L,
        templates, emptyMap(), "fixture.invalid", priorCommands = treatment.seeds)
    var modeledMs = 0L
    var consumed = 0
    var batches = 0
    val runner = ResearchRunner(
        now = { modeledMs },
        measure = { candidate, selected, phase, generation, targets ->
            val predictsSuccess = candidate.args.key() == task.expected
            val samples = targets.flatMapIndexed { index, target ->
                List(selected.repeats) { repeat ->
                    val costMs = if (predictsSuccess) 25L else 75L
                    consumed++
                    modeledMs += costMs
                    ResearchProbe(target.url, target.category, costMs, predictsSuccess,
                        statusCode = if (predictsSuccess) 200 else 503,
                        failure = if (predictsSuccess) null else ProbeFailure.HTTP_STATUS,
                        plannedOrdinal = index * selected.repeats + repeat + 1, repeatOrdinal = repeat + 1,
                        deadlineMs = selected.timeoutSeconds * 1000)
                }
            }
            batches++
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, selected, samples,
                "offline-oracle", 0)
        },
        save = {},
        trialAdaptiveMutation = treatment.adaptiveMutation,
    )
    val result = runner.run(ResearchReport(UUID.randomUUID().toString(), 0, plan, algorithmVersion = treatment.version))
    val selected = result.confirmed.firstOrNull { it.meetsTarget(plan) }?.let { StrategyArguments.parse(it.command).key() }
    val resolution = when {
        result.outcome != ResearchOutcome.TARGET -> EvolutionResolution.UNRESOLVED
        selected == task.expected -> EvolutionResolution.CORRECT
        else -> EvolutionResolution.FALSE_WIN
    }
    val valid = consumed == result.probesUsed && consumed <= result.reservedProbes && result.reservedProbes <= PROBE_BUDGET
    return ExecutedArm(EvolutionArm(result.id, valid, resolution, consumed, modeledMs),
        result.outcome, batches, selected, result.reservedProbes)
}
