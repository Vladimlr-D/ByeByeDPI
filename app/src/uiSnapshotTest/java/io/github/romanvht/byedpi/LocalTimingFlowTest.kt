package io.github.romanvht.byedpi

import android.os.Looper
import android.view.View
import android.widget.TextView
import io.github.romanvht.byedpi.activities.DiagnosticSessionsActivity
import io.github.romanvht.byedpi.activities.DiagnosticExportState
import io.github.romanvht.byedpi.diagnostics.LocalTiming
import io.github.romanvht.byedpi.diagnostics.TimingPoint
import java.util.concurrent.TimeUnit
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import com.google.gson.JsonParser
import androidx.appcompat.app.AlertDialog
import com.google.android.material.bottomnavigation.BottomNavigationView
import io.github.romanvht.byedpi.activities.LabDashboardActivity
import io.github.romanvht.byedpi.diagnostics.FullDiagnostics
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [AndroidUiSnapshotTest.SnapshotEnvironment::class])
@LooperMode(LooperMode.Mode.PAUSED)
class LocalTimingFlowTest {
    @Test fun toolsOpensLocalEventsWithoutNavigation() {
        Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            activity.findViewById<BottomNavigationView>(R.id.lab_navigation).selectedItemId = R.id.lab_data
            val row = activity.window.decorView.findViewWithTag<View>("ne-local-timing")
            assertNotNull("Missing local timing entry in Tools", row)
            assertTrue(row!!.performClick())
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            assertTrue(dialog.isShowing)
            assertNull(shadowOf(activity).nextStartedActivity)
            dialog.dismiss()
        }
    }

    @Test fun fullExportExplicitlyIncludesTheLocalTimingState() {
        val archive = FullDiagnostics.prepare(RuntimeEnvironment.getApplication())
        assertTrue("Missing frozen local timing state", archive.files.any { it.path == "device/local-timing.json" })
    }

    private fun waitForUi(ready: () -> Boolean) {
        repeat(500) {
            shadowOf(Looper.getMainLooper()).idle()
            if (ready()) return
            Thread.sleep(10)
        }
        assertTrue("Expected UI state", ready())
    }

    private fun message(dialog: AlertDialog) =
        checkNotNull(dialog.findViewById<TextView>(android.R.id.message)).text.toString()

    @Test fun startIsExplicitAndCancelCannotPublishPartialRecord() {
        val app = RuntimeEnvironment.getApplication()
        val file = android.util.AtomicFile(java.io.File(app.noBackupFilesDir, "local-timing-v1.bin"))
        file.delete()
        try {
            Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { c ->
                val activity = c.get()
                activity.findViewById<BottomNavigationView>(R.id.lab_navigation).selectedItemId = R.id.lab_data
                val row = activity.window.decorView.findViewWithTag<View>("ne-local-timing")
                assertTrue(row!!.performClick())
                val dialog = ShadowDialog.getLatestDialog() as AlertDialog
                val start = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                waitForUi { start.isEnabled }
                assertTrue(message(dialog).contains(activity.getString(R.string.local_timing_absent)))
                assertEquals("ABSENT", LocalTiming.read(app).status)
                assertTrue(start.performClick())
                assertFalse(start.isEnabled)
                shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
                dialog.dismiss()
                shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
                assertEquals("ABSENT", LocalTiming.read(app).status)
                assertTrue(row.performClick())
                val second = ShadowDialog.getLatestDialog() as AlertDialog
                val measure = second.getButton(AlertDialog.BUTTON_POSITIVE)
                waitForUi { measure.isEnabled }
                assertTrue(measure.performClick())
                shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
                waitForUi { measure.isEnabled }
                // Virtual Android time may diverge from the host JVM nano clock.
                val shown = message(second)
                assertTrue(shown.contains(activity.getString(R.string.local_timing_limit)))
                val result = LocalTiming.read(app)
                if (result.status == "MEASURED") assertEquals(9, result.events.size)
                else assertTrue(shown.contains(activity.getString(R.string.local_timing_invalid)))
                second.dismiss()
            }
        } finally {
            file.delete()
        }
    }

    @Test fun fullPreviewAndZipKeepOriginalCaptureAcrossLaterSave() {
        val app = RuntimeEnvironment.getApplication()
        val file = android.util.AtomicFile(java.io.File(app.noBackupFilesDir, "local-timing-v1.bin"))
        file.delete()
        try {
            shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
            fun record(): String {
                val row = LocalTiming.start()
                val start = row.started - 500_000_000L
                val points = List(9) {
                    val time = start + it * 40_000_000L
                    TimingPoint(row.capture, it, time, time + 100L, time + 10L)
                }
                val valid = row.copy(started = start, points = points)
                assertEquals("MEASURED", LocalTiming.save(app, valid).status)
                assertEquals("FOREIGN_CAPTURE", LocalTiming.save(app,
                    valid.copy(process = java.util.UUID.randomUUID())).reason)
                assertEquals("INCOMPLETE", LocalTiming.save(app, valid.copy(points = points.take(2))).status)
                assertEquals(row.capture.toString(), LocalTiming.read(app).captureId)
                return row.capture.toString()
            }
            val first = record()
            val intent = android.content.Intent(app, DiagnosticSessionsActivity::class.java)
                .putExtra(DiagnosticSessionsActivity.EXTRA_PREVIEW_FULL, true)
            Robolectric.buildActivity(DiagnosticSessionsActivity::class.java, intent).setup().use { c ->
                val activity = c.get()
                val state = androidx.lifecycle.ViewModelProvider(activity)[DiagnosticExportState::class.java]
                waitForUi { state.fullArchive != null }
                val frozen = checkNotNull(state.fullArchive)
                val preview = ShadowDialog.getLatestDialog() as AlertDialog
                val summary = checkNotNull(frozen.timingSummary)
                assertTrue(message(preview).contains(summary))
                assertEquals(first, LocalTiming.read(app).captureId)
                val second = record()
                val output = ByteArrayOutputStream()
                frozen.writeTo(output)
                val files = mutableMapOf<String, String>()
                ZipInputStream(output.toByteArray().inputStream()).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        files[e.name] = zip.readBytes().decodeToString()
                    }
                }
                val payload = JsonParser.parseString(files.getValue(LocalTiming.PATH)).asJsonObject
                assertEquals(first, payload.get("captureId").asString)
                assertEquals(summary, payload.get("summary").asString)
                assertTrue(files.getValue("ANALYSIS.md").contains(summary))
                assertEquals(second, LocalTiming.read(app).captureId)
                preview.dismiss()
            }
        } finally {
            file.delete()
        }
    }
}
