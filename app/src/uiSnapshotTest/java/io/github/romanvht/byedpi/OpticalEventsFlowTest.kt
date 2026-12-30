package io.github.romanvht.byedpi

import android.view.View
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
}
