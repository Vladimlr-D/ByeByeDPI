package io.github.romanvht.byedpi.ui

import android.content.Context
import io.github.romanvht.byedpi.utility.getPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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

    suspend fun save(value: AppearanceProfile): Boolean = withContext(Dispatchers.IO) {
        val encoded = AppearanceProfileCodec.encode(value)
        val edit = prefs.edit()
        prefs.all.keys.filter { it.startsWith(PREFIX) }.forEach { edit.remove(it) }
        encoded.forEach { (key, field) -> edit.putString(PREFIX + key, field) }
        edit.commit()
    }

    companion object {
        private const val PREFIX = "nps_profile_v1."
    }
}
