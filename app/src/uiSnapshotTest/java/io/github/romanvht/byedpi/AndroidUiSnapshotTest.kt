package io.github.romanvht.byedpi

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View.MeasureSpec
import com.google.android.material.bottomnavigation.BottomNavigationView
import io.github.romanvht.byedpi.activities.LabDashboardActivity
import io.github.romanvht.byedpi.activities.SettingsActivity
import io.github.romanvht.byedpi.utility.getPreferences
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import java.io.File

/**
 * Captures real Android application views under Robolectric's Skia renderer.
 * Results represent an offline launch without measurement fixtures.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class AndroidUiSnapshotTest {
    @Test
    @Config(qualifiers = "ru-w360dp-h800dp-port-mdpi")
    fun phonePortrait() = capture("phone-portrait", 360, 800)

    @Test
    @Config(qualifiers = "ru-w800dp-h360dp-land-mdpi")
    fun phoneLandscape() = capture("phone-landscape", 800, 360)

    @Test
    @Config(qualifiers = "ru-w700dp-h1040dp-port-mdpi")
    fun tabletPortrait() = capture("tablet-portrait", 700, 1040)

    @Test
    @Config(qualifiers = "ru-w1280dp-h840dp-land-mdpi")
    fun tabletLandscape() = capture("tablet-landscape", 1280, 840)

    private fun capture(device: String, width: Int, height: Int) {
        for (theme in listOf("light", "dark")) {
            RuntimeEnvironment.getApplication().getPreferences().edit()
                .putString("app_theme", theme)
                .putString("language", "ru")
                .commit()

            Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { controller ->
                val activity = controller.get()
                val nav = activity.findViewById<BottomNavigationView>(R.id.lab_navigation)
                for ((key, id) in tabs) {
                    nav.selectedItemId = id
                    activity.supportFragmentManager.executePendingTransactions()
                    captureView(activity, "$device-$theme-$key", width, height)
                }
            }

            Robolectric.buildActivity(SettingsActivity::class.java).setup().use { controller ->
                val activity = controller.get()
                activity.supportFragmentManager.executePendingTransactions()
                captureView(activity, "$device-$theme-settings", width, height)
            }
        }
    }

    private fun captureView(activity: Activity, name: String, width: Int, height: Int) {
        shadowOf(Looper.getMainLooper()).idle()
        val content = activity.window.decorView
        content.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
        content.layout(0, 0, width, height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            content.draw(Canvas(bitmap))
            val output = File(checkNotNull(System.getProperty("netevolve.snapshot.dir")))
            output.mkdirs()
            File(output, "$name.png").outputStream().use { stream ->
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
            }
        } finally {
            bitmap.recycle()
        }
    }

    private companion object {
        val tabs = listOf(
            "home" to R.id.lab_home,
            "lab" to R.id.lab_tools,
            "dns" to R.id.ne_dns_tab,
            "allowlist" to R.id.ne_allowlist_tab,
            "tools" to R.id.lab_data,
        )
    }
}
