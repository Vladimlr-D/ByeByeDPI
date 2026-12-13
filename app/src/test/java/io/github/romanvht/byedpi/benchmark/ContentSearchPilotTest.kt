package io.github.romanvht.byedpi.benchmark

import io.github.romanvht.byedpi.lab.*
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class ContentSearchPilotTest {
    private val resources = contentCalibrationResources()
    private val profile = ResearchProfile.balanced
    private val plan = ResearchPlan(false, "", 42L, resources, listOf("pilot"), profile, 90, 60,
        1000, "fixture", 1, emptyList(), emptyMap(), "fixture.test",
        context = ResearchContext(null, null, null, null, listOf(CONTENT_SEARCH_ID)),
        stopRules = ResearchStopRules(null, 60), searchSignalVersion = SEARCH_SIGNAL_VERSION,
        contentSearchRevision = CONTENT_SEARCH_REVISION)
    private fun row(imagePass: Boolean = true, command: String = "-s2"): ResearchMeasurement {
        val probes = resources.flatMapIndexed { index, resource -> (1..3).map { repeat ->
            ResearchProbe(resource.url, resource.category, 200, true, statusCode = if (index == 0) 200 else 206,
                bytes = 100, pathStage = ResearchPathStage.DESTINATION_HTTP, socksReplyCode = 0,
                plannedOrdinal = index * 3 + repeat, repeatOrdinal = repeat, deadlineMs = 5000,
                transportDetail = "HTTP_SAMPLE_VERIFIED",
                contentObservation = if (index == 0) null else ResearchContentObservation(
                    "youtube.thumbnail.jpeg-prefix.v1",
                    if (imagePass) ResourceHttpOutcome.CONTENT_PREFIX_VERIFIED else ResourceHttpOutcome.CONTENT_NOT_VERIFIED,
                    if (imagePass) "JPEG_PREFIX_VERIFIED" else "IMAGE_PREFIX_UNVERIFIED"))
        } }
        return ResearchMeasurement(command, null, 1, ResearchPhase.SCREENING, profile, probes,
            "fixture", 0, resources, ADAPTIVE_SCORING_VERSION)
    }
    @Test fun pilotIsExplicitBoundedAndExact() {
        assertTrue(validContentCalibration(plan))
        assertEquals(1, contentCalibrationContracts(plan).size)
        assertTrue(validContentCalibration(plan.copy(improve = true)))
        for (invalid in listOf(plan.copy(stopRules = null), plan.copy(stopRules = ResearchStopRules(900, 60)),
            plan.copy(stopRules = ResearchStopRules(null, null)), plan.copy(contentSearchRevision = 2),
            plan.copy(resources = resources.reversed()), plan.copy(manualCommands = listOf("-s2")),
            plan.copy(contentCalibrationRevision = 1), plan.copy(context = plan.context?.copy(selectedListIds = listOf("custom"))))) {
            assertFalse(validContentCalibration(invalid))
            assertTrue(contentCalibrationContracts(invalid).isEmpty())
        }
    }
    @Test fun wrongBodyLosesDespiteIdenticalHttpSuccess() {
        val good = row()
        val bad = row(false, "-s3")
        val report = ResearchReport("run", 0, plan, listOf(bad, good))
        val a = report.assessment(good)
        val b = report.assessment(bad)
        assertEquals(100.0, a.stability!!, 0.0)
        assertEquals(a.networkRating, b.networkRating)
        assertEquals(100.0, a.contentCalibration!!.rating, 0.0)
        assertEquals(50.0, b.contentCalibration!!.rating, 0.0)
        assertTrue(a.contentCalibration!!.allPassed)
        assertFalse(b.contentCalibration!!.allPassed)
        assertEquals(good, report.preliminaryCandidates(1).single())
        assertEquals(100.0, screeningSearchPriority(plan, a)!!, 0.0)
        assertEquals(50.0, screeningSearchPriority(plan, b)!!, 0.0)
        assertFalse(good.meetsTarget(plan))
        assertTrue(report.copy(measurements = listOf(good.copy(phase = ResearchPhase.VALIDATION),
            good.copy(phase = ResearchPhase.VALIDATION))).confirmed.isEmpty())
    }
    @Test fun missingWrongScopeAndContradictoryEvidenceAreUnknown() {
        val good = row()
        val report = ResearchReport("run", 0, plan)
        val last = good.probes.last()
        for (bad in listOf(good.copy(probes = good.probes.dropLast(1)),
            good.copy(probes = good.probes.dropLast(1) + last.copy(contentObservation = null)),
            good.copy(probes = good.probes.dropLast(1) + last.copy(repeatOrdinal = 2)),
            good.copy(probes = good.probes.dropLast(1) + last.copy(contentObservation =
                last.contentObservation!!.copy(contractId = "other"))),
            good.copy(probes = good.probes.dropLast(1) + last.copy(success = false, failure = ProbeFailure.TIMEOUT)),
            good.copy(probes = good.probes.dropLast(1) + last.copy(transportDetail = PROBE_IO_CLEANUP_UNVERIFIED)))) {
            assertNull(report.assessment(bad).contentCalibration)
            assertFalse(report.ranking(bad).isFinite())
        }
        assertNull(report.copy(plan = plan.copy(contentSearchRevision = null)).assessment(good).contentCalibration)
    }
    @Test fun ordinaryTimeoutIsNegativeNotMissingAndManualUsesSameContract() {
        val good = row()
        val last = good.probes.last()
        val timeout = last.copy(success = false, failure = ProbeFailure.TIMEOUT, statusCode = null,
            elapsedMs = 5005, bytes = 0, pathStage = ResearchPathStage.DESTINATION_TLS,
            transportDetail = "PROBE_DEADLINE", contentObservation = last.contentObservation!!.copy(
                outcome = ResourceHttpOutcome.TRANSPORT_FAILURE, contentCheck = "NO_VERIFIED_HTTP_SAMPLE"))
        val measured = good.copy(probes = good.probes.dropLast(1) + timeout)
        val assessment = ResearchReport("run", 0, plan).assessment(measured).contentCalibration!!
        assertEquals(2, assessment.imagePasses)
        assertEquals(100.0 * 5 / 6, assessment.rating, 0.00001)
        assertFalse(assessment.allPassed)
        val manual = plan.copy(contentSearchRevision = null, contentCalibrationRevision = 1,
            manualCommands = listOf("-s2"), context = plan.context?.copy(selectedListIds = listOf(CONTENT_CALIBRATION_ID)))
        assertEquals(assessment, ResearchReport("manual", 0, manual).assessment(measured.copy(phase = ResearchPhase.MANUAL)).contentCalibration)
    }

    @Test fun runnerUsesContentGateInBothModesWithoutDeclaringHttpTargetOrImprovement() = runBlocking {
        for (improve in listOf(false, true)) for (imagePass in listOf(false, true)) {
            val pilot = plan.copy(improve = improve, baseline = if (improve) "-s1" else "",
                stopRules = ResearchStopRules(null, 60, generationLimit = 1))
            val runner = ResearchRunner(now = { 0L }, measure = { candidate, requested, phase, generation, targets ->
                assertEquals(resources, targets)
                val probes = targets.flatMapIndexed { index, resource ->
                    (1..requested.repeats).map { repeat ->
                        ResearchProbe(resource.url, resource.category, 200, true, statusCode = if (index == 0) 200 else 206,
                            bytes = 100, pathStage = ResearchPathStage.DESTINATION_HTTP, socksReplyCode = 0,
                            plannedOrdinal = index * requested.repeats + repeat, repeatOrdinal = repeat,
                            deadlineMs = requested.timeoutSeconds * 1000, transportDetail = "HTTP_SAMPLE_VERIFIED",
                            contentObservation = if (index == 0) null else ResearchContentObservation(
                                "youtube.thumbnail.jpeg-prefix.v1",
                                if (imagePass) ResourceHttpOutcome.CONTENT_PREFIX_VERIFIED else ResourceHttpOutcome.CONTENT_NOT_VERIFIED,
                                if (imagePass) "JPEG_PREFIX_VERIFIED" else "IMAGE_PREFIX_UNVERIFIED"))
                    }
                }
                ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, requested,
                    probes, "fixture", 0)
            }, save = {})
            val result = withTimeout(5_000) { runner.run(ResearchReport("pilot", 0, pilot)) }
            assertEquals(ResearchOutcome.BUDGET, result.outcome)
            assertTrue(result.measurements.any { it.phase == ResearchPhase.SCREENING })
            val validations = result.measurements.filter { it.phase == ResearchPhase.VALIDATION }
            if (imagePass) {
                assertTrue(validations.size >= 2)
                assertTrue(validations.all { result.assessment(it).contentCalibration?.allPassed == true })
                if (improve) assertTrue(result.measurements.any {
                    it.phase == ResearchPhase.COMPARISON && it.command == pilot.baseline
                })
            } else assertTrue(validations.isEmpty())
            assertTrue(result.measurements.all { it.pair == null })
            assertTrue(result.confirmed.isEmpty())
            assertNull(result.memoryEpoch)
        }
    }
}
