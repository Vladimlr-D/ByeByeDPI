package io.github.romanvht.byedpi.lab

/** Draft preferences only. Existing frozen plans and reports keep their stop rules. */
internal data class ResearchGoalDraft(val httpGoalEnabled: Boolean, val timeEnabled: Boolean)

internal fun resolveResearchGoalDraft(explicitHttpGoal: Boolean?, timeEnabled: Boolean,
                                      legacyGoalEnabled: Boolean): ResearchGoalDraft =
    ResearchGoalDraft(explicitHttpGoal ?: false,
        timeEnabled || (explicitHttpGoal == null && legacyGoalEnabled))

/**
 * Higher-level assessment contract for the existing shared scorer. HTTP reachability
 * is not a functional outcome. No production adapter is authorized by this type.
 * Callers must supply qualified, route-bound evidence, not infer it from HTTP,
 * or convert user observations to automated evidence. WIP: not used for active
 * ranking, termination, or Memory until integration/physical qualification.
 */
internal enum class FunctionalEvidenceSource { QUALIFIED_AUTOMATED, OWNER_OBSERVATION, DIAGNOSTIC_ONLY }
internal enum class FunctionalTrialOutcome { PASS, FAIL, INVALID }
internal enum class FunctionalGoalStatus { INVALID, INCOMPLETE, UNQUALIFIED, CONFIRMED_PASS, CONFIRMED_FAIL }

internal data class FunctionalScope(val profileId: String, val revision: Int,
                                    val contextId: String, val strategyId: String)
internal data class FunctionalScenario(val id: String, val required: Boolean,
                                       val repeats: Int, val minimumPasses: Int, val weight: Int = 1)
/** Capture at collection time. Operation order does not affect scoring. */
internal class FunctionalTrialPlan(scenarios: List<FunctionalScenario>) {
    private val frozen = scenarios.sortedBy { it.id }
    fun matches(orderedScenarios: List<FunctionalScenario>) = frozen == orderedScenarios
}

internal data class FunctionalTrial(val scope: FunctionalScope, val scenarioId: String,
                                    val round: Int, val sessionId: String, val evidenceId: String,
                                    val source: FunctionalEvidenceSource, val outcome: FunctionalTrialOutcome,
                                    val plan: FunctionalTrialPlan)
internal data class FunctionalGoalAssessment(val status: FunctionalGoalStatus,
    val requiredScenarios: Int, val qualifiedScenarios: Int,
    val successfulScenarios: Int, val qualityPercent: Double?) {
    val meetsGoal: Boolean get() = status == FunctionalGoalStatus.CONFIRMED_PASS
}

/** Frozen weights per mandatory FUNCTION, not per host or number of requests.
 * A failed mandatory threshold vetoes success; missing evidence is never zero.
 * Independent session identities per scenario prevent replay from becoming proof.
 * Optional scenarios never contribute to the mandatory goal.
 */
internal fun assessFunctionalGoal(scope: FunctionalScope, scenarios: List<FunctionalScenario>,
                                  trials: List<FunctionalTrial>): FunctionalGoalAssessment {
    val required = scenarios.filter { it.required }
    fun result(status: FunctionalGoalStatus, qualified: Int = 0, passed: Int = 0,
               score: Double? = null) =
        FunctionalGoalAssessment(status, required.size, qualified, passed, score)
    if (scope.profileId.isBlank() || scope.revision <= 0 || scope.contextId.isBlank() ||
        scope.strategyId.isBlank() || required.isEmpty() || scenarios.size > 64 ||
        scenarios.map { it.id }.toSet().size != scenarios.size ||
        scenarios.any { it.id.isBlank() || it.repeats !in 2..20 || it.minimumPasses !in 1..it.repeats || it.weight !in 1..100 }) {
        return result(FunctionalGoalStatus.INVALID)
    }
    val byId = scenarios.associateBy { it.id }
    val orderedScenarios = scenarios.sortedBy { it.id }
    if (trials.size > scenarios.sumOf { it.repeats } ||
        trials.any { it.scope != scope || !it.plan.matches(orderedScenarios) || it.sessionId.isBlank() || it.evidenceId.isBlank() ||
            it.round !in 1..(byId[it.scenarioId]?.repeats ?: 0) } ||
        trials.map { it.evidenceId }.toSet().size != trials.size ||
        trials.map { it.scenarioId to it.round }.toSet().size != trials.size) {
        return result(FunctionalGoalStatus.INVALID)
    }
    val grouped = trials.groupBy { it.scenarioId }
    if (grouped.values.any { rows -> rows.map { it.sessionId }.toSet().size != rows.size }) {
        return result(FunctionalGoalStatus.INVALID)
    }
    var qualified = 0
    var passed = 0
    var utility = 0.0
    var invalid = false
    var incomplete = false
    var unqualified = false
    for (scenario in required) {
        val rows = grouped[scenario.id].orEmpty()
        if (rows.any { it.outcome == FunctionalTrialOutcome.INVALID }) {
            invalid = true
            continue
        }
        if (rows.any { it.source != FunctionalEvidenceSource.QUALIFIED_AUTOMATED }) {
            unqualified = true
            continue
        }
        if (rows.size != scenario.repeats) {
            incomplete = true
            continue
        }
        val successes = rows.count { it.outcome == FunctionalTrialOutcome.PASS }
        qualified++
        if (successes >= scenario.minimumPasses) passed++
        utility += scenario.weight * successes.toDouble() / scenario.repeats
    }
    val status = when {
        invalid -> FunctionalGoalStatus.INVALID
        unqualified -> FunctionalGoalStatus.UNQUALIFIED
        incomplete -> FunctionalGoalStatus.INCOMPLETE
        passed == required.size -> FunctionalGoalStatus.CONFIRMED_PASS
        else -> FunctionalGoalStatus.CONFIRMED_FAIL
    }
    return result(status, qualified, passed,
        if (qualified == required.size) 100.0 * utility / required.sumOf { it.weight } else null)
}

/** Owner calibration is a distinct, single-session evidence tier. It cannot
 * satisfy FunctionalGoalAssessment, certify a route or feed Adaptive Memory. */
internal data class OwnerFunctionalAssessment(
    val observedFunctions: Int, val requiredFunctions: Int,
    val reportedQualityPercent: Double?, val allRequiredPassed: Boolean?,
)

internal const val MORPHE_FUNCTIONAL_PROFILE_ID = "morphe-4k-owner-calibration"
internal const val MORPHE_FUNCTIONAL_PROFILE_REVISION = 1

internal val morpheFunctionalScenarios = listOf(
    FunctionalScenario("playback_4k", true, 3, 3, 35),
    FunctionalScenario("stall_free", true, 3, 3, 25),
    FunctionalScenario("thumbnails", true, 3, 3, 15),
    FunctionalScenario("startup_feed", true, 3, 3, 15),
    FunctionalScenario("seek_switch", true, 3, 3, 10),
)

internal data class MorpheOwnerObservation(
    val playback4k: Boolean, val previews: Boolean, val stallFree: Boolean? = null,
    val startupFeed: Boolean? = null, val seekSwitch: Boolean? = null,
) {
    fun observations(): Map<String, Boolean?> = linkedMapOf(
        "playback_4k" to playback4k, "stall_free" to stallFree,
        "thumbnails" to previews, "startup_feed" to startupFeed, "seek_switch" to seekSwitch,
    )
    fun assessment() = assessOwnerFunctionalObservation(morpheFunctionalScenarios, observations())
}

internal fun assessOwnerFunctionalObservation(
    scenarios: List<FunctionalScenario>, observations: Map<String, Boolean?>,
): OwnerFunctionalAssessment {
    val required = scenarios.filter { it.required }
    val observed = required.count { observations[it.id] != null }
    // A missing operation is unknown, not zero. Keep the denominator fixed.
    if (required.isEmpty() || scenarios.size > 64 ||
        scenarios.map { it.id }.distinct().size != scenarios.size ||
        scenarios.any { it.id.isBlank() || it.weight !in 1..100 } ||
        observations.keys.any { key -> scenarios.none { it.id == key } } ||
        observed != required.size)
        return OwnerFunctionalAssessment(observed, required.size, null, null)
    val weight = required.sumOf { it.weight }
    val passed = required.filter { observations[it.id] == true }
    return OwnerFunctionalAssessment(observed, required.size,
        100.0 * passed.sumOf { it.weight } / weight, passed.size == required.size)
}

/** Revision 2 of owner-only Morphe calibration. No fixed utility weights,
 * no automatic FunctionalTrial conversion and no ranking/Memory authority.
 * The original revision-1 Boolean contract remains readable and unchanged.
 */
internal const val MORPHE_OWNER_OBSERVATION_REVISION = 2

internal enum class OwnerObservationOutcome { PASS, PARTIAL, FAIL, UNOBSERVED }
internal enum class OwnerCalibrationStatus {
    INVALID, NO_OBSERVATIONS, INCOMPLETE, OBSERVED_FAILURE, OBSERVED_UNSTABLE, OBSERVED_PASS
}

internal val morpheOwnerCoreFunctions = listOf("startup_feed", "thumbnails",
    "playback_4k_start", "continuity_180s", "seek")
internal val morpheOwnerOptionalFunctions = listOf("sponsorblock")

internal data class OwnerCalibrationSession(
    val scope: FunctionalScope,
    val sessionId: String,
    val observations: Map<String, OwnerObservationOutcome>,
)

internal data class OwnerFunctionCounts(
    val passed: Int, val partial: Int, val failed: Int, val unobserved: Int,
)

internal data class OwnerCalibrationSummary(
    val status: OwnerCalibrationStatus,
    val sessions: Int,
    val allCorePassedSessions: Int,
    val core: Map<String, OwnerFunctionCounts>,
    val optional: Map<String, OwnerFunctionCounts>,
)

/** Summarize only the selected owner-observation cohort. One session is
 * allowed but never qualifies automatic evidence or establishes stability.
 * A partial observation is distinct from failure and unknown; optional
 * functions cannot compensate for a failed or partial core operation.
 */
internal fun assessMorpheOwnerCalibration(scope: FunctionalScope,
                                         sessions: List<OwnerCalibrationSession>): OwnerCalibrationSummary {
    val allowed = morpheOwnerCoreFunctions + morpheOwnerOptionalFunctions
    if (scope.profileId != MORPHE_FUNCTIONAL_PROFILE_ID ||
        scope.revision != MORPHE_OWNER_OBSERVATION_REVISION ||
        scope.contextId.isBlank() || scope.strategyId.isBlank() ||
        sessions.size > 20 || sessions.any { session ->
            session.scope != scope || session.sessionId.isBlank() ||
                session.observations.keys.any { it !in allowed }
        } || sessions.map { it.sessionId }.toSet().size != sessions.size) {
        return OwnerCalibrationSummary(OwnerCalibrationStatus.INVALID, 0, 0, emptyMap(), emptyMap())
    }
    fun counts(ids: List<String>) = ids.associateWith { id ->
        val values = sessions.map { it.observations[id] ?: OwnerObservationOutcome.UNOBSERVED }
        OwnerFunctionCounts(values.count { it == OwnerObservationOutcome.PASS },
            values.count { it == OwnerObservationOutcome.PARTIAL },
            values.count { it == OwnerObservationOutcome.FAIL },
            values.count { it == OwnerObservationOutcome.UNOBSERVED })
    }
    val core = counts(morpheOwnerCoreFunctions)
    val optional = counts(morpheOwnerOptionalFunctions)
    val allCorePassed = sessions.count { session ->
        morpheOwnerCoreFunctions.all { session.observations[it] == OwnerObservationOutcome.PASS }
    }
    val status = when {
        sessions.isEmpty() || core.values.all { it.unobserved == sessions.size } ->
            OwnerCalibrationStatus.NO_OBSERVATIONS
        core.values.any { it.failed > 0 } -> OwnerCalibrationStatus.OBSERVED_FAILURE
        core.values.any { it.partial > 0 } -> OwnerCalibrationStatus.OBSERVED_UNSTABLE
        core.values.any { it.unobserved > 0 } -> OwnerCalibrationStatus.INCOMPLETE
        else -> OwnerCalibrationStatus.OBSERVED_PASS
    }
    return OwnerCalibrationSummary(status, sessions.size, allCorePassed, core, optional)
}
