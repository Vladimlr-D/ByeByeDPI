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
import io.github.romanvht.byedpi.diagnostics.ReadinessCheck
import io.github.romanvht.byedpi.diagnostics.ReadinessFinding
import io.github.romanvht.byedpi.ui.ReadinessCopy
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
            ui.add(this, ui.label(getText(ReadinessCopy.networkDetail(state.network)), 12, R.color.lab_muted), 4)
            ui.add(this, button(R.string.ne_ready_refresh) { refresh() }, 6)
        }, 8)
        ui.add(board, ui.panel().apply {
            ui.add(this, ui.label(getText(R.string.ne_ready_device), 16, bold = true))
            val counts = state.androidConditionCounts()
            ui.add(this, ui.label(getString(R.string.ne_ready_condition_counts, counts.ok, counts.attention, counts.unknown),
                13, R.color.lab_muted), 4)
            ui.add(this, ui.label(getText(R.string.ne_ready_condition_limits), 12, R.color.lab_muted), 2)
            state.androidConditions().forEach { finding -> row(this, finding, detailed) }
        }, 8)
        ui.add(board, ui.panel().apply {
            ui.add(this, ui.label(getText(R.string.ne_ready_profiles), 16, bold = true))
            ui.add(this, ui.label(getText(R.string.ne_ready_profiles_help), 12, R.color.lab_muted), 4)
            profileCard(this, DiagnosticNetwork.WIFI, saved.wifi, state.network == DiagnosticNetwork.WIFI)
            profileCard(this, DiagnosticNetwork.MOBILE, saved.mobile, state.network == DiagnosticNetwork.MOBILE)
        }, 8)
        ui.add(board, ui.panel().apply {
            ui.add(this, ui.label(getText(R.string.ne_ready_telegram), 16, bold = true))
            row(this, ReadinessFinding(ReadinessCheck.TELEGRAM_PACKAGE, state.telegramInstalled), true)
            ui.add(this, ui.label(getText(R.string.ne_ready_service_unmeasured), 13, R.color.lab_muted), 5)
        }, 8)
        ui.add(board, button(R.string.ne_ready_preview) { preview(state) }, 8)
        restoreAppearanceFocus()
    }

    private fun findingTitle(finding: ReadinessFinding): String =
        getString(R.string.ne_ready_result, getString(ReadinessCopy.title(finding.check)), getString(displayState(finding.state)))

    private fun row(parent: LinearLayout, finding: ReadinessFinding, detailed: Boolean) {
        ui.add(parent, ui.label(findingTitle(finding), 14,
            if (finding.state == ReadinessState.ATTENTION) R.color.r2_danger else R.color.lab_text), 6)
        // Brief mode must not hide an observed problem or an unknown condition.
        if (detailed || finding.state != ReadinessState.OK)
            ui.add(parent, ui.label(getText(ReadinessCopy.detail(finding)), 12, R.color.lab_muted), 2)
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
        val lines = buildList {
            add(getString(if (current) R.string.ne_ready_current_observation else R.string.ne_ready_historical_observation, date))
            if (!current) add(getString(R.string.ne_ready_history_limit))
            add(getString(R.string.ne_ready_observation_network, getString(displayNetwork(state.network))))
            val counts = state.androidConditionCounts()
            add(getString(R.string.ne_ready_condition_counts, counts.ok, counts.attention, counts.unknown))
            add(getString(R.string.ne_ready_condition_limits))
            for (finding in state.androidConditions() + ReadinessFinding(ReadinessCheck.TELEGRAM_PACKAGE, state.telegramInstalled)) {
                add("")
                add(findingTitle(finding))
                add(getString(ReadinessCopy.detail(finding)))
            }
            add("")
            add(getString(R.string.ne_ready_service_unmeasured))
        }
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
