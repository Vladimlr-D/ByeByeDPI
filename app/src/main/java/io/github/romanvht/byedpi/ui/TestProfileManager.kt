package io.github.romanvht.byedpi.ui

import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.gson.Gson
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.lab.ResearchProfile
import io.github.romanvht.byedpi.lab.ResourceKind
import io.github.romanvht.byedpi.lab.ResourceList
import io.github.romanvht.byedpi.utility.getPreferences

internal class TestProfileManager(private val context: Context) {
    private val ui = R2Ui(context)
    private val preferences = context.getPreferences()
    private val gson = Gson()

    private fun overrides() = runCatching {
        gson.fromJson(preferences.getString(PROFILES, "[]"), Array<ResearchProfile>::class.java)
            .orEmpty().toList()
    }.getOrDefault(emptyList())

    fun profiles(): List<ResearchProfile> {
        val edited = overrides().associateBy { it.name }
        val original = ResearchProfile.builtIns
        return original.map { edited[it.name] ?: it } + edited.values.filter { value ->
            original.none { it.name == value.name }
        }
    }

    fun label(profile: ResearchProfile): String = when (profile.name) {
        "quick" -> context.getString(R.string.r2_profile_quick)
        "balanced" -> context.getString(R.string.r2_profile_balanced)
        "precise" -> context.getString(R.string.r2_profile_precise)
        "exploratory" -> context.getString(R.string.r2_profile_exploratory)
        else -> profile.name
    }

    fun show(onChanged: (previousName: String?, updated: ResearchProfile?) -> Unit) {
        val available = profiles()
        val actions = listOf(context.getString(R.string.r2_profile_new)) + available.map(::label) +
            context.getString(R.string.r2_profile_reset)
        AlertDialog.Builder(context).setTitle(R.string.r2_profile_manage)
            .setItems(actions.toTypedArray()) { _, position ->
                when (position) {
                    0 -> edit(null, onChanged)
                    available.size + 1 -> confirm(R.string.r2_profile_reset) {
                        save(emptyList())
                        onChanged(null, null)
                    }
                    else -> edit(available[position - 1], onChanged)
                }
            }.show()
    }

    private fun edit(existing: ResearchProfile?, onChanged: (String?, ResearchProfile?) -> Unit) {
        val preset = existing ?: ResearchProfile.balanced
        val form = ui.column().apply { setPadding(ui.dp(20), 0, ui.dp(20), 0) }
        fun field(label: Int, value: String, numeric: Boolean = true): EditText {
            ui.add(form, ui.label(context.getText(label), 14), 6)
            return EditText(context).apply {
                contentDescription = context.getText(label)
                inputType = if (numeric) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT
                setText(value)
                ui.add(form, this)
            }
        }
        val name = field(R.string.r2_profile_name, existing?.name.orEmpty(), false)
        val delay = field(R.string.r2_profile_delay, preset.delaySeconds.toString())
        val repeats = field(R.string.r2_profile_repeats, preset.repeats.toString())
        val parallel = field(R.string.r2_profile_parallel, preset.parallelism.toString())
        val timeout = field(R.string.r2_profile_timeout, preset.timeoutSeconds.toString())
        val sni = field(R.string.r2_profile_sni, preset.sni, false)
        val scroll = ScrollView(context).also { it.addView(form) }
        val builder = AlertDialog.Builder(context).setTitle(R.string.r2_profile_manage).setView(scroll)
            .setPositiveButton(android.R.string.ok, null).setNegativeButton(android.R.string.cancel, null)
        if (existing != null && ResearchProfile.builtIns.none { it.name == existing.name }) {
            builder.setNeutralButton(R.string.r2_remove) { _, _ ->
                confirm(R.string.r2_remove) {
                    save(overrides().filterNot { it.name == existing.name })
                    onChanged(existing.name, null)
                }
            }
        }
        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val title = name.text.toString().trim()
                val wait = delay.text.toString().toIntOrNull()?.takeIf { it in 0..30 }
                val count = repeats.text.toString().toIntOrNull()?.takeIf { it in 1..10 }
                val limit = parallel.text.toString().toIntOrNull()?.takeIf { it in 1..16 }
                val seconds = timeout.text.toString().toIntOrNull()?.takeIf { it in 1..30 }
                val hostname = ResourceList.parse(sni.text.toString(), ResourceKind.HOST).entries.singleOrNull()
                val nameInUse = profiles().any { it.name == title && it.name != existing?.name }
                if (title.isBlank() || title.length > 40 || nameInUse || wait == null || count == null ||
                    limit == null || seconds == null || hostname == null) {
                    Toast.makeText(context, R.string.r2_invalid, Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                val updated = ResearchProfile(title, wait, count, limit, seconds, hostname)
                save(overrides().filterNot { it.name == existing?.name } + updated)
                onChanged(existing?.name, updated)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun confirm(message: Int, action: () -> Unit) {
        AlertDialog.Builder(context).setMessage(message).setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> action() }.show()
    }

    private fun save(profiles: List<ResearchProfile>) {
        preferences.edit().putString(PROFILES, gson.toJson(profiles)).apply()
    }

    private companion object {
        const val PROFILES = "r2_profiles"
    }
}
