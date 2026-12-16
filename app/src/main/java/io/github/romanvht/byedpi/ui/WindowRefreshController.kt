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
    private fun display(activity: Activity): Display? {
        // The display may disappear while an external monitor/window is detached.
        val current = if (Build.VERSION.SDK_INT >= 30) runCatching { activity.display }.getOrNull() else null
        return current?.takeIf { it.isValid }
            ?: runCatching { activity.windowManager.defaultDisplay }.getOrNull()?.takeIf { it.isValid }
    }

    fun displayId(activity: Activity): Int? = display(activity)?.displayId

    @Suppress("DEPRECATION")
    fun state(activity: Activity, selection: Int): State {
        val screen = display(activity) ?: return State(null, null)
        val supported = runCatching { screen.supportedRefreshRates.toList() }.getOrDefault(emptyList())
        val actual = runCatching { screen.refreshRate }.getOrNull()?.takeIf { it.isFinite() && it > 0f }
        return State(RefreshPreference.request(selection, supported, Build.VERSION.SDK_INT >= 34), actual)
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
