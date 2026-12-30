package io.github.romanvht.byedpi

import android.app.Activity
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.ViewModelProvider
import com.google.gson.JsonParser
import io.github.romanvht.byedpi.activities.DiagnosticExportState
import io.github.romanvht.byedpi.activities.DiagnosticSessionsActivity
import io.github.romanvht.byedpi.diagnostics.*
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.zip.ZipFile
import org.junit.Assert.*
import org.junit.Test
import org.junit.Before
import org.junit.After
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "ru", shadows = [AndroidUiSnapshotTest.SnapshotEnvironment::class])
@LooperMode(LooperMode.Mode.PAUSED)
class CheckpointReportFlowTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val store get() = DiagnosticRuntime.get(app)
    private val run = UUID.randomUUID().toString()
    private val directory get() = File(app.noBackupFilesDir, "diagnostic-sessions-v1")
    // The sandbox may reuse static objects across different temporary app directories.
    // Install a fresh real store per method, then restore the previous singleton.
    private val field = DiagnosticRuntime::class.java.getDeclaredField("sessions").apply { isAccessible = true }
    private var previous: Any? = null
    @Before fun isolate() {
        previous = field.get(DiagnosticRuntime)
        field.set(DiagnosticRuntime, DiagnosticSessions(directory, DiagnosticRuntime.build(),
            System::currentTimeMillis, android.os.SystemClock::elapsedRealtime,
            { DiagnosticSnapshot("unknown", null, null, false) }))
    }

    @After fun restore() { field.set(DiagnosticRuntime, previous) }

    private fun begin() = store.begin(DiagnosticOrigin.RESEARCH, run).sessionId
    private fun record(id: String, saved: Boolean?, owner: String = run) {
        assertTrue(store.append(id, DiagnosticCategory.GENERAL, DiagnosticKind.CHECKPOINT,
            DiagnosticDetails(runId = owner, decision = "COMPLETED", checkpointSaved = saved)))
    }

    private fun awaitUi(ready: () -> Boolean) {
        repeat(800) {
            shadowOf(Looper.getMainLooper()).idle()
            if (ready()) return
            Thread.sleep(10)
        }
        assertTrue("Timed out waiting for diagnostics", ready())
    }

    private fun Map<String, String>.json(name: String) = JsonParser.parseString(getValue(name)).asJsonObject
    private fun Map<String, String>.coverage() = json("manifest.json").getAsJsonObject("evidenceCoverage")
    private fun Map<String, String>.terminal() = json("nae/snapshot.json").get("lastTerminalInSelectedSessions")

    // Real FULL preview and CreateDocument result. Only the file picker is simulated.
    private fun export(afterPreview: () -> Unit = {}): Map<String, String> {
        val intent = Intent(app, DiagnosticSessionsActivity::class.java)
            .putExtra(DiagnosticSessionsActivity.EXTRA_PREVIEW_FULL, true)
        val target = File(app.cacheDir, "fixture-${UUID.randomUUID()}.zip")
        Robolectric.buildActivity(DiagnosticSessionsActivity::class.java, intent).setup().use { controller ->
            val a = controller.get()
            val state = ViewModelProvider(a)[DiagnosticExportState::class.java]
            awaitUi { state.fullArchive != null }
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            val text = checkNotNull(dialog.findViewById<TextView>(android.R.id.message)).text.toString()
            val summary = checkNotNull(state.fullArchive?.evidenceSummary)
            assertTrue(text.contains(summary))
            afterPreview()
            assertTrue(dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick())
            shadowOf(Looper.getMainLooper()).idle()
            val picker = checkNotNull(shadowOf(a).nextStartedActivityForResult)
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker.intent.action)
            shadowOf(a).receiveResult(picker.intent, Activity.RESULT_OK, Intent().setData(Uri.fromFile(target)))
            awaitUi { runCatching { ZipFile(target).use { it.getEntry("manifest.json") != null } }.getOrDefault(false) }
            val entries = ZipFile(target).use { zip ->
                zip.entries().asSequence().associate { it.name to zip.getInputStream(it).readBytes().decodeToString() }
            }
            assertEquals(summary, entries.coverage().get("summary").asString)
            assertTrue(entries.getValue("ANALYSIS.md").contains(summary))
            assertEquals("FULL", entries.json("manifest.json").get("mode").asString)
            return entries
        }
    }

    @Test fun foreignRunCannotSupplyProgressToFullSnapshot() {
        val id = begin()
        record(id, true, UUID.randomUUID().toString())
        val files = export()
        assertTrue(files.getValue("timeline.jsonl").contains("CHECKPOINT"))
        val evidence = files.json("nae/stop-evidence.json")
        assertEquals("UNKNOWN", evidence.getAsJsonObject("stopAnalysis").get("rootCause").asString)
        assertTrue(evidence.getAsJsonArray("journals")[0].asJsonObject.get("checkpoint").isJsonNull)
        assertTrue("Foreign checkpoint supplied the FULL result", files.terminal().isJsonNull)
        assertEquals(0, files.coverage().get("terminalCheckpointCount").asInt)
        assertFalse(files.getValue("ANALYSIS.md").contains("Progress at last checkpoint: saved."))
    }

    @Test fun foreignTailCannotReplaceNegativeProgressDuringExport() {
        val id = begin()
        record(id, false)
        record(id, true, UUID.randomUUID().toString())
        val files = export { record(id, true) }
        assertEquals("$id-2", files.terminal().asJsonObject.get("eventId").asString)
        assertFalse(files.terminal().asJsonObject.get("checkpointSaved").asBoolean)
        assertEquals(1, files.coverage().get("terminalCheckpointCount").asInt)
        assertTrue(files.getValue("ANALYSIS.md").contains("Progress at last checkpoint: not saved."))
    }

    @Test fun negativeProgressIsNotAdvertisedAsSavedInRussian() {
        record(begin(), false)
        val files = export()
        assertFalse(files.terminal().asJsonObject.get("checkpointSaved").asBoolean)
        val text = files.coverage().get("summary").asString
        assertTrue("Expected Russian preview", text.contains("Исследование"))
        assertFalse("A recorded checkpoint does not prove progress was saved",
            text.contains("Сохранённых финальных контрольных точек"))
    }

    private fun changeSegment(id: String, value: String?) {
        val file = File(directory, "$id.json")
        val json = JsonParser.parseString(file.readText()).asJsonObject
        val checkpoint = json.getAsJsonArray("events")[1].asJsonObject
        if (value == null) checkpoint.remove("segmentId") else checkpoint.addProperty("segmentId", value)
        file.writeText(json.toString())
        assertNotNull(store.read(id))
    }

    @Test fun wrongWriterCannotContributeAProgressFlag() {
        val id = begin()
        record(id, true)
        changeSegment(id, "other-writer")
        val files = export()
        assertTrue(files.terminal().isJsonNull)
        assertEquals(0, files.coverage().get("terminalCheckpointCount").asInt)
        assertEquals(1, files.coverage().getAsJsonObject("checkpointProgress").get("excluded").asInt)
        assertTrue(files.json("nae/stop-evidence.json").getAsJsonObject("stopAnalysis").get("saved").isJsonNull)
    }

    @Test fun legacyRowStillCountedButMissingWriterIsNotProofOfSave() {
        val id = begin()
        record(id, true)
        changeSegment(id, null)
        val files = export()
        assertEquals(1, files.coverage().get("terminalCheckpointCount").asInt)
        assertTrue(files.terminal().asJsonObject.get("checkpointSaved").isJsonNull)
        val evidence = files.json("nae/stop-evidence.json")
        assertTrue(evidence.getAsJsonArray("journals")[0].asJsonObject.getAsJsonObject("checkpoint")
            .get("progressSaved").isJsonNull)
        assertTrue(evidence.getAsJsonObject("stopAnalysis").get("saved").isJsonNull)
        assertEquals(1, files.coverage().getAsJsonObject("checkpointProgress").get("unknown").asInt)
        assertTrue(files.getValue("ANALYSIS.md").contains("Progress at last checkpoint: not recorded."))
    }

    @Test fun progressFlagsAreCountsOfRecordsAndNeverProofOfRecovery() {
        val id = begin()
        for (flag in listOf(true, false, null)) record(id, flag)
        val files = export()
        val coverage = files.coverage()
        assertEquals(3, coverage.get("terminalCheckpointCount").asInt)
        assertTrue("Progress breakdown missing", coverage.has("checkpointProgress"))
        val flags = coverage.getAsJsonObject("checkpointProgress")
        for (key in listOf("saved", "notSaved", "unknown")) assertEquals(key, 1, flags.get(key).asInt)
        assertEquals(0, flags.get("excluded").asInt)
        assertEquals("UNKNOWN", flags.get("restorability").asString)
        assertTrue(files.terminal().asJsonObject.get("checkpointSaved").isJsonNull)
        assertEquals("UNKNOWN", files.json("nae/stop-evidence.json").getAsJsonObject("stopAnalysis").get("outcome").asString)
        assertTrue(coverage.get("summary").asString.contains("неизвестно"))
    }

    @Test fun failedAtomicWriteAndReopenNeverInventSavedProgress() {
        val id = begin()
        val pending = File(directory, "$id.json.pending")
        assertTrue(pending.mkdir())
        assertThrows(IOException::class.java) { record(id, true) }
        if (pending.exists()) assertTrue(pending.delete())
        val recovered = DiagnosticSessions(directory, DiagnosticRuntime.build(), { 1L }, { 1L },
            { DiagnosticSnapshot("unknown", null, null, false) })
        val session = checkNotNull(recovered.read(id))
        assertEquals(2, session.nextSeq)
        assertTrue(recovered.interrupted(session))
        assertFalse(recovered.append(id, DiagnosticCategory.GENERAL, DiagnosticKind.USER_MARKER, DiagnosticDetails()))
        val files = export()
        assertTrue(files.terminal().isJsonNull)
        assertEquals(1, files.coverage().get("writerFailures").asInt)
        assertEquals(0, files.coverage().get("missingSequenceSlots").asInt)
        assertEquals("UNKNOWN", files.json("nae/stop-evidence.json").getAsJsonObject("stopAnalysis").get("outcome").asString)
    }
}
