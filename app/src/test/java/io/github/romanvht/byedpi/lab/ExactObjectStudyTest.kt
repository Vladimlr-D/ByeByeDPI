package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class ExactObjectStudyTest {
    private fun id() = UUID.randomUUID().toString()
    private val source = ResearchMeasurementOrigin(1849, "a".repeat(40), id())
    private val contract = ExactHttpObjectContract("fixture", 1, "object-transfer",
        ResearchResource("https://fixture.example/object", "fixture"), 4,
        "230d8358dc8e8890b4c58deeb62912ee2f20357ae92a5cc861b98e68fe31acb5", 1, 100000)
    private val design = ExactObjectStudyDesign(FunctionalProfile("object-fixture", 1,
        listOf(FunctionalScenarioSpec("object-transfer", 100, true, 2))), listOf(contract), "-s1", "-s2")
    private val profile = ResearchProfile.quick
    private fun initial(budget: Int = 20) = ResearchReport(id(), 0, ResearchPlan(false, "", 42,
        listOf(contract.resource), emptyList(), profile, 90, 60, budget,
        "fixture", 22L, emptyList(), emptyMap(), "fixture.test", manualCommands = listOf(design.candidate)),
        controlMode = ResearchControlMode.STANDARD, objectStudy = design)

    private suspend fun execute(initial: ResearchReport, failCandidate: Boolean = false,
                                failAfter: Boolean = false): ResearchReport {
        var clock = 10L
        var attempts = 0
        val runner = ResearchRunner({ clock }, { candidate, profile, phase, generation, resources ->
            attempts++
            clock += 10
            val success = !(failCandidate && candidate.args.original == design.candidate ||
                failAfter && attempts == 3)
            val task = ResearchWorkerTask(initial.id, id(), id(), id())
            val probe = ResearchProbe(contract.resource.url, contract.resource.category, 9L, success,
                statusCode = if (success) 200 else 404, failure = if (success) null else ProbeFailure.HTTP_STATUS,
                pathStage = ResearchPathStage.DESTINATION_HTTP, socksReplyCode = 0, plannedOrdinal = 1,
                repeatOrdinal = 1, deadlineMs = 3000,
                transportDetail = if (success) "CONTROL_BODY_VERIFIED" else "HTTP_STATUS_OUTSIDE_CONTRACT",
                objectContractFingerprint = contract.fingerprint(), verifiedBodySha256 = contract.sha256.takeIf { success },
                verifiedBodyBytes = contract.bytes.takeIf { success })
            val raw = ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                listOf(probe), "fixture", 321, resources, ADAPTIVE_SCORING_VERSION, task, source, observedAtMs = clock)
            val trail = ResearchStandardControlTrail(ResearchControlEndpoint.ANDROID.contractSha256, 12, 14,
                ResearchStandardObservation(id(), 10, null), ResearchStandardObservation(id(), 11, 0),
                ResearchStandardObservation(id(), 15, null), ResearchStandardObservation(id(), 16, 0))
            raw.copy(routeReceipt = ResearchRouteReceipt(task, source, 22L, id(), raw.appliedStrategyHash(), standard = trail))
        }, save = {}, runRouteControl = true, currentMeasurementOrigin = source, controlProbesPerBatch = { 1 })
        return runner.run(initial, screeningWorkers = 8)
    }

    @Test fun canonicalSchedulerReservesAllThreeMembersAndDoesNotFeedV4Ranking() = runBlocking {
        val report = execute(initial())
        assertEquals(ResearchOutcome.MANUAL_COMPLETE, report.outcome)
        assertEquals(12, report.reservedProbes)
        assertEquals(6, report.probesUsed)
        assertEquals(listOf("-s1", "-s2", "-s1", "-s1", "-s2", "-s1"), report.measurements.map { it.command })
        assertTrue(report.confirmed.isEmpty())
        assertTrue(report.preliminaryCandidates(10).isEmpty())
        assertFalse(report.canResume)
        assertTrue(report.measurements.all { !report.ranking(it).isFinite() })
        assertEquals(100.0, report.exactObjectStudyResult()!!.quality!!.qualityPercent!!, 0.0001)
        assertEquals(0.0, execute(initial(), failCandidate = true).exactObjectStudyResult()!!.quality!!.qualityPercent!!, 0.0001)
    }

    @Test fun missingClosingReferenceBudgetAndReplayCannotProduceACompleteScore() = runBlocking {
        val failed = execute(initial(), failAfter = true)
        assertNull(failed.exactObjectStudyResult()!!.quality!!.qualityPercent)
        val short = execute(initial(6))
        assertEquals(ResearchOutcome.BUDGET, short.outcome)
        assertEquals(3, short.measurements.size)
        assertEquals(6, short.reservedProbes)
        assertNull(short.exactObjectStudyResult()!!.quality!!.qualityPercent)
        val complete = execute(initial())
        val rows = complete.measurements
        assertTrue(complete.copy(measurements = rows.take(1) + rows.first() + rows.drop(2))
            .exactObjectStudyResult()!!.structuralError)
        assertNull(complete.copy(measurements = rows.dropLast(1)).exactObjectStudyResult()!!.quality!!.qualityPercent)
        assertTrue(complete.copy(measurements = rows.mapIndexed { index, row ->
            if (index == 3) rows[0].copy(objectStudyMember = row.objectStudyMember, generation = row.generation) else row
        }).exactObjectStudyResult()!!.structuralError)
    }
}
