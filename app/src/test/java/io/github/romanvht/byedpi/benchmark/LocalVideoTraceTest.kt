package io.github.romanvht.byedpi.benchmark

import org.junit.Assert.*
import org.junit.Test

class LocalVideoTraceTest {
    @Test fun startupAndShortPlayback() {
        val trace = LocalVideoTrace()
        trace.buffer(true)
        trace.buffer(false)
        assertNull(trace.firstMs)
        trace.frame(10, 0, 320, 180)
        trace.frame(210, 200, 320, 180)
        assertEquals(10L, trace.firstMs)
        assertEquals(200L, trace.progressMs)
        assertEquals("SHORT", trace.status)
        trace.buffer(true)
        trace.buffer(false)
        trace.frame(1410, 400, 320, 180)
        assertEquals("REBUFFER", trace.status)
        trace.error()
        assertEquals("ERROR", trace.status)
    }

    @Test fun userInterruptionsBreakContinuity() {
        for (reason in listOf("PAUSE", "SEEK")) {
            val trace = LocalVideoTrace()
            trace.frame(0, 0, 640, 360)
            trace.interrupt(reason)
            trace.buffer(true)
            trace.buffer(false)
            trace.frame(4000, 6000, 640, 360)
            assertEquals(reason, trace.status)
            assertEquals(0L, trace.progressMs)
        }
    }

    @Test fun gapWithoutBufferEvidenceRemainsUnexplained() {
        val trace = LocalVideoTrace()
        trace.frame(0, 0, 640, 360)
        trace.frame(1500, 200, 640, 360)
        assertEquals("FRAME_GAP", trace.status)
    }
}
