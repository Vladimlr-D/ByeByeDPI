package io.github.romanvht.byedpi.lab

internal const val SEARCH_SIGNAL_VERSION = 1

/**
 * Preliminary search utility only. HTTP status reception is evidence of progress
 * along the request path, NOT content success or application functionality.
 * Each mandatory category has equal weight; within it, every planned trial has
 * equal weight. No dropping failed trials, no new requests, no effect on V5,
 * paired proof, target validation or Memory admission.
 */
internal data class ResearchSearchSignal(
    val totalProbes: Int,
    val responseProbes: Int,
    val sampleProbes: Int,
    val rating: Double,
)

internal fun measureSearchSignal(probes: List<ResearchProbe>, deadlineMs: Long): ResearchSearchSignal? {
    if (probes.isEmpty() || deadlineMs <= 0 || probes.any {
            it.pathStage == null || it.pathStage == ResearchPathStage.UNKNOWN ||
                it.executionFault != null || it.elapsedMs < 0 ||
                it.failure in setOf(ProbeFailure.IO, ProbeFailure.SOCKS) ||
                it.success && it.failure != null
        }) return null
    fun responded(p: ResearchProbe): Boolean =
        p.pathStage == ResearchPathStage.DESTINATION_HTTP && p.socksReplyCode == 0 &&
            p.statusCode?.let { it in 200..599 } == true && p.elapsedMs <= deadlineMs &&
            (p.success || p.failure in setOf(ProbeFailure.HTTP_STATUS, ProbeFailure.RESPONSE))
    fun sample(p: ResearchProbe): Boolean = responded(p) && p.success &&
        p.statusCode in setOf(200, 206) && p.transportDetail == "HTTP_SAMPLE_VERIFIED" && p.bytes > 0
    // Provisional equal split: 0 = no parsed response; 0.5 = parsed response
    // without verified sample; 1 = verified sample. Never use as a success rate.
    val rating = probes.groupBy { it.category }.values.map { group ->
        group.sumOf { p -> if (sample(p)) 1.0 else if (responded(p)) 0.5 else 0.0 } / group.size
    }.average() * 100.0
    return ResearchSearchSignal(probes.size, probes.count(::responded), probes.count(::sample), rating)
}

internal fun screeningSearchPriority(plan: ResearchPlan, assessment: ResearchAssessment): Double? {
    if (assessment.validity != MeasurementValidity.VALID) return null
    if (plan.contentSearchRevision != null) return assessment.contentCalibration?.rating
    return if (plan.searchSignalVersion == SEARCH_SIGNAL_VERSION) assessment.searchSignal?.rating
        else assessment.networkRating
}

/** Permit exploration of a response-only candidate, but not final confirmation.
 * The runner still requires a successful sample in the comparison stage and
 * the existing independent validation / paired checks. */
internal fun screeningCandidateHasEvidence(plan: ResearchPlan, assessment: ResearchAssessment): Boolean {
    if (assessment.validity != MeasurementValidity.VALID) return false
    if (plan.contentSearchRevision != null) return assessment.contentCalibration?.let { it.pagePasses + it.imagePasses > 0 } == true
    return if (plan.searchSignalVersion == SEARCH_SIGNAL_VERSION)
        assessment.searchSignal?.responseProbes?.let { it > 0 } == true
    else assessment.successfulTrialRate?.let { it > 0 } == true
}

/** Keep response-only exploration from consuming every parent/finalist slot.
 * Existing plans retain their original ordering. Never invent or promote a
 * verified candidate: reserve at most one slot if a valid sample exists. */
internal fun <T> selectScreeningCohort(plan: ResearchPlan, ordered: List<T>, limit: Int,
                                      assessment: (T) -> ResearchAssessment): List<T> {
    require(limit >= 0)
    val selected = ordered.take(limit)
    if (selected.isEmpty() || plan.searchSignalVersion != SEARCH_SIGNAL_VERSION || plan.contentSearchRevision != null) return selected
    fun verified(item: T): Boolean {
        val result = assessment(item)
        return result.validity == MeasurementValidity.VALID &&
            result.searchSignal?.sampleProbes?.let { it > 0 } == true
    }
    if (selected.any(::verified)) return selected
    val fallback = ordered.firstOrNull(::verified) ?: return selected
    return selected.dropLast(1) + fallback
}
