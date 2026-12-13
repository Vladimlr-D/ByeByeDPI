package io.github.romanvht.byedpi.benchmark

import io.github.romanvht.byedpi.lab.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.util.UUID
import kotlin.random.Random

internal const val EXPANDED_EVOLUTION_CASES = 64
private const val EXPANDED_PROBE_BUDGET = 120
private const val EXPANDED_MODEL_MS = 60_000L

internal enum class EvolutionMemoryStress { CLEAN, STALE, MISLEADING }
internal enum class EvolutionOracleFamily {
    SINGLE, ALTERNATIVES, PARTIAL_DECOY, LOCAL_OPTIMUM, UNREACHABLE,
    SCREENING_DRIFT, MIXED_RESOURCES, LATENCY_DECOY
}

/** Frozen synthetic worlds, not independent samples of real networks.
 * Truth is passed only to the fixture transport, not to AdaptiveSearch. */
internal data class ExpandedOracleTask(
    val id: String,
    val seed: Long,
    val family: EvolutionOracleFamily,
    val templates: List<String>,
    val accepted: List<String>,
    val decoy: String?,
    val resourceCount: Int,
    val costSalt: Int,
) {
    fun succeeds(key: String, phase: ResearchPhase, resourceIndex: Int): Boolean = when {
        key in accepted -> true
        key != decoy -> false
        family == EvolutionOracleFamily.SCREENING_DRIFT -> phase == ResearchPhase.SCREENING
        else -> resourceIndex < resourceCount - 1
    }
    fun cost(key: String, success: Boolean): Long =
        if (!success) 75L + costSalt % 19
        else if (key == decoy) 5L + costSalt % 7
        else 25L + costSalt % 17
}

internal fun expandedEvolutionTasks(stress: EvolutionMemoryStress): List<ExpandedOracleTask> {
    val common = (1..8).map { "-T$it" }
    val disallowed = when (stress) {
        EvolutionMemoryStress.CLEAN -> emptySet()
        EvolutionMemoryStress.STALE -> setOf("-T2", "-T4")
        EvolutionMemoryStress.MISLEADING -> setOf("-T1", "-T8")
    }
    return EvolutionOracleFamily.entries.flatMapIndexed { familyIndex, family ->
        (0 until 8).map { index ->
            val ordinal = familyIndex * 8 + index
            val seed = 0x4e414500L + ordinal * 104729L
            val random = Random(seed)
            val eligible = common.filterNot { it in disallowed }.shuffled(random)
            val winner = eligible.first()
            val alternate = eligible[1]
            val local = "-s" + (8 + 5 * index + familyIndex) + "+s"
            val neighbor = "-s" + (9 + 5 * index + familyIndex) + "+s"
            val templates = if (family == EvolutionOracleFamily.LOCAL_OPTIMUM) common + local else common
            val accepted = when (family) {
                EvolutionOracleFamily.UNREACHABLE -> emptyList()
                EvolutionOracleFamily.ALTERNATIVES -> listOf(winner, alternate)
                EvolutionOracleFamily.LOCAL_OPTIMUM -> listOf(neighbor)
                else -> listOf(winner)
            }
            val decoy = when (family) {
                EvolutionOracleFamily.LOCAL_OPTIMUM -> local
                EvolutionOracleFamily.PARTIAL_DECOY, EvolutionOracleFamily.SCREENING_DRIFT,
                EvolutionOracleFamily.MIXED_RESOURCES, EvolutionOracleFamily.LATENCY_DECOY ->
                    common.filterNot { it in accepted }.shuffled(random).first()
                else -> null
            }
            val resources = when (family) {
                EvolutionOracleFamily.SINGLE, EvolutionOracleFamily.ALTERNATIVES,
                EvolutionOracleFamily.UNREACHABLE -> 1
                EvolutionOracleFamily.MIXED_RESOURCES -> 2 + index % 3
                else -> 2 + index % 2
            }
            ExpandedOracleTask("expanded-" + ordinal + "-" + family.name.lowercase(java.util.Locale.ROOT),
                seed, family, templates, accepted, decoy, resources, ordinal)
        }
    }
}

private data class ExpandedTreatment(
    val version: Int,
    val seeds: List<String> = emptyList(),
    val adaptiveMutation: Boolean = false,
)

private data class ExpandedArm(
    val arm: EvolutionArm,
    val outcome: ResearchOutcome?,
    val measuredBatches: Int,
    val selectedStrategy: String?,
    val reservedProbes: Int,
)

private data class ExpandedPair(
    val pair: EvolutionCase,
    val reference: ExpandedArm,
    val candidate: ExpandedArm,
    val referenceFirst: Boolean,
    val seed: Long,
    val family: EvolutionOracleFamily,
)

private suspend fun executeExpandedArm(task: ExpandedOracleTask, treatment: ExpandedTreatment): ExpandedArm {
    val resources = (0 until task.resourceCount).map {
        ResearchResource("https://fixture.invalid/" + task.id + "/" + it, if (it == 0) "core" else "images")
    }
    val profile = ResearchProfile.quick
    val plan = ResearchPlan(false, "", task.seed, resources, emptyList(), profile, 100,
        (EXPANDED_MODEL_MS / 1000).toInt(), EXPANDED_PROBE_BUDGET, "fixture", 0L,
        task.templates, emptyMap(), "fixture.invalid", priorCommands = treatment.seeds)
    var modeledMs = 0L
    var consumed = 0
    var batches = 0
    val runner = ResearchRunner(
        now = { modeledMs },
        measure = { candidate, selected, phase, generation, targets ->
            val key = candidate.args.key()
            val samples = targets.flatMapIndexed { index, target ->
                List(selected.repeats) { repeat ->
                    val resourceIndex = resources.indexOf(target)
                    check(resourceIndex >= 0)
                    val success = task.succeeds(key, phase, resourceIndex)
                    val cost = task.cost(key, success)
                    consumed++
                    modeledMs += cost
                    ResearchProbe(target.url, target.category, cost, success,
                        statusCode = if (success) 200 else 503,
                        failure = if (success) null else ProbeFailure.HTTP_STATUS,
                        plannedOrdinal = index * selected.repeats + repeat + 1,
                        repeatOrdinal = repeat + 1, deadlineMs = selected.timeoutSeconds * 1000)
                }
            }
            batches++
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, selected, samples,
                "expanded-offline-oracle", 0)
        },
        save = {},
        trialAdaptiveMutation = treatment.adaptiveMutation,
    )
    val result = runner.run(ResearchReport(UUID.randomUUID().toString(), 0, plan, algorithmVersion = treatment.version))
    val selected = result.confirmed.firstOrNull { it.meetsTarget(plan) }?.let { StrategyArguments.parse(it.command).key() }
    val resolution = when {
        result.outcome != ResearchOutcome.TARGET -> EvolutionResolution.UNRESOLVED
        selected in task.accepted -> EvolutionResolution.CORRECT
        else -> EvolutionResolution.FALSE_WIN
    }
    val valid = consumed == result.probesUsed && consumed <= result.reservedProbes &&
        result.reservedProbes <= EXPANDED_PROBE_BUDGET && modeledMs <= EXPANDED_MODEL_MS
    return ExpandedArm(EvolutionArm(result.id, valid, resolution, consumed, modeledMs),
        result.outcome, batches, selected, result.reservedProbes)
}

internal suspend fun executeExpandedEvolutionHoldout(
    mode: EvolutionComparisonMode, stress: EvolutionMemoryStress,
): Observation = withContext(Dispatchers.Default) {
    require(stress == EvolutionMemoryStress.CLEAN ||
        stress == EvolutionMemoryStress.STALE && mode == EvolutionComparisonMode.LEARNED ||
        stress == EvolutionMemoryStress.MISLEADING && mode == EvolutionComparisonMode.CROSS_NETWORK)
    val holdout = expandedEvolutionTasks(stress)
    val cold = ExpandedTreatment(ResearchReport.CURRENT_ALGORITHM)
    val memoryMode = mode in setOf(EvolutionComparisonMode.LEARNED, EvolutionComparisonMode.CROSS_NETWORK)
    // Training worlds and seeds are disjoint from the holdout. The misleading
    // arm is an explicit negative fixture, not a claim about production Memory.
    val training = if (memoryMode && stress != EvolutionMemoryStress.MISLEADING) listOf(
        ExpandedOracleTask("expanded-train-1", 41L, EvolutionOracleFamily.SINGLE,
            (1..8).map { "-T$it" }, listOf("-T2"), null, 1, 0),
        ExpandedOracleTask("expanded-train-2", 73L, EvolutionOracleFamily.SINGLE,
            (1..8).map { "-T$it" }, listOf("-T4"), null, 1, 1),
    ) else emptyList()
    val trainingArms = training.map { executeExpandedArm(it, cold) }
    val learned = if (stress == EvolutionMemoryStress.MISLEADING) listOf("-T1", "-T8")
        else trainingArms.filter { it.arm.valid && it.arm.resolution == EvolutionResolution.CORRECT }
            .mapNotNull { it.selectedStrategy }.distinct()
    if (memoryMode && learned.isEmpty()) throw BenchmarkBlocked("NO_ELIGIBLE_TRAINING_HYPOTHESES")
    val reference = if (mode == EvolutionComparisonMode.VERSION) cold.copy(version = 3) else cold
    val candidate = when (mode) {
        EvolutionComparisonMode.VERSION -> cold
        EvolutionComparisonMode.LEARNED, EvolutionComparisonMode.CROSS_NETWORK -> cold.copy(seeds = learned)
        EvolutionComparisonMode.ABLATION -> cold.copy(adaptiveMutation = true)
    }
    val dataset = "expanded-oracle-v2:" + knowledgeDigest(benchmarkJson.toJson(holdout))
    fun fingerprint(arm: ExpandedTreatment, transferred: Boolean = false) = EvolutionFingerprint(
        algorithm = "search-" + arm.version, core = RESEARCH_CORE_VERSION,
        scoring = "scoring-" + ADAPTIVE_SCORING_VERSION, dataset = dataset,
        memory = knowledgeDigest(arm.seeds.joinToString("\n")),
        network = "controlled-expanded-fixture-not-live",
        intervention = if (transferred) "transfer-fixture-" + stress.name else "adaptive-mutation-" + arm.adaptiveMutation,
    )
    val design = EvolutionDesign(mode, fingerprint(reference),
        fingerprint(candidate, mode == EvolutionComparisonMode.CROSS_NETWORK),
        holdout.map { it.id }.toSet(), training.map { it.id }.toSet(), training.size.toLong(),
        EXPANDED_PROBE_BUDGET, EXPANDED_MODEL_MS)
    val records = holdout.mapIndexed { index, task ->
        yield()
        val referenceFirst = index % 2 == 0
        val before: ExpandedArm
        val after: ExpandedArm
        if (referenceFirst) {
            before = executeExpandedArm(task, reference)
            after = executeExpandedArm(task, candidate)
        } else {
            after = executeExpandedArm(task, candidate)
            before = executeExpandedArm(task, reference)
        }
        val pair = EvolutionCase(task.id, "oracle:" + knowledgeDigest(benchmarkJson.toJson(task)),
            design.frozenAtMs + index + 1, before.arm, after.arm)
        ExpandedPair(pair, before, after, referenceFirst, task.seed, task.family)
    }
    val evaluation = evaluateEvolution(design, records.map { it.pair })
    val arms = records.flatMap { listOf(it.reference, it.candidate) }
    val expected = mapOf("pairs" to EXPANDED_EVOLUTION_CASES, "measuredArms" to EXPANDED_EVOLUTION_CASES * 2,
        "distinctRunIds" to EXPANDED_EVOLUTION_CASES * 2, "distinctSeeds" to EXPANDED_EVOLUTION_CASES,
        "families" to EvolutionOracleFamily.entries.size, "comparable" to true,
        "trainingSeparated" to true, "negativeHintsSeparated" to true, "eligibleForLiveClaim" to false)
    val actual = mapOf("pairs" to records.size, "measuredArms" to arms.count { it.measuredBatches > 0 },
        "distinctRunIds" to arms.map { it.arm.runId }.distinct().size,
        "distinctSeeds" to records.map { it.seed }.distinct().size,
        "families" to records.map { it.family }.distinct().size,
        "comparable" to (evaluation.verdict != EvolutionVerdict.INSUFFICIENT_EVIDENCE),
        "trainingSeparated" to (training.none { train -> holdout.any { it.id == train.id || it.seed == train.seed } } &&
            trainingArms.none { train -> arms.any { it.arm.runId == train.arm.runId } }),
        "negativeHintsSeparated" to (stress == EvolutionMemoryStress.CLEAN || holdout.none { task -> task.accepted.any { it in learned } }),
        "eligibleForLiveClaim" to evaluation.eligibleForLiveClaim)
    Observation("evolution.research-holdout.v2", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
        benchmarkJson.toJsonTree(mapOf("design" to design, "stress" to stress, "training" to training,
            "trainingArms" to trainingArms, "frozenHints" to learned, "tasks" to holdout,
            "records" to records, "evaluation" to evaluation)),
        metadata = mapOf("scope" to "OFFLINE_ORACLE_FIXTURE", "networkProbePerformed" to false,
            "workingMemoryWritten" to false, "elapsedTime" to "MODEL_COST_MS",
            "datasetKind" to "SYNTHETIC_WORLDS_NOT_INDEPENDENT_LIVE_NETWORKS"))
}
