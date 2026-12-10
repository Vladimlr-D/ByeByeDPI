package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class ExactObjectQualificationTest {
    private val contract = ExactHttpObjectContract("fixture-object", 1, "object-transfer",
        ResearchResource("https://fixture.example/object", "fixture"), 4,
        "230d8358dc8e8890b4c58deeb62912ee2f20357ae92a5cc861b98e68fe31acb5", 1L, 2_000_000L)
    private fun id() = UUID.randomUUID().toString()
    private val origin = ResearchMeasurementOrigin(1849, "a".repeat(40), id())
    private val targets = listOf(contract.resource)
    private val profile = ResearchProfile.quick
    private val initial = ResearchReport(id(), 0, ResearchPlan(false, "", 42, targets, emptyList(), profile,
        90, 60, 200, "fixture", 22L, emptyList(), emptyMap(), "fixture.test"),
        controlMode = ResearchControlMode.STANDARD)
    private fun probe() = ResearchProbe(contract.resource.url, contract.resource.category, 9L, true,
        statusCode = 200, pathStage = ResearchPathStage.DESTINATION_HTTP, socksReplyCode = 0,
        plannedOrdinal = 1, repeatOrdinal = 1, deadlineMs = 3000, transportDetail = "CONTROL_BODY_VERIFIED",
        objectContractFingerprint = contract.fingerprint(), verifiedBodySha256 = contract.sha256,
        verifiedBodyBytes = contract.bytes)
    private fun row(at: Long, probe: ResearchProbe = probe()): ResearchMeasurement {
        val task = ResearchWorkerTask(initial.id, id(), id(), id())
        val raw = ResearchMeasurement("-s1", null, 1, ResearchPhase.MANUAL, profile,
            listOf(probe), "fixture", 321, targets, ADAPTIVE_SCORING_VERSION, task, origin, observedAtMs = at)
        val trail = ResearchStandardControlTrail(ResearchControlEndpoint.ANDROID.contractSha256, 12, 14,
            ResearchStandardObservation(id(), 10, null), ResearchStandardObservation(id(), 11, 0),
            ResearchStandardObservation(id(), 15, null), ResearchStandardObservation(id(), 16, 0))
        return raw.copy(routeReceipt = ResearchRouteReceipt(task, origin, 22L, id(), raw.appliedStrategyHash(), standard = trail))
    }
    private fun qualify(reference: ResearchMeasurement?, candidate: ResearchMeasurement, spec: ExactHttpObjectContract = contract) =
        qualifyExactObject(initial.copy(measurements = listOfNotNull(reference, candidate)), spec, reference, candidate)

    @Test fun exactVerifiedObjectAndQualifiedFailureAreDifferentFromGenericHttpStatus() {
        val reference = row(10)
        assertEquals(FunctionalOutcome.SUCCESS, qualify(reference, row(20)).outcome)
        val notFound = probe().copy(success = false, statusCode = 404, failure = ProbeFailure.HTTP_STATUS,
            transportDetail = "HTTP_STATUS_OUTSIDE_CONTRACT", verifiedBodySha256 = null, verifiedBodyBytes = null)
        assertEquals(FunctionalOutcome.FAILURE, qualify(reference, row(20, notFound)).outcome)
        assertEquals(FunctionalOutcome.REACHABLE_ONLY,
            qualify(reference, row(20, notFound.copy(objectContractFingerprint = null))).outcome)
        val fake200 = probe().copy(verifiedBodySha256 = null, verifiedBodyBytes = null)
        assertEquals(FunctionalOutcome.UNKNOWN, qualify(reference, row(20, fake200)).outcome)
    }

    @Test fun noFreshIndependentReferenceOrRouteMeansNoFunctionalResult() {
        val candidate = row(20)
        assertEquals(FunctionalOutcome.UNQUALIFIED, qualify(null, candidate).outcome)
        assertEquals(FunctionalOutcome.UNQUALIFIED, qualify(candidate, candidate).outcome)
        assertEquals(FunctionalOutcome.UNQUALIFIED, qualify(row(10), row(700_000)).outcome)
        assertEquals(FunctionalOutcome.REACHABLE_ONLY, qualify(row(10), candidate, contract.copy(revision = 2)).outcome)
        assertEquals(FunctionalOutcome.INVALID, qualify(row(10), candidate.copy(routeReceipt = null)).outcome)
        assertEquals(FunctionalOutcome.UNQUALIFIED, qualify(row(10, probe().copy(verifiedBodySha256 = null)), candidate).outcome)
        assertEquals(FunctionalOutcome.UNQUALIFIED, qualify(row(10), row(2_000_000)).outcome)
        val replay = candidate.copy(observedAtMs = 21L)
        assertEquals(FunctionalOutcome.UNQUALIFIED, qualify(candidate, replay).outcome)
    }
}
