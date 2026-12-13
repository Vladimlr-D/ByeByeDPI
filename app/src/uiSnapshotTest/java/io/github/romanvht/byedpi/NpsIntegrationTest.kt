package io.github.romanvht.byedpi

import android.content.Intent
import android.graphics.Color
import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.widget.Button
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
}
