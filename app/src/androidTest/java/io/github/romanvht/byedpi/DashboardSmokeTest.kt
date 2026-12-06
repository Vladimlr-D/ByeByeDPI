package io.github.romanvht.byedpi

import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.romanvht.byedpi.activities.LabDashboardActivity
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DashboardSmokeTest {
    @Test
    fun opensDnsFromLabAndShowsNetworkScope() {
        ActivityScenario.launch(LabDashboardActivity::class.java).use {
            onView(withId(R.id.ne_dns_tab)).perform(click())
            onView(withText(R.string.lab_dns_start)).perform(scrollTo(), click())
            onView(withText(R.string.lab_dns_method)).check(matches(isDisplayed()))
        }
    }

    @Test
    fun opensBackupAndAppSelectionSections() {
        ActivityScenario.launch(LabDashboardActivity::class.java).use {
            onView(withId(R.id.lab_data)).perform(click())
            onView(withText(R.string.lab_backup_title)).check(matches(isDisplayed()))
            onView(withId(R.id.lab_home)).perform(click())
            onView(withText(R.string.lab_select_apps)).perform(scrollTo()).check(matches(isDisplayed()))
        }
    }
}
