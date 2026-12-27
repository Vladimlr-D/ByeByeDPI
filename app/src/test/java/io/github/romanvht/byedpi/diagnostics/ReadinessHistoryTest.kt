package io.github.romanvht.byedpi.diagnostics

import org.junit.Assert.*
import org.junit.Test

class ReadinessHistoryTest {
    @Test fun historyKeepsOnlyKnownTransportSlotsAndOriginalObservation() {
        val state = DeviceReadiness(DiagnosticNetwork.WIFI, ReadinessState.OK, ReadinessState.ATTENTION,
            ReadinessState.UNKNOWN, ReadinessState.OK, ReadinessState.UNKNOWN)
        val saved = ReadinessObservation(state, 123L)
        val slots = ReadinessHistory.slots(mapOf("WIFI" to saved.encode(), "unrelated" to "private"))
        assertEquals(listOf(DiagnosticNetwork.WIFI, DiagnosticNetwork.MOBILE), slots.map { it.network })
        assertEquals(ReadinessHistoryStatus.RECORDED, slots[0].status)
        assertEquals(saved, slots[0].observation)
        assertEquals(ReadinessHistoryStatus.NOT_RECORDED, slots[1].status)
        assertNull(slots[1].observation)
    }

    @Test fun malformedOrUnreadableHistoryDoesNotBecomeARealObservation() {
        val wrongNetwork = "1|WIFI|123|OK|ATTENTION|UNKNOWN|OK|UNKNOWN"
        val invalid = ReadinessHistory.slots(mapOf("WIFI" to 123, "MOBILE" to wrongNetwork))
        assertTrue(invalid.all { it.status == ReadinessHistoryStatus.INVALID && it.observation == null })
        assertTrue(ReadinessHistory.slots(null).all { it.status == ReadinessHistoryStatus.UNREADABLE && it.observation == null })
        assertEquals(ReadinessHistoryStatus.INVALID,
            ReadinessHistory.slots(mapOf("WIFI" to "x".repeat(257)))[0].status)
    }
}
