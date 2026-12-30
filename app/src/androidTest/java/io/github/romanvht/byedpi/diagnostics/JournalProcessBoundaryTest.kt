package io.github.romanvht.byedpi.diagnostics

import android.os.Process
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

/** Two AndroidJUnitRunner invocations in a disposable offline AVD, coordinated by CI. */
class JournalProcessBoundaryTest {
    private val directory get() = File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir,
        "fixture-journal")
    private val id = "00000000-0000-4000-8000-000000000001"
    private val run = "00000000-0000-4000-8000-000000000002"
    private fun open() = DiagnosticSessions(directory, DiagnosticRuntime.build(),
        System::currentTimeMillis, SystemClock::elapsedRealtime, { DiagnosticSnapshot("unknown", null, null, false) })

    private fun requireHarness() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("journalFixture") == "isolated")
    }

    @Test fun writer() {
        requireHarness()
        val journal = open()
        journal.begin(DiagnosticOrigin.RESEARCH, run, sessionId = id, ownerPid = Process.myPid())
        assertTrue(journal.append(id, DiagnosticCategory.GENERAL, DiagnosticKind.CHECKPOINT,
            DiagnosticDetails(runId = run, decision = "TIME", completed = 17, checkpointSaved = true)))
        val last = File(directory, "$id.json").readBytes()
        val blocked = File(directory, "$id.json.pending")
        assertTrue(blocked.mkdir())
        try {
            journal.append(id, DiagnosticCategory.GENERAL, DiagnosticKind.CHECKPOINT,
                DiagnosticDetails(runId = run, decision = "TIME", completed = 18, checkpointSaved = false))
            fail("Expected atomic publication failure")
        } catch (_: IOException) {
            assertEquals(1L, journal.recentForExport(byteLimit = 65536).writer.failures["ATOMIC_WRITE_FAILED"] ?: -1L)
        }
        assertArrayEquals(last, File(directory, "$id.json").readBytes())
        File(directory, "ready").writeText(Process.myPid().toString())
        SystemClock.sleep(90000)
        fail("No external process stop")
    }

    @Test fun reader() {
        requireHarness()
        val oldPid = File(directory, "ready").readText().toInt()
        assertTrue(oldPid != Process.myPid())
        val journal = open()
        val window = journal.recentForExport(byteLimit = 65536)
        assertTrue(window.writer.failures.isEmpty())
        assertTrue(window.omitted.isEmpty())
        val restored = window.rows.single()
        assertEquals(id, restored.sessionId)
        assertEquals(run, restored.relatedRunId)
        assertEquals(oldPid, restored.ownerPid ?: -1)
        assertTrue(journal.interrupted(restored))
        assertNull(restored.closedAt)
        assertEquals(3, restored.nextSeq)
        val event = restored.events.single { it.kind == DiagnosticKind.CHECKPOINT }
        assertEquals("$id-2", event.eventId)
        assertEquals(run, event.details.runId)
        assertEquals(restored.ownerSegment, event.segmentId)
        assertEquals(17, event.details.completed ?: -1)
        assertTrue(event.details.checkpointSaved == true)
        assertFalse(journal.append(id, DiagnosticCategory.GENERAL, DiagnosticKind.USER_MARKER, DiagnosticDetails()))
        assertEquals(restored, journal.read(id))
        File(directory, "read-ok").writeText("17")
    }
}
