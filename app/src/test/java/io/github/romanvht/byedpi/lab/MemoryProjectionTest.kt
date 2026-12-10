package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class MemoryProjectionTest {
    private val resource = ResearchResource("https://example.org/", "web")
    private val plan = ResearchPlan(false, "", 42, listOf(resource), listOf("Control"),
        ResearchProfile.quick, 100, 10, 30, "test", 33, emptyList(), emptyMap(), "example.org")

    private fun report(count: Int, epoch: String = "epoch", id: String = "run"): ResearchReport =
        ResearchReport(id, 1, plan, measurements = List(count) { index ->
            ResearchMeasurement("-s${index + 1}", null, 1, ResearchPhase.SCREENING, ResearchProfile.quick,
                listOf(ResearchProbe(resource.url, resource.category, 3, true)), "fixture", 100,
                workerTask = ResearchWorkerTask(id, "-s${index + 1}", "attempt-$index", "worker"))
        }, memoryEpoch = epoch, controlMode = ResearchControlMode.STRICT)

    @Test fun laneDoesNotJoinCancelledReaderAndRefusesExtraWork() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val lane = MemoryWorkLane(scope)
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        try {
            val work = checkNotNull(lane.tryStart {
                entered.complete(Unit)
                release.await()
                42
            })
            withTimeout(3_000) {
                entered.await()
                val waiter = launch { work.await() }
                waiter.cancelAndJoin()
                assertFalse(work.isCompleted)
                assertNull(lane.tryStart { 43 })
                release.complete(Unit)
                assertEquals(42, work.await().getOrThrow())
            }
        } finally { release.complete(Unit); scope.cancel() }
    }

    @Test fun conflatedCheckpointsReplayAllRowsOnceWithoutBlockingProducer() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val lane = MemoryWorkLane(scope)
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val finished = CompletableDeferred<Unit>()
        val seen = mutableListOf<Int>()
        try {
            val session = checkNotNull(MemoryProjectionSession.start(lane, "run", "epoch",
                record = { _, _, index ->
                    if (index == 0) { entered.complete(Unit); release.await() }
                    seen.add(index)
                    if (index == 4) finished.complete(Unit)
                    MemoryWriteResult.RECORDED
                }, compare = { _, _ -> error("Not a pair") }))
            withTimeout(3_000) {
                assertTrue(session.offer(report(1)))
                entered.await()
                assertTrue(session.offer(report(2)))
                assertTrue(session.offer(report(5)))
                session.finish()
                assertNull(lane.tryStart { Unit })
                release.complete(Unit)
                finished.await()
                assertEquals(listOf(0, 1, 2, 3, 4), seen)
            }
        } finally { release.complete(Unit); scope.cancel() }
    }

    @Test fun cursorNeverContinuesAfterStaleEpochOrAcceptsAnotherRun() = runBlocking {
        val seen = mutableListOf<Int>()
        val cursor = MemoryProjectionCursor("run", "epoch", { _, _, index ->
            seen.add(index)
            MemoryWriteResult.STALE_EPOCH
        }, { _, _ -> error("Not a pair") })
        assertFalse(cursor.project(report(3)))
        assertFalse(cursor.project(report(4)))
        assertEquals(listOf(0), seen)
        assertTrue(runCatching { cursor.project(report(3, epoch = "different")) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { cursor.project(report(3, id = "other")) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { cursor.project(report(3).copy(controlMode = ResearchControlMode.STANDARD)) }
            .exceptionOrNull() is IllegalArgumentException)
        assertEquals(listOf(0), seen)
    }

    @Test fun replayRetriesFailedRowAndSkipsPreviouslyCompletedRows() = runBlocking {
        val seen = mutableListOf<Int>()
        var fail = true
        val cursor = MemoryProjectionCursor("run", "epoch", { _, _, index ->
            seen.add(index)
            if (index == 1 && fail) { fail = false; error("Fixture failure") }
            MemoryWriteResult.RECORDED
        }, { _, _ -> error("Not a pair") })
        assertTrue(runCatching { cursor.project(report(3)) }.isFailure)
        assertTrue(cursor.project(report(4)))
        assertTrue(cursor.project(report(4)))
        assertEquals(listOf(0, 1, 1, 2, 3), seen)
    }
}
