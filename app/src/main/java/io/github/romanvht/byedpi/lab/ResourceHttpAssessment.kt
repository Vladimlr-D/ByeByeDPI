package io.github.romanvht.byedpi.lab

import androidx.annotation.Keep

/** Resource-independent HTTP diagnostics. A successful response or content check
 * is not a qualified service, a verified route, or Evidence Gate acceptance. */
internal enum class ResourceHttpOutcome {
    INVALID_EXECUTION, TRANSPORT_FAILURE, HTTP_STATUS_REJECTED, HTTP_RESPONSE_UNVERIFIED,
    HTTP_SAMPLE_ONLY, CONTENT_NOT_VERIFIED, CONTENT_PREFIX_VERIFIED, CONTENT_SCHEMA_VERIFIED
}

internal enum class ResourceContentLevel { PREFIX, SCHEMA }

internal data class ResourceContentContract(
    val id: String,
    val level: ResourceContentLevel,
    val successCode: String,
    val verify: (ResearchDirectHttpSample?) -> String,
)

internal data class ResourceHttpAssessment(
    val executionValid: Boolean,
    val sampleObserved: Boolean,
    val contentCheck: String,
    val outcome: ResourceHttpOutcome,
)

/** The caller must select a trusted contract for the exact resource. Never
 * choose a service schema based only on a host suffix, display name or status. */
internal fun assessDirectHttpResource(
    expected: ResearchResource,
    probe: ResearchProbe,
    deadlineMs: Int,
    directDetail: String? = null,
    sample: ResearchDirectHttpSample? = null,
    contract: ResourceContentContract? = null,
): ResourceHttpAssessment = assessHttpResource(expected, probe, deadlineMs, directDetail, sample, contract, false)

/** Candidate-side content diagnostic; the enclosing ResearchReport still owns
 * the route receipt and validity. This observation alone cannot qualify a function. */
@Keep
internal data class ResearchContentObservation(
    val contractId: String, val outcome: ResourceHttpOutcome, val contentCheck: String,
)

internal fun assessCandidateHttpContent(expected: ResearchResource, probe: ResearchProbe,
                                        deadlineMs: Int, sample: ResearchDirectHttpSample?,
                                        contract: ResourceContentContract): ResearchContentObservation {
    val result = assessHttpResource(expected, probe, deadlineMs, null, sample, contract, true)
    return ResearchContentObservation(contract.id, result.outcome, result.contentCheck)
}

private fun assessHttpResource(expected: ResearchResource, probe: ResearchProbe, deadlineMs: Int,
                               directDetail: String?, sample: ResearchDirectHttpSample?,
                               contract: ResourceContentContract?, candidate: Boolean): ResourceHttpAssessment {
    require(deadlineMs in 1..60_000)
    val routeShape = if (candidate) probe.socksReplyCode?.let { it in 0..8 } == true &&
        probe.failure !in setOf(ProbeFailure.IO, ProbeFailure.SOCKS) else probe.socksReplyCode == null
    val valid = probe.executionFault == null && routeShape &&
        probe.url == expected.url && probe.category == expected.category &&
        probe.bytes in 0..ResearchExpert.MAX_HTTP_BYTES_PER_PROBE && probe.elapsedMs >= 0 &&
        (!probe.success || probe.failure == null)
    val observed = valid && directDetail == null && (!candidate || probe.socksReplyCode == 0 &&
        probe.pathStage == ResearchPathStage.DESTINATION_HTTP) && probe.success && probe.statusCode in setOf(200, 206) &&
        probe.transportDetail == "HTTP_SAMPLE_VERIFIED" && probe.elapsedMs <= deadlineMs &&
        probe.bytes > 0
    val matched = sample?.takeIf { it.status == probe.statusCode && it.body.size in 1..2048 &&
        it.body.size <= probe.bytes }
    val content = when {
        contract == null -> "NOT_CHECKED"
        !observed -> "NO_VERIFIED_HTTP_SAMPLE"
        else -> contract.verify(matched)
    }
    val outcome = when {
        !valid -> ResourceHttpOutcome.INVALID_EXECUTION
        !observed && probe.failure == ProbeFailure.HTTP_STATUS && probe.statusCode != null ->
            ResourceHttpOutcome.HTTP_STATUS_REJECTED
        !observed && probe.pathStage == ResearchPathStage.DESTINATION_HTTP ->
            ResourceHttpOutcome.HTTP_RESPONSE_UNVERIFIED
        !observed -> ResourceHttpOutcome.TRANSPORT_FAILURE
        contract == null -> ResourceHttpOutcome.HTTP_SAMPLE_ONLY
        content != contract.successCode -> ResourceHttpOutcome.CONTENT_NOT_VERIFIED
        contract.level == ResourceContentLevel.PREFIX -> ResourceHttpOutcome.CONTENT_PREFIX_VERIFIED
        else -> ResourceHttpOutcome.CONTENT_SCHEMA_VERIFIED
    }
    return ResourceHttpAssessment(valid, observed, content, outcome)
}
