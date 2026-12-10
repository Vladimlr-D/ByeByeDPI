package io.github.romanvht.byedpi.lab

/**
 * V5 functional scoring math. Shadow/fixture until adapters can produce
 * independently qualified, route-bound scenario observations. This function
 * does not classify raw HTTP status codes or claim independence of blocks.
 */
internal enum class FunctionalOutcome {
    SUCCESS, FAILURE, REACHABLE_ONLY, INVALID, UNQUALIFIED, UNKNOWN,
}

internal data class FunctionalScenarioSpec(
    val id: String,
    val weight: Int, // zero denotes an optional diagnostic scenario
    val critical: Boolean,
    val plannedBlocks: Int,
)

internal data class FunctionalProfile(
    val id: String,
    val revision: Int,
    val scenarios: List<FunctionalScenarioSpec>,
    val criticalThresholdBasisPoints: Int = 9000,
) {
    fun isValid(): Boolean = id.isNotBlank() && revision > 0 &&
        criticalThresholdBasisPoints in 1..10000 &&
        scenarios.isNotEmpty() && scenarios.size <= 64 &&
        scenarios.map { it.id }.distinct().size == scenarios.size &&
        scenarios.all { it.id.isNotBlank() && it.weight in 0..100 &&
            it.plannedBlocks in 1..4096 && (!it.critical || it.weight > 0) } &&
        scenarios.sumOf { it.weight } == 100 && scenarios.any { it.critical }
}

/** Internal input from the future functional Evidence Gate, never a user-supplied success flag. */
internal data class FunctionalObservation(val scenarioId: String, val block: Int, val outcome: FunctionalOutcome)
internal data class FunctionalScenarioResult(
    val scenarioId: String,
    val planned: Int,
    val successful: Int,
    val failed: Int,
    val notQualified: Int,
    val missing: Int,
    val successPercent: Double?,
)
internal data class FunctionalQuality(
    val profileId: String,
    val profileRevision: Int,
    val qualityPercent: Double?,
    val availabilityPercent: Double?,
    val criticalSatisfied: Boolean?,
    val requiredScenariosQualified: Int,
    val requiredScenariosPlanned: Int,
    val requiredBlocksQualified: Int,
    val requiredBlocksPlanned: Int,
    val structuralError: Boolean,
    val scenarios: List<FunctionalScenarioResult>,
)

/**
 * Fixed denominator: a missing, invalid, reachable-only or unqualified block
 * cannot increase a score by disappearing from the denominator. The result is
 * unavailable until every weighted scenario has its declared valid blocks.
 * Optional scenarios are reported separately; they cannot raise core quality.
 * No confidence/confirmation claim is implied by a complete score.
 */
internal fun assessFunctionalQuality(profile: FunctionalProfile, observations: List<FunctionalObservation>): FunctionalQuality {
    require(profile.isValid())
    val specs = profile.scenarios.associateBy { it.id }
    val rows = observations.groupBy { it.scenarioId to it.block }
    val malformed = rows.any { (key, values) ->
        val spec = specs[key.first]
        spec == null || key.second !in 1..spec.plannedBlocks || values.size != 1
    }
    val results = profile.scenarios.map { spec ->
        val values = (1..spec.plannedBlocks).map { block -> rows[spec.id to block]?.singleOrNull()?.outcome }
        val successes = values.count { it == FunctionalOutcome.SUCCESS }
        val failures = values.count { it == FunctionalOutcome.FAILURE }
        val missing = values.count { it == null }
        val qualified = successes + failures
        FunctionalScenarioResult(spec.id, spec.plannedBlocks, successes, failures,
            spec.plannedBlocks - qualified - missing, missing,
            if (!malformed && qualified == spec.plannedBlocks) successes * 100.0 / spec.plannedBlocks else null)
    }
    val pairs = profile.scenarios.zip(results).filter { it.first.weight > 0 }
    val complete = !malformed && pairs.all { it.second.successPercent != null }
    return FunctionalQuality(profile.id, profile.revision,
        if (complete) pairs.sumOf { (spec, result) -> spec.weight * checkNotNull(result.successPercent) / 100.0 } else null,
        if (complete) pairs.sumOf { (spec, result) -> if (result.successful > 0) spec.weight.toDouble() else 0.0 } else null,
        if (complete) pairs.filter { it.first.critical }.all { (spec, result) ->
            result.successful.toLong() * 10000 >= spec.plannedBlocks.toLong() * profile.criticalThresholdBasisPoints
        } else null,
        pairs.count { it.second.successPercent != null }, pairs.size,
        pairs.sumOf { it.second.successful + it.second.failed }, pairs.sumOf { it.first.plannedBlocks },
        malformed, results)
}
