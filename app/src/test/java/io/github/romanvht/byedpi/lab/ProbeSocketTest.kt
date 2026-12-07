package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class ProbeSocketTest {
    private class RecordingSocket : Socket() {
        val closedLatch = CountDownLatch(1)
        val closedBy = AtomicReference<Thread>()
        val closes = AtomicInteger()

        override fun close() {
            closes.incrementAndGet()
            closedBy.set(Thread.currentThread())
            closedLatch.countDown()
        }
    }

    @Test fun cancellationClosesRawSocketAwayFromCallerAndOnlyOnce() {
        val owner = ProbeSocket()
        val socket = RecordingSocket()
        assertTrue(owner.acquire(socket))
        owner.cancel()
        owner.release(socket)
        owner.cancel()
        assertTrue(socket.closedLatch.await(3, TimeUnit.SECONDS))
        assertNotSame(Thread.currentThread(), socket.closedBy.get())
        assertEquals(1, socket.closes.get())
    }

    @Test fun cancellationBeforeOpenPreventsSocketUse() {
        val owner = ProbeSocket()
        val socket = RecordingSocket()
        owner.cancel()
        assertFalse(owner.acquire(socket))
        owner.release(socket)
        assertEquals(1, socket.closes.get())
    }

    @Test fun isolatedProtocolErrorsAreExcludedFromAutonomousScoring() {
        val upstreamFailure = ResearchProbe("https://example.org", "core", 1, false, failure = ProbeFailure.TLS)
        val socksFailure = upstreamFailure.copy(failure = ProbeFailure.SOCKS)
        requireIsolatedProbeBatch(listOf(upstreamFailure), manual = false)
        requireIsolatedProbeBatch(listOf(upstreamFailure, socksFailure), manual = true)
        assertThrows(IllegalStateException::class.java) {
            requireIsolatedProbeBatch(listOf(upstreamFailure, socksFailure), manual = false)
        }
        assertThrows(IllegalStateException::class.java) {
            requireIsolatedProbeBatch(emptyList(), manual = false)
        }
    }
}
