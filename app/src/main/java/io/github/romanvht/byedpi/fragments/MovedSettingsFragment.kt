package io.github.romanvht.byedpi.fragments

import android.os.Bundle
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import io.github.romanvht.byedpi.R

class MovedSettingsFragment : PreferenceFragmentCompat() {
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        val routing = requireArguments().getBoolean("routing")
        setPreferencesFromResource(if (routing) R.xml.routing_settings else R.xml.strategy_settings, rootKey)
        if (routing) {
            activity?.setTitle(R.string.applist_setting)
        } else {
            activity?.setTitle(R.string.command_line_editor)
            val toggle = findPreference<androidx.preference.SwitchPreference>("byedpi_enable_cmd_settings")
            fun update(enabled: Boolean) {
                findPreference<Preference>("byedpi_ui_settings")?.isEnabled = !enabled
                findPreference<Preference>("byedpi_cmd_settings")?.isEnabled = enabled
            }
            update(toggle?.isChecked ?: true)
            toggle?.setOnPreferenceChangeListener { _, enabled -> update(enabled as Boolean); true }
        }
    }
}
