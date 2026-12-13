package io.github.romanvht.byedpi.ui

import android.content.Context
import android.content.ContextWrapper
import io.github.romanvht.byedpi.activities.BaseActivity
import io.github.romanvht.byedpi.utility.getPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Shared schema and atomic preference snapshot. Existing app_theme remains authoritative. */
internal class AppearancePreferences(context: Context) {
    private val prefs = context.applicationContext.getPreferences()

    fun read(): AppearanceProfile {
        val snapshot = prefs.all
        val raw = snapshot.filterKeys { it.startsWith(PREFIX) }
            .mapKeys { it.key.removePrefix(PREFIX) }
        val profile = AppearanceProfileCodec.decode(raw)
            ?: AppearanceProfile.builtIn(AppearancePreset.CLASSIC)
        return profile.copy(theme = AppearanceTheme.fromLegacy(snapshot["app_theme"] as? String))
    }

    private fun writeAppearance(value: AppearanceProfile, previous: AppearanceProfile): Boolean {
        val encoded = AppearanceProfileCodec.encode(value)
        val edit = prefs.edit()
        prefs.all.keys.filter { it.startsWith(PREFIX) }.forEach { edit.remove(it) }
        encoded.forEach { (key, field) -> edit.putString(PREFIX + key, field) }
        edit.putString("app_theme", value.theme.legacyValue)
        edit.putString(PREVIOUS, AppearanceTransfer.encode(NamedAppearance("previous", previous)))
        return edit.commit()
    }

    /** Active profile and one undo snapshot are persisted together. Named
     * profiles, refresh preference, VPN configuration and reports are untouched. */
    suspend fun save(value: AppearanceProfile): Boolean = withContext(Dispatchers.IO) {
        appearanceLock.withLock {
            if (!value.isValid()) return@withLock false
            val previous = read()
            if (previous == value) true else writeAppearance(value, previous)
        }
    }

    fun previous(): AppearanceProfile? =
        (prefs.all[PREVIOUS] as? String)?.let(AppearanceTransfer::decode)?.profile

    suspend fun rollback(): AppearanceProfile? = withContext(Dispatchers.IO) {
        appearanceLock.withLock {
            val target = previous() ?: return@withLock null
            val current = read()
            target.takeIf { writeAppearance(it, current) }
        }
    }

    fun named(): List<NamedAppearance>? {
        val raw = prefs.all[LIBRARY]
        if (raw != null && raw !is String) return null
        return AppearanceTransfer.decodeLibrary(raw as? String)
    }

    enum class SaveResult { SAVED, DUPLICATE, FULL, INVALID, IO_ERROR }

    suspend fun saveNamed(value: NamedAppearance, replace: Boolean = false): SaveResult =
        withContext(Dispatchers.IO) {
            libraryLock.withLock {
                if (!value.isValid()) return@withLock SaveResult.INVALID
                val existing = named() ?: return@withLock SaveResult.INVALID
                val found = existing.any { it.key == value.key }
                if (found && !replace) return@withLock SaveResult.DUPLICATE
                if (!found && existing.size >= AppearanceTransfer.MAX_PROFILES) return@withLock SaveResult.FULL
                val next = existing.filterNot { it.key == value.key } + value
                if (prefs.edit().putString(LIBRARY, AppearanceTransfer.encodeLibrary(next)).commit())
                    SaveResult.SAVED else SaveResult.IO_ERROR
            }
        }

    suspend fun removeNamed(key: String): Boolean = withContext(Dispatchers.IO) {
        libraryLock.withLock {
            val existing = named() ?: return@withLock false
            val next = existing.filterNot { it.key == key }
            next.size != existing.size &&
                prefs.edit().putString(LIBRARY, AppearanceTransfer.encodeLibrary(next)).commit()
        }
    }

    companion object {
        private val libraryLock = Mutex()
        private val appearanceLock = Mutex()
        private const val PREVIOUS = "nps_previous_appearance_v1"
        private const val LIBRARY = "nps_named_appearance_v1"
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
