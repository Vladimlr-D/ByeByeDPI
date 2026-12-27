package io.github.romanvht.byedpi.diagnostics

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import io.github.romanvht.byedpi.utility.PermissionUtils

/** Shared passive observation for the screen and explicit local export. Never starts an activity or service. */
internal object ReadinessCapture {
    fun observe(context: Context): ReadinessObservation =
        ReadinessObservation(snapshot(context), System.currentTimeMillis())

    private fun snapshot(context: Context): DeviceReadiness {
        val network = runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) DiagnosticNetwork.UNKNOWN
            else {
                val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val active = manager.activeNetwork
                val cap = active?.let(manager::getNetworkCapabilities)
                DeviceReadiness.transport(active == null || cap != null, active != null,
                    cap?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true,
                    cap?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true,
                    cap?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true)
            }
        }.getOrDefault(DiagnosticNetwork.UNKNOWN)
        val telegram = runCatching {
            // Known packages only. Other Telegram clients may exist, so a missing package is not proof of absence.
            listOf("org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram", "org.telegram.plus")
                .any { pkg -> runCatching { context.packageManager.getApplicationInfo(pkg, 0) }.isSuccess }
        }.getOrNull()
        return DeviceReadiness(
            network,
            DeviceReadiness.flag(runCatching {
                PermissionUtils.hasNotificationPermission(context) && NotificationManagerCompat.from(context).areNotificationsEnabled()
            }.getOrNull()),
            DeviceReadiness.flag(runCatching { PermissionUtils.isBatteryOptimizationDisabled(context) }.getOrNull()),
            DeviceReadiness.flag(runCatching { PermissionUtils.hasVpnPermission(context) }.getOrNull()),
            DeviceReadiness.flag(runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.AUTO_TIME) == 1 }.getOrNull()),
            if (telegram == true) ReadinessState.OK else ReadinessState.UNKNOWN,
        )
    }
}
