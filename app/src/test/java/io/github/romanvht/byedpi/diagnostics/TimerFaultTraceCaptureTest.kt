package io.github.romanvht.byedpi.diagnostics

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TimerFaultTraceCaptureTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun armIsValidatedAndConsumedOnlyOnce() {
        val file = folder.newFile()
        val token = "netevolve_timer_" + "0123456789abcdef".repeat(2)
        file.writeText("4000 $token\n")
        assertEquals(token, TimerFaultTraceCapture.consume(file, 4000))
        assertFalse(file.exists())
        assertNull(TimerFaultTraceCapture.consume(file, 4001))
    }

    @Test fun unknownExpiredFutureAndOversizedArmsCannotSignal() {
        val file = folder.newFile()
        val token = "netevolve_timer_" + "0".repeat(32)
        for ((text, now) in listOf(
            "4000 $token" to 904000L,
            "4000 $token" to 3999L,
            "4000 wrong" to 4000L,
            "4000 $token extra" to 4000L,
            "4000 $token " + "x".repeat(130) to 4000L
        )) {
            file.writeText(text)
            assertNull(TimerFaultTraceCapture.consume(file, now))
            assertFalse(file.exists())
        }
    }
}
