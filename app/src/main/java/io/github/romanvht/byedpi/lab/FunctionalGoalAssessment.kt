package io.github.romanvht.byedpi.lab

/** Draft preferences only. Existing frozen plans and reports keep their stop rules. */
internal data class ResearchGoalDraft(val httpGoalEnabled: Boolean, val timeEnabled: Boolean)

internal fun resolveResearchGoalDraft(explicitHttpGoal: Boolean?, timeEnabled: Boolean,
                                      legacyGoalEnabled: Boolean): ResearchGoalDraft =
    ResearchGoalDraft(explicitHttpGoal ?: false,
        timeEnabled || (explicitHttpGoal == null && legacyGoalEnabled))

/** Shadow-only calculation. No producer of qualified application outcomes exists.
 * Fixture scores describe the supplied data and cannot grant application success.
 */
internal enum class FunctionalEvidenceSource { SYNTHETIC_FIXTURE, OWNER_OBSERVATION, DIAGNOSTIC_ONLY }
internal enum class FunctionalTrialOutcome { PASS, FAIL, UNKNOWN, INVALID }
internal enum class FunctionalGoalStatus { INVALID, INCOMPLETE, UNQUALIFIED, SHADOW_PASS, SHADOW_FAIL }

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
                                    val plan: FunctionalTrialPlan, val execution: FunctionalFixtureExecution)
internal data class FunctionalFixtureExecution(val runId: String, val blockId: String, val attemptId: String,
    val routeId: String)

internal enum class FunctionalReason { INVALID_PROFILE, INVALID_TRIAL_BINDING, REPLAY, INVALID_OUTCOME,
    UNSUPPORTED_SOURCE, MISSING_ROUNDS, UNKNOWN_OUTCOME, BELOW_THRESHOLD }
internal data class FunctionalCoverage(val operation: FunctionalScenario, val observedRounds: Int,
    val simulatedPasses: Int, val reasons: Set<FunctionalReason>)

internal data class FunctionalGoalAssessment(val status: FunctionalGoalStatus,
    val requiredScenarios: Int, val completeScenarios: Int,
    val successfulScenarios: Int, val simulatedQualityPercent: Double?,
    val coverage: List<FunctionalCoverage>, val reasons: Set<FunctionalReason>) {
    val scoringRevision: Int get() = 2
    val simulatedThresholdMet: Boolean get() = status == FunctionalGoalStatus.SHADOW_PASS
}

/** Frozen weights per mandatory FUNCTION, not per host or number of requests.
 * A failed mandatory threshold vetoes success; missing evidence is never zero.
 * Independent session identities per scenario prevent replay from becoming proof.
 * Optional scenarios never contribute to the mandatory goal.
 */
internal fun assessFunctionalGoal(scope: FunctionalScope, scenarios: List<FunctionalScenario>,
                                  trials: List<FunctionalTrial>): FunctionalGoalAssessment {
    val required = scenarios.filter { it.required }
    fun reject(reason: FunctionalReason) = FunctionalGoalAssessment(FunctionalGoalStatus.INVALID,
        required.size, 0, 0, null, emptyList(), setOf(reason))
    if (scope.profileId.isBlank() || scope.revision <= 0 || scope.contextId.isBlank() ||
        scope.strategyId.isBlank() || required.isEmpty() || scenarios.size > 64 ||
        scenarios.map { it.id }.toSet().size != scenarios.size ||
        scenarios.any { it.id.isBlank() || it.repeats !in 2..20 || it.minimumPasses !in 1..it.repeats || it.weight !in 1..100 }) {
        return reject(FunctionalReason.INVALID_PROFILE)
    }
    val byId = scenarios.associateBy { it.id }
    val orderedScenarios = scenarios.sortedBy { it.id }
    if (trials.size > scenarios.sumOf { it.repeats } ||
        trials.any { it.scope != scope || !it.plan.matches(orderedScenarios) || it.sessionId.isBlank() ||
            it.evidenceId.isBlank() || it.execution.runId.isBlank() || it.execution.attemptId.isBlank() ||
            it.execution.blockId.isBlank() || it.execution.routeId.isBlank() || it.round !in 1..(byId[it.scenarioId]?.repeats ?: 0) } ||
        trials.distinctBy { it.execution.runId to it.execution.routeId }.size > 1)
        return reject(FunctionalReason.INVALID_TRIAL_BINDING)
    val byRound = trials.groupBy { it.round }
    val rounds = byRound.values.map { it.first() }
    if (byRound.values.any { rows -> rows.any {
            it.execution != rows.first().execution || it.sessionId != rows.first().sessionId } } ||
        rounds.distinctBy { it.sessionId }.size != rounds.size ||
        rounds.distinctBy { it.execution.blockId }.size != rounds.size ||
        rounds.distinctBy { it.execution.attemptId }.size != rounds.size)
        return reject(FunctionalReason.INVALID_TRIAL_BINDING)
    val grouped = trials.groupBy { it.scenarioId }
    if (trials.distinctBy { it.evidenceId }.size != trials.size ||
        grouped.values.any { rows -> rows.distinctBy { it.round }.size != rows.size })
        return reject(FunctionalReason.REPLAY)

    val coverage = scenarios.map { op ->
        val rows = grouped[op.id].orEmpty()
        val passes = rows.count { it.source == FunctionalEvidenceSource.SYNTHETIC_FIXTURE &&
            it.outcome == FunctionalTrialOutcome.PASS }
        val issues = mutableSetOf<FunctionalReason>()
        if (rows.size < op.repeats) issues += FunctionalReason.MISSING_ROUNDS
        if (rows.any { it.outcome == FunctionalTrialOutcome.UNKNOWN }) issues += FunctionalReason.UNKNOWN_OUTCOME
        if (rows.any { it.outcome == FunctionalTrialOutcome.INVALID }) issues += FunctionalReason.INVALID_OUTCOME
        if (rows.any { it.source != FunctionalEvidenceSource.SYNTHETIC_FIXTURE }) issues += FunctionalReason.UNSUPPORTED_SOURCE
        if (issues.isEmpty() && passes < op.minimumPasses) issues += FunctionalReason.BELOW_THRESHOLD
        FunctionalCoverage(op, rows.size, passes, issues)
    }
    val core = coverage.filter { it.operation.required }
    val complete = core.filter { c -> c.reasons.all { it == FunctionalReason.BELOW_THRESHOLD } }
    val reasons = core.flatMap { it.reasons }.toSet()
    val status = when {
        FunctionalReason.INVALID_OUTCOME in reasons -> FunctionalGoalStatus.INVALID
        FunctionalReason.UNSUPPORTED_SOURCE in reasons -> FunctionalGoalStatus.UNQUALIFIED
        FunctionalReason.MISSING_ROUNDS in reasons || FunctionalReason.UNKNOWN_OUTCOME in reasons -> FunctionalGoalStatus.INCOMPLETE
        FunctionalReason.BELOW_THRESHOLD in reasons -> FunctionalGoalStatus.SHADOW_FAIL
        else -> FunctionalGoalStatus.SHADOW_PASS
    }
    val score = if (complete.size == required.size) core.sumOf {
        it.operation.weight * it.simulatedPasses.toDouble() / it.operation.repeats
    } * 100 / required.sumOf { it.weight } else null
    return FunctionalGoalAssessment(status, required.size, complete.size, core.count { it.reasons.isEmpty() },
        score, coverage, reasons)
}

/** Synthetic matched blocks only. Each arm uses separate attempts, sessions and evidence. */
internal enum class FunctionalShadowComparison { INCOMPARABLE, REQUIRED_REGRESSION, BELOW_GOAL, GAIN, NO_GAIN }
internal data class FunctionalFixtureArm(val strategyId: String, val attemptId: String, val sessionId: String)
internal data class FunctionalFixtureBlock(val id: String, val baseline: FunctionalFixtureArm,
    val candidate: FunctionalFixtureArm)

internal fun compareFunctionalFixtures(scope: FunctionalScope, candidateId: String,
    operations: List<FunctionalScenario>, runId: String, routeId: String, blocks: List<FunctionalFixtureBlock>,
    baseline: List<FunctionalTrial>, candidate: List<FunctionalTrial>): FunctionalShadowComparison {
    val reject = FunctionalShadowComparison.INCOMPARABLE
    if (candidateId == scope.strategyId || blocks.size != operations.maxOfOrNull { it.repeats } ||
        blocks.size !in 2..20 || blocks.distinctBy { it.id }.size != blocks.size) return reject
    val arms = blocks.flatMap { listOf(it.baseline, it.candidate) }
    if (arms.distinctBy { it.sessionId }.size != arms.size ||
        arms.distinctBy { it.attemptId }.size != arms.size) return reject
    val before = assessFunctionalGoal(scope, operations, baseline)
    val after = assessFunctionalGoal(scope.copy(strategyId = candidateId), operations, candidate)
    val oldScore = before.simulatedQualityPercent ?: return reject
    val newScore = after.simulatedQualityPercent ?: return reject
    fun matches(rows: List<FunctionalTrial>, candidateArm: Boolean) = rows.all { row ->
        val block = blocks[row.round - 1]
        val arm = if (candidateArm) block.candidate else block.baseline
        row.execution == FunctionalFixtureExecution(runId, block.id, arm.attemptId, routeId) &&
            row.scope.strategyId == arm.strategyId && row.sessionId == arm.sessionId
    }
    if (!matches(baseline, false) || !matches(candidate, true) ||
        (baseline + candidate).distinctBy { it.evidenceId }.size != baseline.size + candidate.size) return reject
    if (before.coverage.zip(after.coverage).any { (old, new) ->
            old.operation.required && new.simulatedPasses < old.simulatedPasses }) return FunctionalShadowComparison.REQUIRED_REGRESSION
    return when {
        !after.simulatedThresholdMet -> FunctionalShadowComparison.BELOW_GOAL
        newScore > oldScore -> FunctionalShadowComparison.GAIN
        else -> FunctionalShadowComparison.NO_GAIN
    }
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
