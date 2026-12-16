package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

class LaboratoryPresentationPolicyTest {
    private fun plan(improve: Boolean, policy: ResearchWorkerPolicy?, manual: List<String>? = null) =
        ResearchPlan(improve, "", 42L, emptyList(), emptyList(), ResearchProfile.quick,
            90, 60, 0, "fixture", 1L, emptyList(), emptyMap(), "google.com",
            manualCommands = manual, workerPolicy = policy)

    @Test fun elapsedClockAdvancesWithoutReportUpdatesAndIgnoresUnrelatedState() {
        for (improve in listOf(false, true)) {
            val report = ResearchReport("run", 0L, plan(improve, ResearchWorkerPolicy.laboratory),
                elapsedMs = 2_000L)
            val clock = ResearchElapsedClock(report.id, report.elapsedMs, 10_000L)
            val active = ResearchStatus(report, running = true, elapsedClock = clock)
            assertEquals(2_000L, active.displayElapsedMs(10_000L))
            assertEquals(2_000L, active.displayElapsedMs(9_000L))
            assertEquals(8_500L, active.displayElapsedMs(16_500L))
            val noisy = active.copy(report = report.copy(elapsedMs = 3_000L), recovering = true,
                preflighting = true, busyWorkers = 8, phase = ResearchPhase.VALIDATION)
            assertEquals(8_500L, noisy.laboratoryPresentation().displayElapsedMs(16_500L))
            assertEquals(72_000L, noisy.displayElapsedMs(80_000L))
            val unrelated = report.copy(id = "other", elapsedMs = 123L)
            assertEquals(123L, noisy.copy(report = unrelated).displayElapsedMs(80_000L))
            assertEquals(123L, noisy.forInactiveLaboratory(unrelated).displayElapsedMs(80_000L))
            assertEquals(0L, noisy.copy(report = null).displayElapsedMs(80_000L))
        }
    }

    @Test fun elapsedClockFreezesAtStopAndResumesFromAccumulatedTimeWithoutIdleGap() {
        val report = ResearchReport("run", 0L, plan(false, ResearchWorkerPolicy.laboratory))
        val clock = ResearchElapsedClock(report.id, 0L, 1_000L)
        val active = ResearchStatus(report, running = true, elapsedClock = clock)
        val frozen = clock.freeze(6_750L)
        assertEquals(5_750L, active.copy(elapsedClock = frozen).displayElapsedMs(50_000L))
        val saved = report.copy(elapsedMs = frozen.baseMs, outcome = ResearchOutcome.STOPPED)
        val stopped = ResearchStatus(saved)
        assertEquals(5_750L, stopped.displayElapsedMs(90_000L))
        val resumed = ResearchStatus(saved, running = true,
            elapsedClock = ResearchElapsedClock(saved.id, saved.elapsedMs, 90_000L))
        assertEquals(8_750L, resumed.displayElapsedMs(93_000L))
        assertEquals(0L, ResearchStatus().displayElapsedMs(93_000L))
    }

    @Test fun createAndImproveRequestEightRegardlessOfHistoricalPreference() {
        for (improve in listOf(false, true)) {
            for (policy in listOf(null, ResearchWorkerPolicy(false, 1), ResearchWorkerPolicy(true, 3), ResearchWorkerPolicy(false, 8))) {
                val frozen = plan(improve, policy)
                assertEquals(ResearchWorkerPolicy(true, 8), frozen.executionWorkerPolicy)
                assertEquals(policy, frozen.workerPolicy)
            }
        }
    }

    @Test fun manualTesterKeepsItsOwnExecutionPolicy() {
        val manual = listOf("fixture")
        assertEquals(ResearchWorkerPolicy(false, 1), plan(false, null, manual).executionWorkerPolicy)
        assertEquals(ResearchWorkerPolicy(true, 2),
            plan(false, ResearchWorkerPolicy(true, 2), manual).executionWorkerPolicy)
    }

    @Test fun workerOnlyEventsDoNotInvalidateLaboratoryPresentation() {
        val original = ResearchStatus(running = true, phase = ResearchPhase.SCREENING)
        val changed = original.copy(candidate = "fixture", workerPid = 5, activeWorkers = 8,
            readyWorkers = 8, busyWorkers = 7, admittedWorkers = 8, workerAdmissionReason = "fixture")
        assertEquals(original.laboratoryPresentation(), changed.laboratoryPresentation())
        assertNotEquals(original.laboratoryPresentation(), changed.copy(recovering = true).laboratoryPresentation())
        assertNotEquals(original.laboratoryPresentation(), changed.copy(stopping = true).laboratoryPresentation())
        assertNotEquals(original.laboratoryPresentation(), changed.copy(phase = ResearchPhase.VALIDATION).laboratoryPresentation())
    }

    @Test fun presentationCacheReusesOnlyUnchangedMeasurementSnapshot() {
        val frozen = plan(false, ResearchWorkerPolicy.laboratory).copy(
            resources = listOf(ResearchResource("https://fixture.invalid/", "web")))
        val row = ResearchMeasurement("-s2", null, 1, ResearchPhase.SCREENING, ResearchProfile.quick,
            listOf(ResearchProbe(frozen.resources.single().url, "web", 3, true)), "fixture", 0)
        val report = ResearchReport("run", 0, frozen, measurements = listOf(row),
            controlMode = ResearchControlMode.ADAPTIVE)
        val cache = ResearchPresentationCache()
        val first = cache.summary(report)
        assertSame(first, cache.summary(report.copy(reservedProbes = 8, elapsedMs = 12)))
        assertEquals(1, first.candidatesChecked)
        assertEquals(1, first.probesUsed)
        val changed = report.copy(measurements = report.measurements + row.copy(command = "-s3"))
        val second = cache.summary(changed)
        assertNotSame(first, second)
        assertEquals(2, second.candidatesChecked)
        assertNotSame(second, cache.summary(changed.copy(controlMode = ResearchControlMode.STANDARD)))
        assertNotSame(second, cache.summary(changed.copy(plan = frozen.copy(networkHandle = 33L))))
        cache.clear()
        assertNotSame(first, cache.summary(report))
    }


    @Test fun resumeAppearsForBothStoppedWorkflowsButNeverForUnsafeOrCompletedReports() {
        for (improve in listOf(false, true)) {
            val report = ResearchReport("run", 0L, plan(improve, ResearchWorkerPolicy.laboratory),
                outcome = ResearchOutcome.STOPPED, lastWorkerStopConfirmed = true)
            val state = ResearchStatus(report)
            assertTrue(state.canResumeLaboratory(improve))
            assertFalse(state.canResumeLaboratory(!improve))
            assertFalse(state.copy(running = true).canResumeLaboratory(improve))
            assertFalse(state.copy(stopping = true).canResumeLaboratory(improve))
            assertFalse(state.copy(resetting = true).canResumeLaboratory(improve))
            assertFalse(state.copy(stopConfirmed = false).canResumeLaboratory(improve))
            assertFalse(state.copy(recovering = true).canResumeLaboratory(improve))
            assertFalse(state.copy(preflighting = true).canResumeLaboratory(improve))
            assertFalse(state.copy(report = report.copy(lastWorkerStopConfirmed = false)).canResumeLaboratory(improve))
            assertFalse(state.copy(report = report.copy(outcome = ResearchOutcome.TARGET)).canResumeLaboratory(improve))
            assertFalse(state.copy(report = report.copy(plan = plan(improve, null, listOf("fixture")))).canResumeLaboratory(improve))
            assertTrue(state.copy(report = report.copy(outcome = ResearchOutcome.INTERRUPTED)).canResumeLaboratory(improve))
        }
    }

    @Test fun inactiveModeRetainsSafetyAndDoesNotResurrectResetReport() {
        for (improve in listOf(false, true)) {
            val saved = ResearchReport("saved", 0L, plan(improve, ResearchWorkerPolicy.laboratory),
                outcome = ResearchOutcome.STOPPED)
            val state = ResearchStatus(report = saved.copy(id = "other", plan = plan(!improve, null)),
                stopConfirmed = false, recovering = true, phase = ResearchPhase.SCREENING)
            val shown = state.forInactiveLaboratory(saved)
            assertEquals(saved, shown.report)
            assertNull(shown.phase)
            assertFalse(shown.stopConfirmed)
            assertTrue(shown.recovering)
            assertFalse(shown.canResumeLaboratory(improve))
            assertNull(state.copy(lastResetId = saved.id).forInactiveLaboratory(saved).report)
        }
    }

    @Test fun resetRejectsStaleSameModeReportBeforeWritingMarker() {
        for (improve in listOf(false, true)) {
            val current = ResearchReport("current", 0L, plan(improve, ResearchWorkerPolicy.laboratory),
                outcome = ResearchOutcome.STOPPED)
            val old = current.copy(id = "old")
            val state = ResearchStatus(current)
            assertFalse(state.canResetLaboratory(old))
            assertTrue(state.canResetLaboratory(current))
            val other = old.copy(plan = plan(!improve, null))
            assertTrue(state.canResetLaboratory(other))
            assertFalse(state.copy(running = true).canResetLaboratory(other))
            assertFalse(state.copy(resetting = true).canResetLaboratory(current))
            assertFalse(state.canResetLaboratory(old.copy(plan = plan(improve, null, listOf("fixture")))))
        }
    }

    @Test fun savedResumeRequiresCurrentOwnerAndDurableCheckpointToAgree() {
        for (improve in listOf(false, true)) {
            val saved = ResearchReport("saved", 0L, plan(improve, ResearchWorkerPolicy.laboratory),
                outcome = ResearchOutcome.STOPPED)
            val state = ResearchStatus(saved)
            assertTrue(state.canResumeSavedLaboratory(saved))
            assertTrue(ResearchStatus().canResumeSavedLaboratory(saved))
            assertFalse(state.copy(stopConfirmed = false).canResumeSavedLaboratory(saved))
            assertFalse(state.copy(recovering = true).canResumeSavedLaboratory(saved))
            assertFalse(state.copy(report = saved.copy(outcome = ResearchOutcome.TARGET)).canResumeSavedLaboratory(saved))
            assertFalse(state.copy(report = saved.copy(id = "new")).canResumeSavedLaboratory(saved))
            assertFalse(state.copy(lastResetId = saved.id).canResumeSavedLaboratory(saved))
            assertFalse(state.copy(lastResetId = saved.id).canResetLaboratory(saved))
            assertFalse(state.canResumeSavedLaboratory(saved.copy(lastWorkerStopConfirmed = false)))
            assertTrue(ResearchStatus(saved.copy(id = "other", plan = plan(!improve, null)))
                .canResumeSavedLaboratory(saved))
        }
    }

}
