package io.github.romanvht.byedpi

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Environment
import android.os.Looper
import android.view.View.MeasureSpec
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.appbar.MaterialToolbar
import io.github.romanvht.byedpi.activities.AdaptiveMemoryActivity
import io.github.romanvht.byedpi.activities.ConnectionAnalyticsActivity
import io.github.romanvht.byedpi.activities.ConnectionControlsActivity
import io.github.romanvht.byedpi.activities.DataManagerActivity
import io.github.romanvht.byedpi.activities.TestActivity
import io.github.romanvht.byedpi.activities.TestSettingsActivity
import io.github.romanvht.byedpi.activities.ToolsDetailsActivity
import io.github.romanvht.byedpi.activities.GuideActivity
import io.github.romanvht.byedpi.activities.LabDashboardActivity
import io.github.romanvht.byedpi.activities.LabResearchActivity
import io.github.romanvht.byedpi.activities.NetworkDiagnosticsActivity
import io.github.romanvht.byedpi.activities.SettingsActivity
import io.github.romanvht.byedpi.activities.StrategyLibraryActivity
import io.github.romanvht.byedpi.utility.getPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowEnvironment
import java.io.File

/**
 * Captures real Android application views under Robolectric's Skia renderer.
 * Results represent an offline launch without measurement fixtures.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [AndroidUiSnapshotTest.SnapshotEnvironment::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class AndroidUiSnapshotTest {
    @Test
    @Config(qualifiers = "ru-w360dp-h800dp-port-mdpi")
    fun phonePortrait() = capture("phone-portrait", 360, 800)

    @Test
    @Config(qualifiers = "ru-w800dp-h360dp-land-mdpi")
    fun phoneLandscape() = capture("phone-landscape", 800, 360)

    @Test
    @Config(qualifiers = "ru-w700dp-h1040dp-port-mdpi")
    fun tabletPortrait() = capture("tablet-portrait", 700, 1040)

    @Test
    @Config(qualifiers = "ru-w1280dp-h840dp-land-mdpi")
    fun tabletLandscape() = capture("tablet-landscape", 1280, 840)

    @Test
    @Config(qualifiers = "ru-w1024dp-h674dp-land-notnight-mdpi")
    fun dnsWorkspaceUsesTheAreaUnderToolbarAndKeepsQuerySettingsVisible() {
        val application = RuntimeEnvironment.getApplication()
        application.getPreferences().edit().putString("app_theme", "light").putString("language", "ru").commit()
        Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val nav = activity.findViewById<BottomNavigationView>(R.id.lab_navigation)
            nav.selectedItemId = R.id.ne_dns_tab
            captureView(activity, "huawei-proxy-light-dns", 1024, 674)
            verifyDnsSplit(activity)
            val root = activity.window.decorView
            val toolbar = activity.findViewById<MaterialToolbar>(R.id.toolbar)
            val workspace = root.findViewWithTag<android.view.View>("dns-workspace")
            assertEquals(absoluteBottom(toolbar), absoluteTop(workspace))
            val parameters = root.findViewWithTag<android.view.View>("dns-parameters")
            val queries = root.findViewWithTag<android.view.View>("dns-query-settings")
            val providerList = root.findViewWithTag<androidx.core.widget.NestedScrollView>("dns-provider-list")
            assertTrue("Query settings bottom ${absoluteBottom(queries)}, pane bottom ${absoluteBottom(parameters)}",
                absoluteBottom(queries) <= absoluteBottom(parameters))
            val filters = root.findViewWithTag<android.view.View>("dns-filter-panel")
            assertEquals(android.view.View.VISIBLE, filters.visibility)
            assertNull(root.findViewWithTag<android.view.View>("dns-filters-toggle"))
            assertTrue(absoluteBottom(filters) <= absoluteTop(providerList))
            val preset = root.findViewWithTag<android.view.View>("dns-preset-1")
            assertTrue("Desktop-like preset height: ${preset.height}", preset.height in 20..36)
            val repeat = root.findViewWithTag<android.view.View>("dns-field-${R.string.r2_dns_repeats}")
            assertTrue("Compact query input: ${repeat.height}", repeat.height in 24..32)
            assertTrue("Resolver viewport: ${providerList.height}", providerList.height >= 90)
            assertTrue(absoluteBottom(queries) <= absoluteBottom(parameters))
            val volume = root.findViewWithTag<android.view.View>("dns-query-volume")
            assertTrue("Query volume bottom ${absoluteBottom(volume)}, pane bottom ${absoluteBottom(parameters)}",
                absoluteBottom(volume) <= absoluteBottom(parameters))
            val all = root.findViewWithTag<android.view.View>("dns-preset-2")
            assertTrue(all.performClick())
            captureView(activity, "huawei-proxy-light-dns-all-providers", 1024, 674)
            assertTrue(providerList.canScrollVertically(1))
            assertTrue(absoluteBottom(queries) <= absoluteBottom(parameters))
            assertTrue(toolbar.menu.performIdentifierAction(R.id.dns_workspace_parameters, 0))
            captureView(activity, "huawei-proxy-light-dns-results", 1024, 674)
            assertEquals(android.view.View.GONE, parameters.visibility)
            assertEquals(workspace.width, root.findViewWithTag<android.view.View>("dns-results").width)
            assertTrue(toolbar.menu.performIdentifierAction(R.id.dns_workspace_parameters, 0))
            captureView(activity, "huawei-proxy-light-dns-restored", 1024, 674)
            verifyDnsSplit(activity)
        }
    }

    @Test
    @Config(qualifiers = "en-w360dp-h800dp-port-mdpi")
    fun dnsWorkspaceRestoresUnsubmittedQueryParameters() {
        val application = RuntimeEnvironment.getApplication()
        application.getPreferences().edit().putString("app_theme", "dark").putString("language", "en").commit()
        Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            activity.findViewById<BottomNavigationView>(R.id.lab_navigation).selectedItemId = R.id.ne_dns_tab
            val toolbar = activity.findViewById<MaterialToolbar>(R.id.toolbar)
            assertTrue(toolbar.menu.performIdentifierAction(R.id.dns_workspace_parameters, 0))
            captureView(activity, "phone-en-dark-dns-parameters", 360, 800)
            val field = "dns-field-${R.string.r2_dns_repeats}"
            activity.window.decorView.findViewWithTag<android.widget.EditText>(field).setText("27")
            controller.recreate()
            val restored = controller.get()
            captureView(restored, "phone-en-dark-dns-draft-restored", 360, 800)
            val input = restored.window.decorView.findViewWithTag<android.widget.EditText>(field)
            assertTrue(input.isShown)
            assertEquals("27", input.text.toString())
        }
    }

    @Test
    @Config(qualifiers = "ru-w1024dp-h500dp-land-mdpi")
    fun largeSystemTextUsesScrollableDnsWorkspaceInsteadOfClippingControls() {
        RuntimeEnvironment.setFontScale(1.65f)
        val application = RuntimeEnvironment.getApplication()
        application.getPreferences().edit().putString("app_theme", "light").putString("language", "ru").commit()
        Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            activity.findViewById<BottomNavigationView>(R.id.lab_navigation).selectedItemId = R.id.ne_dns_tab
            val toolbar = activity.findViewById<MaterialToolbar>(R.id.toolbar)
            assertTrue(toolbar.menu.performIdentifierAction(R.id.dns_workspace_parameters, 0))
            captureView(activity, "landscape-large-font-dns", 1024, 500)
            val root = activity.window.decorView
            val workspace = root.findViewWithTag<android.widget.LinearLayout>("dns-workspace")
            assertEquals(android.widget.LinearLayout.VERTICAL, workspace.orientation)
            val results = root.findViewWithTag<androidx.core.widget.NestedScrollView>("dns-results")
            assertTrue(results.canScrollVertically(1))
            val field = root.findViewWithTag<android.widget.EditText>("dns-field-${R.string.r2_dns_repeats}")
            assertTrue(field.width >= 48 && field.height >= 48)
        }
    }

    @Test
    @Config(qualifiers = "ru-w800dp-h920dp-port-night-mdpi")
    fun benchmarkInSystemThemeWithAnActualFixtureResult() {
        val application = RuntimeEnvironment.getApplication()
        application.getPreferences().edit().putString("app_theme", "system").putString("language", "ru").commit()
        val type = io.github.romanvht.byedpi.activities.AppBenchmarkActivity::class.java
        Robolectric.buildActivity(type).setup().use { controller ->
            val activity = controller.get()
            val benchmark = io.github.romanvht.byedpi.benchmark.BenchmarkApp.get(application)
            benchmark.useBuiltIn("quick")
            awaitBenchmark { benchmark.state.value.imported != null }
            captureView(activity, "tablet-system-app-benchmark-preview", 800, 920)
            val workspace = activity.window.decorView.findViewWithTag<android.widget.LinearLayout>("benchmark-workspace")
            assertEquals(android.widget.LinearLayout.HORIZONTAL, workspace.orientation)
            assertTrue(kotlin.math.abs(workspace.getChildAt(0).width * 100 - workspace.width * 39) <= 100)
            benchmark.start(foreground = false)
            awaitBenchmark { benchmark.state.value.current?.terminal == true && !benchmark.state.value.running }
            assertEquals(3, benchmark.state.value.current?.counts()?.get("PASS"))
            captureView(activity, "tablet-system-app-benchmark-fixture-report", 800, 920)
            assertTrue(hasText(activity.window.decorView,
                activity.getString(R.string.r10_benchmark_level, "${activity.getString(R.string.r10_benchmark_fixture_label)} (FIXTURE)")))
        }
    }

    @Test
    @Config(qualifiers = "ru-w1024dp-h674dp-land-night-mdpi")
    fun laboratoryHuaweiLandscape() = captureLaboratoryWorkspace("huawei", 1024, 674, "dark", true)

    @Test
    @Config(sdk = [31], qualifiers = "ru-w1024dp-h674dp-land-notnight-mdpi")
    fun laboratoryHuaweiApi31Light() = captureLaboratoryWorkspace("huawei-api31-light", 1024, 674, "light", true)

    @Test
    @Config(sdk = [31], qualifiers = "ru-w674dp-h1024dp-port-night-mdpi")
    fun laboratoryHuaweiApi31Portrait() = captureLaboratoryWorkspace("huawei-api31-portrait", 674, 1024, "dark", false)

    @Test
    @Config(qualifiers = "ru-w1280dp-h840dp-land-night-mdpi")
    fun laboratoryWideLandscape() = captureLaboratoryWorkspace("wide", 1280, 840, "dark", true)

    @Test
    @Config(qualifiers = "ru-w360dp-h800dp-port-notnight-mdpi")
    fun laboratoryPhonePortrait() = captureLaboratoryWorkspace("phone", 360, 800, "light", false)

    @Test
    @Config(qualifiers = "en-w1024dp-h500dp-land-notnight-mdpi")
    fun laboratoryLargeText() {
        RuntimeEnvironment.setFontScale(1.65f)
        captureLaboratoryWorkspace("large-font", 1024, 500, "light", false)
    }

    private fun captureLaboratoryWorkspace(name: String, width: Int, height: Int, theme: String, columns: Boolean) {
        val app = RuntimeEnvironment.getApplication()
        app.getPreferences().edit().putString("app_theme", theme)
            .putString("language", if (name == "large-font") "en" else "ru").commit()
        val flow = org.robolectric.util.ReflectionHelpers.getStaticField<kotlinx.coroutines.flow.MutableStateFlow<io.github.romanvht.byedpi.lab.ResearchStatus>>(
            io.github.romanvht.byedpi.services.TestService::class.java, "mutableResearch")
        val previous = flow.value
        val resources = (1..29).map { io.github.romanvht.byedpi.lab.ResearchResource("https://fixture.invalid/$it", "core") }
        val profile = io.github.romanvht.byedpi.lab.ResearchProfile.balanced
        val plan = io.github.romanvht.byedpi.lab.ResearchPlan(false, "", 77, resources, listOf("Fixture · 29"),
            profile, 90, 600, 0, "Fixture Wi-Fi", 17L, emptyList(), emptyMap(), "example.org",
            stopRules = io.github.romanvht.byedpi.lab.ResearchStopRules(null, null))
        val measurements = (1..10).map { rank ->
            io.github.romanvht.byedpi.lab.ResearchMeasurement("-s${rank}+s", null, 1,
                io.github.romanvht.byedpi.lab.ResearchPhase.SCREENING, profile,
                resources.flatMapIndexed { index, resource ->
                    List(profile.repeats) { repeat ->
                        io.github.romanvht.byedpi.lab.ResearchProbe(resource.url, resource.category,
                            (180 + rank * 7 + repeat * 13 + index).toLong(), index < 30 - rank)
                    }
                }, "fixture", 0, expectedResources = resources, scoringVersion = 5)
        }
        val report = io.github.romanvht.byedpi.lab.ResearchReport(java.util.UUID.randomUUID().toString(),
            System.currentTimeMillis(), plan, measurements = measurements,
            outcome = io.github.romanvht.byedpi.lab.ResearchOutcome.STOPPED)
        try {
            kotlinx.coroutines.runBlocking { io.github.romanvht.byedpi.lab.ResearchStore(app).write(report) }
            flow.value = io.github.romanvht.byedpi.lab.ResearchStatus(report = report)
            val intent = Intent(app, LabResearchActivity::class.java).putExtra(LabResearchActivity.EXTRA_TOP, false)
            Robolectric.buildActivity(LabResearchActivity::class.java, intent).setup().use { controller ->
                val activity = controller.get()
                fun view(tag: String) = checkNotNull(activity.window.decorView.findViewWithTag<android.view.View>(tag))
                captureView(activity, "1852-$name-simple", width, height)
                assertTrue(view("lab-research-form").isShown)
                assertTrue(view("lab-expert-toggle").performClick())
                captureView(activity, "1852-$name-expert", width, height)
                assertTrue(view("lab-expert-settings").isShown)
                assertEquals(columns, activity.window.decorView.findViewWithTag<android.view.View>("lab-settings-columns") != null)
                assertTrue(view("lab-start").height >= 48)
                if (name == "huawei" || name == "huawei-api31-light" || name == "wide") {
                    assertTrue("Start visible in the landscape expert workspace", absoluteBottom(view("lab-start")) <= height)
                }
                assertEquals(name == "wide", activity.window.decorView.findViewWithTag<android.view.View>("lab-workspace-rail") != null)
                if (name == "wide") {
                    val rail = view("lab-workspace-rail") as android.view.ViewGroup
                    val text = (0 until rail.childCount).map(rail::getChildAt).filterIsInstance<android.widget.TextView>()
                    assertTrue(text.none { it.text == activity.getText(R.string.r10_workspace_overview) ||
                        it.text == activity.getText(R.string.title_settings) })
                }
                assertTrue(view("lab-workspace-top").performClick())
                awaitBenchmark { activity.window.decorView.findViewWithTag<android.view.View>("lab-results-row-1")?.isShown == true }
                captureView(activity, "r11-$name-results-simple", width, height)
                assertTrue(view("lab-results-expert").performClick())
                captureView(activity, "r11-$name-results-expert", width, height)
                assertTrue(view("lab-results-pane").isShown)
                assertTrue(view("lab-results-simple").height >= 48)
                val section = view("lab-ranking-section") as android.widget.LinearLayout
                assertTrue(section.indexOfChild(view("lab-results-pane")) <
                    section.indexOfChild(view("lab-results-run-summary")))
                assertEquals(view("lab-results-simple").top, view("lab-results-expert").top)
                if (name == "wide" || name == "huawei" || name == "huawei-api31-light") {
                    val copy = view("lab-results-copy")
                    val recheck = view("lab-results-recheck")
                    assertTrue(copy.isShown && recheck.isShown)
                    assertTrue(copy.height >= 48 && recheck.height >= 48)
                    assertEquals("Wrapped recheck label must not lower the button", copy.top, recheck.top)
                    assertEquals("Action buttons share the same lower edge", copy.bottom, recheck.bottom)
                }
                if (name == "large-font") {
                    assertTrue("Both results mode selectors are reachable in the first viewport",
                        absoluteBottom(view("lab-results-expert")) <= height)
                }
                assertTrue(view("lab-results-full-table").performClick())
                captureView(activity, "r11-$name-results-full-table", width, height)
                assertTrue(view("lab-ranking-section").isShown)
                val viewport = view("lab-table-viewport") as android.widget.HorizontalScrollView
                val header = view("rank-table-header") as android.widget.LinearLayout
                val table = view("lab-analytical-table") as android.widget.LinearLayout
                val rows = (0 until table.childCount).map(table::getChildAt)
                    .filter { it.findViewWithTag<android.view.View>("lab-rank-toggle") != null }
                assertEquals(10, rows.size)
                for (row in rows) {
                    val cells = row.findViewWithTag<android.widget.LinearLayout>("lab-rank-toggle")
                    assertEquals(header.childCount, cells.childCount)
                    for (i in 0 until header.childCount) assertEquals(header.getChildAt(i).width, cells.getChildAt(i).width)
                }
                if (name == "phone" || name == "large-font" || name == "huawei-api31-portrait") {
                    assertTrue(viewport.canScrollHorizontally(1))
                }
                if (name == "huawei" || name == "huawei-api31-light") {
                    assertTrue("Full landscape table fits the medium tablet viewport",
                        header.width <= viewport.width)
                    assertTrue(!viewport.canScrollHorizontally(1))
                    assertTrue("The full-metrics table is still available",
                        view("lab-table-viewport").isShown)
                }
                assertTrue(view("lab-sort-P50").performClick())
                assertTrue(view("lab-select-1").performClick())
                assertTrue(view("lab-select-2").performClick())
                assertTrue(view("lab-ranking-filter-1").performClick())
                assertTrue(view("lab-ranking-filter-0").performClick())
                assertTrue(view("lab-workspace-research").performClick())
                assertTrue(view("lab-expert-settings").isShown)
                assertTrue(view("lab-simple-toggle").performClick())
                assertTrue(!view("lab-expert-settings").isShown)
            }
            if (name == "huawei") Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { controller ->
                val activity = controller.get()
                activity.findViewById<BottomNavigationView>(R.id.lab_navigation).selectedItemId = R.id.lab_tools
                awaitBenchmark { activity.window.decorView.findViewWithTag<android.view.View>("lab-dashboard-rank-10") != null }
                captureView(activity, "1853-huawei-inline-top", width, height)
                assertTrue(activity.window.decorView.findViewWithTag<android.view.View>("lab-dashboard-top10").isShown)
                assertTrue(activity.window.decorView.findViewWithTag<android.view.View>("lab-dashboard-rank-1").isShown)
                assertTrue(activity.window.decorView.findViewWithTag<android.view.View>("lab-dashboard-rank-10").isShown)
            }
        } finally {
            flow.value = previous
            kotlinx.coroutines.runBlocking { io.github.romanvht.byedpi.lab.ResearchStore(app).delete(report) }
            RuntimeEnvironment.setFontScale(1f)
        }
    }

    private fun awaitBenchmark(predicate: () -> Boolean) {
        val deadline = System.nanoTime() + 8_000_000_000L
        while (!predicate() && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(8)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(predicate())
    }

    private fun hasText(view: android.view.View, expected: String): Boolean {
        if (view is android.widget.TextView && view.text.toString() == expected) return true
        return view is android.view.ViewGroup && (0 until view.childCount).any { hasText(view.getChildAt(it), expected) }
    }

    private fun capture(device: String, width: Int, height: Int) {
        val application = RuntimeEnvironment.getApplication()
        for (theme in listOf("light", "dark")) {
            application.getPreferences().edit()
                .putString("app_theme", theme)
                .putString("language", "ru")
                .commit()

            Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { controller ->
                val activity = controller.get()
                val nav = activity.findViewById<BottomNavigationView>(R.id.lab_navigation)
                for ((key, id, title) in tabs) {
                    nav.selectedItemId = id
                    activity.supportFragmentManager.executePendingTransactions()
                    assertEquals(activity.getText(title), activity.findViewById<MaterialToolbar>(R.id.toolbar).title)
                    captureView(activity, "$device-$theme-$key", width, height)
                    if (key == "tools") verifyToolRows(activity)
                    if (key == "dns" && width >= 800) verifyDnsSplit(activity)
                }
            }

            Robolectric.buildActivity(SettingsActivity::class.java).setup().use { controller ->
                val activity = controller.get()
                activity.supportFragmentManager.executePendingTransactions()
                captureView(activity, "$device-$theme-settings", width, height)
            }

            val screens = mapOf(
                "research" to Intent(application, LabResearchActivity::class.java),
                "improve" to Intent(application, LabResearchActivity::class.java).putExtra("improve", true),
                "guide" to GuideActivity.intent(application),
                "guidearticle" to GuideActivity.intent(application, "stability"),
                "test" to Intent(application, TestActivity::class.java),
                "domains" to Intent(application, TestSettingsActivity::class.java).putExtra("open_fragment", "domain_lists"),
                "analytics" to Intent(application, ConnectionAnalyticsActivity::class.java),
                "memory" to Intent(application, AdaptiveMemoryActivity::class.java),
                "app-benchmark" to Intent(application, io.github.romanvht.byedpi.activities.AppBenchmarkActivity::class.java),
                "diagnostic-sessions" to Intent(application, io.github.romanvht.byedpi.activities.DiagnosticSessionsActivity::class.java),
                "data" to Intent(application, DataManagerActivity::class.java),
                "vpn" to Intent(application, ConnectionControlsActivity::class.java),
                "diagnostics" to Intent(application, ToolsDetailsActivity::class.java),
                "licenses" to Intent(application, ToolsDetailsActivity::class.java).putExtra("licenses", true),
                "library" to StrategyLibraryActivity.searchIntent(application),
                "latency" to Intent(application, NetworkDiagnosticsActivity::class.java),
                "routing" to Intent(application, SettingsActivity::class.java).putExtra("open_fragment", "routing"),
            )
            for ((key, intent) in screens) {
                val type = Class.forName(checkNotNull(intent.component).className).asSubclass(Activity::class.java)
                Robolectric.buildActivity(type, intent).setup().use { controller ->
                    val activity = controller.get()
                    if (activity is GuideActivity) {
                        val content = activity.findViewById<android.widget.LinearLayout>(R.id.lab_content)
                        for (attempt in 0 until 150) {
                            shadowOf(Looper.getMainLooper()).idle()
                            if (content.childCount > 0) break
                            Thread.sleep(10)
                        }
                        assertTrue("Offline guide content didn't render", content.childCount > 0)
                    }
                    if (key == "diagnostic-sessions") awaitBenchmark {
                        hasText(activity.window.decorView, activity.getString(R.string.r7_diagnostic_current))
                    }
                    captureView(activity, "$device-$theme-$key", width, height)
                }
            }
        }
    }

    @Implements(Environment::class)
    class SnapshotEnvironment : ShadowEnvironment() {
        companion object {
            // Host snapshots have no Android-managed public storage volume or granted access.
            @JvmStatic
            @Implementation(minSdk = 30)
            fun isExternalStorageManager() = false
        }
    }

    private fun verifyToolRows(activity: Activity) {
        val content = activity.findViewById<android.widget.LinearLayout>(R.id.lab_content)
        val rows = listOf(
            R.string.lab_backup_title to R.string.r3_data_title,
            R.string.r6_benchmark to R.string.ne_latency,
            R.string.r5_memory to R.string.r4_guide,
        )
        for ((index, titles) in rows.withIndex()) {
            val row = content.getChildAt(index) as android.widget.LinearLayout
            assertEquals(2, row.childCount)
            val left = row.getChildAt(0)
            val right = row.getChildAt(1)
            assertTrue(hasText(left, activity.getString(titles.first)))
            assertTrue(hasText(right, activity.getString(titles.second)))
            assertTrue(left.height > 0)
            assertEquals(left.height, right.height)
            assertTrue(kotlin.math.abs(left.width - right.width) <= 1)
        }
        assertFalse(hasText(content, activity.getString(R.string.lab_vpn)))
        assertFalse(hasText(content, activity.getString(R.string.r4_diagnostic_summary)))
        assertFalse(hasText(content, activity.getString(R.string.r4_diagnostic_journal)))
        assertFalse(hasText(content, activity.getString(R.string.r9_reliability_center)))
        assertTrue(hasText(content, activity.getString(R.string.r7_diagnostic_sessions)))
        assertFalse(hasText(content, "Локальная проверка"))
        val wideCards = listOf(activity.getString(R.string.r4_diagnostic_reports),
            activity.getString(R.string.ne_source), activity.getString(R.string.close_app))
        for ((index, title) in wideCards.withIndex()) {
            val card = content.getChildAt(rows.size + index)
            assertTrue(hasText(card, title))
            assertEquals(content.getChildAt(0).width, card.width)
        }
    }

    private fun verifyDnsSplit(activity: Activity) {
        val parameters = checkNotNull(activity.window.decorView.findViewWithTag<android.view.View>("dns-parameters"))
        val workspace = parameters.parent as android.widget.LinearLayout
        assertEquals(android.widget.LinearLayout.HORIZONTAL, workspace.orientation)
        assertTrue(kotlin.math.abs(parameters.width * 100 - workspace.width * 31) <= 100)
    }

    private fun absoluteTop(view: android.view.View): Int = IntArray(2).also(view::getLocationInWindow)[1]

    private fun absoluteBottom(view: android.view.View): Int = absoluteTop(view) + view.height

    private fun captureView(activity: Activity, name: String, width: Int, height: Int) {
        shadowOf(Looper.getMainLooper()).idle()
        val content = activity.window.decorView
        repeat(4) {
            content.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
            )
            content.layout(0, 0, width, height)
        }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            content.draw(Canvas(bitmap))
            val output = File(checkNotNull(System.getProperty("netevolve.snapshot.dir")))
            output.mkdirs()
            File(output, "$name.png").outputStream().use { stream ->
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
            }
        } finally {
            bitmap.recycle()
        }
    }

    private companion object {
        val tabs = listOf(
            Triple("home", R.id.lab_home, R.string.app_name),
            Triple("lab", R.id.lab_tools, R.string.lab_tools),
            Triple("dns", R.id.ne_dns_tab, R.string.lab_dns),
            Triple("allowlist", R.id.ne_allowlist_tab, R.string.ne_allowlist),
            Triple("tools", R.id.lab_data, R.string.ne_tools),
        )
    }
}
