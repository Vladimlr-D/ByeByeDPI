package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlinx.coroutines.delay
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class ResearchShadowReadTest {
    @Test fun startsOnlyAfterSavedScreeningAndConsumesAtMostOnce() = runBlocking {
        coroutineScope {
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val read = ResearchShadowRead<String>(this, Dispatchers.Default, lane = ResearchShadowLane())
            read.prepare { started.complete(Unit); release.await(); "advice" }
            assertFalse(started.isCompleted)
            assertNull(read.poll())
            read.afterScreeningSaved()
            withTimeout(1_000) { started.await() }
            assertNull(read.poll())
            release.complete(Unit)
            val advice = withTimeout(2_000) {
                var value: String? = null
                while (value == null) {
                    value = read.poll()
                    if (value == null) yield()
                }
                value
            }
            assertEquals("advice", advice)
            assertNull(read.poll())
        }
    }

    @Test fun cancellationDiscardsPreparedOrPendingAdvice() = runBlocking {
        coroutineScope {
            val started = CompletableDeferred<Unit>()
            val stopped = CompletableDeferred<Unit>()
            val read = ResearchShadowRead<String>(this, Dispatchers.Default, lane = ResearchShadowLane())
            read.prepare { error("must not start") }
            read.cancel()
            read.afterScreeningSaved()
            assertNull(read.poll())
            read.prepare { started.complete(Unit); try { awaitCancellation() } finally { stopped.complete(Unit) } }
            read.afterScreeningSaved()
            withTimeout(1_000) { started.await() }
            read.cancel()
            withTimeout(1_000) { stopped.await() }
            assertNull(read.poll())
        }
    }

    @Test fun optionalFailureAndCooperativeTimeoutDoNotCancelTheOwner() = runBlocking {
        coroutineScope {
            val read = ResearchShadowRead<String>(this, Dispatchers.Default, lane = ResearchShadowLane())
            val entered = CompletableDeferred<Unit>()
            read.prepare { entered.complete(Unit); error("memory unavailable") }
            read.afterScreeningSaved()
            withTimeout(1_000) { entered.await() }
            assertNull(read.poll())
        }
        coroutineScope {
            val stopped = CompletableDeferred<Unit>()
            val read = ResearchShadowRead<String>(this, Dispatchers.Default, 100, ResearchShadowLane())
            read.prepare { try { awaitCancellation() } finally { stopped.complete(Unit) } }
            read.afterScreeningSaved()
            withTimeout(2_000) { stopped.await() }
            assertNull(read.poll())
        }
    }

    @Test(timeout = 10000) fun blockedReadCannotHoldOwnerOrLaunchSecondReadAcrossRuns() = runBlocking {
        val lane = ResearchShadowLane()
        val entered = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        try {
            withTimeout(1_000) {
                coroutineScope {
                    val read = ResearchShadowRead<String>(this, Dispatchers.IO, 5000, lane)
                    read.prepare { entered.complete(Unit); release.await(); "stale" }
                    read.afterScreeningSaved()
                    entered.await()
                    read.cancel()
                    assertNull(read.poll())
                }
            }
            // First read still physically blocked, yet owner already completed.
            assertEquals(1L, release.count)
            coroutineScope {
                val second = ResearchShadowRead<String>(this, Dispatchers.IO, lane = lane)
                second.prepare { error("must not start or queue") }
                second.afterScreeningSaved()
                assertNull(second.poll())
                second.cancel()
            }
        } finally {
            release.countDown()
        }
        // Verify the lane recovers when the original blocking operation returns.
        val next = withTimeout(3000) {
            var handle: ResearchShadowLane.Handle<String>? = null
            while (handle == null) {
                handle = lane.start(Dispatchers.IO, 1000) { "fresh" }
                if (handle == null) delay(5)
            }
            handle
        }
        assertEquals("fresh", next.deferred.await())
    }

    @Test(timeout = 10000) fun blockedCancellationHandlerNeverRunsOnOwnerAndKeepsLaneOccupied() = runBlocking {
        val lane = ResearchShadowLane()
        val entered = CompletableDeferred<Unit>()
        val cancelling = CountDownLatch(1)
        val release = CountDownLatch(1)
        try {
            withTimeout(1000) {
                coroutineScope {
                    val read = ResearchShadowRead<String>(this, Dispatchers.IO, 5000, lane)
                    read.prepare {
                        kotlinx.coroutines.suspendCancellableCoroutine<String> { continuation ->
                            continuation.invokeOnCancellation { cancelling.countDown(); release.await() }
                            entered.complete(Unit)
                        }
                    }
                    read.afterScreeningSaved()
                    entered.await()
                    read.cancel()
                }
            }
            assertTrue(cancelling.await(2, TimeUnit.SECONDS))
            assertNull(lane.start(Dispatchers.IO, 1000) { "must not start" })
        } finally { release.countDown() }
        val next = withTimeout(3000) {
            var handle: ResearchShadowLane.Handle<String>? = null
            while (handle == null) {
                handle = lane.start(Dispatchers.IO, 1000) { "fresh" }
                if (handle == null) delay(5)
            }
            handle
        }
        assertEquals("fresh", next.deferred.await())
    }

    @Test(timeout = 10000) fun expiryCancellationHandlerCannotBlockCoroutineTimer() = runBlocking {
        val lane = ResearchShadowLane()
        val entered = CompletableDeferred<Unit>()
        val cancelling = CountDownLatch(1)
        val release = CountDownLatch(1)
        try {
            checkNotNull(lane.start(Dispatchers.IO, 150) {
                kotlinx.coroutines.suspendCancellableCoroutine<String> { continuation ->
                    continuation.invokeOnCancellation { cancelling.countDown(); release.await() }
                    entered.complete(Unit)
                }
            })
            withTimeout(1000) { entered.await() }
            assertTrue(cancelling.await(2, TimeUnit.SECONDS))
            // The cancellation callback is still physically blocked. The
            // common coroutine delay scheduler must nevertheless advance.
            withTimeout(1000) { delay(20) }
            assertNull(lane.start(Dispatchers.IO, 1000) { "must not start" })
        } finally { release.countDown() }
        val next = withTimeout(3000) {
            var handle: ResearchShadowLane.Handle<String>? = null
            while (handle == null) {
                handle = lane.start(Dispatchers.IO, 1000) { "fresh" }
                if (handle == null) delay(5)
            }
            handle
        }
        assertEquals("fresh", next.deferred.await())
    }
}
