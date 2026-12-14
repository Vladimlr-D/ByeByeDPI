package io.github.romanvht.byedpi

import android.os.Looper
import com.google.gson.Gson
import io.github.romanvht.byedpi.BuildConfig
import io.github.romanvht.byedpi.data.AppSettings
import io.github.romanvht.byedpi.data.Command
import io.github.romanvht.byedpi.data.StrategyFolder
import io.github.romanvht.byedpi.utility.DomainListUtils
import io.github.romanvht.byedpi.utility.HistoryUtils
import io.github.romanvht.byedpi.utility.SettingsUtils
import io.github.romanvht.byedpi.utility.SettingsUtils.Section
import io.github.romanvht.byedpi.utility.getPreferences
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [AndroidUiSnapshotTest.SnapshotEnvironment::class])
@LooperMode(LooperMode.Mode.PAUSED)
class SelectiveBackupTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val library get() = HistoryUtils(app)
    private fun seed() {
        assertTrue(library.saveFolder(null, "Personal", "Keep"))
        library.storeStrategy(library.readFolders().single().id, "Saved", null, "-s2", null)
        library.addCommand("-s3")
        app.getPreferences().edit().putString("fixture_setting", "original")
            .putStringSet("selected_apps", setOf("org.example.keep")).commit()
    }
    private fun restore(source: AppSettings, sections: Set<Section>) {
        var completed = false
        SettingsUtils.importSettings(app, source, sections) { completed = true }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(completed)
    }
    private fun reset(sections: Set<Section>) {
        var completed = false
        SettingsUtils.resetSettings(app, sections) { completed = true }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(completed)
    }
    private fun backup(sections: Set<Section>): AppSettings {
        val file = File.createTempFile("settings", ".json", app.cacheDir)
        try {
            SettingsUtils.exportSettings(app, file, sections)
            return checkNotNull(SettingsUtils.readSettings(app, file))
        } finally { file.delete() }
    }

    @Test fun settingsOnlyNeitherExportsNorReplacesLibraryOrApps() {
        seed()
        val before = library.snapshot()
        val settings = backup(setOf(Section.SETTINGS))
        assertNull(settings.history)
        assertNull(settings.folders)
        assertNull(settings.apps)
        assertFalse(checkNotNull(settings.settings).keys.any {
            it in setOf("netevolve_strategy_folders", "byedpi_command_history", "netevolve_selected_strategy_id", "selected_apps")
        })
        restore(settings.copy(settings = mapOf("fixture_setting" to "restored",
            "netevolve_strategy_folders" to "[]", "byedpi_command_history" to "[]",
            "netevolve_selected_strategy_id" to "wrong", "selected_apps" to listOf("wrong"))), setOf(Section.SETTINGS))
        assertEquals(before, library.snapshot())
        assertEquals(setOf("org.example.keep"), app.getPreferences().getStringSet("selected_apps", null))
        assertEquals("restored", app.getPreferences().getString("fixture_setting", null))
        reset(setOf(Section.SETTINGS))
        assertEquals(before, library.snapshot())
        assertEquals(setOf("org.example.keep"), app.getPreferences().getStringSet("selected_apps", null))
        assertFalse(app.getPreferences().contains("fixture_setting"))
    }

    @Test fun libraryOnlyRoundTripPreservesFoldersAndTransientHistory() {
        seed()
        val before = library.snapshot()
        val source = backup(setOf(Section.HISTORY))
        assertEquals(before.folders, source.folders)
        assertEquals(before.strategies, source.history)
        assertNull(source.settings)
        assertNull(source.apps)
        reset(setOf(Section.HISTORY))
        assertTrue(library.getHistory().isEmpty())
        assertTrue(library.readFolders().isEmpty())
        restore(source, setOf(Section.HISTORY))
        assertEquals(before, library.snapshot())
        assertEquals("original", app.getPreferences().getString("fixture_setting", null))
        assertEquals(setOf("org.example.keep"), app.getPreferences().getStringSet("selected_apps", null))
    }

    @Test fun oldCombinedBackupRecoversFoldersEvenWithoutSelectingSettings() {
        seed()
        val folder = StrategyFolder("legacy", "Legacy")
        val source = AppSettings(BuildConfig.APPLICATION_ID, "old",
            listOf(Command("-s4", folderId = folder.id, id = "legacy-command")), null, null,
            mapOf("netevolve_strategy_folders" to Gson().toJson(listOf(folder)), "fixture_setting" to "wrong"))
        restore(source, setOf(Section.HISTORY))
        assertEquals(listOf(folder), library.readFolders())
        assertEquals(folder.id, library.getHistory().single().folderId)
        assertEquals("original", app.getPreferences().getString("fixture_setting", null))
    }

    @Test fun legacyHistoryOnlyKeepsFoldersAndRescuesOrphanedCommands() {
        seed()
        val folders = library.readFolders()
        val source = AppSettings(BuildConfig.APPLICATION_ID, "old",
            listOf(Command("-s4", folderId = "missing", id = "legacy-command")), null, null, null)
        restore(source, setOf(Section.HISTORY))
        assertEquals(folders, library.readFolders())
        val command = library.getHistory().single()
        assertNull(command.folderId)
        assertTrue(command.saved)
    }

    @Test fun appsOnlyResetAndRestoreLeaveLibraryAndDomainsUntouched() {
        seed()
        DomainListUtils.syncLists(app)
        assertTrue(DomainListUtils.addList(app, "Personal domains", listOf("private.example")))
        val domains = DomainListUtils.getAllLists(app)
        val before = library.snapshot()
        val source = backup(setOf(Section.APPS))
        assertEquals(listOf("org.example.keep"), source.apps)
        assertNull(source.settings)
        assertNull(source.history)
        assertNull(source.folders)
        assertNull(source.domainLists)
        reset(setOf(Section.APPS))
        assertFalse(app.getPreferences().contains("selected_apps"))
        restore(source, setOf(Section.APPS))
        assertEquals(setOf("org.example.keep"), app.getPreferences().getStringSet("selected_apps", null))
        assertEquals(domains, DomainListUtils.getAllLists(app))
        assertEquals(before, library.snapshot())
        assertEquals("original", app.getPreferences().getString("fixture_setting", null))
    }

    @Test fun domainOnlyRestoreAndFactoryResetDoNotChangeOtherSections() {
        seed()
        DomainListUtils.syncLists(app)
        assertTrue(DomainListUtils.addList(app, "Personal domains", listOf("private.example")))
        val before = library.snapshot()
        val source = backup(setOf(Section.DOMAIN_LISTS))
        assertNotNull(source.domainLists)
        assertNull(source.settings)
        assertNull(source.history)
        assertNull(source.folders)
        assertNull(source.apps)
        assertTrue(DomainListUtils.addList(app, "Temporary domains", listOf("temporary.example")))
        restore(source, setOf(Section.DOMAIN_LISTS))
        assertEquals(source.domainLists, DomainListUtils.getAllLists(app))
        reset(setOf(Section.DOMAIN_LISTS))
        assertTrue(DomainListUtils.getLists(app).any { it.name == "Personal domains" && it.domains == listOf("private.example") })
        assertEquals(before, library.snapshot())
        assertEquals("original", app.getPreferences().getString("fixture_setting", null))
        assertEquals(setOf("org.example.keep"), app.getPreferences().getStringSet("selected_apps", null))
    }

    @Test fun malformedNewLibraryIsRejectedBeforeSettingsChange() {
        seed()
        val before = library.snapshot()
        var completed = false
        val source = AppSettings(BuildConfig.APPLICATION_ID, "new",
            listOf(Command("-s4", folderId = "missing")), null, null,
            mapOf("fixture_setting" to "wrong"), folders = emptyList())
        SettingsUtils.importSettings(app, source, setOf(Section.HISTORY, Section.SETTINGS)) { completed = true }
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(completed)
        assertEquals(before, library.snapshot())
        assertEquals("original", app.getPreferences().getString("fixture_setting", null))
    }
}
