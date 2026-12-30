package io.github.romanvht.byedpi

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.gson.JsonParser
import io.github.romanvht.byedpi.activities.OpticalEventsActivity
import io.github.romanvht.byedpi.activities.DiagnosticSessionsActivity
import io.github.romanvht.byedpi.activities.DiagnosticExportState
import io.github.romanvht.byedpi.diagnostics.OpticalEvents
import io.github.romanvht.byedpi.diagnostics.OpticalDraw
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [AndroidUiSnapshotTest.SnapshotEnvironment::class])
@LooperMode(LooperMode.Mode.PAUSED)
class OpticalEventsFlowTest {
    private fun entry(): android.content.Intent {
        Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { controller ->
            val dashboard = controller.get()
            dashboard.findViewById<BottomNavigationView>(R.id.lab_navigation).selectedItemId = R.id.lab_data
            val row = dashboard.window.decorView.findViewWithTag<View>("ne-optical-events")
            assertNotNull("Missing optical events in Tools", row)
            assertTrue(row!!.performClick())
            return checkNotNull(shadowOf(dashboard).nextStartedActivity)
        }
    }

    @Test fun toolsOpensOpticalEvents() {
        assertEquals("io.github.romanvht.byedpi.activities.OpticalEventsActivity", entry().component?.className)
    }

    @Test fun fullCapturesOpticalStateWithoutLosingLocalTiming() {
        val full = FullDiagnostics.prepare(RuntimeEnvironment.getApplication())
        assertTrue(full.files.any { it.path == "device/local-timing.json" })
        assertTrue("Missing optical snapshot", full.files.any { it.path == "device/optical-events.json" })
    }

    private val app get() = RuntimeEnvironment.getApplication()
    private fun clear() = android.util.AtomicFile(File(app.noBackupFilesDir, OpticalEvents.FILE)).delete()

    private fun waitForUi(ready: () -> Boolean) {
        repeat(500) {
            shadowOf(Looper.getMainLooper()).idle()
            if (ready()) return
            Thread.sleep(10)
        }
        assertTrue("Expected optical UI state", ready())
    }

    private fun button(activity: OpticalEventsActivity) =
        checkNotNull(activity.window.decorView.findViewWithTag<MaterialButton>("optical-action"))

    private fun awake(activity: OpticalEventsActivity) =
        (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0

    private fun tick(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)

    private fun seed(): String {
        tick(8100)
        val row = OpticalEvents.start(null)
        val start = row.started - 8_000_000_000L
        val draws = List(7) { index ->
            val begin = start + index * 1_000_000_000L
            OpticalDraw(row.id, index, begin, begin + 500L)
        }
        val valid = row.copy(started = start, finished = row.started, draws = draws)
        val saved = OpticalEvents.save(app, valid)
        assertEquals("MEASURED", saved.status)
        assertEquals("REPLAY", OpticalEvents.save(app, valid).reason)
        assertEquals("FOREIGN", OpticalEvents.save(app, valid.copy(process = row.process xor 1L)).reason)
        assertEquals("INCOMPLETE", OpticalEvents.save(app, valid.copy(draws = draws.take(4))).status)
        assertEquals("INCONSISTENT", OpticalEvents.save(app, valid.copy(id = row.id xor 1L)).status)
        assertEquals(saved.seriesCode, OpticalEvents.read(app).seriesCode)
        return checkNotNull(saved.seriesCode)
    }

    @Test fun cancellationBackgroundAndRecreationKeepLastSeriesAndReleaseScreen() {
        clear()
        try {
            val before = seed()
            Robolectric.buildActivity(OpticalEventsActivity::class.java, entry()).setup().use { c ->
                val a = c.get()
                val action = button(a)
                waitForUi { action.isEnabled }
                assertFalse(awake(a))
                assertTrue(action.performClick())
                assertTrue(awake(a))
                tick(350)
                assertTrue(action.performClick())
                assertFalse(awake(a))
                assertEquals(before, OpticalEvents.read(app).seriesCode)
                action.performClick()
                tick(350)
                c.pause().stop()
                assertFalse(awake(a))
                tick(16000)
                assertEquals(before, OpticalEvents.read(app).seriesCode)
                c.restart().start().resume()
                action.performClick()
                assertTrue(awake(a))
                c.recreate()
                assertFalse(awake(a))
                assertFalse(awake(c.get()))
                waitForUi { button(c.get()).isEnabled }
                tick(16000)
                assertEquals(before, OpticalEvents.read(app).seriesCode)
            }
        } finally { clear() }
    }

    @Test fun noDrawTimesOutWithoutPublishingAnEvent() {
        clear()
        try {
            Robolectric.buildActivity(OpticalEventsActivity::class.java, entry()).setup().use { c ->
                val a = c.get()
                val action = button(a)
                waitForUi { action.isEnabled }
                assertEquals("ABSENT", OpticalEvents.read(app).status)
                val panel = a.window.decorView.findViewWithTag<View>("optical-panel")
                panel!!.visibility = View.INVISIBLE
                action.performClick()
                tick(16000)
                assertFalse(awake(a))
                assertEquals("ABSENT", OpticalEvents.read(app).status)
                assertEquals(a.getString(R.string.optical_start), action.text.toString())
            }
        } finally { clear() }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "ru-w1024dp-h674dp-land-notnight-mdpi")
    fun toolsToRealDrawCallsProducesExactlySevenBoundMarkers() {
        clear()
        try {
            Robolectric.buildActivity(OpticalEventsActivity::class.java, entry()).setup().use { c ->
                val a = c.get()
                val action = button(a)
                waitForUi { action.isEnabled }
                val root = a.window.decorView
                val panel = checkNotNull(root.findViewWithTag<View>("optical-panel"))
                val bitmap = Bitmap.createBitmap(1024, 674, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                val labels = mutableListOf<String>()
                try {
                    fun render(name: String?) {
                        root.measure(View.MeasureSpec.makeMeasureSpec(1024, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(674, View.MeasureSpec.EXACTLY))
                        root.layout(0, 0, 1024, 674)
                        root.draw(canvas)
                        if (name != null) {
                            val dir = File(checkNotNull(System.getProperty("netevolve.snapshot.dir")))
                            dir.mkdirs()
                            File(dir, "optical-$name.png").outputStream().use {
                                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                            }
                        }
                    }
                    render("ready")
                    assertTrue(action.performClick())
                    for (i in 0..6) {
                        render(if (i == 0 || i == 3 || i == 6) "step-$i" else null)
                        render(null)
                        val label = panel.contentDescription.toString()
                        labels += label
                        assertTrue(label, label.contains(" · 0$i · "))
                        assertTrue(awake(a))
                        tick(1015)
                    }
                } finally { bitmap.recycle() }
                waitForUi { action.isEnabled && !awake(a) }
                val result = OpticalEvents.read(app)
                assertEquals("MEASURED", result.status)
                assertEquals(7, result.markers.size)
                assertEquals("FRESH", result.freshness)
                for ((i, event) in result.markers.withIndex()) {
                    assertTrue(labels[i].startsWith(event.seriesCode + " · " + event.digits))
                    assertEquals(i, event.index)
                }
            }
        } finally { clear() }
    }

    @Test fun previewAndExportStayFrozenWhenNewSeriesIsSaved() {
        clear()
        try {
            val original = seed()
            val intent = android.content.Intent(app, DiagnosticSessionsActivity::class.java)
                .putExtra(DiagnosticSessionsActivity.EXTRA_PREVIEW_FULL, true)
            Robolectric.buildActivity(DiagnosticSessionsActivity::class.java, intent).setup().use { c ->
                val a = c.get()
                val state = androidx.lifecycle.ViewModelProvider(a)[DiagnosticExportState::class.java]
                waitForUi { state.fullArchive != null }
                val frozen = checkNotNull(state.fullArchive)
                val dialog = ShadowDialog.getLatestDialog() as AlertDialog
                val text = checkNotNull(dialog.findViewById<TextView>(android.R.id.message)).text.toString()
                val summary = checkNotNull(frozen.opticalSummary)
                assertTrue(text.contains(summary))
                assertTrue(text.contains(checkNotNull(frozen.timingSummary)))
                assertTrue(summary.contains(original))
                val newer = seed()
                assertNotEquals(original, newer)
                val bytes = ByteArrayOutputStream().also { frozen.writeTo(it) }.toByteArray()
                val entries = mutableMapOf<String, String>()
                ZipInputStream(bytes.inputStream()).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        entries[entry.name] = zip.readBytes().decodeToString()
                    }
                }
                val data = JsonParser.parseString(entries.getValue(OpticalEvents.PATH)).asJsonObject
                assertEquals(original, data.get("seriesCode").asString)
                assertEquals(summary, data.get("summary").asString)
                assertTrue(entries.getValue("ANALYSIS.md").contains(summary))
                assertEquals(newer, OpticalEvents.read(app).seriesCode)
                dialog.dismiss()
            }
        } finally { clear() }
    }
}
