package io.github.romanvht.byedpi.lab

internal enum class ExactObjectStudyRole { REFERENCE_BEFORE, CANDIDATE, REFERENCE_AFTER }
internal data class ExactObjectStudyMember(val scenarioId: String, val block: Int, val role: ExactObjectStudyRole)
internal data class ExactObjectStudyBlock(val contract: ExactHttpObjectContract, val block: Int)

/** A controlled, predeclared object-transfer profile, not an app playback profile. */
internal data class ExactObjectStudyDesign(
    val profile: FunctionalProfile,
    val contracts: List<ExactHttpObjectContract>,
    val reference: String,
    val candidate: String,
) {
    fun isValidFor(plan: ResearchPlan): Boolean = runCatching {
        profile.isValid() && profile.id.startsWith("object-") &&
            profile.scenarios.all { it.id.startsWith("object-") } &&
            profile.scenarios.sumOf { it.plannedBlocks } <= 128 &&
            contracts.size == profile.scenarios.size &&
            contracts.map { it.scenarioId }.toSet() == profile.scenarios.map { it.id }.toSet() &&
            contracts.map { it.id }.distinct().size == contracts.size &&
            contracts.map { it.resource }.distinct().size == contracts.size &&
            contracts.all { it.isValidAt(it.validFromMs) } &&
            plan.resources == contracts.map { it.resource } &&
            plan.profile?.let { it.repeats == 1 && it.parallelism in 1..16 && it.timeoutSeconds in 1..60 } == true &&
            plan.manualCommands == listOf(candidate) && !plan.improve &&
            plan.stopRules == null && plan.maxProbes > 0 && plan.durationSeconds > 0 &&
            StrategyArguments.parse(reference).original == reference &&
            StrategyArguments.parse(candidate).original == candidate
    }.getOrDefault(false)

    fun blocks(): List<ExactObjectStudyBlock> {
        val byScenario = contracts.associateBy { it.scenarioId }
        return profile.scenarios.flatMap { spec -> (1..spec.plannedBlocks).map {
            ExactObjectStudyBlock(byScenario.getValue(spec.id), it)
        } }
    }
}

internal data class ExactObjectStudyResult(
    val scope: String = "EXACT_HTTP_OBJECT_TRANSFER",
    val structuralError: Boolean,
    val quality: FunctionalQuality?,
    val qualifications: List<FunctionalObservation>,
)

/**
 * Derive a shadow result from the immutable schedule and canonical committed
 * rows, not from externally supplied success flags. A reference on both sides
 * of each candidate is required. No row, attempt, worker or receipt can be
 * reused across blocks. Completeness does not imply statistical independence
 * beyond the checked execution identities, or application functionality.
 */
internal fun ResearchReport.exactObjectStudyResult(): ExactObjectStudyResult? {
    val design = objectStudy ?: return null
    fun rejected() = ExactObjectStudyResult(structuralError = true, quality = null, qualifications = emptyList())
    if (!design.isValidFor(plan)) return rejected()
    val schedule = design.blocks().flatMap { block -> ExactObjectStudyRole.entries.map { role ->
        ExactObjectStudyMember(block.contract.scenarioId, block.block, role)
    } }
    if (measurements.size > schedule.size || measurements.map { it.objectStudyMember } != schedule.take(measurements.size))
        return rejected()
    val receipts = measurements.map { it.routeEvidence(this) ?: return rejected() }
    if (receipts.isNotEmpty()) {
        val evidence = receipts.flatMap(ResearchRouteReceipt::controlIds)
        if (receipts.map { it.task.attemptId }.distinct().size != receipts.size ||
            receipts.map { it.task.workerInstanceId }.distinct().size != receipts.size ||
            evidence.distinct().size != evidence.size ||
            receipts.map { it.controlScope() }.distinct().size != 1 ||
            measurements.map { it.origin }.distinct().size != 1) return rejected()
    }
    val observed = mutableListOf<FunctionalObservation>()
    val profile = requireNotNull(plan.profile)
    for ((index, block) in design.blocks().withIndex()) {
        val start = index * 3
        val rows = measurements.subList(minOf(start, measurements.size), minOf(start + 3, measurements.size))
        if (rows.any { row ->
            val role = row.objectStudyMember?.role
            val command = if (role == ExactObjectStudyRole.CANDIDATE) design.candidate else design.reference
            row.command != command || row.phase != ResearchPhase.CONTROL || row.generation != index + 1 ||
                row.profile != profile || row.expectedResources != listOf(block.contract.resource) || row.pair != null
        }) return rejected()
        if (rows.size < 3) break
        val (before, candidate, after) = rows
        val times = rows.map { it.observedAtMs }
        val outcome = if (times.any { it == null } ||
            checkNotNull(times[0]) >= checkNotNull(times[1]) || checkNotNull(times[1]) >= checkNotNull(times[2])) {
            FunctionalOutcome.UNQUALIFIED
        } else if (qualifyExactObject(this, block.contract, before, after).outcome != FunctionalOutcome.SUCCESS) {
            FunctionalOutcome.UNQUALIFIED
        } else qualifyExactObject(this, block.contract, before, candidate).outcome
        observed += FunctionalObservation(block.contract.scenarioId, block.block, outcome)
    }
    return ExactObjectStudyResult(structuralError = false, quality = assessFunctionalQuality(design.profile, observed),
        qualifications = observed)
}
