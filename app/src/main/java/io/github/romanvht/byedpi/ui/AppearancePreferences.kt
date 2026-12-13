package io.github.romanvht.byedpi.ui

import android.content.Context
import android.content.ContextWrapper
import io.github.romanvht.byedpi.activities.BaseActivity
import io.github.romanvht.byedpi.utility.getPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Shared schema and atomic preference snapshot. Existing app_theme remains authoritative. */
internal class AppearancePreferences(context: Context) {
    private val prefs = context.applicationContext.getPreferences()

    fun read(): AppearanceProfile {
        val raw = prefs.all.filterKeys { it.startsWith(PREFIX) }
            .mapKeys { it.key.removePrefix(PREFIX) }
        val profile = AppearanceProfileCodec.decode(raw)
            ?: AppearanceProfile.builtIn(AppearancePreset.CLASSIC)
        return profile.copy(theme = AppearanceTheme.fromLegacy(prefs.all["app_theme"] as? String))
    }

    suspend fun save(value: AppearanceProfile): Boolean = withContext(Dispatchers.IO) {
        val encoded = AppearanceProfileCodec.encode(value)
        val edit = prefs.edit()
        prefs.all.keys.filter { it.startsWith(PREFIX) }.forEach { edit.remove(it) }
        encoded.forEach { (key, field) -> edit.putString(PREFIX + key, field) }
        edit.putString("app_theme", value.theme.legacyValue)
        edit.commit()
    }

    companion object {
        private const val PREFIX = "nps_profile_v1."
    }
}

/** Hot rendering paths reuse the activity's immutable snapshot. */
internal fun Context.appearanceSnapshot(): AppearanceProfile {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is BaseActivity) return current.activeAppearance
        val next = current.baseContext ?: break
        if (next === current) break
        current = next
    }
    return AppearancePreferences(this).read()
}
