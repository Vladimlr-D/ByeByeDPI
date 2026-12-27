package io.github.romanvht.byedpi

import android.os.Looper
import android.content.Context
import androidx.appcompat.app.AlertDialog
import org.robolectric.shadows.ShadowDialog
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.google.android.material.bottomnavigation.BottomNavigationView
import io.github.romanvht.byedpi.activities.DeviceReadinessActivity
import io.github.romanvht.byedpi.activities.LabDashboardActivity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [AndroidUiSnapshotTest.SnapshotEnvironment::class])
@LooperMode(LooperMode.Mode.PAUSED)
class DeviceReadinessFlowTest {
    @Test fun toolsOpensReadinessThenShowsSeparateLocalObservations() {
        Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            activity.findViewById<BottomNavigationView>(R.id.lab_navigation).selectedItemId = R.id.lab_data
            shadowOf(Looper.getMainLooper()).idle()
            val entry = checkNotNull(activity.window.decorView.findViewWithTag<View>("ne-device-readiness"))
            assertTrue(entry.performClick())
            assertEquals(DeviceReadinessActivity::class.java.name,
                shadowOf(activity).nextStartedActivity.component?.className)
        }
        Robolectric.buildActivity(DeviceReadinessActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val texts = descendants(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }.toList()
            assertTrue(texts.contains(activity.getString(R.string.ne_ready_wifi)))
            assertTrue(texts.contains(activity.getString(R.string.ne_ready_mobile)))
            assertTrue(texts.contains(activity.getString(R.string.ne_ready_service_unmeasured)))
            assertTrue(texts.contains(activity.getString(R.string.ne_ready_preview)))
            assertTrue(texts.contains(activity.getString(R.string.ne_ready_condition_limits)))
        }
    }

    @Test fun changingWifiDisplayProfileDoesNotChangeMobile() {
        Robolectric.buildActivity(DeviceReadinessActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val prefs = activity.getSharedPreferences("readiness_display_profiles_v1", Context.MODE_PRIVATE)
            prefs.edit().clear().commit()
            val wifi = checkNotNull(activity.window.decorView.findViewWithTag<View>("ne-readiness-profile-WIFI"))
            assertTrue(wifi.performClick())
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            val list = checkNotNull(dialog.listView)
            list.performItemClick(list.adapter.getView(1, null, list), 1, 1)
            assertEquals("DETAILED", prefs.getString("wifi", null))
            assertNull(prefs.getString("mobile", null))
            controller.recreate()
            assertEquals("DETAILED", prefs.getString("wifi", null))
            assertNull(prefs.getString("mobile", null))
        }
    }

    @Test fun storedHistoryIsSeparateAndNotPresentedAsServiceEvidence() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val history = context.getSharedPreferences("readiness_observations_v1", Context.MODE_PRIVATE)
        val oldMobile = "1|MOBILE|123|OK|ATTENTION|UNKNOWN|OK|UNKNOWN"
        val oldWifi = "1|WIFI|123|ATTENTION|OK|UNKNOWN|OK|UNKNOWN"
        history.edit().clear().putString("MOBILE", oldMobile).putString("WIFI", oldWifi).commit()
        Robolectric.buildActivity(DeviceReadinessActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val key = if (history.getString("MOBILE", null) == oldMobile) "MOBILE" else "WIFI"
            val old = if (key == "MOBILE") oldMobile else oldWifi
            assertEquals(old, history.getString(key, null))
            val row = checkNotNull(activity.window.decorView.findViewWithTag<View>("ne-readiness-observation-$key"))
            val expected = activity.getString(R.string.ne_ready_historical_observation,
                java.text.DateFormat.getDateTimeInstance().format(java.util.Date(123L)))
            assertTrue(descendants(row).filterIsInstance<TextView>().any { it.text.toString().contains(expected) })
            assertTrue(row.performClick())
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            assertTrue(descendants(dialog.window!!.decorView).filterIsInstance<TextView>().any {
                it.text.toString().contains(activity.getString(R.string.ne_ready_service_unmeasured))
            })
            val dialogText = descendants(dialog.window!!.decorView).filterIsInstance<TextView>().joinToString("\n") { it.text.toString() }
            assertTrue(dialogText.contains(activity.getString(R.string.ne_ready_history_limit)))
            assertTrue(dialogText.contains(activity.getString(R.string.ne_ready_condition_counts, 2, 1, 1)))
            assertTrue(dialogText.contains(activity.getString(R.string.ne_ready_vpn_unknown)))
            assertFalse(dialogText.contains(activity.getString(R.string.ne_ready_vpn_attention)))
            assertTrue(dialogText.contains(activity.getString(if (key == "MOBILE")
                R.string.ne_ready_background_attention else R.string.ne_ready_notifications_attention)))
            assertTrue(dialogText.contains(activity.getString(R.string.ne_ready_telegram_unknown)))
            assertEquals(old, history.getString(key, null))
        }
        history.edit().clear().commit()
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(descendants(view.getChildAt(index)))
    }
}
