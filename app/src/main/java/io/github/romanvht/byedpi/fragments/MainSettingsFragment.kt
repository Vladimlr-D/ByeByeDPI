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
import android.content.ActivityNotFoundException
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import io.github.romanvht.byedpi.ui.AppearancePreferences
import io.github.romanvht.byedpi.ui.AppearanceEditor
import io.github.romanvht.byedpi.ui.titleRes
import io.github.romanvht.byedpi.ui.AppearanceProfile
import io.github.romanvht.byedpi.ui.AppearanceTransfer
import io.github.romanvht.byedpi.ui.NamedAppearance
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.widget.EditText
import android.widget.Toast
import android.text.InputFilter
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

class MainSettingsFragment : PreferenceFragmentCompat() {
    private var pendingAppearanceExport: String? = null
    private var editor: AppearanceEditor? = null
    private var editorImportName: String? = null
    private var pendingEditor: Bundle? = null
    private val appearanceExport = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val raw = pendingAppearanceExport
        pendingAppearanceExport = null
        val host = activity
        if (uri != null && raw != null && host != null) lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val stream = host.contentResolver.openOutputStream(uri, "wt") ?: error("No stream")
                    stream.use { it.write(raw.toByteArray(Charsets.UTF_8)) }
                }.isSuccess
            }
            if (!host.isDestroyed) Toast.makeText(host,
                if (ok) R.string.nps_exported else R.string.nps_transfer_error, Toast.LENGTH_SHORT).show()
        }
    }

    private val appearanceImport = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val host = activity
        if (uri != null && host != null) lifecycleScope.launch {
            val imported = withContext(Dispatchers.IO) {
                runCatching {
                    val stream = host.contentResolver.openInputStream(uri) ?: error("No stream")
                    val raw = stream.use { input ->
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(4096)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (count == 0) error("Empty read")
                            require(out.size() + count <= AppearanceTransfer.MAX_BYTES)
                            out.write(buffer, 0, count)
                        }
                        Charsets.UTF_8.newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(out.toByteArray())).toString()
                    }
                    AppearanceTransfer.decode(raw)
                }.getOrNull()
            }
            if (host.isFinishing || host.isDestroyed || !isAdded) return@launch
            if (imported == null) Toast.makeText(host, R.string.nps_transfer_error, Toast.LENGTH_LONG).show()
            else openAppearanceEditor(imported.profile, imported.name)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingAppearanceExport = savedInstanceState?.getString("nps_pending_export")
            ?.takeIf { AppearanceTransfer.decode(it) != null }
        pendingEditor = savedInstanceState?.getBundle("nps_editor")
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("nps_pending_export", pendingAppearanceExport)
        val state = editor?.snapshot()?.apply { putString("importName", editorImportName) } ?: pendingEditor
        if (state != null) outState.putBundle("nps_editor", state)
    }

    override fun onDestroyView() {
        editor?.dismiss()
        editor = null
        super.onDestroyView()
    }

    private val preferenceListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            // One atomic appearance save changes many fields. Do not query
            // network/permission state once for each presentation field.
            when {
                key == RefreshPreference.KEY -> updateRefresh()
                key == "app_theme" -> updateAppearance()
                key?.startsWith("nps_") == true -> Unit
                else -> {
                    updatePreferences()
                    if (key == null) {
                        updateRefresh()
                        updateAppearance()
                    }
                }
            }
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
                SettingsUtils.setTheme(newValue as String)
                (host as? io.github.romanvht.byedpi.activities.BaseActivity)?.refreshAppearanceAfterSave()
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
        findPreferenceNotNull<Preference>("nps_profile_library").setOnPreferenceClickListener {
            showAppearanceLibrary()
            true
        }
        updatePreferences()
        updateRefresh()
        updateAppearance()
    }

    private fun updateAppearance() {
        val host = activity ?: return
        val preset = AppearancePreferences(host).read().preset
        findPreference<Preference>("nps_appearance")?.summary = getString(preset.titleRes())
    }

    private fun chooseAppearance() {
        val host = requireActivity()
        val store = AppearancePreferences(host)
        openAppearanceEditor(store.read())
    }

    private fun openAppearanceEditor(profile: AppearanceProfile, importName: String? = null, restored: Bundle? = null) {
        val host = activity ?: return
        if (host.isFinishing || host.isDestroyed || editor != null) return
        editorImportName = importName
        editor = AppearanceEditor(host, profile, { chosen ->
            if (importName == null) applyAppearance(chosen)
            else persistNamed(NamedAppearance(importName, chosen)) { applyAppearance(chosen) }
        }, restored = restored, onClosed = {
            editor = null
            editorImportName = null
        }).also { it.show() }
    }

    private fun restoreAppearanceEditor() {
        val state = pendingEditor ?: return
        pendingEditor = null
        val draft = state.getString("draft")?.let(AppearanceTransfer::decode)?.profile ?: return
        val name = state.getString("importName")
        if (name != null && !NamedAppearance(name, draft).isValid()) return
        openAppearanceEditor(draft, name, state)
    }

    private fun applyAppearance(chosen: AppearanceProfile) {
        val host = activity ?: return
        val store = AppearancePreferences(host)
        lifecycleScope.launch {
            if (store.save(chosen)) {
                if (host.isFinishing || host.isDestroyed) return@launch
                activateSavedAppearance(host, chosen)
            } else Toast.makeText(host, R.string.nps_save_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun activateSavedAppearance(host: android.app.Activity, profile: AppearanceProfile) {
        if (host.isFinishing || host.isDestroyed) return
        SettingsUtils.setTheme(profile.theme.legacyValue)
        (host as? io.github.romanvht.byedpi.activities.BaseActivity)?.refreshAppearanceAfterSave()
    }

    private fun showAppearanceLibrary() {
        val host = requireActivity()
        val store = AppearancePreferences(host)
        val saved = store.named()
        if (saved == null) Toast.makeText(host, R.string.nps_library_invalid, Toast.LENGTH_LONG).show()
        val profiles = saved.orEmpty()
        val previous = store.previous()
        val entries = mutableListOf<Pair<String, () -> Unit>>(
            getString(R.string.nps_save_current) to { nameCurrentAppearance(store.read()) },
            getString(R.string.nps_import_profile) to { openAppearanceDocument() },
            getString(R.string.nps_export_current) to {
                val current = store.read()
                exportAppearance(NamedAppearance(getString(current.preset.titleRes()), current))
            }
        )
        if (previous != null) entries += getString(R.string.nps_undo) to {
            AlertDialog.Builder(host).setMessage(R.string.nps_undo_confirm)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.nps_apply) { _, _ ->
                    lifecycleScope.launch {
                        val target = store.rollback()
                        if (host.isDestroyed || host.isFinishing) return@launch
                        if (target != null) activateSavedAppearance(host, target)
                        else Toast.makeText(host, R.string.nps_save_failed, Toast.LENGTH_SHORT).show()
                    }
                }.show()
        }
        profiles.forEach { value -> entries += value.name to { showNamedAppearance(value) } }
        AlertDialog.Builder(host).setTitle(R.string.nps_profile_library)
            .setItems(entries.map { it.first }.toTypedArray()) { _, index ->
                entries[index].second()
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun nameCurrentAppearance(profile: AppearanceProfile) {
        val host = requireActivity()
        val field = EditText(host).apply {
            filters = arrayOf(InputFilter.LengthFilter(48))
            setSingleLine(true)
            setText(getString(profile.preset.titleRes()))
            hint = getString(R.string.nps_profile_name)
            selectAll()
        }
        val dialog = AlertDialog.Builder(host).setTitle(R.string.nps_profile_name)
            .setView(field)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.nps_apply, null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = NamedAppearance(field.text.toString().trim(), profile)
                if (!value.isValid()) field.error = getString(R.string.nps_profile_name_invalid)
                else {
                    dialog.dismiss()
                    persistNamed(value)
                }
            }
        }
        dialog.show()
    }

    private fun persistNamed(value: NamedAppearance, replace: Boolean = false, onSaved: () -> Unit = {}) {
        val host = activity ?: return
        lifecycleScope.launch {
            val result = AppearancePreferences(host).saveNamed(value, replace)
            if (host.isDestroyed || host.isFinishing || !isAdded) return@launch
            when (result) {
                AppearancePreferences.SaveResult.SAVED -> {
                    Toast.makeText(host, R.string.nps_profile_saved, Toast.LENGTH_SHORT).show()
                    onSaved()
                }
                AppearancePreferences.SaveResult.DUPLICATE -> AlertDialog.Builder(host)
                    .setMessage(getString(R.string.nps_replace_profile, value.name))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.nps_apply) { _, _ -> persistNamed(value, true, onSaved) }.show()
                AppearancePreferences.SaveResult.FULL -> Toast.makeText(host, R.string.nps_library_full, Toast.LENGTH_LONG).show()
                else -> Toast.makeText(host, R.string.nps_save_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun openAppearanceDocument() {
        val host = activity ?: return
        try {
            appearanceImport.launch(arrayOf("*/*"))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(host, R.string.nps_transfer_error, Toast.LENGTH_LONG).show()
        } catch (_: SecurityException) {
            Toast.makeText(host, R.string.nps_transfer_error, Toast.LENGTH_LONG).show()
        }
    }

    private fun exportAppearance(value: NamedAppearance) {
        if (!value.isValid()) return
        pendingAppearanceExport = AppearanceTransfer.encode(value)
        try {
            appearanceExport.launch("NetEvolve-appearance.json")
        } catch (_: ActivityNotFoundException) {
            pendingAppearanceExport = null
            activity?.let { Toast.makeText(it, R.string.nps_transfer_error, Toast.LENGTH_LONG).show() }
        } catch (_: SecurityException) {
            pendingAppearanceExport = null
            activity?.let { Toast.makeText(it, R.string.nps_transfer_error, Toast.LENGTH_LONG).show() }
        }
    }

    private fun showNamedAppearance(value: NamedAppearance) {
        val host = requireActivity()
        AlertDialog.Builder(host).setTitle(value.name)
            .setItems(arrayOf(getString(R.string.nps_preview_apply), getString(R.string.nps_export_profile),
                getString(R.string.nps_delete_profile))) { _, index ->
                when (index) {
                    0 -> openAppearanceEditor(value.profile)
                    1 -> exportAppearance(value)
                    2 -> AlertDialog.Builder(host).setMessage(getString(R.string.nps_delete_confirm, value.name))
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.nps_delete_profile) { _, _ ->
                            lifecycleScope.launch {
                                val removed = AppearancePreferences(host).removeNamed(value.key)
                                if (!host.isDestroyed) Toast.makeText(host,
                                    if (removed) R.string.nps_profile_deleted else R.string.nps_save_failed,
                                    Toast.LENGTH_SHORT).show()
                            }
                        }.show()
                }
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    override fun onResume() {
        super.onResume()
        sharedPreferences?.registerOnSharedPreferenceChangeListener(preferenceListener)
        (requireContext().getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
            .registerDisplayListener(displayListener, android.os.Handler(android.os.Looper.getMainLooper()))
        updatePreferences()
        updateRefresh()
        updateAppearance()
        restoreAppearanceEditor()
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
