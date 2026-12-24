package io.github.romanvht.byedpi.activities

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.app.NotificationManagerCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.diagnostics.DeviceReadiness
import io.github.romanvht.byedpi.diagnostics.DiagnosticNetwork
import io.github.romanvht.byedpi.diagnostics.DiagnosticProfile
import io.github.romanvht.byedpi.diagnostics.ReadinessObservation
import io.github.romanvht.byedpi.diagnostics.ReadinessProfiles
import io.github.romanvht.byedpi.diagnostics.ReadinessState
import io.github.romanvht.byedpi.ui.R2Ui
import io.github.romanvht.byedpi.utility.PermissionUtils

/** Passive device diagnostics. Never changes permissions, connectivity, or another app. */
class DeviceReadinessActivity : BaseActivity() {
    private val ui by lazy { R2Ui(this) }
    private val preferences by lazy { getSharedPreferences("readiness_display_profiles_v1", Context.MODE_PRIVATE) }
    private val history by lazy { getSharedPreferences("readiness_observations_v1", Context.MODE_PRIVATE) }
    private lateinit var board: LinearLayout
    private var observed: DeviceReadiness? = null
    private var capturedAt: Long = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = ui.column().apply { setBackgroundColor(ui.color(R.color.lab_background)) }
        root.addView(MaterialToolbar(this).apply {
            title = getText(R.string.ne_ready_title)
            setTitleTextColor(ui.color(R.color.lab_text))
            setNavigationIconTint(ui.color(R.color.lab_accent))
            setNavigationIcon(R.drawable.ic_r2_library_back)
            navigationContentDescription = getText(android.R.string.cancel)
            setNavigationOnClickListener { finish() }
        }, LinearLayout.LayoutParams(-1, ui.dp(56)))
        board = ui.column().apply { setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(18)) }
        root.addView(ScrollView(this).apply { isFillViewport = true; addView(board) },
            LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun snapshot(): DeviceReadiness {
        val network = runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) DiagnosticNetwork.UNKNOWN
            else {
                val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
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
                .any { pkg -> runCatching { packageManager.getApplicationInfo(pkg, 0) }.isSuccess }
        }.getOrNull()
        return DeviceReadiness(
            network,
            DeviceReadiness.flag(runCatching {
                PermissionUtils.hasNotificationPermission(this) && NotificationManagerCompat.from(this).areNotificationsEnabled()
            }.getOrNull()),
            DeviceReadiness.flag(runCatching { PermissionUtils.isBatteryOptimizationDisabled(this) }.getOrNull()),
            DeviceReadiness.flag(runCatching { PermissionUtils.hasVpnPermission(this) }.getOrNull()),
            DeviceReadiness.flag(runCatching { Settings.Global.getInt(contentResolver, Settings.Global.AUTO_TIME) == 1 }.getOrNull()),
            if (telegram == true) ReadinessState.OK else ReadinessState.UNKNOWN,
        )
    }

    private fun profiles(): ReadinessProfiles {
        fun read(key: String) = runCatching {
            DiagnosticProfile.valueOf(preferences.getString(key, DiagnosticProfile.BASIC.name).orEmpty())
        }.getOrDefault(DiagnosticProfile.BASIC)
        return ReadinessProfiles(read("wifi"), read("mobile"))
    }

    private fun refresh() {
        val state = snapshot()
        observed = state
        capturedAt = System.currentTimeMillis()
        ReadinessObservation(state, capturedAt).encode()?.let { encoded ->
            history.edit().putString(state.network.name, encoded).apply()
        }
        render()
    }

    private fun displayNetwork(network: DiagnosticNetwork): Int = when (network) {
        DiagnosticNetwork.WIFI -> R.string.ne_ready_wifi
        DiagnosticNetwork.MOBILE -> R.string.ne_ready_mobile
        DiagnosticNetwork.OTHER -> R.string.ne_ready_other
        DiagnosticNetwork.OFFLINE -> R.string.ne_ready_offline
        DiagnosticNetwork.UNKNOWN -> R.string.ne_ready_unknown
    }
    private fun displayState(state: ReadinessState): Int = when (state) {
        ReadinessState.OK -> R.string.ne_ready_yes
        ReadinessState.ATTENTION -> R.string.ne_ready_attention
        ReadinessState.UNKNOWN -> R.string.ne_ready_unknown
    }
    private fun displayProfile(profile: DiagnosticProfile): Int = when (profile) {
        DiagnosticProfile.BASIC -> R.string.ne_ready_basic
        DiagnosticProfile.DETAILED -> R.string.ne_ready_detailed
    }

    private fun button(title: Int, action: () -> Unit) = MaterialButton(this).apply {
        setText(title)
        ui.styleR3Button(this, primary = false)
        setOnClickListener { action() }
    }

    private fun render() {
        val state = observed ?: return
        val saved = profiles()
        val detailed = saved.forNetwork(state.network) == DiagnosticProfile.DETAILED
        board.removeAllViews()
        ui.add(board, ui.label(getText(R.string.ne_ready_intro), 13, R.color.lab_muted))
        ui.add(board, ui.panel(emphasized = true).apply {
            ui.add(this, ui.label(getString(R.string.ne_ready_current, getString(displayNetwork(state.network))), 16, bold = true))
            ui.add(this, ui.label(getString(R.string.ne_ready_observed_at,
                java.text.DateFormat.getDateTimeInstance().format(java.util.Date(capturedAt))), 12, R.color.lab_muted), 4)
            ui.add(this, button(R.string.ne_ready_refresh) { refresh() }, 6)
        }, 8)
        ui.add(board, ui.panel().apply {
            ui.add(this, ui.label(getText(R.string.ne_ready_device), 16, bold = true))
            row(this, R.string.ne_ready_notifications, state.notifications, R.string.ne_ready_notifications_help, detailed)
            row(this, R.string.ne_ready_background, state.background, R.string.ne_ready_background_help, detailed)
            row(this, R.string.ne_ready_vpn, state.vpnConsent, R.string.ne_ready_vpn_help, detailed)
            row(this, R.string.ne_ready_time, state.automaticTime, R.string.ne_ready_time_help, detailed)
        }, 8)
        ui.add(board, ui.panel().apply {
            ui.add(this, ui.label(getText(R.string.ne_ready_profiles), 16, bold = true))
            ui.add(this, ui.label(getText(R.string.ne_ready_profiles_help), 12, R.color.lab_muted), 4)
            profileCard(this, DiagnosticNetwork.WIFI, saved.wifi, state.network == DiagnosticNetwork.WIFI)
            profileCard(this, DiagnosticNetwork.MOBILE, saved.mobile, state.network == DiagnosticNetwork.MOBILE)
        }, 8)
        ui.add(board, ui.panel().apply {
            ui.add(this, ui.label(getText(R.string.ne_ready_telegram), 16, bold = true))
            row(this, R.string.ne_ready_telegram_known, state.telegramInstalled, R.string.ne_ready_telegram_help, true)
            ui.add(this, ui.label(getText(R.string.ne_ready_service_unmeasured), 13, R.color.lab_muted), 5)
        }, 8)
        ui.add(board, button(R.string.ne_ready_preview) { preview(state) }, 8)
        restoreAppearanceFocus()
    }

    private fun row(parent: LinearLayout, title: Int, state: ReadinessState, help: Int, detailed: Boolean) {
        ui.add(parent, ui.label(getString(R.string.ne_ready_result, getString(title), getString(displayState(state))),
            14, if (state == ReadinessState.ATTENTION) R.color.r2_danger else R.color.lab_text), 6)
        if (detailed || state != ReadinessState.OK) ui.add(parent, ui.label(getText(help), 12, R.color.lab_muted), 2)
    }

    private fun profileCard(parent: LinearLayout, network: DiagnosticNetwork, profile: DiagnosticProfile, active: Boolean) {
        val title = getString(displayNetwork(network))
        val subtitle = getString(displayProfile(profile)) + if (active) " · " + getString(R.string.ne_ready_active) else ""
        ui.add(parent, ui.actionRow(R.drawable.r2_database, title, subtitle) {
            val options = DiagnosticProfile.entries
            AlertDialog.Builder(this).setTitle(title)
                .setSingleChoiceItems(options.map { getString(displayProfile(it)) }.toTypedArray(), options.indexOf(profile)) { dialog, index ->
                    val key = if (network == DiagnosticNetwork.WIFI) "wifi" else "mobile"
                    preferences.edit().putString(key, options[index].name).apply()
                    dialog.dismiss()
                    render()
                }.setNegativeButton(android.R.string.cancel, null).show()
        }.apply { tag = "ne-readiness-profile-${network.name}" }, 5)
        val previous = ReadinessObservation.decode(
            runCatching { history.getString(network.name, null) }.getOrNull(), network)
        if (previous == null) {
            ui.add(parent, ui.label(getText(R.string.ne_ready_no_observation), 12, R.color.lab_muted), 2)
        } else {
            val current = active && previous.capturedAt == capturedAt
            val date = java.text.DateFormat.getDateTimeInstance().format(java.util.Date(previous.capturedAt))
            val description = getString(if (current) R.string.ne_ready_current_observation else
                R.string.ne_ready_historical_observation, date)
            ui.add(parent, ui.actionRow(R.drawable.ic_description, getString(R.string.ne_ready_last_observation),
                description) { showObservation(previous, current) }.apply {
                tag = "ne-readiness-observation-${network.name}"
            }, 3)
        }
    }

    private fun showObservation(observation: ReadinessObservation, current: Boolean) {
        val state = observation.state
        val date = java.text.DateFormat.getDateTimeInstance().format(java.util.Date(observation.capturedAt))
        val lines = listOf(
            getString(if (current) R.string.ne_ready_current_observation else R.string.ne_ready_historical_observation, date),
            getString(R.string.ne_ready_observation_network, getString(displayNetwork(state.network))),
            getString(R.string.ne_ready_result, getString(R.string.ne_ready_notifications), getString(displayState(state.notifications))),
            getString(R.string.ne_ready_result, getString(R.string.ne_ready_background), getString(displayState(state.background))),
            getString(R.string.ne_ready_result, getString(R.string.ne_ready_vpn), getString(displayState(state.vpnConsent))),
            getString(R.string.ne_ready_result, getString(R.string.ne_ready_time), getString(displayState(state.automaticTime))),
            getString(R.string.ne_ready_result, getString(R.string.ne_ready_telegram_known), getString(displayState(state.telegramInstalled))),
            getString(R.string.ne_ready_service_unmeasured),
            getString(R.string.ne_ready_time_help)
        )
        AlertDialog.Builder(this).setTitle(R.string.ne_ready_last_observation)
            .setMessage(lines.joinToString("\n")).setPositiveButton(android.R.string.ok, null).show()
    }

    private fun preview(state: DeviceReadiness) {
        val report = (state.reportLines() + "observed_at_ms=$capturedAt").joinToString("\n")
        // The text copied is exactly the previewed snapshot, never a later raw log.
        AlertDialog.Builder(this).setTitle(R.string.ne_ready_preview)
            .setMessage(report)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.ne_ready_copy) { _, _ ->
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("NetEvolve readiness", report))
                Toast.makeText(this, R.string.ne_ready_copied, Toast.LENGTH_SHORT).show()
            }.show()
    }
}
