package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ResearchExecutionIntegrityTest {
    @Test fun grossDeadlineOverrunIsNeverAnOrdinaryTimeoutOrSuccess() {
        val raw = ResearchProbe("https://fixture.invalid/", "core", 5005, false,
            failure = ProbeFailure.TIMEOUT, pathStage = ResearchPathStage.DESTINATION_TLS,
            socksReplyCode = 0, transportDetail = "PROBE_DEADLINE")
        assertEquals(raw, raw.enforceExecutionDeadline(5000, 5010))
        assertEquals(raw, raw.enforceExecutionDeadline(5000, 6000))
        val failed = raw.enforceExecutionDeadline(5000, 799638)
        assertFalse(failed.success)
        assertEquals(ProbeFailure.IO, failed.failure)
        assertEquals(PROBE_EXECUTION_DEADLINE_OVERRUN, failed.transportDetail)
        assertEquals(799638L, failed.elapsedMs)
        val good = raw.copy(elapsedMs = 200, success = true, failure = null, statusCode = 200)
        assertEquals(good, good.enforceExecutionDeadline(5000, 220))
        assertEquals(ProbeFailure.TIMEOUT, good.copy(elapsedMs = 5001).enforceExecutionDeadline(5000, 5002).failure)
        assertFalse(good.enforceExecutionDeadline(5000, 795096).success)
        val optional = raw.copy(category = "morphe-extra", pathStage = ResearchPathStage.SOCKS_CONNECT,
            socksReplyCode = null, failure = ProbeFailure.SOCKS).enforceExecutionDeadline(5000, 6100)
        assertEquals(ProbeFailure.IO, optional.failure)
        val row = ResearchMeasurement("-s6", null, 1, ResearchPhase.SCREENING,
            ResearchProfile.balanced.copy(repeats = 1), listOf(failed), "fixture", 123,
            expectedResources = listOf(ResearchResource(raw.url, raw.category)), scoringVersion = ADAPTIVE_SCORING_VERSION)
        assertEquals(MeasurementValidity.INFRASTRUCTURE, row.assessment().validity)
        assertNull(row.assessment().networkRating)
    }

    @Test fun sleepClockDeltaDoesNotTreatOrdinaryElapsedTimeAsSleep() {
        assertEquals(0L, researchCpuSuspendMs(5000, 5000))
        assertEquals(0L, researchCpuSuspendMs(4999, 5000))
        assertEquals(795000L, researchCpuSuspendMs(800000, 5000))
    }

    @Test fun wakeLeaseRenewsOnlyWhileOwnerIsActiveAndReleasesOnCancellation() = runBlocking {
        val acquisitions = AtomicInteger()
        val releases = AtomicInteger()
        val renewed = CompletableDeferred<Unit>()
        val states = mutableListOf<String>()
        val job = launch {
            withResearchCpuLease(
                acquire = { if (acquisitions.incrementAndGet() == 2) renewed.complete(Unit) },
                release = { releases.incrementAndGet() },
                onState = { states.add(it) },
                renewalDelayMs = 1,
            ) { awaitCancellation() }
        }
        try {
            withTimeout(3000) { renewed.await() }
        } finally {
            job.cancelAndJoin()
        }
        assertTrue(acquisitions.get() >= 2)
        assertEquals(1, releases.get())
        assertEquals(listOf("RESEARCH_CPU_WAKE_LOCK_ACQUIRED", "RESEARCH_CPU_WAKE_LEASE_ENDED"), states)
    }

    @Test fun unavailableWakeLeaseIsExplicitAndDoesNotInventResearchEvidence() = runBlocking {
        val states = mutableListOf<String>()
        var released = 0
        val value = withResearchCpuLease(
            acquire = { throw SecurityException("fixture") },
            release = { released++ },
            onState = { states.add(it) },
        ) { 17 }
        assertEquals(17, value)
        assertEquals(1, released)
        assertEquals(listOf("RESEARCH_CPU_WAKE_LOCK_UNAVAILABLE"), states)
    }
}
