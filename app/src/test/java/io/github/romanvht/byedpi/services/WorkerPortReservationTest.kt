package io.github.romanvht.byedpi.services

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class WorkerPortReservationTest {
    @Test fun repeatedEphemeralProposalDoesNotFailOtherSlots() = runBlocking {
        val occupied = mutableSetOf(40000, 40001)
        val proposals = ArrayDeque(listOf(40000, 40001, 40000, 40002))
        assertEquals(40002, claimWorkerPort(occupied, discover = { proposals.removeFirst() }))
        assertEquals(setOf(40000, 40001, 40002), occupied)
        assertNull(claimWorkerPort(occupied, attempts = 3, discover = { 40000 }))
        assertEquals(setOf(40000, 40001, 40002), occupied)
    }
    @Test fun interleavedEightSlotsNeverClaimDuplicatePort() = runBlocking {
        val occupied = mutableSetOf<Int>()
        var next = 40000
        val ports = (1..8).map { async {
            var first = true
            claimWorkerPort(occupied, discover = {
                val port = if (first) 40000 else ++next
                first = false
                yield()
                port
            })
        } }.awaitAll()
        assertTrue(ports.none { it == null })
        assertEquals(8, ports.toSet().size)
        assertEquals(ports.toSet(), occupied)
    }
    @Test fun cleanupFailureDuringDiscoveryCannotReservePort() = runBlocking {
        val occupied = mutableSetOf(40000)
        assertTrue(runCatching {
            claimWorkerPort(occupied, discover = { 40001 }, verify = { error("cleanup unverified") })
        }.isFailure)
        assertEquals(setOf(40000), occupied)
    }
}
