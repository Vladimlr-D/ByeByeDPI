package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.CompletableDeferred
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
import java.util.concurrent.TimeUnit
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
            assertSame(ResearchSocketResult.Unavailable, executor.execute(1000) { error("must not start") })
        } finally {
            release.countDown()
        }
        withTimeout(3000) { while (executor.hasUnverifiedCleanup) delay(5) }
        assertEquals(12, (executor.execute(2000) { 12 } as ResearchSocketResult.Completed).result.getOrThrow())
    }

    @Test(timeout = 10000) fun parentCancellationDoesNotJoinUninterruptibleSocketWorker() = runBlocking {
        val executor = ResearchSocketExecutor(1, graceMs = 100)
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
            assertSame(ResearchSocketResult.Unavailable, executor.execute(1000) { error("must not start") })
        } finally {
            release.countDown()
            task.cancelAndJoin()
        }
        withTimeout(3000) { while (executor.hasUnverifiedCleanup) delay(5) }
        assertFalse(executor.hasUnverifiedCleanup)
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
