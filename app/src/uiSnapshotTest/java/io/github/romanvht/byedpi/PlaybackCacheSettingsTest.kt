package io.github.romanvht.byedpi

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import io.github.romanvht.byedpi.activities.AppBenchmarkActivity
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
class PlaybackCacheSettingsTest {
    @Test fun buttonOpensOnlyChosenApplicationSettings() {
        val ids = listOf("com.google.android.youtube", "app.morphe.android.youtube")
        val manager = shadowOf(RuntimeEnvironment.getApplication().packageManager)
        ids.forEach { id ->
            manager.installPackage(PackageInfo().apply {
                packageName = id
                applicationInfo = ApplicationInfo().apply { packageName = id; enabled = true }
            })
        }
        Robolectric.buildActivity(AppBenchmarkActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            for ((position, id) in ids.withIndex()) {
                assertTrue(cacheButton(activity).performClick())
                val picker = ShadowDialog.getLatestDialog() as AlertDialog
                val list = checkNotNull(picker.listView)
                assertEquals(2, list.count)
                assertEquals(listOf("YouTube", "Morphe")[position], list.adapter.getItem(position).toString())
                assertTrue(list.performItemClick(list.adapter.getView(position, null, list), position, position.toLong()))
                val destination = checkNotNull(shadowOf(activity).nextStartedActivity)
                assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, destination.action)
                assertEquals("package:$id", destination.dataString)
                assertNull(shadowOf(activity).nextStartedActivity)
            }
        }
    }

    @Test fun missingAppsDoNotLaunchSettingsWithoutExplicitChoice() {
        Robolectric.buildActivity(AppBenchmarkActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            assertTrue(cacheButton(activity).performClick())
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            assertNull(shadowOf(activity).nextStartedActivity)
            assertTrue(dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick())
            // AppCompat posts dialog button callbacks to the main looper.
            shadowOf(Looper.getMainLooper()).idle()
            assertNull(shadowOf(activity).nextStartedActivity)
            assertTrue(cacheButton(activity).performClick())
            val fallback = ShadowDialog.getLatestDialog() as AlertDialog
            assertTrue(fallback.getButton(AlertDialog.BUTTON_POSITIVE).performClick())
            shadowOf(Looper.getMainLooper()).idle()
            val destination = checkNotNull(shadowOf(activity).nextStartedActivity) {
                "Explicit app-list confirmation must open system settings"
            }
            assertEquals(Settings.ACTION_APPLICATION_SETTINGS, destination.action)
        }
    }

    private fun cacheButton(activity: AppBenchmarkActivity): TextView {
        val title = activity.getText(R.string.playback_cache_settings)
        val deadline = System.nanoTime() + 5_000_000_000L
        do {
            shadowOf(Looper.getMainLooper()).idle()
            descendants(activity.window.decorView).filterIsInstance<TextView>()
                .firstOrNull { it.text == title && it.isEnabled }?.let { return it }
            Thread.sleep(8)
        } while (System.nanoTime() < deadline)
        error("Cache settings button was not available via App Benchmark")
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(descendants(view.getChildAt(index)))
    }
}
