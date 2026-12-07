package io.github.romanvht.byedpi

import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import io.github.romanvht.byedpi.activities.TestActivity
import io.github.romanvht.byedpi.activities.LabDashboardActivity
import io.github.romanvht.byedpi.activities.GuideActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.bottomnavigation.BottomNavigationView
import io.github.romanvht.byedpi.lab.ResearchProfile
import io.github.romanvht.byedpi.utility.getPreferences
import androidx.appcompat.app.AlertDialog
import io.github.romanvht.byedpi.activities.SettingsActivity
import io.github.romanvht.byedpi.lab.ResearchOutcome
import io.github.romanvht.byedpi.lab.ResearchPlan
import io.github.romanvht.byedpi.lab.ResearchPreferences
import io.github.romanvht.byedpi.lab.ResearchReport
import io.github.romanvht.byedpi.lab.ResearchStore
import io.github.romanvht.byedpi.services.TestService
import com.google.gson.Gson
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [AndroidUiSnapshotTest.SnapshotEnvironment::class])
@LooperMode(LooperMode.Mode.PAUSED)
class AndroidAuditFlowsTest {
    @Test fun historyKeepsOtherModesAndInterruptedRunsAndRestoresLastCheckpoint() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val preferences = ResearchPreferences(app)
        val store = ResearchStore(app)
        val old = System.currentTimeMillis() - 12 * 86_400_000L
        preferences.setRetentionDays(improve = false, days = 7)
        val expired = report(old, improve = false, ResearchOutcome.TARGET)
        val otherMode = report(old, improve = true, ResearchOutcome.TARGET)
        val resumable = report(old, improve = false, ResearchOutcome.STOPPED)
        val checkpoint = report(System.currentTimeMillis(), improve = false, null)

        val folder = File(app.filesDir, "research_v2").apply { mkdirs() }
        for (row in listOf(expired, otherMode, resumable)) {
            File(folder, "${row.id}.json").writeText(Gson().toJson(row))
        }
        store.write(checkpoint)
        assertEquals(setOf(resumable.id, checkpoint.id), store.history(false).map { it.id }.toSet())
        assertFalse(File(folder, "${expired.id}.json").exists())
        assertTrue(File(folder, "${otherMode.id}.json").exists())
        assertEquals(otherMode.id, store.history(true).single().id)

        TestService.restoreResearch(app)
        val restored = checkNotNull(TestService.research.value.report)
        assertEquals(checkpoint.id, restored.id)
        assertEquals(ResearchOutcome.INTERRUPTED, restored.outcome)
        assertFalse(TestService.research.value.running)
    }

    @Test fun savedAppBindingsAreIndependentAndAnEmptyBindingOverridesTheDefault() {
        val app = RuntimeEnvironment.getApplication()
        val preferences = ResearchPreferences(app)
        assertEquals(setOf("youtube_universal"), preferences.listsFor("com.google.android.youtube"))
        assertEquals(setOf("youtube_universal"), preferences.listsFor("app.morphe.android.youtube"))
        preferences.bindLists("app.morphe.android.youtube", setOf("work"))
        assertEquals(setOf("work"), ResearchPreferences(app).listsFor("app.morphe.android.youtube"))
        preferences.bindLists("com.google.android.youtube", emptySet())
        preferences.bindLists("org.telegram.messenger", setOf("work"))
        val reopened = ResearchPreferences(app)
        assertTrue(reopened.listsFor("com.google.android.youtube").isEmpty())
        assertEquals(setOf("work"), reopened.listsFor("org.telegram.messenger"))
        assertTrue(reopened.listsFor("org.example.unassigned").isEmpty())
    }

    @Test fun cancellingBackupExportDoesNotNavigateToMainSettings() {
        val app = RuntimeEnvironment.getApplication()
        val intent = Intent(app, SettingsActivity::class.java).putExtra("backup_action", "export")
        Robolectric.buildActivity(SettingsActivity::class.java, intent).setup().use { controller ->
            shadowOf(Looper.getMainLooper()).idle()
            val activity = controller.get()
            assertNull(activity.supportFragmentManager.findFragmentById(R.id.settings))
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            assertTrue(dialog.isShowing)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(activity.isFinishing)
        }
    }

    @Test fun factoryListsAndSystemThemePreserveIndependentUserSettings() {
        val app = RuntimeEnvironment.getApplication()
        val util = io.github.romanvht.byedpi.utility.DomainListUtils
        val settings = io.github.romanvht.byedpi.utility.SettingsUtils
        assertEquals("system", settings.migrateTheme(app))
        app.getSharedPreferences(app.packageName + "_preferences", 0).edit().putString("app_theme", "dark").apply()
        assertEquals("dark", settings.migrateTheme(app))
        util.syncLists(app)
        val factory = util.catalog(util.getLists(app))
        assertEquals(setOf(22, 19, 10, 8), factory.map { it.domains.size }.toSet())
        assertEquals(6, factory.size)
        assertEquals(79, factory.sumOf { it.domains.size })
        assertEquals(listOf("system", "light", "dark"), app.resources.getStringArray(R.array.themes_entries).toList())
        assertEquals(3, app.resources.getStringArray(R.array.themes).size)
        assertTrue(app.getString(R.string.r2_diag_jitter, 1.25).contains(Regex("1[,.]3")))

        val legacy = util.getLists(app).first { it.id == "youtube" }
        assertFalse(factory.any { it.id == legacy.id })
        assertEquals(legacy, util.catalog(util.getLists(app), setOf(legacy.id)).first { it.id == legacy.id })
        assertTrue(util.updateList(app, legacy.id, "Personal archive", listOf("private.example")))
        assertTrue(util.addList(app, "My lists", listOf("example.org")))
        util.resetLists(app)
        val reset = util.catalog(util.getLists(app))
        assertEquals(6, reset.count { it.id in util.universalNames })
        assertTrue(reset.any { it.id == legacy.id && it.name == "Personal archive" && it.domains == listOf("private.example") })
        assertTrue(reset.any { it.name == "My lists" && it.domains == listOf("example.org") })
    }

    @Test fun manualTesterOpensSharedProfileManagerInPlaceAndKeepsInput() {
        val app = RuntimeEnvironment.getApplication()
        val userProfile = ResearchProfile.balanced.copy(name = "Personal", repeats = 7)
        app.getPreferences().edit().putString("r2_profiles", Gson().toJson(listOf(userProfile))).commit()
        Robolectric.buildActivity(TestActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val root = activity.findViewById<View>(R.id.lab_content)
            val input = descendants(root).filterIsInstance<EditText>().first()
            input.setText("-d1 -s6+s")
            val manage = descendants(root).filterIsInstance<TextView>()
                .first { it.text == activity.getText(R.string.r2_profile_manage) }
            manage.performClick()
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            assertTrue(dialog.isShowing)
            assertNull(shadowOf(activity).nextStartedActivity)
            assertTrue((0 until dialog.listView.count).any { dialog.listView.adapter.getItem(it) == "Personal" })
            dialog.cancel()
            assertEquals("-d1 -s6+s", input.text.toString())
        }
    }

    @Test fun cancellingRoutingSelectionPreservesTheCurrentFilter() {
        val app = RuntimeEnvironment.getApplication()
        val selected = setOf("com.android.settings", "org.example.archived")
        app.getPreferences().edit().putStringSet("selected_apps", selected).commit()
        val intent = Intent(app, SettingsActivity::class.java).putExtra("open_fragment", "apps")
        Robolectric.buildActivity(SettingsActivity::class.java, intent).setup().use { controller ->
            val activity = controller.get()
            activity.supportFragmentManager.executePendingTransactions()
            val root = activity.findViewById<View>(R.id.settings)
            assertTrue(descendants(root).filterIsInstance<TextView>()
                .any { it.text == activity.getText(R.string.r4_picker_confirm) })
            assertTrue(descendants(root).filterIsInstance<TextView>()
                .any { it.text == activity.getString(R.string.r4_picker_count, 2) })
            activity.finish()
            assertEquals(selected, app.getPreferences().getStringSet("selected_apps", emptySet()))
        }
    }

    @Test
    @Config(qualifiers = "ru-w1280dp-h840dp-land-mdpi")
    fun toolsKeepReferenceOrderAndRealActionsOnTablet() {
        Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val navigation = activity.findViewById<BottomNavigationView>(R.id.lab_navigation)
            val toolbar = activity.findViewById<MaterialToolbar>(R.id.toolbar)
            assertNotNull(toolbar.logo)
            navigation.selectedItemId = R.id.lab_data
            assertNotNull(toolbar.logo)
            assertNotNull(toolbar.navigationIcon)
            val panel = activity.findViewById<ViewGroup>(R.id.lab_content)
            val titles = listOf(R.string.lab_backup_title, R.string.r3_data_title, R.string.diagnostics,
                R.string.ne_latency, R.string.r4_diagnostic_reports, R.string.lab_vpn, R.string.ne_source,
                R.string.r4_guide, R.string.r4_tools_stop)
            assertEquals(titles.size, panel.childCount)
            titles.forEachIndexed { index, title ->
                val row = panel.getChildAt(index)
                assertTrue(descendants(row).filterIsInstance<TextView>().any { it.text == activity.getText(title) })
            }
            panel.getChildAt(titles.indexOf(R.string.r4_guide)).performClick()
            assertEquals(GuideActivity::class.java.name, shadowOf(activity).nextStartedActivity.component?.className)
            panel.getChildAt(titles.lastIndex).performClick()
            assertTrue((ShadowDialog.getLatestDialog() as AlertDialog).isShowing)
            ShadowDialog.getLatestDialog().dismiss()
        }
    }

    @Test fun homeShowsMonitoringAsOneCardWithAnAnalyticsAction() {
        Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val panel = activity.findViewById<ViewGroup>(R.id.lab_content)
            val header = descendants(panel).filterIsInstance<TextView>()
                .first { it.text == activity.getText(R.string.r4_home_monitor) }
            val card = header.parent.parent as ViewGroup
            val analytics = descendants(card).filterIsInstance<TextView>()
                .first { it.text == activity.getText(R.string.r3_monitor_title) }
            assertTrue(descendants(card).filterIsInstance<TextView>()
                .any { it.text == activity.getText(R.string.audit_repeatability_short) })
            analytics.performClick()
            assertEquals("ConnectionAnalyticsActivity", shadowOf(activity).nextStartedActivity.component?.shortClassName?.substringAfterLast('.'))
        }
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(descendants(view.getChildAt(index)))
    }

    private fun report(created: Long, improve: Boolean, outcome: ResearchOutcome?): ResearchReport {
        val plan = ResearchPlan(improve, "", 77, emptyList(), emptyList(), null, 90, 120, 60,
            "test network", 17L, emptyList(), emptyMap(), "example.org")
        return ResearchReport(UUID.randomUUID().toString(), created, plan, outcome = outcome)
    }
}
