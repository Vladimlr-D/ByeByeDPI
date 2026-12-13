package io.github.romanvht.byedpi.ui

import android.content.Context
import io.github.romanvht.byedpi.utility.getPreferences

/** Shared schema and atomic preference snapshot. Until the token/UI adapters
 * are connected, do not expose a selectable preset or claim it was applied. */
internal class AppearancePreferences(context: Context) {
    private val prefs = context.applicationContext.getPreferences()

    fun read(): AppearanceProfile {
        val raw = prefs.all.filterKeys { it.startsWith(PREFIX) }
            .mapKeys { it.key.removePrefix(PREFIX) }
        return AppearanceProfileCodec.decode(raw)
            ?: AppearanceProfile.builtIn(AppearancePreset.CLASSIC)
    }

    fun save(value: AppearanceProfile): Boolean {
        val encoded = AppearanceProfileCodec.encode(value)
        val edit = prefs.edit()
        prefs.all.keys.filter { it.startsWith(PREFIX) }.forEach { edit.remove(it) }
        encoded.forEach { (key, field) -> edit.putString(PREFIX + key, field) }
        return edit.commit()
    }

    companion object {
        private const val PREFIX = "nps_profile_v1."
    }
}
