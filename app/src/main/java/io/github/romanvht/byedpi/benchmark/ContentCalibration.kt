package io.github.romanvht.byedpi.benchmark

import io.github.romanvht.byedpi.lab.ResearchPlan
import io.github.romanvht.byedpi.lab.ResearchResource
import io.github.romanvht.byedpi.lab.ResourceContentContract

internal const val CONTENT_CALIBRATION_ID = "youtube-content-calibration"
internal const val CONTENT_CALIBRATION_REVISION = 1

private fun calibrationTargets() = youtubePublicPathTargets().filter {
    it.id in setOf("candidate-embed", "candidate-thumbnail")
}

internal fun contentCalibrationResources(): List<ResearchResource> = calibrationTargets().map { it.resource() }

/** Explicit manual mode only, exact ordered public targets. A similar user list,
 * legacy report, changed target or search plan cannot activate these contracts.
 * This is calibration, not permission to promote a functional goal. */
internal fun validContentCalibration(plan: ResearchPlan): Boolean =
    plan.contentCalibrationRevision == null ||
        plan.contentCalibrationRevision == CONTENT_CALIBRATION_REVISION &&
        plan.manualCommands != null && !plan.improve &&
        plan.context?.selectedListIds == listOf(CONTENT_CALIBRATION_ID) &&
        plan.resources == contentCalibrationResources()

internal fun contentCalibrationContracts(plan: ResearchPlan): Map<ResearchResource, ResourceContentContract> {
    if (plan.contentCalibrationRevision == null || !validContentCalibration(plan)) return emptyMap()
    return calibrationTargets().mapNotNull { target ->
        catalogResourceContentContract(target)?.let { target.resource() to it }
    }.toMap()
}
