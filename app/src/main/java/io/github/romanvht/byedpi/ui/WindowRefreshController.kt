package io.github.romanvht.byedpi.ui

import android.app.Activity
import android.os.Build
import android.view.Display
import io.github.romanvht.byedpi.utility.getPreferences

/** Window preference only. Does not alter resolution, render cadence, VPN,
 * research timers or system-wide display settings. */
internal object WindowRefreshController {
    data class State(val requestHz: Float?, val actualHz: Float?)

    @Suppress("DEPRECATION")
    private fun display(activity: Activity): Display? =
        if (Build.VERSION.SDK_INT >= 30) runCatching { activity.display }.getOrNull()
            ?: activity.windowManager.defaultDisplay else activity.windowManager.defaultDisplay

    fun displayId(activity: Activity): Int? = display(activity)?.displayId

    @Suppress("DEPRECATION")
    fun state(activity: Activity, selection: Int): State {
        val screen = display(activity) ?: return State(null, null)
        val supported = screen.supportedRefreshRates.toList()
        return State(RefreshPreference.request(selection, supported, Build.VERSION.SDK_INT >= 34),
            screen.refreshRate.takeIf { it.isFinite() && it > 0f })
    }

    fun apply(activity: Activity, selection: Int = RefreshPreference.parse(
        runCatching { activity.getPreferences().getString(RefreshPreference.KEY, "0") }.getOrNull()
    )) {
        val request = state(activity, selection).requestHz ?: 0f
        val attrs = activity.window.attributes
        if (attrs.preferredRefreshRate != request ||
            Build.VERSION.SDK_INT >= 23 && attrs.preferredDisplayModeId != 0) {
            if (Build.VERSION.SDK_INT >= 23) attrs.preferredDisplayModeId = 0
            attrs.preferredRefreshRate = request
            activity.window.attributes = attrs
        }
    }
}
