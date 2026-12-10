package io.github.romanvht.byedpi.lab

import androidx.annotation.Keep
import kotlin.math.ln
import kotlin.math.sqrt

@Keep
internal enum class PairedVerdict { IMPROVED, DEGRADED, PRACTICALLY_EQUIVALENT, INSUFFICIENT_EVIDENCE }
internal const val PAIRED_SCORING_METHOD = 1

internal data class ResearchPairDesign(
    val candidate: String,
    val comparisonOrdinal: Int,
    val plannedBlocks: Int,
    val margin: Double = 0.05,
    val methodVersion: Int = PAIRED_SCORING_METHOD,
) {
    init {
        require(isValid())
    }

    fun isValid(): Boolean {
        val command: String? = candidate
        return !command.isNullOrBlank() && comparisonOrdinal > 0 && plannedBlocks in 2..4096 &&
            margin > 0 && margin < 1 && methodVersion == PAIRED_SCORING_METHOD
    }

    fun baselineFirst(block: Int): Boolean = (block + comparisonOrdinal) % 2 == 0

    val rejectionLook: Int? get() = (plannedBlocks / 2).takeIf { it >= 2 }
}

internal data class ResearchPairMember(val design: ResearchPairDesign, val block: Int, val baseline: Boolean) {
    fun isValid(): Boolean {
        val registered: ResearchPairDesign? = design
        return registered != null && registered.isValid() && block in 1..registered.plannedBlocks
    }
}
@Keep
internal data class ScenarioEffect(val scenario: String, val resourceOrdinal: Int, val mean: Double, val lower: Double, val upper: Double)
@Keep
internal enum class ConfirmationLook { NOT_REACHED, INTERIM, FINAL }

@Keep
internal data class ResearchPairedDecision(
    val verdict: PairedVerdict,
    val plannedBlocks: Int,
    val validBlocks: Int,
    val excludedBlocks: Int,
    val effects: List<ScenarioEffect>,
    val assessedLook: ConfirmationLook = ConfirmationLook.NOT_REACHED,
) {
    val earlyRejection: Boolean
        get() = assessedLook == ConfirmationLook.INTERIM && verdict == PairedVerdict.DEGRADED
}

/** Each independent A/B or B/A block is one sample. Repeats inside a block do not increase n. */
internal fun ResearchReport.evaluatePairs(design: ResearchPairDesign, rows: List<ResearchMeasurement>): ResearchPairedDecision {
    if (!design.isValid()) return ResearchPairedDecision(PairedVerdict.INSUFFICIENT_EVIDENCE, 0, 0, 0, emptyList())
    val blocks = rows.filter { it.pair?.design == design }.groupBy { checkNotNull(it.pair).block }
    val mandatory = plan.resources.withIndex().filterNot { it.value.category.isOptionalResearchCategory() }
    val eligible = mutableListOf<List<Double>>()
    val seenAttempts = mutableSetOf<String>()
    val seenWorkers = mutableSetOf<String>()
    val seenControl = mutableSetOf<String>()
    var commonOrigin: ResearchMeasurementOrigin? = null
    var commonProfile: ResearchProfile? = null
    var commonGeneration: Int? = null
    var commonControl: ResearchControlScope? = null
    var commonScoring: Int? = null
    var excluded = 0
    for ((slot, pair) in blocks) {
        val receipts = pair.map { it.routeEvidence(this) }
        val scopes = receipts.mapNotNull { it?.controlScope() }
        val controls = receipts.filterNotNull().flatMap(ResearchRouteReceipt::controlIds)
        val origin = pair.firstOrNull()?.origin
        val profile = pair.firstOrNull()?.profile
        val generation = pair.firstOrNull()?.generation
        val scoring = pair.firstOrNull()?.scoringVersion
        val baselineFirst = design.baselineFirst(slot)
        val valid = slot in 1..design.plannedBlocks && pair.size == 2 && mandatory.isNotEmpty() &&
            pair[0].pair?.baseline == baselineFirst && pair[1].pair?.baseline == !baselineFirst &&
            receipts.all { it != null } && origin != null &&
            scopes.size == 2 && scopes[0] == scopes[1] && (commonControl == null || commonControl == scopes[0]) &&
            (commonOrigin == null || commonOrigin == origin) && (commonProfile == null || commonProfile == profile) &&
            (commonGeneration == null || commonGeneration == generation) &&
            scoring.isSupportedAdaptiveScoring() && (commonScoring == null || commonScoring == scoring) &&
            pair.all { row ->
                row.origin == origin && row.profile == profile && row.generation == generation &&
                    row.scoringVersion == scoring &&
                    row.phase == ResearchPhase.VALIDATION && row.expectedResources == plan.resources &&
                    row.command == (if (row.pair?.baseline == true) plan.baseline.trim() else design.candidate)
            } &&
            pair.all { row -> row.evidenceOutcomes(this).let { it.isNotEmpty() && EvidenceOutcome.INVALID !in it } } &&
            receipts.mapNotNull { it?.task?.attemptId }.let { it.toSet().size == 2 && it.none(seenAttempts::contains) } &&
            receipts.mapNotNull { it?.task?.workerInstanceId }.let { it.toSet().size == 2 && it.none(seenWorkers::contains) } &&
            controls.toSet().size == controls.size && controls.none(seenControl::contains)
        if (!valid) {
            excluded++
            continue
        }
        commonOrigin = origin
        commonProfile = profile
        commonGeneration = generation
        commonControl = scopes.first()
        commonScoring = scoring
        seenControl.addAll(controls)
        for (proof in receipts.filterNotNull()) {
            seenAttempts.add(proof.task.attemptId)
            seenWorkers.add(proof.task.workerInstanceId)
        }
        val a = pair[if (baselineFirst) 0 else 1].probes.groupBy { ResearchResource(it.url, it.category) }
        val b = pair[if (baselineFirst) 1 else 0].probes.groupBy { ResearchResource(it.url, it.category) }
        eligible.add(mandatory.map { (_, resource) ->
            val before = a.getValue(resource)
            val after = b.getValue(resource)
            (after.count(ResearchProbe::success) - before.count(ResearchProbe::success)).toDouble() / before.size
        })
    }
    val finalLook = eligible.size == design.plannedBlocks
    val rejectionLook = design.rejectionLook?.let { look ->
        eligible.size == look && blocks.keys.all { it in 1..look }
    } == true
    if ((!finalLook && !rejectionLook) || excluded != 0) {
        return ResearchPairedDecision(PairedVerdict.INSUFFICIENT_EVIDENCE, design.plannedBlocks,
            eligible.size, excluded, emptyList())
    }
    val index = design.comparisonOrdinal.toDouble()
    // Spend alpha across comparisons, mandatory resources and both predeclared looks.
    val looks = if (design.rejectionLook == null) 1 else 2
    val alpha = 0.05 / (index * (index + 1) * mandatory.size * looks)
    val effects = mandatory.mapIndexed { scenarioIndex, (resourceIndex, resource) ->
        val interval = boundedMeanInterval(eligible.map { it[scenarioIndex] }, alpha)
        ScenarioEffect(resource.category, resourceIndex + 1, interval.mean, interval.lower, interval.upper)
    }
    val verdict = when {
        effects.any { it.upper < -design.margin } -> PairedVerdict.DEGRADED
        !finalLook -> PairedVerdict.INSUFFICIENT_EVIDENCE
        effects.all { it.lower >= -design.margin } && effects.any { it.lower > design.margin } -> PairedVerdict.IMPROVED
        effects.all { it.lower >= -design.margin && it.upper <= design.margin } -> PairedVerdict.PRACTICALLY_EQUIVALENT
        else -> PairedVerdict.INSUFFICIENT_EVIDENCE
    }
    return ResearchPairedDecision(verdict, design.plannedBlocks, eligible.size, excluded, effects,
        if (finalLook) ConfirmationLook.FINAL else ConfirmationLook.INTERIM)
}

internal fun ResearchReport.confirmedPairedCandidate(design: ResearchPairDesign, rows: List<ResearchMeasurement>): ResearchMeasurement? =
    rows.takeIf { evaluatePairs(design, it).verdict == PairedVerdict.IMPROVED }
        ?.filter { it.pair?.design == design && it.pair?.baseline == false }
        ?.minByOrNull(::ranking)


internal data class BoundedMeanInterval(val mean: Double, val lower: Double, val upper: Double)

/** The tighter of two bounds, each budgeted half of the stated error probability. */
internal fun boundedMeanInterval(sample: List<Double>, alpha: Double): BoundedMeanInterval {
    require(sample.size >= 2 && sample.all { it in -1.0..1.0 } && alpha in 0.0..1.0 && alpha > 0.0)
    val log = ln(4.0 / alpha)
    val mean = sample.average()
    val variance = sample.sumOf { (it - mean) * (it - mean) } / (sample.size - 1)
    val hoeffding = sqrt(2.0 * log / sample.size)
    val bernstein = sqrt(2.0 * variance * log / sample.size) + 14.0 * log / (3.0 * (sample.size - 1))
    val radius = minOf(hoeffding, bernstein)
    return BoundedMeanInterval(mean, (mean - radius).coerceAtLeast(-1.0), (mean + radius).coerceAtMost(1.0))
}
