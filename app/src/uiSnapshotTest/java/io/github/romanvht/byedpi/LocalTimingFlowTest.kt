package io.github.romanvht.byedpi

import android.os.Looper
import android.view.View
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
}
