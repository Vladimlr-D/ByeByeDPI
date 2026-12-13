package io.github.romanvht.byedpi.fragments

import android.content.SharedPreferences
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.core.content.edit
import androidx.preference.*
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.data.Mode
import io.github.romanvht.byedpi.data.PrivateDnsState
import io.github.romanvht.byedpi.utility.*
import io.github.romanvht.byedpi.ui.RefreshPreference
import io.github.romanvht.byedpi.ui.WindowRefreshController
import android.hardware.display.DisplayManager
import android.content.Context
import androidx.lifecycle.lifecycleScope
import androidx.appcompat.app.AppCompatDelegate
import kotlinx.coroutines.launch
import io.github.romanvht.byedpi.ui.AppearancePreferences
import io.github.romanvht.byedpi.ui.AppearancePreset

class MainSettingsFragment : PreferenceFragmentCompat() {
    private val preferenceListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            updatePreferences()
            updateRefresh()
            updateAppearance()
        }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = updateRefresh()
        override fun onDisplayRemoved(displayId: Int) = updateRefresh()
        override fun onDisplayChanged(displayId: Int) {
            if (activity?.let { WindowRefreshController.displayId(it) } == displayId) updateRefresh()
        }
    }

    private fun updateRefresh() {
        val host = activity ?: return
        val pref = findPreference<ListPreference>(RefreshPreference.KEY) ?: return
        val selection = RefreshPreference.parse(pref.value)
        val state = WindowRefreshController.state(host, selection)
        val selected = if (selection == 0) getString(R.string.nps_refresh_auto)
            else getString(R.string.nps_refresh_hz, selection)
        val actual = state.actualHz?.let { getString(R.string.nps_refresh_actual_hz, it) }
            ?: getString(R.string.nps_refresh_unknown)
        val requested = state.requestHz?.let { getString(R.string.nps_refresh_actual_hz, it) }
            ?: getString(R.string.nps_refresh_auto)
        pref.summary = getString(R.string.nps_refresh_summary, selected, requested, actual)
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        // Generic settings import may contain a number or other legacy type.
        // Normalize before ListPreference reads the value as a String.
        val prefs = requireContext().getPreferences()
        val rawRefresh = prefs.all[RefreshPreference.KEY]
        val normalized = RefreshPreference.parse(rawRefresh as? String).toString()
        if (rawRefresh != null && rawRefresh != normalized) {
            prefs.edit { putString(RefreshPreference.KEY, normalized) }
        }
        setPreferencesFromResource(R.xml.main_settings, rootKey)

        setEditTextPreferenceListener("byedpi_proxy_ip") { checkIp(it) }
        setEditTestPreferenceListenerPort("byedpi_proxy_port")
        setEditTextPreferenceListener("dns_ip") { it.isBlank() || checkNotLocalIp(it) }

        findPreferenceNotNull<ListPreference>("language")
            .setOnPreferenceChangeListener { _, newValue ->
                SettingsUtils.setLang(requireContext(), newValue as String)
                true
            }

        findPreferenceNotNull<ListPreference>("app_theme")
            .setOnPreferenceChangeListener { _, newValue ->
                val host = requireActivity()
                val oldMode = AppCompatDelegate.getDefaultNightMode()
                SettingsUtils.setTheme(newValue as String)
                if (oldMode == AppCompatDelegate.getDefaultNightMode()) host.window.decorView.post {
                    if (!host.isFinishing && !host.isDestroyed) host.recreate()
                }
                true
            }

        findPreferenceNotNull<Preference>("battery_optimization")
            .setOnPreferenceClickListener {
                PermissionUtils.requestBatteryOptimization(requireContext())
                true
            }

        findPreferenceNotNull<Preference>("storage_access")
            .setOnPreferenceClickListener {
                PermissionUtils.requestStorageAccess(this)
                true
            }

        findPreferenceNotNull<Preference>("dns_ip_picker")
            .setOnPreferenceClickListener {
                if (PrivateDnsUtils.getState(requireContext()) is PrivateDnsState.Configured) {
                    updatePreferences()
                    PrivateDnsUtils.openSettings(requireContext())
                } else {
                    showDnsDialog()
                }
                true
            }

        findPreferenceNotNull<Preference>("private_dns")
            .setOnPreferenceClickListener {
                PrivateDnsUtils.openSettings(requireContext())
                true
            }


        val refresh = findPreferenceNotNull<ListPreference>(RefreshPreference.KEY)
        refresh.entryValues = RefreshPreference.options.map(Int::toString).toTypedArray()
        refresh.entries = RefreshPreference.options.map {
            if (it == 0) getString(R.string.nps_refresh_auto) else getString(R.string.nps_refresh_hz, it)
        }.toTypedArray()
        refresh.setOnPreferenceChangeListener { _, newValue ->
            activity?.let { WindowRefreshController.apply(it, RefreshPreference.parse(newValue as? String)) }
            true
        }
        findPreferenceNotNull<Preference>("nps_appearance").setOnPreferenceClickListener {
            chooseAppearance()
            true
        }
        updatePreferences()
        updateRefresh()
        updateAppearance()
    }

    private fun presetTitle(preset: AppearancePreset): Int = when (preset) {
        AppearancePreset.CLASSIC -> R.string.nps_preset_classic
        AppearancePreset.MINIMAL -> R.string.nps_preset_minimal
        AppearancePreset.EXPERT -> R.string.nps_preset_expert
        AppearancePreset.AMOLED -> R.string.nps_preset_amoled
    }

    private fun updateAppearance() {
        val host = activity ?: return
        val preset = AppearancePreferences(host).read().preset
        findPreference<Preference>("nps_appearance")?.summary = getString(presetTitle(preset))
    }

    private fun chooseAppearance() {
        val host = requireActivity()
        val store = AppearancePreferences(host)
        val current = store.read()
        val presets = AppearancePreset.entries
        var selected = current.preset.ordinal
        val descriptions = listOf(R.string.nps_classic_desc, R.string.nps_minimal_desc,
            R.string.nps_expert_desc, R.string.nps_amoled_desc)
        val labels = presets.mapIndexed { i, preset ->
            getString(presetTitle(preset)) + "\n" + getString(descriptions[i])
        }.toTypedArray()
        AlertDialog.Builder(host).setTitle(R.string.nps_appearance_title)
            .setSingleChoiceItems(labels, selected) { _, i -> selected = i }
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.nps_apply) { _, _ ->
                lifecycleScope.launch {
                    val chosen = current.choosePreset(presets[selected])
                    if (store.save(chosen)) {
                        val before = AppCompatDelegate.getDefaultNightMode()
                        SettingsUtils.setTheme(chosen.theme.legacyValue)
                        if (before == AppCompatDelegate.getDefaultNightMode() && !host.isFinishing && !host.isDestroyed)
                            host.recreate()
                    } else android.widget.Toast.makeText(host, R.string.nps_save_failed,
                        android.widget.Toast.LENGTH_SHORT).show()
                }
            }.show()
    }

    override fun onResume() {
        super.onResume()
        sharedPreferences?.registerOnSharedPreferenceChangeListener(preferenceListener)
        (requireContext().getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
            .registerDisplayListener(displayListener, android.os.Handler(android.os.Looper.getMainLooper()))
        updatePreferences()
        updateRefresh()
        updateAppearance()
    }

    override fun onPause() {
        super.onPause()
        sharedPreferences?.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        (requireContext().getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
            .unregisterDisplayListener(displayListener)
    }

    private fun updatePreferences() {
        val cmdEnable = sharedPreferences?.getCmdEnable() ?: true
        val mode = findPreferenceNotNull<ListPreference>("byedpi_mode").value.let { Mode.fromString(it) }
        val dns = findPreferenceNotNull<Preference>("dns_ip_picker")
        val dnsEdit = findPreferenceNotNull<EditTextPreference>("dns_ip")
        val privateDns = findPreferenceNotNull<Preference>("private_dns")
        val privateDnsState = PrivateDnsUtils.getState(requireContext())
        val ipv6 = findPreferenceNotNull<SwitchPreference>("ipv6_enable")
        val proxy = findPreferenceNotNull<PreferenceCategory>("byedpi_proxy_category")

        val batteryOptimization = findPreferenceNotNull<Preference>("battery_optimization")
        val storageAccess = findPreferenceNotNull<Preference>("storage_access")


        if (cmdEnable) {
            val (cmdIp, cmdPort) = sharedPreferences?.checkIpAndPortInCmd() ?: Pair(null, null)
            proxy.isVisible = cmdIp == null && cmdPort == null
        } else {
            proxy.isVisible = true
        }


        dns.summary = dnsSummary()
        dnsEdit.isVisible = false
        privateDns.summary = (privateDnsState as? PrivateDnsState.Configured)?.hostname
        privateDns.isVisible = mode == Mode.VPN && privateDnsState is PrivateDnsState.Configured

        when (mode) {
            Mode.VPN -> {
                dns.isVisible = privateDnsState !is PrivateDnsState.Configured
                ipv6.isVisible = true

            }

            Mode.Proxy -> {
                dns.isVisible = false
                ipv6.isVisible = false
            }
        }

        if (PermissionUtils.isBatteryOptimizationDisabled(requireContext())) {
            batteryOptimization.summary = getString(R.string.battery_optimization_disabled_summary)
        } else {
            batteryOptimization.summary = getString(R.string.battery_optimization_summary)
        }

        if (PermissionUtils.hasStorageAccess(requireContext())) {
            storageAccess.summary = getString(R.string.storage_access_allowed_summary)
        } else {
            storageAccess.summary = getString(R.string.storage_access_summary)
        }
    }

    private val dnsPresets: List<Pair<String, String>>
        get() = listOf(
            "" to getString(R.string.dns_system),
            "8.8.8.8" to getString(R.string.dns_google),
            "1.1.1.1" to getString(R.string.dns_cloudflare),
            "9.9.9.9" to getString(R.string.dns_quad9),
            "77.88.8.8" to getString(R.string.dns_yandex),
        )

    private fun dnsSummary(): String {
        val ip = sharedPreferences?.getStringNotNull("dns_ip", "1.1.1.1") ?: "1.1.1.1"
        val preset = dnsPresets.firstOrNull { it.first == ip } ?: return ip
        return if (preset.first.isBlank()) preset.second else "${preset.second} ($ip)"
    }

    private fun showDnsDialog() {
        val context = requireContext()
        val presets = dnsPresets

        val items = (presets.map { it.second } + getString(R.string.dns_custom)).toTypedArray()
        val dnsPref = findPreferenceNotNull<EditTextPreference>("dns_ip")

        AlertDialog.Builder(context)
            .setTitle(getString(R.string.dbs_ip_setting))
            .setItems(items) { _, which ->
                if (which < presets.size) {
                    sharedPreferences?.edit { putString("dns_ip", presets[which].first) }
                } else {
                    onDisplayPreferenceDialog(dnsPref)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

}
