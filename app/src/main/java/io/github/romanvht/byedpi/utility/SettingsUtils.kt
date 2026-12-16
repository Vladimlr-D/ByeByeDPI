package io.github.romanvht.byedpi.utility

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit
import androidx.core.os.LocaleListCompat
import com.google.gson.Gson
import io.github.romanvht.byedpi.BuildConfig
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.data.AppSettings
import java.io.File

object SettingsUtils {
    private const val TAG = "SettingsUtils"
    private const val UPSTREAM_APPLICATION_ID = "io.github.romanvht.byedpi"
    private const val LEGACY_FOLDERS_KEY = "netevolve_strategy_folders"
    // The strategy library and app selection must not be changed by SETTINGS alone.
    private val separatePreferenceKeys = setOf("byedpi_command_history", "selected_apps",
        LEGACY_FOLDERS_KEY, "netevolve_selected_strategy_id")

    enum class Section {
        SETTINGS,
        HISTORY,
        APPS,
        DOMAIN_LISTS
    }

    fun getCurrentLanguage(context: Context): String {
        val lang = context.getPreferences().getStringNotNull("language", "system")
        if (lang != "system") return lang

        val locales = AppCompatDelegate.getApplicationLocales()
        return locales[0]?.language ?: java.util.Locale.getDefault().language
    }

    fun setLang(context: Context, lang: String) {
        val systemLanguage = android.content.res.Resources.getSystem().configuration
            .let { androidx.core.os.ConfigurationCompat.getLocales(it)[0]?.language }
        val appLocale = when (lang) {
            "ru", "en" -> LocaleListCompat.forLanguageTags(lang)
            else -> if (systemLanguage == "ru" || systemLanguage == "en") {
                LocaleListCompat.getEmptyLocaleList()
            } else {
                LocaleListCompat.forLanguageTags("en")
            }
        }
        if (AppCompatDelegate.getApplicationLocales() != appLocale) {
            AppCompatDelegate.setApplicationLocales(appLocale)
        }
    }

    fun migrateTheme(context: Context): String {
        return (context.getPreferences().all["app_theme"] as? String)
            ?.takeIf { it in setOf("system", "light", "dark", "amoled") } ?: "system"
    }

    fun setTheme(name: String) {
        val appTheme = themeByName(name) ?: AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM

        if (AppCompatDelegate.getDefaultNightMode() != appTheme) {
            AppCompatDelegate.setDefaultNightMode(appTheme)
        }
    }

    private fun themeByName(name: String): Int? = when (name) {
        "system" -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        "light" -> AppCompatDelegate.MODE_NIGHT_NO
        "dark", "amoled" -> AppCompatDelegate.MODE_NIGHT_YES
        else -> {
            Log.w(TAG, "Invalid value for app_theme: $name")
            null
        }
    }

    fun exportSettings(context: Context, uri: Uri, sections: Set<Section>) {
        try {
            context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                outputStream.write(settingsJson(context, sections).toByteArray())
            }
        } catch (e: Exception) {
            exportFailed(context, e)
        }
    }

    fun exportSettings(context: Context, file: File, sections: Set<Section>) {
        try {
            file.writeText(settingsJson(context, sections))
        } catch (e: Exception) {
            exportFailed(context, e)
        }
    }

    fun readSettings(context: Context, uri: Uri): AppSettings? {
        return try {
            val json = context.contentResolver.openInputStream(uri)?.use { inputStream ->
                inputStream.bufferedReader().readText()
            } ?: return null

            parseSettings(context, json)
        } catch (e: Exception) {
            importFailed(context, e)
            null
        }
    }

    fun readSettings(context: Context, file: File): AppSettings? {
        return try {
            parseSettings(context, file.readText())
        } catch (e: Exception) {
            importFailed(context, e)
            null
        }
    }

    private fun settingsJson(context: Context, sections: Set<Section>): String {
        val prefs = context.getPreferences()
        val library = if (Section.HISTORY in sections) HistoryUtils(context).snapshot() else null
        val export = AppSettings(
            app = BuildConfig.APPLICATION_ID,
            version = BuildConfig.VERSION_NAME,
            history = library?.strategies,
            folders = library?.folders,
            apps = if (Section.APPS in sections) prefs.getSelectedApps() else null,
            domainLists = if (Section.DOMAIN_LISTS in sections) {
                DomainListUtils.getAllLists(context)
            } else {
                null
            },
            settings = if (Section.SETTINGS in sections) {
                prefs.all.filterKeys { it !in separatePreferenceKeys }
            } else {
                null
            }
        )
        return Gson().toJson(export)
    }

    private fun parseSettings(context: Context, json: String): AppSettings? {
        val settings = Gson().fromJson(json, AppSettings::class.java)
        if (settings != null && settings.app in setOf(BuildConfig.APPLICATION_ID, UPSTREAM_APPLICATION_ID)) {
            return settings
        }

        Toast.makeText(context, R.string.import_failed, Toast.LENGTH_LONG).show()
        return null
    }

    private fun exportFailed(context: Context, exception: Exception) {
        Log.e(TAG, "Failed to export settings", exception)
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, R.string.export_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun importFailed(context: Context, exception: Exception) {
        Log.e(TAG, "Failed to read settings", exception)
        Toast.makeText(context, R.string.import_failed, Toast.LENGTH_SHORT).show()
    }

    fun getAvailableSections(settings: AppSettings): Set<Section> = buildSet {
        if (settings.settings != null) add(Section.SETTINGS)
        if (settings.history != null) add(Section.HISTORY)
        if (settings.apps != null) add(Section.APPS)
        if (settings.domainLists != null) add(Section.DOMAIN_LISTS)
    }

    /** Validate the entire selected library before any preference writes.
     * Legacy history-only exports had no folder list: retain current folders and
     * keep otherwise orphaned commands as saved, unfiled strategies.
     */
    internal fun libraryForRestore(context: Context, source: AppSettings): StrategyLibraryBackup {
        val history = requireNotNull(source.history)
        val legacyRaw = source.settings?.get(LEGACY_FOLDERS_KEY)
        val legacyFolders = if (source.folders == null && legacyRaw != null) {
            require(legacyRaw is String)
            requireNotNull(Gson().fromJson(legacyRaw, Array<io.github.romanvht.byedpi.data.StrategyFolder>::class.java)).toList()
        } else null
        val explicitFolders = source.folders ?: legacyFolders
        val folders = explicitFolders ?: HistoryUtils(context).readFolders()
        val ids = folders.map { it.id }.toSet()
        require(ids.size == folders.size) { "Duplicate folder identity" }
        val commands = history.map { command ->
            if (command.folderId == null || command.folderId in ids) command
            else {
                require(source.folders == null) { "Missing folder in library backup" }
                command.copy(folderId = null, saved = true)
            }
        }
        val backup = StrategyLibraryBackup(StrategyLibraryFormat.VERSION, folders, commands)
        // Reuse the library's existing schema, size/count and content validation.
        return StrategyLibraryFormat.decode(StrategyLibraryFormat.encode(backup))
    }

    fun importSettings(
        context: Context,
        import: AppSettings,
        sections: Set<Section>,
        onRestart: () -> Unit
    ) {
        try {
            val prefs = context.getPreferences()
            val library = if (Section.HISTORY in sections && import.history != null)
                libraryForRestore(context, import) else null

            if (Section.SETTINGS in sections && import.settings != null) {
                prefs.edit(commit = true) {
                    prefs.all.keys
                        .filter { it !in separatePreferenceKeys }
                        .forEach { remove(it) }

                    import.settings
                        .filterKeys { it !in separatePreferenceKeys }
                        .forEach { (key, value) ->
                            when (value) {
                                is Int -> putInt(key, value)
                                is Boolean -> putBoolean(key, value)
                                is String -> putString(key, value)
                                is Float -> putFloat(key, value)
                                is Long -> putLong(key, value)
                                is Double -> {
                                    when (value) {
                                        value.toInt().toDouble() -> {
                                            putInt(key, value.toInt())
                                        }
                                        value.toLong().toDouble() -> {
                                            putLong(key, value.toLong())
                                        }
                                        else -> {
                                            putFloat(key, value.toFloat())
                                        }
                                    }
                                }
                                is Collection<*> -> {
                                    if (value.all { it is String }) {
                                        @Suppress("UNCHECKED_CAST")
                                        putStringSet(key, (value as Collection<String>).toSet())
                                    }
                                }
                            }
                        }
                }
            }

            if (Section.APPS in sections && import.apps != null) {
                prefs.edit(commit = true) { putStringSet("selected_apps", import.apps.toSet()) }
            }

            if (library != null) HistoryUtils(context).replaceBackup(library)

            if (Section.DOMAIN_LISTS in sections && import.domainLists != null) {
                val normalized = import.domainLists.map {
                    if (it.isBuiltIn) {
                        it.copy(
                            isModified = it.isModified,
                            isDeleted = it.isDeleted
                        )
                    } else {
                        it.copy(
                            isModified = false,
                            isDeleted = false
                        )
                    }
                }

                DomainListUtils.saveLists(context, normalized)
            }

            if (Section.SETTINGS in sections) {
                val newLang = prefs.getString("language", "system") ?: "system"
                val newTheme = migrateTheme(context)
                setLang(context, newLang)
                setTheme(newTheme)
            }

            Handler(Looper.getMainLooper()).post {
                onRestart()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to import settings", e)
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(context, R.string.import_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun resetSettings(context: Context, onRestart: () -> Unit) =
        resetSettings(context, Section.entries.toSet(), onRestart)

    fun resetSettings(context: Context, sections: Set<Section>, onRestart: () -> Unit) {
        try {
            val prefs = context.getPreferences()
            if (Section.SETTINGS in sections) {
                prefs.edit(commit = true) {
                    prefs.all.keys.filter { it !in separatePreferenceKeys }.forEach { remove(it) }
                }
            }
            if (Section.HISTORY in sections) {
                HistoryUtils(context).replaceBackup(StrategyLibraryBackup(StrategyLibraryFormat.VERSION,
                    emptyList(), emptyList()))
            }
            if (Section.APPS in sections) prefs.edit(commit = true) { remove("selected_apps") }
            if (Section.DOMAIN_LISTS in sections) DomainListUtils.resetLists(context)
            if (Section.SETTINGS in sections) {
                setLang(context, "system")
                setTheme("system")
            }

            Handler(Looper.getMainLooper()).post {
                onRestart()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to reset settings", e)
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(context, "Failed to reset settings", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
