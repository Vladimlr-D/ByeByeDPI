package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

class ResearchSocketExecutionTest {
    @Test(timeout = 10000) fun realSocketDeadlineClosesRawTransportBeforeReturning() = runBlocking {
        val executor = ResearchSocketExecutor(2)
        assertEquals(42, (executor.execute(2000) { 42 } as ResearchSocketResult.Completed).result.getOrThrow())
        ServerSocket(0).use { server ->
            val closed = CountDownLatch(1)
            thread(isDaemon = true) {
                server.accept().use { socket ->
                    if (socket.getInputStream().read() == -1) closed.countDown()
                }
            }
            val start = System.nanoTime()
            val timed = executor.execute(400) { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", server.localPort))
                socket.getInputStream().read()
            }
            assertSame(ResearchSocketResult.Deadline, timed)
            assertTrue(closed.await(2, TimeUnit.SECONDS))
            assertTrue((System.nanoTime() - start) / 1_000_000 < 3000)
            assertFalse(executor.hasUnverifiedCleanup)
        }
    }

    @Test(timeout = 10000) fun stuckOperationCannotHoldDeadlineOrPermitReplacementWork() = runBlocking {
        val executor = ResearchSocketExecutor(1, graceMs = 100)
        val release = CountDownLatch(1)
        val entered = CountDownLatch(1)
        try {
            val result = executor.execute(400) {
                entered.countDown()
                release.await()
                1
            }
            assertEquals(0L, entered.count)
            assertSame(ResearchSocketResult.CleanupUnverified, result)
            assertTrue(executor.hasUnverifiedCleanup)
            assertSame(ResearchSocketResult.CleanupUnverified, executor.execute(1000) { error("must not start") })
        } finally {
            release.countDown()
        }
        withTimeout(3000) { while (executor.hasUnverifiedCleanup) delay(5) }
        assertEquals(12, (executor.execute(2000) { 12 } as ResearchSocketResult.Completed).result.getOrThrow())
    }

    @Test(timeout = 10000) fun parentCancellationDoesNotJoinUninterruptibleSocketWorker() = runBlocking {
        val executor = ResearchSocketExecutor(1, graceMs = 2000)
        val release = CountDownLatch(1)
        val entered = CompletableDeferred<Unit>()
        val task = launch { executor.execute(8000) {
            entered.complete(Unit)
            release.await()
            1
        } }
        try {
            withTimeout(3000) { entered.await(); task.cancelAndJoin() }
            assertTrue(executor.hasUnverifiedCleanup)
            val trace = ResearchSocketTrace({ System.nanoTime() / 1_000_000L })
            assertSame(ResearchSocketResult.CleanupPending, executor.execute(1000, trace) { error("must not start") })
            assertEquals(1, trace.resumed()?.pendingCleanupCount)
            assertEquals(0, trace.resumed()?.quarantinedCount)
        } finally {
            release.countDown()
            task.cancelAndJoin()
        }
        withTimeout(3000) { while (executor.hasUnverifiedCleanup) delay(5) }
        assertFalse(executor.hasUnverifiedCleanup)
    }

    @Test(timeout = 10000) fun traceSeparatesIndependentDeadlineFromDelayedCallerDelivery() = runBlocking {
        val executor = ResearchSocketExecutor(1)
        val trace = ResearchSocketTrace({ System.nanoTime() / 1_000_000L })
        ServerSocket(0).use { server ->
            val closed = CountDownLatch(1)
            thread(isDaemon = true) {
                server.accept().use { socket ->
                    if (socket.getInputStream().read() == -1) closed.countDown()
                }
            }
            val task = launch {
                assertSame(ResearchSocketResult.Deadline, executor.execute(400, trace) { socket ->
                    socket.connect(InetSocketAddress("127.0.0.1", server.localPort))
                    socket.getInputStream().read()
                })
            }
            // Let the child suspend, then keep the caller event loop occupied
            // while the independent timer and socket closer continue.
            kotlinx.coroutines.yield()
            assertTrue(closed.await(3, TimeUnit.SECONDS))
            Thread.sleep(300)
            task.join()
            val timing = checkNotNull(trace.resumed())
            assertNotNull(timing.workerStartedMs)
            assertNotNull(timing.deadlineFiredMs)
            assertNotNull(timing.closeReturnedMs)
            assertNotNull(timing.workReturnedMs)
            assertTrue(timing.resultPublishedMs!! >= timing.deadlineFiredMs!!)
            assertTrue(timing.callerResumedMs!! - timing.resultPublishedMs!! >= 150)
            assertFalse(executor.hasUnverifiedCleanup)
        }
    }

    @Test(timeout = 10000) fun traceFreezesUnverifiedCleanupAtPublication() = runBlocking {
        val executor = ResearchSocketExecutor(1, graceMs = 100)
        val trace = ResearchSocketTrace({ System.nanoTime() / 1_000_000L })
        val release = CountDownLatch(1)
        try {
            assertSame(ResearchSocketResult.CleanupUnverified, executor.execute(400, trace) {
                release.await()
                1
            })
            val timing = checkNotNull(trace.resumed())
            assertNotNull(timing.graceFiredMs)
            assertNull(timing.workReturnedMs)
            assertNotNull(timing.resultPublishedMs)
            val blocked = ResearchSocketTrace({ System.nanoTime() / 1_000_000L })
            assertSame(ResearchSocketResult.CleanupUnverified, executor.execute(1000, blocked) { error("must not start") })
            assertEquals(true, blocked.resumed()?.blockedByCleanup)
            assertEquals(1, blocked.resumed()?.quarantinedCount)
            assertEquals(0, blocked.resumed()?.pendingCleanupCount)
            assertNull(blocked.resumed()?.workerStartedMs)
        } finally {
            release.countDown()
        }
        withTimeout(3000) { while (executor.hasUnverifiedCleanup) delay(5) }
        assertNull(trace.resumed()?.workReturnedMs)
    }

    @Test(timeout = 10000) fun blockedInlineContinuationCannotDelayAnotherDeadline() = runBlocking {
        val executor = ResearchSocketExecutor(2, graceMs = 100)
        val releaseWork = CountDownLatch(1)
        val releaseCaller = CountDownLatch(1)
        val callerEntered = CountDownLatch(1)
        val trace = ResearchSocketTrace({ System.nanoTime() / 1_000_000L })
        val first = launch(kotlinx.coroutines.Dispatchers.Unconfined) {
            assertSame(ResearchSocketResult.CleanupUnverified, executor.execute(500) {
                releaseWork.await()
                1
            })
            callerEntered.countDown()
            releaseCaller.await()
        }
        try {
            // Both slots admitted before the first operation reaches quarantine.
            val second = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                executor.execute(1200, trace) {
                    releaseWork.await()
                    2
                }
            }
            assertTrue(callerEntered.await(3, TimeUnit.SECONDS))
            // The first caller remains blocked inline; the second timer and
            // publisher still run without waiting for that caller.
            assertSame(ResearchSocketResult.CleanupUnverified, withTimeout(3000) { second.await() })
            val timing = checkNotNull(trace.resumed())
            assertTrue(timing.deadlineFiredMs!! in 1100L..2200L)
            assertNotNull(timing.deliveryStartedMs)
        } finally {
            releaseCaller.countDown()
            releaseWork.countDown()
            first.join()
        }
        withTimeout(3000) { while (executor.hasUnverifiedCleanup) delay(5) }
    }

    @Test(timeout = 10000) fun elapsedDeadlineRejectsWorkerStartBeforeTimerCallback() = runBlocking {
        val reads = AtomicInteger()
        val executor = ResearchSocketExecutor(1, nowNanos = {
            if (reads.getAndIncrement() == 0) 0L else TimeUnit.SECONDS.toNanos(31)
        })
        val trace = ResearchSocketTrace({ System.nanoTime() / 1_000_000L })
        assertSame(ResearchSocketResult.Deadline, executor.execute(30_000, trace) {
            error("expired work must not start")
        })
        val timing = checkNotNull(trace.resumed())
        assertNull(timing.deadlineFiredMs)
        assertNotNull(timing.deadlineObservedMs)
        assertNotNull(timing.closeReturnedMs)
        assertFalse(executor.hasUnverifiedCleanup)
    }

    @Test(timeout = 10000) fun elapsedDeadlineRejectsLateCompletionBeforeTimerCallback() = runBlocking {
        val nanos = AtomicLong()
        val executor = ResearchSocketExecutor(1, nowNanos = { nanos.get() })
        val trace = ResearchSocketTrace({ System.nanoTime() / 1_000_000L })
        assertSame(ResearchSocketResult.Deadline, executor.execute(30_000, trace) {
            nanos.set(TimeUnit.SECONDS.toNanos(31))
            42
        })
        val timing = checkNotNull(trace.resumed())
        assertNull(timing.deadlineFiredMs)
        assertNotNull(timing.deadlineObservedMs)
        assertNotNull(timing.closeReturnedMs)
        assertFalse(executor.hasUnverifiedCleanup)
    }

    @Test(timeout = 10000) fun elapsedDeadlineAlsoCheckedAtFinalSettlement() = runBlocking {
        val reads = AtomicInteger()
        val executor = ResearchSocketExecutor(1, nowNanos = {
            if (reads.getAndIncrement() < 3) 0L else TimeUnit.SECONDS.toNanos(31)
        })
        val trace = ResearchSocketTrace({ System.nanoTime() / 1_000_000L })
        assertSame(ResearchSocketResult.Deadline, executor.execute(30_000, trace) { 42 })
        val timing = checkNotNull(trace.resumed())
        assertNull(timing.deadlineFiredMs)
        assertNotNull(timing.deadlineObservedMs)
        assertNotNull(timing.closeReturnedMs)
        assertFalse(executor.hasUnverifiedCleanup)
    }

    @Test(timeout = 10000) fun contendedTaskLockCannotDelayPeerSocketDeadline() = runBlocking {
        val locked = CountDownLatch(1)
        val release = CountDownLatch(1)
        val blockFirst = AtomicBoolean(true)
        val executor = ResearchSocketExecutor(2, nowNanos = {
            // Fault injection inside the first worker's task lock; not a
            // network or Android scheduling model.
            if (Thread.currentThread().name == "netevolve-research-io" &&
                blockFirst.compareAndSet(true, false)) {
                locked.countDown()
                release.await()
            }
            System.nanoTime()
        })
        ServerSocket(0).use { server ->
            val peerClosed = CountDownLatch(1)
            thread(isDaemon = true) {
                server.accept().use { socket ->
                    if (socket.getInputStream().read() == -1) peerClosed.countDown()
                }
            }
            val first = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                executor.execute(200) { 42 }
            }
            try {
                assertTrue(locked.await(2, TimeUnit.SECONDS))
                val trace = ResearchSocketTrace({ System.nanoTime() / 1_000_000L })
                val second = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                    executor.execute(600, trace) { socket ->
                        socket.connect(InetSocketAddress("127.0.0.1", server.localPort))
                        socket.getInputStream().read()
                    }
                }
                // The first task remains blocked throughout both assertions.
                assertSame(ResearchSocketResult.Deadline, withTimeout(2000) { second.await() })
                assertTrue(peerClosed.await(1, TimeUnit.SECONDS))
                val timing = checkNotNull(trace.resumed())
                assertNotNull(timing.deadlineFiredMs)
                assertNotNull(timing.deadlineHandledMs)
                assertNotNull(timing.closeReturnedMs)
            } finally {
                release.countDown()
                first.await()
            }
            assertFalse(executor.hasUnverifiedCleanup)
        }
    }


    @Test(timeout = 10000) fun blockedPrimaryTimerStillClosesRealSocketByIndependentWatchdog() = runBlocking {
        val primary = ScheduledThreadPoolExecutor(1)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        primary.execute { entered.countDown(); release.await() }
        try {
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            val executor = ResearchSocketExecutor(1, timer = primary)
            val trace = ResearchSocketTrace({ System.nanoTime() / 1_000_000L })
            ServerSocket(0).use { server ->
                val closed = CountDownLatch(1)
                thread(isDaemon = true) { server.accept().use { if (it.getInputStream().read() == -1) closed.countDown() } }
                assertSame(ResearchSocketResult.Deadline, withTimeout(2500) {
                    executor.execute(400, trace) { socket ->
                        socket.connect(InetSocketAddress("127.0.0.1", server.localPort))
                        socket.getInputStream().read()
                    }
                })
                assertTrue(closed.await(1, TimeUnit.SECONDS))
                val timing = checkNotNull(trace.resumed())
                assertNotNull(timing.watchdogDeadlineHandledMs)
                val primaryTiming = checkNotNull(timing.primaryDeadline)
                val backupTiming = checkNotNull(timing.backupDeadline)
                assertEquals(400L, primaryTiming.requestedDelayMs)
                assertEquals(500L, backupTiming.requestedDelayMs)
                assertNull(primaryTiming.callbackAtMs)
                assertEquals(true, primaryTiming.cancelAccepted)
                assertNotNull(backupTiming.callbackAtMs)
                assertNotNull(backupTiming.nanoElapsedMs)
                assertEquals(false, backupTiming.skippedAtEntry)
                assertTrue(timing.deadlineFiredMs!! in 400L..1500L)
                assertNotNull(timing.closeReturnedMs)
                assertFalse(executor.hasUnverifiedCleanup)
            }
        } finally {
            release.countDown()
            primary.shutdown()
        }
    }

    @Test(timeout = 10000) fun blockedPrimaryTimerCannotSuppressCleanupQuarantine() = runBlocking {
        val primary = ScheduledThreadPoolExecutor(1)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val releaseWork = CountDownLatch(1)
        primary.execute { entered.countDown(); release.await() }
        val executor = ResearchSocketExecutor(1, graceMs = 100, timer = primary)
        val trace = ResearchSocketTrace({ System.nanoTime() / 1_000_000L })
        try {
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            assertSame(ResearchSocketResult.CleanupUnverified, withTimeout(2500) {
                executor.execute(400, trace) { releaseWork.await(); 1 }
            })
            assertNotNull(trace.resumed()?.watchdogDeadlineHandledMs)
            assertNotNull(trace.resumed()?.watchdogGraceHandledMs)
            assertTrue(executor.hasUnverifiedCleanup)
            assertSame(ResearchSocketResult.CleanupUnverified, executor.execute(1000) { error("must not enter") })
        } finally {
            releaseWork.countDown()
            release.countDown()
        }
        try {
            withTimeout(3000) { while (executor.hasUnverifiedCleanup) delay(5) }
            assertFalse(executor.hasUnverifiedCleanup)
        } finally {
            primary.shutdownNow()
        }
    }

    @Test(timeout = 10000) fun bothBlockedTimersExposeLatePrimaryAndCancelledBackupWithoutReclassifyingEvidence() = runBlocking {
        val primary = ScheduledThreadPoolExecutor(1)
        val backup = ScheduledThreadPoolExecutor(1)
        val entered = CountDownLatch(2)
        val releasePrimary = CountDownLatch(1)
        val releaseBackup = CountDownLatch(1)
        primary.execute { entered.countDown(); releasePrimary.await() }
        backup.execute { entered.countDown(); releaseBackup.await() }
        try {
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            val executor = ResearchSocketExecutor(1, timer = primary, watchdog = backup)
            val trace = ResearchSocketTrace({ System.nanoTime() / 1_000_000L })
            val started = AtomicBoolean(false)
            ServerSocket(0).use { server ->
                thread(isDaemon = true) { server.accept().use { it.getInputStream().read() } }
                val result = async {
                    executor.execute(1000, trace) { socket ->
                        socket.connect(InetSocketAddress("127.0.0.1", server.localPort))
                        started.set(true)
                        socket.getInputStream().read()
                    }
                }
                withTimeout(2000) { while (!started.get()) delay(5) }
                delay(1600)
                assertFalse(result.isCompleted)
                releasePrimary.countDown()
                assertSame(ResearchSocketResult.Deadline, withTimeout(2000) { result.await() })
                val timing = checkNotNull(trace.resumed())
                val first = checkNotNull(timing.primaryDeadline)
                val second = checkNotNull(timing.backupDeadline)
                assertTrue(first.nanoElapsedMs!! >= 1500L)
                assertTrue(first.callbackAtMs!! - first.scheduledAtMs >= 1500L)
                assertEquals(false, first.skippedAtEntry)
                assertNull(second.callbackAtMs)
                assertEquals(true, second.cancelAccepted)
                assertNull(timing.verifiedDeadlinePublication(1000, 100, 1000))
                assertFalse(executor.hasUnverifiedCleanup)
            }
        } finally {
            releasePrimary.countDown()
            releaseBackup.countDown()
            primary.shutdownNow()
            backup.shutdownNow()
        }
    }

    @Test fun scheduleEntryAndCancellationAreDistinctFrozenObservations() {
        val now = AtomicLong(100)
        val trace = ResearchSocketTrace(now::get)
        trace.deadlineScheduled(false, 50)
        trace.deadlineScheduled(true, 150)
        now.set(170)
        trace.deadlineCallbackEntered(false, true)
        trace.deadlineCancelled(true, true)
        trace.publish()
        now.set(500)
        trace.deadlineCallbackEntered(true, true)
        val timing = checkNotNull(trace.resumed())
        assertEquals(70L, timing.primaryDeadline?.callbackAtMs)
        assertEquals(true, timing.primaryDeadline?.skippedAtEntry)
        assertNull(timing.deadlineFiredMs)
        assertNull(timing.backupDeadline?.callbackAtMs)
        assertEquals(true, timing.backupDeadline?.cancelAccepted)
    }

    @Test fun executionFaultsNeverBecomeOrdinaryNetworkTimeouts() {
        val raw = ResearchProbe("https://fixture.invalid/", "core", 4000, false,
            failure = ProbeFailure.IO, pathStage = ResearchPathStage.DESTINATION_TLS,
            socksReplyCode = 0, transportDetail = PROBE_IO_CLEANUP_UNVERIFIED)
        assertEquals(PROBE_IO_CLEANUP_UNVERIFIED, raw.enforceExecutionDeadline(3000, 100000).executionFault)
        assertEquals(ProbeFailure.IO, raw.enforceExecutionDeadline(3000, 100000).failure)
        assertFalse(raw.canRetryClosingDirect())
    }
}
