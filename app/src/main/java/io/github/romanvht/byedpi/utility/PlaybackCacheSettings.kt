package io.github.romanvht.byedpi.utility

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import io.github.romanvht.byedpi.R

/** A system settings shortcut, never an app-data/cache clearing operation. */
internal object PlaybackCacheSettings {
    private val knownApps = listOf(
        "com.google.android.youtube" to "YouTube",
        "app.morphe.android.youtube" to "Morphe",
    )

    fun show(activity: Activity) {
        val installed = knownApps.filter { (id, _) -> isInstalled(activity, id) }
        if (installed.isEmpty()) {
            showMissing(activity)
            return
        }
        AlertDialog.Builder(activity)
            .setTitle(R.string.playback_cache_choose)
            .setItems(installed.map { it.second }.toTypedArray()) { _, position ->
                val packageId = installed[position].first
                if (isInstalled(activity, packageId)) {
                    startSettings(activity, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", packageId, null)))
                } else showMissing(activity)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun isInstalled(activity: Activity, packageId: String): Boolean = try {
        @Suppress("DEPRECATION")
        activity.packageManager.getApplicationInfo(packageId, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun showMissing(activity: Activity) {
        AlertDialog.Builder(activity)
            .setTitle(R.string.playback_cache_settings)
            .setMessage(R.string.playback_cache_missing)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.playback_cache_apps) { _, _ ->
                startSettings(activity, Intent(Settings.ACTION_APPLICATION_SETTINGS))
            }.show()
    }

    private fun startSettings(activity: Activity, intent: Intent) {
        try {
            activity.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(activity, R.string.playback_cache_unavailable, Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(activity, R.string.playback_cache_unavailable, Toast.LENGTH_SHORT).show()
        }
    }
}
