package io.github.romanvht.byedpi.benchmark

import io.github.romanvht.byedpi.lab.ResearchPlan
import io.github.romanvht.byedpi.lab.ResearchResource
import io.github.romanvht.byedpi.lab.ResourceContentContract
import io.github.romanvht.byedpi.lab.*

internal const val CONTENT_CALIBRATION_ID = "youtube-content-calibration"
internal const val CONTENT_CALIBRATION_REVISION = 1
internal const val CONTENT_SEARCH_ID = "youtube-content-search-pilot"
internal const val CONTENT_SEARCH_REVISION = 1

private fun calibrationTargets() = youtubePublicPathTargets().filter {
    it.id in setOf("candidate-embed", "candidate-thumbnail")
}

internal fun contentCalibrationResources(): List<ResearchResource> = calibrationTargets().map { it.resource() }

/** Explicit manual or bounded search pilot, exact ordered public targets.
 * No ordinary list, historical plan or altered URL can activate this scope. */
internal fun validContentCalibration(plan: ResearchPlan): Boolean {
    if (plan.contentSearchRevision != null) return plan.contentSearchRevision == CONTENT_SEARCH_REVISION &&
        plan.contentCalibrationRevision == null && plan.manualCommands == null &&
        plan.context?.selectedListIds == listOf(CONTENT_SEARCH_ID) &&
        plan.resources == contentCalibrationResources() &&
        plan.stopRules?.stabilityTenths == null &&
        plan.stopRules?.timeSeconds?.let { it in 1..86400 } == true &&
        plan.searchSignalVersion == SEARCH_SIGNAL_VERSION
    return plan.contentCalibrationRevision == null ||
        plan.contentCalibrationRevision == CONTENT_CALIBRATION_REVISION &&
        plan.manualCommands != null && !plan.improve &&
        plan.context?.selectedListIds == listOf(CONTENT_CALIBRATION_ID) &&
        plan.resources == contentCalibrationResources()
}

internal fun contentCalibrationContracts(plan: ResearchPlan): Map<ResearchResource, ResourceContentContract> {
    if ((plan.contentCalibrationRevision == null && plan.contentSearchRevision == null) || !validContentCalibration(plan)) return emptyMap()
    return calibrationTargets().mapNotNull { target ->
        catalogResourceContentContract(target)?.let { target.resource() to it }
    }.toMap()
}

/** Bounded content diagnostic only: a verified HTTP page sample and a JPEG
 * prefix. These are not playback, full decode, QoE or functional reliability. */
internal data class ContentCalibrationAssessment(
    val pagePasses: Int, val imagePasses: Int, val repeats: Int,
) {
    val rating: Double get() = 50.0 * (pagePasses + imagePasses) / repeats
    val allPassed: Boolean get() = pagePasses == repeats && imagePasses == repeats
}

/** Raw evidence is preserved. No score for incomplete or contradictory
 * evidence; valid negative outcomes count as zero. Scope/route validity is
 * supplied by the enclosing report, never derived from the JPEG marker. */
internal fun assessContentCalibration(plan: ResearchPlan, row: ResearchMeasurement,
                                      validity: MeasurementValidity): ContentCalibrationAssessment? {
    if (validity != MeasurementValidity.VALID || !validContentCalibration(plan) ||
        plan.contentCalibrationRevision == null && plan.contentSearchRevision == null) return null
    if (row.phase !in (if (plan.manualCommands != null) setOf(ResearchPhase.MANUAL)
        else setOf(ResearchPhase.SCREENING, ResearchPhase.COMPARISON, ResearchPhase.VALIDATION))) return null
    val resources = contentCalibrationResources()
    val repeats = row.profile.repeats
    val deadline = row.profile.timeoutSeconds * 1000L
    if (row.expectedResources != resources || repeats !in 1..100 || deadline !in 1..60_000 ||
        row.probes.size != resources.size * repeats) return null
    val slots = mutableSetOf<Int>()
    var pagePasses = 0
    var imagePasses = 0
    for (probe in row.probes) {
        val resource = ResearchResource(probe.url, probe.category)
        val index = resources.indexOf(resource)
        val repeat = probe.repeatOrdinal ?: return null
        val slot = probe.plannedOrdinal ?: return null
        if (index < 0 || repeat !in 1..repeats || slot != index * repeats + repeat ||
            !slots.add(slot) || probe.deadlineMs?.toLong() != deadline ||
            probe.executionFault != null || probe.failure in setOf(ProbeFailure.IO, ProbeFailure.SOCKS) ||
            probe.elapsedMs < 0 || probe.pathStage == null || probe.pathStage == ResearchPathStage.UNKNOWN) return null
        val sample = probe.success && probe.failure == null && probe.socksReplyCode == 0 &&
            probe.pathStage == ResearchPathStage.DESTINATION_HTTP && probe.statusCode in setOf(200, 206) &&
            probe.transportDetail == "HTTP_SAMPLE_VERIFIED" && probe.elapsedMs <= deadline && probe.bytes > 0
        if (probe.success != sample) return null
        val observation = probe.contentObservation
        if (index == 0) {
            if (observation != null) return null
            if (sample) pagePasses++
        } else {
            if (observation?.contractId != "youtube.thumbnail.jpeg-prefix.v1") return null
            when (observation.outcome) {
                ResourceHttpOutcome.CONTENT_PREFIX_VERIFIED -> {
                    if (!sample || observation.contentCheck != "JPEG_PREFIX_VERIFIED") return null
                    imagePasses++
                }
                ResourceHttpOutcome.CONTENT_NOT_VERIFIED -> {
                    if (!sample || observation.contentCheck == "JPEG_PREFIX_VERIFIED") return null
                }
                ResourceHttpOutcome.TRANSPORT_FAILURE, ResourceHttpOutcome.HTTP_STATUS_REJECTED,
                ResourceHttpOutcome.HTTP_RESPONSE_UNVERIFIED -> {
                    if (sample || observation.contentCheck != "NO_VERIFIED_HTTP_SAMPLE") return null
                }
                else -> return null
            }
        }
    }
    return ContentCalibrationAssessment(pagePasses, imagePasses, repeats)
}
