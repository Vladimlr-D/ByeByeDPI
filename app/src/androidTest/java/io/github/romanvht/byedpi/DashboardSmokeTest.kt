package io.github.romanvht.byedpi

import android.content.res.Configuration
import android.graphics.Rect
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.romanvht.byedpi.activities.DnsBenchmarkFragment
import io.github.romanvht.byedpi.activities.LabDashboardActivity
import io.github.romanvht.byedpi.services.TestService
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DashboardSmokeTest {
    @Test
    fun enteringStrategyCreationAndReturningDoesNotStartResearch() {
        assumeFalse(TestService.isRunning)
        ActivityScenario.launch(LabDashboardActivity::class.java).use {
            onView(withId(R.id.lab_tools)).perform(click())
            repeat(2) {
                onView(withText(R.string.ne_create)).perform(click())
                onView(withId(R.id.toolbar)).check(matches(isDisplayed()))
                assertFalse(TestService.isRunning)
                pressBack()
                onView(withId(R.id.lab_navigation)).check(matches(isDisplayed()))
            }
        }
    }

    @Test
    fun dnsTabEmbedsBenchmarkAndKeepsNavigationAvailable() {
        ActivityScenario.launch(LabDashboardActivity::class.java).use { scenario ->
            onView(withId(R.id.ne_dns_tab)).perform(click())
            scenario.onActivity { activity ->
                assertTrue(activity.supportFragmentManager.fragments.any { it is DnsBenchmarkFragment && it.isAdded })
            }
            onView(withId(R.id.lab_navigation)).check(matches(isDisplayed()))
        }
    }

    @Test
    fun dnsBenchmarkSettingsFitThePhysicalTabletLandscapeWorkspace() {
        ActivityScenario.launch(LabDashboardActivity::class.java).use { scenario ->
            onView(withId(R.id.ne_dns_tab)).perform(click())
            scenario.onActivity { activity ->
                val config = activity.resources.configuration
                assumeTrue("Requires landscape tablet at normal system font scale", config.smallestScreenWidthDp >= 600 &&
                    config.orientation == Configuration.ORIENTATION_LANDSCAPE && config.fontScale in 0.95f..1.05f)
                val root = activity.window.decorView
                val toolbar = activity.findViewById<View>(R.id.toolbar)
                val workspace = root.findViewWithTag<View>("dns-workspace")
                val parameterPane = root.findViewWithTag<View>("dns-parameters")
                val results = root.findViewWithTag<View>("dns-results")
                val queries = root.findViewWithTag<View>("dns-query-settings")
                val providers = root.findViewWithTag<View>("dns-provider-list")
                val toolbarBounds = Rect().apply { assertTrue(toolbar.getGlobalVisibleRect(this)) }
                val workspaceBounds = Rect().apply { assertTrue(workspace.getGlobalVisibleRect(this)) }
                val queryBounds = Rect().apply { assertTrue(queries.getGlobalVisibleRect(this)) }
                assertEquals(toolbarBounds.bottom, workspaceBounds.top)
                assertEquals(parameterPane.y, results.y, 0f)
                assertTrue(kotlin.math.abs(parameterPane.width * 100 - workspace.width * 31) <= 100)
                assertEquals("Query controls clipped at the bottom of the physical workspace", queries.height, queryBounds.height())
                assertTrue("Long provider list should scroll inside the settings workspace", providers.canScrollVertically(1))
            }
        }
    }

    @Test
    fun toolsBelongToTheirTabAndHomeHasRouting() {
        ActivityScenario.launch(LabDashboardActivity::class.java).use { scenario ->
            onView(withId(R.id.lab_data)).perform(click())
            onView(withText(R.string.lab_backup_title)).check(matches(isDisplayed()))
            onView(withId(R.id.lab_home)).perform(click())
            scenario.onActivity { activity ->
                val found = arrayListOf<View>()
                activity.window.decorView.findViewsWithText(found, activity.getString(R.string.r2_routing), View.FIND_VIEWS_WITH_TEXT)
                assertTrue(found.any(View::isShown))
            }
        }
    }
}
