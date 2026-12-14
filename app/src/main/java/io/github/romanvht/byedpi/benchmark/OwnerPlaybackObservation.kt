package io.github.romanvht.byedpi.benchmark

import io.github.romanvht.byedpi.lab.FunctionalScope
import io.github.romanvht.byedpi.lab.MORPHE_FUNCTIONAL_PROFILE_ID
import io.github.romanvht.byedpi.lab.MORPHE_OWNER_OBSERVATION_REVISION
import io.github.romanvht.byedpi.lab.OwnerCalibrationSession
import io.github.romanvht.byedpi.lab.OwnerCalibrationStatus
import io.github.romanvht.byedpi.lab.OwnerObservationOutcome
import io.github.romanvht.byedpi.lab.assessMorpheOwnerCalibration
import io.github.romanvht.byedpi.lab.morpheOwnerCoreFunctions
import io.github.romanvht.byedpi.lab.morpheOwnerOptionalFunctions

internal const val OWNER_PLAYBACK_TEST_ID = "manual.morphe.owner-calibration.v2"

internal const val OWNER_CONTINUITY_ID = "continuity_180s"

internal enum class OwnerContinuityDetail {
    UNSPECIFIED, STALLED, QUALITY_DROPPED, WINDOW_NOT_COMPLETED, OTHER;

    fun fits(outcome: OwnerObservationOutcome): Boolean = when (this) {
        UNSPECIFIED -> true
        WINDOW_NOT_COMPLETED -> outcome == OwnerObservationOutcome.UNOBSERVED
        STALLED, QUALITY_DROPPED, OTHER ->
            outcome == OwnerObservationOutcome.PARTIAL || outcome == OwnerObservationOutcome.FAIL
    }
}

internal data class OwnerPlaybackAnswers(
    val outcomes: Map<String, OwnerObservationOutcome>,
    val continuityDetail: OwnerContinuityDetail = OwnerContinuityDetail.UNSPECIFIED,
)

/** The assertion means the form was recorded, never that a media operation passed. */
internal fun ownerPlaybackObservation(attemptId: String, answers: OwnerPlaybackAnswers): Observation {
    val observations = answers.outcomes
    val scope = FunctionalScope(MORPHE_FUNCTIONAL_PROFILE_ID, MORPHE_OWNER_OBSERVATION_REVISION,
        "owner-observation-only", "unbound")
    val session = OwnerCalibrationSession(scope, attemptId, observations.toMap())
    val summary = assessMorpheOwnerCalibration(scope, listOf(session))
    if (summary.status == OwnerCalibrationStatus.INVALID) throw BenchmarkBlocked("USER_OBSERVATION_UNAVAILABLE")
    val ordered = (morpheOwnerCoreFunctions + morpheOwnerOptionalFunctions).associateWith {
        observations[it] ?: OwnerObservationOutcome.UNOBSERVED
    }
    val continuity = ordered.getValue(OWNER_CONTINUITY_ID)
    val detail = answers.continuityDetail.takeIf { it.fits(continuity) } ?: OwnerContinuityDetail.UNSPECIFIED
    val recorded = benchmarkJson.toJsonTree(mapOf("ownerObservationRecorded" to true))
    return Observation(OWNER_PLAYBACK_TEST_ID, recorded, recorded, benchmarkJson.toJsonTree(mapOf(
        "profileId" to scope.profileId, "revision" to scope.revision, "observationStatus" to summary.status.name,
        "sessionId" to attemptId, "ownerObservations" to ordered.mapValues { it.value.name },
        "source" to "user_observation", "continuityTargetSeconds" to 180,
        "continuityObservation" to mapOf("detail" to detail.name),
        "networkTelemetryRecorded" to false, "strategyBound" to false,
        "qualifiedAutomatedEvidence" to false, "eligibleForMemory" to false)))
}
