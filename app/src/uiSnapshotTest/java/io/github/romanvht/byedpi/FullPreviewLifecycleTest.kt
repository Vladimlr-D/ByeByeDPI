package io.github.romanvht.byedpi

import android.content.DialogInterface
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.bottomnavigation.BottomNavigationView
import io.github.romanvht.byedpi.activities.DiagnosticExportState
import io.github.romanvht.byedpi.activities.DiagnosticSessionsActivity
import io.github.romanvht.byedpi.activities.LabDashboardActivity
import io.github.romanvht.byedpi.diagnostics.DiagnosticRuntime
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
class FullPreviewLifecycleTest {
    private val main get() = shadowOf(Looper.getMainLooper())
    private fun await(message: String, ready: () -> Boolean) {
        repeat(500) {
            main.idle()
            if (ready()) return
            Thread.sleep(10)
        }
        assertTrue(message, ready())
    }

    private fun find(view: View, label: CharSequence): View? {
        if (view is TextView && view.text == label) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) {
            find(view.getChildAt(i), label)?.let { return it }
        }
        return null
    }

    private fun fullButton(a: android.app.Activity) =
        find(a.window.decorView, a.getText(R.string.r8_full_diagnostics))

    private fun tools(): Intent {
        Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { c ->
            val a = c.get()
            a.findViewById<BottomNavigationView>(R.id.lab_navigation).selectedItemId = R.id.lab_data
            assertTrue(checkNotNull(fullButton(a)).performClick())
            val intent = checkNotNull(shadowOf(a).nextStartedActivity)
            assertEquals(DiagnosticSessionsActivity::class.java.name, intent.component?.className)
            assertTrue(intent.getBooleanExtra(DiagnosticSessionsActivity.EXTRA_PREVIEW_FULL, false))
            return intent
        }
    }

    private fun state(a: DiagnosticSessionsActivity) = ViewModelProvider(a)[DiagnosticExportState::class.java]
    private fun dialog() = (ShadowDialog.getLatestDialog() as? AlertDialog)?.takeIf { it.isShowing }

    @Test fun toolsRecreationBeforeJournalReadRetainsTheRequest() = rotate(true)
    @Test fun sessionsRecreationBeforeJournalReadRetainsTheRequest() = rotate(false)

    private fun rotate(fromTools: Boolean) {
        val app = RuntimeEnvironment.getApplication()
        val intent = if (fromTools) tools() else Intent(app, DiagnosticSessionsActivity::class.java)
        Robolectric.buildActivity(DiagnosticSessionsActivity::class.java, intent).use { c ->
            if (!fromTools) {
                c.setup()
                await("Sessions did not render") { fullButton(c.get()) != null }
            }
            // recentForExport is synchronized. Do not guess how long capture takes.
            synchronized(DiagnosticRuntime.get(app)) {
                if (fromTools) c.setup() else assertTrue(checkNotNull(fullButton(c.get())).performClick())
                main.idle()
                val before = state(c.get())
                assertNull(before.fullArchive)
                c.recreate()
                c.recreate()
                assertSame(before, state(c.get()))
                assertNull(before.fullArchive)
            }
            await("Lost FULL request during recreation before journal read") {
                state(c.get()).fullArchive != null && dialog() != null
            }
            val frozen = checkNotNull(state(c.get()).fullArchive)
            assertNull(shadowOf(c.get()).nextStartedActivity)
            c.recreate()
            await("Lost completed preview") { dialog() != null }
            assertSame(frozen, state(c.get()).fullArchive)
            assertTrue(checkNotNull(dialog()).getButton(DialogInterface.BUTTON_NEGATIVE).performClick())
            main.idle()
            assertNull(state(c.get()).fullArchive)
            c.recreate()
            await("No controls after cancellation") { fullButton(c.get()) != null }
            assertNull(dialog())
            assertNull(state(c.get()).fullArchive)
            assertNull(shadowOf(c.get()).nextStartedActivity)
        }
    }

    @Test fun waitingForPickerSurvivesRotationWithoutLaunchingTwice() {
        Robolectric.buildActivity(DiagnosticSessionsActivity::class.java, tools()).setup().use { c ->
            await("No preview") { dialog() != null && state(c.get()).fullArchive != null }
            val snapshot = checkNotNull(state(c.get()).fullArchive)
            assertTrue(checkNotNull(dialog()).getButton(DialogInterface.BUTTON_POSITIVE).performClick())
            main.idle()
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, checkNotNull(shadowOf(c.get()).nextStartedActivity).action)
            c.recreate()
            main.idle()
            assertTrue(state(c.get()).fullDocumentPending)
            assertSame(snapshot, state(c.get()).fullArchive)
            assertNull(dialog())
            assertNull(shadowOf(c.get()).nextStartedActivity)
        }
    }
}
