package io.github.romanvht.byedpi

import android.app.Notification
import android.app.NotificationManager
import io.github.romanvht.byedpi.services.ResearchNotice
import io.github.romanvht.byedpi.services.TestService
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.LooperMode

/** Exercise only posting. No service creation callback, start command, runner, or live state. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [AndroidUiSnapshotTest.SnapshotEnvironment::class,
    NoticeIsolationTest.Notifications::class])
@LooperMode(LooperMode.Mode.PAUSED)
class NoticeIsolationTest {
    @Implements(NotificationManager::class)
    class Notifications {
        companion object {
            var fail = false
            var attempts = 0
            var delivered = 0
        }
        @Implementation
        fun notify(tag: String?, id: Int, notification: Notification) {
            attempts++
            if (fail) throw SecurityException("fixture")
            delivered++
        }
    }

    @Test fun rejectedNotificationDoesNotPreventNextUpdate() = checkBoundary(true)
    @Test fun failedNotificationConstructionDoesNotPreventNextUpdate() = checkBoundary(false)

    private fun checkBoundary(reject: Boolean) {
        val service = Robolectric.buildService(TestService::class.java).get()
        val post = TestService::class.java.getDeclaredMethod("postResearchNotice",
            ResearchNotice::class.java).apply { isAccessible = true }
        val card = ResearchNotice(false, R.string.diagnostics, null, true, canOpen = false)
        Notifications.attempts = 0
        Notifications.delivered = 0
        Notifications.fail = reject
        try {
            post.invoke(service, if (reject) card else card.copy(label = 0))
            assertEquals(if (reject) 1 else 0, Notifications.attempts)
            assertEquals(0, Notifications.delivered)
        } finally {
            Notifications.fail = false
        }
        post.invoke(service, card.copy(ongoing = false))
        assertEquals(1, Notifications.delivered)
    }
}
