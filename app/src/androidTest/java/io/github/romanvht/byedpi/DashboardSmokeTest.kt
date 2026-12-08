package io.github.romanvht.byedpi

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
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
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
