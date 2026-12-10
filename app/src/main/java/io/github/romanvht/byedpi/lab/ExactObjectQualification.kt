package io.github.romanvht.byedpi.lab

import java.net.URI

/**
 * A versioned, bounded, public test object. A URL by itself is not a contract.
 * No production entries are enabled until the object and reference are qualified
 * in field tests. HTTP loopback is solely for local fixtures.
 */
internal data class ExactHttpObjectContract(
    val id: String,
    val revision: Int,
    val scenarioId: String,
    val resource: ResearchResource,
    val bytes: Int,
    val sha256: String,
    val validFromMs: Long,
    val expiresAtMs: Long,
) {
    fun isValidAt(at: Long): Boolean {
        val url = runCatching { URI(resource.url) }.getOrNull() ?: return false
        return id.matches(Regex("[a-zA-Z0-9._-]{1,80}")) && revision > 0 &&
            scenarioId.matches(Regex("[a-zA-Z0-9._-]{1,80}")) && resource.category.isNotBlank() &&
            url.host != null && url.userInfo == null && url.fragment == null &&
            (url.scheme == "https" || url.scheme == "http" && url.host == "127.0.0.1") &&
            bytes in 1..4096 && sha256.matches(Regex("[a-f0-9]{64}")) &&
            validFromMs >= 0L && expiresAtMs > validFromMs && at in validFromMs until expiresAtMs
    }

    val response get() = ResearchControlResponse(bytes, sha256)

    fun fingerprint(): String = knowledgeDigest(listOf(id, revision.toString(), scenarioId, resource.url,
        resource.category, bytes.toString(), sha256, validFromMs.toString(), expiresAtMs.toString())
        .joinToString("") { "${it.length}:$it" })
}

internal enum class ObjectQualificationReason {
    EXACT_OBJECT_VERIFIED, EXACT_OBJECT_FAILED, MISSING_CONTRACT_BINDING, INVALID_ROUTE_OR_BATCH,
    REFERENCE_UNAVAILABLE, REFERENCE_STALE, CONTRACT_EXPIRED, UNCLASSIFIED_RESPONSE,
}

internal data class ObjectQualification(val outcome: FunctionalOutcome, val reason: ObjectQualificationReason)

/**
 * Shadow adapter for one object observation per independently bound batch.
 * A fresh, distinct reference in the same report/context must have verified the
 * same exact object before the candidate. A 404 may then be a real failure of
 * this object transfer; a root URL 404 is never automatically a functional failure.
 * This is not a playback/seek/app-start adapter or proof of causal DPI failure.
 */
internal fun qualifyExactObject(
    report: ResearchReport,
    contract: ExactHttpObjectContract,
    reference: ResearchMeasurement?,
    candidate: ResearchMeasurement,
): ObjectQualification {
    fun result(outcome: FunctionalOutcome, reason: ObjectQualificationReason) = ObjectQualification(outcome, reason)
    val raw = candidate.probes.singleOrNull()
    val at = candidate.observedAtMs
    if (at == null || !contract.isValidAt(at))
        return result(FunctionalOutcome.UNQUALIFIED, ObjectQualificationReason.CONTRACT_EXPIRED)
    fun validRow(row: ResearchMeasurement): Boolean =
        row in report.measurements && row.profile.repeats == 1 &&
            row.expectedResources == listOf(contract.resource) &&
            row.probes.singleOrNull()?.let { probe ->
                probe.url == contract.resource.url && probe.category == contract.resource.category &&
                    probe.plannedOrdinal == 1 && probe.repeatOrdinal == 1 &&
                    probe.deadlineMs != null && probe.elapsedMs >= 0
            } == true && row.routeEvidence(report) != null &&
            report.assessment(row).validity == MeasurementValidity.VALID
    if (!validRow(candidate) || raw == null ||
        raw.endpointObservationKind() == EndpointObservationKind.INVALID ||
        raw.failure == ProbeFailure.CERTIFICATE)
        return result(FunctionalOutcome.INVALID, ObjectQualificationReason.INVALID_ROUTE_OR_BATCH)
    if (raw.objectContractFingerprint != contract.fingerprint())
        return result(if (raw.endpointObservationKind() == EndpointObservationKind.HTTP_STATUS)
            FunctionalOutcome.REACHABLE_ONLY else FunctionalOutcome.UNQUALIFIED,
            ObjectQualificationReason.MISSING_CONTRACT_BINDING)
    val before = reference?.observedAtMs
    if (reference == null || before == null)
        return result(FunctionalOutcome.UNQUALIFIED, ObjectQualificationReason.REFERENCE_UNAVAILABLE)
    if (!contract.isValidAt(before) || before >= at || at - before > 10 * 60_000L)
        return result(FunctionalOutcome.UNQUALIFIED, ObjectQualificationReason.REFERENCE_STALE)
    fun ResearchProbe.verified(): Boolean = success && failure == null && statusCode == 200 &&
        pathStage == ResearchPathStage.DESTINATION_HTTP && socksReplyCode == 0 &&
        transportDetail == "CONTROL_BODY_VERIFIED" && objectContractFingerprint == contract.fingerprint() &&
        verifiedBodySha256 == contract.sha256 && verifiedBodyBytes == contract.bytes &&
        deadlineMs?.let { elapsedMs <= it.toLong() } == true
    if (!validRow(reference) || reference.origin != candidate.origin || reference.profile != candidate.profile ||
        !report.matchesControlPair(listOf(reference, candidate)) ||
        reference.probes.singleOrNull()?.verified() != true)
        return result(FunctionalOutcome.UNQUALIFIED, ObjectQualificationReason.REFERENCE_UNAVAILABLE)
    if (raw.verified()) return result(FunctionalOutcome.SUCCESS, ObjectQualificationReason.EXACT_OBJECT_VERIFIED)
    if (!raw.success && raw.failure in setOf(ProbeFailure.CONNECT, ProbeFailure.DNS, ProbeFailure.TLS,
            ProbeFailure.TIMEOUT, ProbeFailure.HTTP_STATUS, ProbeFailure.RESPONSE))
        return result(FunctionalOutcome.FAILURE, ObjectQualificationReason.EXACT_OBJECT_FAILED)
    return result(FunctionalOutcome.UNKNOWN, ObjectQualificationReason.UNCLASSIFIED_RESPONSE)
}
