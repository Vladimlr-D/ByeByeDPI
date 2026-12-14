package io.github.romanvht.byedpi

import android.content.Intent
import android.graphics.Color
import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.view.ViewGroup
import io.github.romanvht.byedpi.activities.LabResearchActivity
import io.github.romanvht.byedpi.lab.ResearchResource
import io.github.romanvht.byedpi.lab.ResearchMeasurement
import io.github.romanvht.byedpi.lab.ResearchPhase
import io.github.romanvht.byedpi.lab.ResearchProfile
import io.github.romanvht.byedpi.lab.ResearchProbe
import io.github.romanvht.byedpi.lab.ResearchOutcome
import io.github.romanvht.byedpi.lab.ResearchStore
import androidx.appcompat.app.AlertDialog
import androidx.preference.PreferenceFragmentCompat
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.navigationrail.NavigationRailView
import io.github.romanvht.byedpi.activities.LabDashboardActivity
import io.github.romanvht.byedpi.activities.SettingsActivity
import io.github.romanvht.byedpi.lab.ResearchLiveProgress
import io.github.romanvht.byedpi.lab.ResearchPlan
import io.github.romanvht.byedpi.lab.ResearchReport
import io.github.romanvht.byedpi.lab.ResearchStatus
import io.github.romanvht.byedpi.services.TestService
import io.github.romanvht.byedpi.ui.*
import io.github.romanvht.byedpi.utility.getPreferences
import kotlinx.coroutines.flow.MutableStateFlow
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
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [AndroidUiSnapshotTest.SnapshotEnvironment::class])
@LooperMode(LooperMode.Mode.PAUSED)
class NpsIntegrationTest {
    @Test fun profileSaveRollbackAndNamedLibraryDoNotChangeNetworkSettings() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val prefs = app.getPreferences()
        prefs.edit().putString("byedpi_cmd_args", "-d1").putString("dns_ip", "1.1.1.1")
            .putString(RefreshPreference.KEY, "120").commit()
        val store = AppearancePreferences(app)
        val classic = store.read()
        val expert = classic.choosePreset(AppearancePreset.EXPERT).copy(accent = "blue", textPercent = 120)
        assertTrue(store.save(expert))
        assertEquals(expert, store.read())
        assertEquals(classic, store.previous())
        val named = NamedAppearance("My Expert", expert)
        assertEquals(AppearancePreferences.SaveResult.SAVED, store.saveNamed(named))
        assertEquals(AppearancePreferences.SaveResult.DUPLICATE, store.saveNamed(named.copy(name = "MY EXPERT")))
        assertEquals(classic, store.rollback())
        assertEquals(classic, store.read())
        assertEquals(expert, store.previous())
        assertEquals(listOf(named), store.named())
        assertEquals("-d1", prefs.getString("byedpi_cmd_args", null))
        assertEquals("1.1.1.1", prefs.getString("dns_ip", null))
        assertEquals("120", prefs.getString(RefreshPreference.KEY, null))
    }

    @Test @Config(qualifiers = "en-w360dp-h800dp-port-notnight-mdpi")
    fun phoneUsesBottomFallbackAndAppliesNativeAccentAndFont() {
        val app = RuntimeEnvironment.getApplication()
        val profile = AppearanceProfile.builtIn(AppearancePreset.EXPERT).copy(
            theme = AppearanceTheme.LIGHT, accent = "blue", textPercent = 120,
            navigation = AppearanceNavigation.SIDE)
        runBlocking { assertTrue(AppearancePreferences(app).save(profile)) }
        Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val root = activity.window.decorView
            assertEquals(1.2f, activity.resources.configuration.fontScale, 0.02f)
            assertEquals(View.VISIBLE, activity.findViewById<BottomNavigationView>(R.id.lab_navigation).visibility)
            val rail = root.findViewWithTag<NavigationRailView>("lab-main-navigation-rail")
            assertEquals(View.GONE, rail.visibility)
            val primary = TypedValue()
            assertTrue(activity.theme.resolveAttribute(androidx.appcompat.R.attr.colorPrimary, primary, true))
            assertEquals(0xFF174DAB.toInt(), primary.data)
            assertEquals(0xFF174DAB.toInt(), R2Ui(activity).color(R.color.lab_accent))
            assertEquals(5, activity.findViewById<BottomNavigationView>(R.id.lab_navigation).menu.size())
        }
    }

    @Test @Config(qualifiers = "ru-w1400dp-h900dp-land-night-mdpi")
    fun expandedWindowUsesSideNavigationWithAmoledAndRetainsFiveDestinations() {
        val app = RuntimeEnvironment.getApplication()
        val profile = AppearanceProfile.builtIn(AppearancePreset.AMOLED).copy(navigation = AppearanceNavigation.SIDE)
        runBlocking { assertTrue(AppearancePreferences(app).save(profile)) }
        Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val rail = activity.window.decorView.findViewWithTag<NavigationRailView>("lab-main-navigation-rail")
            assertEquals(View.VISIBLE, rail.visibility)
            assertEquals(View.GONE, activity.findViewById<BottomNavigationView>(R.id.lab_navigation).visibility)
            assertEquals(5, rail.menu.size())
            assertEquals(Color.BLACK, R2Ui(activity).color(R.color.lab_background))
            assertEquals(Color.BLACK, activity.window.statusBarColor)
            rail.selectedItemId = R.id.lab_tools
            assertEquals(R.id.lab_tools, activity.findViewById<BottomNavigationView>(R.id.lab_navigation).selectedItemId)
        }
    }

    @Test fun editorDraftSurvivesRecreationAndCancelDoesNotPersist() {
        val app = RuntimeEnvironment.getApplication()
        val store = AppearancePreferences(app)
        val initial = store.read()
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use { controller ->
            shadowOf(Looper.getMainLooper()).idle()
            val activity = controller.get()
            val settings = activity.supportFragmentManager.findFragmentById(R.id.settings) as PreferenceFragmentCompat
            settings.findPreference<androidx.preference.Preference>("nps_appearance")!!.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            val editor = ShadowDialog.getLatestDialog() as AlertDialog
            assertTrue(editor.isShowing)
            val control = editor.findViewById<View>(android.R.id.content)
            assertNotNull(control)
            fun all(v: View): Sequence<View> = sequence {
                yield(v)
                if (v is android.view.ViewGroup) for (i in 0 until v.childCount) yieldAll(all(v.getChildAt(i)))
            }
            val preset = all(editor.window!!.decorView).filterIsInstance<Button>().first {
                it.contentDescription?.toString()?.startsWith(activity.getString(R.string.nps_appearance_title) + ":") == true
            }
            assertTrue(preset.performClick())
            val picker = ShadowDialog.getLatestDialog() as AlertDialog
            picker.listView.performItemClick(picker.listView.getChildAt(2), 2, 2L)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(initial, store.read())
            controller.recreate()
            shadowOf(Looper.getMainLooper()).idle()
            val restored = ShadowDialog.getLatestDialog() as AlertDialog
            assertTrue(restored.isShowing)
            assertTrue(all(restored.window!!.decorView).filterIsInstance<Button>().any {
                it.contentDescription?.toString()?.endsWith(": Expert") == true
            })
            restored.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(initial, store.read())
        }
    }

    @Test fun expertCountersAreRunScopedAndKeepLargeObservedCount() {
        val plan = ResearchPlan(false, "", 77, emptyList(), emptyList(), null, 90, 120, 60,
            "test network", 17L, emptyList(), emptyMap(), "example.org")
        val report = ResearchReport("fixture", 1L, plan)
        val status = ResearchStatus(report, running = true, activeWorkers = 8, readyWorkers = 6,
            busyWorkers = 2, admittedWorkers = 8,
            liveProgress = ResearchLiveProgress(0, 2, 0, 1, 3, 5_000_000_000L))
        val snapshot = ExpertWorkerSnapshot.from(status, report.id)!!
        assertEquals(8, snapshot.admitted ?: -1)
        assertEquals(6, snapshot.ready)
        assertEquals(5_000_000_000L, snapshot.observed ?: -1L)
        assertNull(ExpertWorkerSnapshot.from(status, "other"))
        assertNull(ExpertWorkerSnapshot.from(status.copy(running = false), report.id))
    }

    @Test fun appearanceRecreationDoesNotStopActiveResearch() {
        val app = RuntimeEnvironment.getApplication()
        val flow = ReflectionHelpers.getStaticField<MutableStateFlow<ResearchStatus>>(TestService::class.java, "mutableResearch")
        val previous = flow.value
        val plan = ResearchPlan(false, "", 77, emptyList(), emptyList(), null, 90, 120, 60,
            "test network", 17L, emptyList(), emptyMap(), "example.org")
        val active = ResearchReport("active-appearance", 1L, plan)
        try {
            flow.value = ResearchStatus(active, running = true, recovering = true)
            Robolectric.buildActivity(SettingsActivity::class.java).setup().use { controller ->
                val store = AppearancePreferences(app)
                runBlocking { assertTrue(store.save(store.read().choosePreset(AppearancePreset.EXPERT))) }
                controller.recreate()
                shadowOf(Looper.getMainLooper()).idle()
                assertEquals(active.id, flow.value.report?.id)
                assertTrue(flow.value.running)
                assertFalse(flow.value.stopping)
            }
        } finally { flow.value = previous }
    }

    @Test @Config(qualifiers = "ru-w700dp-h1040dp-port-notnight-mdpi")
    fun minimalWorkspaceHidesOnlyOptionalCardsAndKeepsFiveDestinations() {
        val app = RuntimeEnvironment.getApplication()
        val base = AppearanceProfile.builtIn(AppearancePreset.MINIMAL)
        val profile = base.copy(workspaces = base.workspaces + (WorkspaceSlot.MEDIUM_SIMPLE to
            WorkspacePresentation(showHomeMetrics = false, libraryFirst = true, showLeaderboard = false)))
        runBlocking { assertTrue(AppearancePreferences(app).save(profile)) }
        Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val root = activity.window.decorView
            fun texts() = descendants(root).filterIsInstance<TextView>().map { it.text.toString() }.toList()
            assertTrue(texts().contains(activity.getString(R.string.nps_open_metrics)))
            val nav = activity.findViewById<BottomNavigationView>(R.id.lab_navigation)
            assertEquals(5, nav.menu.size())
            nav.selectedItemId = R.id.lab_tools
            assertNull(root.findViewWithTag<View>("lab-dashboard-leaderboard"))
            assertTrue(texts().contains(activity.getString(R.string.r10_unified_research)))
        }
    }

    @Test @Config(qualifiers = "en-w1024dp-h674dp-land-mdpi")
    fun largeSystemAndCustomTextUseBottomNavigationAndScrollableWorkspace() {
        RuntimeEnvironment.setFontScale(2f)
        val app = RuntimeEnvironment.getApplication()
        val profile = AppearanceProfile.builtIn(AppearancePreset.EXPERT).copy(
            textPercent = 130, navigation = AppearanceNavigation.SIDE)
        runBlocking { assertTrue(AppearancePreferences(app).save(profile)) }
        Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val root = activity.window.decorView
            root.measure(View.MeasureSpec.makeMeasureSpec(1024, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(674, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 1024, 674)
            assertEquals(2.6f, activity.resources.configuration.fontScale, 0.02f)
            assertEquals(View.GONE, root.findViewWithTag<NavigationRailView>("lab-main-navigation-rail").visibility)
            val nav = activity.findViewById<BottomNavigationView>(R.id.lab_navigation)
            assertEquals(View.VISIBLE, nav.visibility)
            assertEquals(5, nav.menu.size())
            assertTrue(activity.findViewById<View>(R.id.lab_scroll).height > 0)
        }
    }

    @Test fun optionalDetailToggleIsAuthoritativeAndRequiredRowsRemain() {
        val app = RuntimeEnvironment.getApplication()
        val store = AppearancePreferences(app)
        val classic = AppearanceProfile.builtIn(AppearancePreset.CLASSIC)
        val minimal = AppearanceProfile.builtIn(AppearancePreset.MINIMAL)
        for ((profile, expected) in listOf(classic to true, minimal to false,
            minimal.copy(showOptionalDetails = true) to true, classic.copy(showOptionalDetails = false) to false)) {
            runBlocking { assertTrue(store.save(profile)) }
            Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { controller ->
                val activity = controller.get()
                activity.findViewById<BottomNavigationView>(R.id.lab_navigation).selectedItemId = R.id.lab_data
                val root = activity.window.decorView
                val texts = descendants(root).filterIsInstance<TextView>().map { it.text.toString() }.toList()
                assertEquals(expected, texts.contains(activity.getString(R.string.r2_backup_explanation)))
                assertTrue(texts.contains(activity.getString(R.string.lab_backup_title)))
                assertTrue(texts.contains(activity.getString(R.string.r5_memory_protected)))
                assertTrue(texts.contains(activity.getString(R.string.r8_full_diagnostics)))
                val ui = R2Ui(activity)
                assertEquals(expected, ui.showOptionalDetails)
                assertEquals(if (expected) "extra" else null, ui.optionalText("extra"))
                val required = ui.actionRow(R.drawable.ic_info, "required", "warning") {}
                assertTrue(descendants(required).filterIsInstance<TextView>().any { it.text.toString() == "warning" })
            }
        }
    }

    @Test fun optionalRankingColumnsDoNotHideEvidenceAndSameRunRestoresSelection() {
        val app = RuntimeEnvironment.getApplication()
        val base = AppearanceProfile.builtIn(AppearancePreset.EXPERT)
        val profile = base.copy(workspaces = base.workspaces.mapValues {
            WorkspacePresentation(showP50 = false, showP95 = false)
        })
        runBlocking { assertTrue(AppearancePreferences(app).save(profile)) }
        val flow = ReflectionHelpers.getStaticField<MutableStateFlow<ResearchStatus>>(TestService::class.java, "mutableResearch")
        val previous = flow.value
        val resource = ResearchResource("https://fixture.invalid/", "core")
        val plan = ResearchPlan(false, "", 77, listOf(resource), emptyList(), null, 90, 120, 60,
            "test network", 17L, emptyList(), emptyMap(), "example.org")
        val row = ResearchMeasurement("-s2", null, 1, ResearchPhase.SCREENING, ResearchProfile.quick,
            listOf(ResearchProbe(resource.url, resource.category, 9L, false)), "fixture", 0)
        val report = ResearchReport(java.util.UUID.randomUUID().toString(), System.currentTimeMillis(), plan,
            measurements = listOf(row), outcome = ResearchOutcome.STOPPED)
        try {
            runBlocking { ResearchStore(app).write(report) }
            flow.value = ResearchStatus(report)
            Robolectric.buildActivity(LabResearchActivity::class.java).setup().use { controller ->
                fun root() = controller.get().window.decorView
                awaitUi { root().findViewWithTag<View>("rank-table-header") != null }
                val header = root().findViewWithTag<View>("rank-table-header")
                assertNull(header.findViewWithTag<View>("lab-sort-P50"))
                assertNull(header.findViewWithTag<View>("lab-sort-P95"))
                val labels = descendants(header).filterIsInstance<TextView>().map { it.text.toString() }.toList()
                assertTrue(labels.any { it.contains(controller.get().getString(R.string.r10_table_evidence)) })
                assertTrue(labels.any { it.contains(controller.get().getString(R.string.r10_table_status)) })
                val select = root().findViewWithTag<View>("lab-select-1")
                assertTrue(select.performClick())
                assertTrue(select.isSelected)
                controller.recreate()
                awaitUi { root().findViewWithTag<View>("lab-select-1") != null }
                assertTrue(root().findViewWithTag<View>("lab-select-1").isSelected)
            }
        } finally { flow.value = previous }
    }

    @Test fun focusRestorationRejectsAmbiguousAndHiddenControls() {
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val layout = LinearLayout(activity)
            val first = EditText(activity).apply { tag = "stable-input"; setText("example") }
            layout.addView(first)
            activity.setContentView(layout)
            first.requestFocus()
            first.setSelection(2, 5)
            val state = AppearanceFocus.capture(layout, first)!!
            first.setSelection(0)
            assertTrue(AppearanceFocus.restore(layout, state))
            assertEquals(2, first.selectionStart)
            assertEquals(5, first.selectionEnd)
            val duplicate = EditText(activity).apply { tag = "stable-input" }
            layout.addView(duplicate)
            assertNull(AppearanceFocus.capture(layout, first))
            assertFalse(AppearanceFocus.restore(layout, state))
            layout.removeView(duplicate)
            first.visibility = View.GONE
            assertFalse(AppearanceFocus.restore(layout, state))
        }
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(descendants(view.getChildAt(index)))
    }

    private fun awaitUi(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10)
        }
        assertTrue("Expected UI state", condition())
    }

    @Test fun existingSettingsBackupRoundTripsAppearanceAndOlderBackupUsesClassicDefaults() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = app.getPreferences()
        val store = AppearancePreferences(app)
        val profile = AppearanceProfile.builtIn(AppearancePreset.EXPERT).copy(
            theme = AppearanceTheme.AMOLED, accent = "green", textPercent = 115,
            panelOpacityPercent = 94)
        val named = NamedAppearance("Backup Expert", profile)
        runBlocking {
            assertTrue(store.save(profile))
            assertEquals(AppearancePreferences.SaveResult.SAVED, store.saveNamed(named))
        }
        prefs.edit().putString(RefreshPreference.KEY, "120").putString("dns_ip", "1.1.1.1").commit()
        val util = io.github.romanvht.byedpi.utility.SettingsUtils
        val sections = setOf(io.github.romanvht.byedpi.utility.SettingsUtils.Section.SETTINGS)
        val file = java.io.File(app.cacheDir, "nps-backup.json")
        util.exportSettings(app, file, sections)
        val backup = requireNotNull(util.readSettings(app, file))
        prefs.edit().clear().commit()
        util.importSettings(app, backup, sections) {}
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(profile, store.read())
        assertEquals(listOf(named), store.named())
        assertEquals("120", prefs.getString(RefreshPreference.KEY, null))
        assertEquals("1.1.1.1", prefs.getString("dns_ip", null))
        // Legacy backup has no NPS fields; existing theme remains authoritative.
        file.writeText("""{"app":"io.github.romanvht.byedpi","settings":{"app_theme":"dark","dns_ip":"8.8.8.8"}}""")
        val legacy = requireNotNull(util.readSettings(app, file))
        util.importSettings(app, legacy, sections) {}
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(AppearanceProfile.builtIn(AppearancePreset.CLASSIC).copy(theme = AppearanceTheme.DARK), store.read())
        assertEquals(emptyList<NamedAppearance>(), store.named())
        assertEquals("8.8.8.8", prefs.getString("dns_ip", null))
    }

    @Test fun dashboardReentryReusesRankedViewsAndRejectsPreviousRunEvidence() {
        val app = RuntimeEnvironment.getApplication()
        val profile = AppearanceProfile.builtIn(AppearancePreset.EXPERT).copy(navigation = AppearanceNavigation.BOTTOM)
        runBlocking { assertTrue(AppearancePreferences(app).save(profile)) }
        val flow = ReflectionHelpers.getStaticField<MutableStateFlow<ResearchStatus>>(TestService::class.java, "mutableResearch")
        val previous = flow.value
        val resource = ResearchResource("https://fixture.invalid/", "core")
        val plan = ResearchPlan(false, "", 77, listOf(resource), emptyList(), null, 90, 120, 60,
            "test network", 17L, emptyList(), emptyMap(), "example.org")
        fun report(command: String): ResearchReport {
            val row = ResearchMeasurement(command, null, 1, ResearchPhase.SCREENING, ResearchProfile.quick,
                listOf(ResearchProbe(resource.url, resource.category, 9L, false)), "fixture", 0)
            return ResearchReport(java.util.UUID.randomUUID().toString(), System.currentTimeMillis(), plan,
                measurements = listOf(row), outcome = ResearchOutcome.STOPPED)
        }
        val first = report("-s2")
        val second = report("-s3")
        try {
            runBlocking { ResearchStore(app).write(first) }
            flow.value = ResearchStatus(first)
            Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { controller ->
                val activity = controller.get()
                val root = activity.window.decorView
                val nav = activity.findViewById<BottomNavigationView>(R.id.lab_navigation)
                nav.selectedItemId = R.id.lab_tools
                assertNotNull(root.findViewWithTag<View>("lab-dashboard-leaderboard"))
                awaitUi { root.findViewWithTag<View>("lab-dashboard-rank-1") != null }
                val original = root.findViewWithTag<View>("lab-dashboard-rank-1")
                nav.selectedItemId = R.id.lab_home
                assertNull(root.findViewWithTag<View>("lab-dashboard-rank-1"))
                nav.selectedItemId = R.id.lab_tools
                assertSame(original, root.findViewWithTag<View>("lab-dashboard-rank-1"))
                // Change only live counters; same evidence must not rebuild rows.
                flow.value = ResearchStatus(first, liveProgress =
                    ResearchLiveProgress(0, 0, 0, 0, 0, 12L))
                shadowOf(Looper.getMainLooper()).idle()
                assertSame(original, root.findViewWithTag<View>("lab-dashboard-rank-1"))
                nav.selectedItemId = R.id.lab_home
                flow.value = ResearchStatus(second)
                shadowOf(Looper.getMainLooper()).idle()
                nav.selectedItemId = R.id.lab_tools
                // The background projection may already be finished. Either
                // a loading placeholder or the NEW report is acceptable, never the old row.
                root.findViewWithTag<View>("lab-dashboard-rank-1")?.let { immediate ->
                    assertNotSame(original, immediate)
                    assertTrue(descendants(immediate).filterIsInstance<TextView>().any { it.text.toString() == "-s3" })
                }
                awaitUi { root.findViewWithTag<View>("lab-dashboard-rank-1") != null }
                val replacement = root.findViewWithTag<View>("lab-dashboard-rank-1")
                assertNotSame(original, replacement)
                assertTrue(descendants(replacement).filterIsInstance<TextView>().any { it.text.toString() == "-s3" })
            }
        } finally { flow.value = previous }
    }
}
