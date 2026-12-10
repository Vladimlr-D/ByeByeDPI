package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

class LaboratoryPresentationPolicyTest {
    private fun plan(improve: Boolean, policy: ResearchWorkerPolicy?, manual: List<String>? = null) =
        ResearchPlan(improve, "", 42L, emptyList(), emptyList(), ResearchProfile.quick,
            90, 60, 0, "fixture", 1L, emptyList(), emptyMap(), "google.com",
            manualCommands = manual, workerPolicy = policy)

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
}
