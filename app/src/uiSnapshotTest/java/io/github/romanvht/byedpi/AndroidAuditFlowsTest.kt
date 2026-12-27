package io.github.romanvht.byedpi

import android.app.Notification
import io.github.romanvht.byedpi.services.ResearchNotice
import androidx.core.app.NotificationCompat
import io.github.romanvht.byedpi.services.DisplayedHttpRating
import io.github.romanvht.byedpi.lab.ADAPTIVE_SCORING_VERSION
import io.github.romanvht.byedpi.lab.ResearchPresentationCache
import io.github.romanvht.byedpi.lab.localizedResearchPercent
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import io.github.romanvht.byedpi.activities.TestActivity
import io.github.romanvht.byedpi.activities.DiagnosticSessionsActivity
import io.github.romanvht.byedpi.lab.ResearchProfile
import io.github.romanvht.byedpi.lab.KnowledgeImportMode
import io.github.romanvht.byedpi.lab.KnowledgeIdentityConflict
import io.github.romanvht.byedpi.utility.getPreferences
import androidx.appcompat.app.AlertDialog
import com.google.android.material.bottomnavigation.BottomNavigationView
import io.github.romanvht.byedpi.activities.LabDashboardActivity
import io.github.romanvht.byedpi.activities.LabResearchActivity
import io.github.romanvht.byedpi.data.AppStatus
import io.github.romanvht.byedpi.services.appStatus
import io.github.romanvht.byedpi.utility.HistoryUtils
import io.github.romanvht.byedpi.activities.SettingsActivity
import io.github.romanvht.byedpi.lab.ResearchOutcome
import io.github.romanvht.byedpi.lab.ResearchMeasurement
import io.github.romanvht.byedpi.lab.ResearchPhase
import io.github.romanvht.byedpi.lab.ResearchPlan
import io.github.romanvht.byedpi.lab.ResearchProbe
import io.github.romanvht.byedpi.lab.ResearchResource
import io.github.romanvht.byedpi.lab.ResearchPreferences
import io.github.romanvht.byedpi.lab.ResearchReport
import io.github.romanvht.byedpi.lab.ResearchStore
import io.github.romanvht.byedpi.lab.ResearchStatus
import io.github.romanvht.byedpi.lab.ResearchPathStage
import io.github.romanvht.byedpi.lab.ResearchTransportIssue
import io.github.romanvht.byedpi.lab.researchResources
import io.github.romanvht.byedpi.ui.mergeStrategyDraft
import io.github.romanvht.byedpi.services.TestService
import io.github.romanvht.byedpi.data.START_ACTION
import io.github.romanvht.byedpi.diagnostics.DiagnosticRuntime
import io.github.romanvht.byedpi.diagnostics.RecoveryMode
import com.google.gson.Gson
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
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
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [AndroidUiSnapshotTest.SnapshotEnvironment::class])
@LooperMode(LooperMode.Mode.PAUSED)
class AndroidAuditFlowsTest {
    @Test
    @Config(sdk = [29, 34])
    fun laboratorySwitchesMeasureWithoutInternalThumbTextInBothModes() {
        val context = RuntimeEnvironment.getApplication()
        for (improve in listOf(false, true)) {
            val intent = Intent(context, LabResearchActivity::class.java).putExtra("improve", improve)
            Robolectric.buildActivity(LabResearchActivity::class.java, intent).setup().use { controller ->
                val activity = controller.get()
                val root = activity.window.decorView
                val switches = descendants(root)
                    .filterIsInstance<com.google.android.material.materialswitch.MaterialSwitch>().toList()
                val labels = listOf(R.string.r10_table_live, R.string.r4_goal_enable, R.string.r4_time_enable)
                    .map { activity.getString(it) }.toSet()
                val laboratory = switches.filter { it.text.toString() in labels }
                assertEquals(labels, laboratory.map { it.text.toString() }.toSet())
                assertEquals(3, laboratory.size)
                for (switch in laboratory) {
                    assertFalse(switch.showText)
                    val old = switch.isChecked
                    for (checked in listOf(false, true)) {
                        switch.isChecked = checked
                        switch.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.AT_MOST),
                            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                        assertTrue(switch.measuredWidth > 0)
                        assertTrue(switch.measuredHeight > 0)
                        assertEquals(checked, switch.isChecked)
                    }
                    switch.isChecked = old
                }
                root.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, 720, 1280)
                assertFalse(TestService.isRunning)
            }
        }
    }

    @Test fun laboratoryHidesWorkerAndManualControlChoiceInBothModes() {
        val context = RuntimeEnvironment.getApplication()
        for (improve in listOf(false, true)) {
            val key = if (improve) "r7_workers_improve" else "r7_workers_create"
            context.getPreferences().edit().putString(key, "manual-4").commit()
            val intent = Intent(context, LabResearchActivity::class.java).putExtra("improve", improve)
            Robolectric.buildActivity(LabResearchActivity::class.java, intent).setup().use { controller ->
                val activity = controller.get()
                fun texts() = descendants(activity.window.decorView).filterIsInstance<TextView>()
                // The old worker button included a mode AND requested count.
                // "Automatic profile" is a different, retained control.
                val oldWorkerPrefixes = listOf(R.string.r10_workers_manual, R.string.r10_workers_automatic)
                    .flatMap { mode ->
                        (1..8).map { count ->
                            activity.getString(R.string.r7_worker_policy, activity.getString(mode), count, 0, 0)
                                .substringBefore(" ·") + " ·"
                        }
                    }
                val workerTitle = activity.getString(R.string.r4_workers)
                val forbidden = texts().map { it.text.toString() }.filter { text ->
                    text == workerTitle || oldWorkerPrefixes.any(text::startsWith)
                }.toList()
                assertTrue("Unexpected worker controls: $forbidden", forbidden.isEmpty())
                val advanced = texts().first { it.text.toString() == activity.getString(R.string.r3_professional) }
                val clickable = generateSequence<View>(advanced) { it.parent as? View }.first { it.isClickable }
                assertTrue(clickable.performClick())
                assertFalse(texts().any { it.text.toString() == activity.getString(R.string.r10_control_title) && it.isShown })
                assertFalse(texts().any { it.text.toString() == activity.getString(R.string.r10_adaptive_control_info) && it.isShown })
                assertTrue(texts().any { it.text.toString() == activity.getString(R.string.r4_guide) && it.isShown })
                assertEquals("manual-4", context.getPreferences().getString(key, null))
                assertEquals(8, report(1L, improve, null).plan.executionWorkerPolicy.requested)
                assertFalse(TestService.isRunning)
            }
        }
    }

    @Test fun researchModesSwitchInsideSameActivityAndKeepIndependentDrafts() {
        val context = RuntimeEnvironment.getApplication()
        val intent = Intent(context, LabResearchActivity::class.java).putExtra("improve", false)
        Robolectric.buildActivity(LabResearchActivity::class.java, intent).setup().use { controller ->
            val activity = controller.get()
            val root = activity.window.decorView
            val form = root.findViewWithTag<View>("lab-research-form")
            val create = root.findViewWithTag<View>("lab-create-mode")
            val improve = root.findViewWithTag<View>("lab-improve-mode")
            fun duration() = descendants(form).filterIsInstance<android.widget.EditText>()
                .first { it.contentDescription == activity.getText(R.string.r2_duration_minutes) }
            duration().setText("31")
            assertTrue(improve.performClick())
            assertFalse(activity.isFinishing)
            assertSame(form, root.findViewWithTag<View>("lab-research-form"))
            assertTrue(improve.isSelected)
            duration().setText("72")
            assertTrue(create.performClick())
            assertEquals("31", duration().text.toString())
            assertTrue(improve.performClick())
            assertEquals("72", duration().text.toString())
            assertFalse(activity.isFinishing)
            controller.recreate()
            val restored = controller.get()
            val restoredRoot = restored.window.decorView
            val restoredForm = restoredRoot.findViewWithTag<View>("lab-research-form")
            fun restoredDuration() = descendants(restoredForm).filterIsInstance<EditText>()
                .first { it.contentDescription == restored.getText(R.string.r2_duration_minutes) }
            val restoredCreate = restoredRoot.findViewWithTag<View>("lab-create-mode")
            val restoredImprove = restoredRoot.findViewWithTag<View>("lab-improve-mode")
            assertTrue(restoredImprove.isSelected)
            assertEquals("72", restoredDuration().text.toString())
            assertTrue(restoredCreate.performClick())
            assertEquals("31", restoredDuration().text.toString())
            assertTrue(restoredImprove.performClick())
            assertEquals("72", restoredDuration().text.toString())
            assertFalse(restored.isFinishing)
            assertNull(shadowOf(restored).nextStartedActivity)
            assertFalse(TestService.isRunning)
        }
    }

    @Test fun researchBatchSaveUsesExplicitFolderAndDoesNotDuplicateCommands() {
        val app = RuntimeEnvironment.getApplication()
        val library = HistoryUtils(app)
        val name = "Fixture-" + UUID.randomUUID().toString().take(8)
        assertTrue(library.saveFolder(null, name, null))
        val folder = library.readFolders().single { it.name == name }
        assertEquals(2, library.saveResearchBatch(folder.id, listOf("-s2", "-s3", "-s2")))
        assertEquals(0, library.saveResearchBatch(folder.id, listOf("-s2", "-s3")))
        assertEquals(setOf("-s2", "-s3"), library.getHistory().filter { it.folderId == folder.id }.map { it.text }.toSet())
        assertTrue(runCatching { library.saveResearchBatch("missing-fixture-folder", listOf("-s4")) }.isFailure)
        assertFalse(library.getHistory().any { it.text == "-s4" && it.folderId == "missing-fixture-folder" })
    }

    @Test fun unifiedLaboratorySwitchKeepsModeAndUnsubmittedDraft() {
        val app = RuntimeEnvironment.getApplication()
        val entry = Intent(app, LabResearchActivity::class.java).putExtra("improve", true).putExtra("command", "-s2")
        Robolectric.buildActivity(LabResearchActivity::class.java, entry).setup().use { first ->
            val activity = first.get()
            val root = activity.window.decorView
            fun command() = descendants(root).filterIsInstance<EditText>()
                .first { it.contentDescription == activity.getText(R.string.r2_baseline) }
            val create = root.findViewWithTag<View>("lab-create-mode")
            val improve = root.findViewWithTag<View>("lab-improve-mode")
            assertEquals("-s2", command().text.toString())
            command().setText("-s3")
            assertTrue(create.performClick())
            assertNull(shadowOf(activity).nextStartedActivity)
            assertFalse(activity.isFinishing)
            assertTrue(improve.performClick())
            assertEquals("-s3", command().text.toString())
            assertNull(shadowOf(activity).nextStartedActivity)
            assertFalse(TestService.isRunning)
        }
    }

    @Test fun safeStartupKeepsAutomaticPreferenceAndDiagnosticsWithoutStartingConnection() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getPreferences()
        prefs.edit().putBoolean("auto_connect", true).commit()
        assertTrue(RecoveryMode.set(context, true))
        try {
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setClass(context, LabDashboardActivity::class.java)
            Robolectric.buildActivity(LabDashboardActivity::class.java, launcher).setup().use { dashboard ->
                val activity = dashboard.get()
                assertNull(shadowOf(activity).nextStartedActivity)
                assertTrue(prefs.getBoolean("auto_connect", false))
                assertEquals(AppStatus.Halted, appStatus.first)
                activity.findViewById<BottomNavigationView>(R.id.lab_navigation).selectedItemId = R.id.lab_data
                val labels = descendants(activity.window.decorView).filterIsInstance<TextView>().toList()
                assertFalse(labels.any { it.text.toString() == activity.getString(R.string.r9_reliability_center) })
                val sessions = labels.single { it.text.toString() == activity.getString(R.string.r7_diagnostic_sessions) }
                val action = generateSequence<View>(sessions) { it.parent as? View }.first { it.isClickable }
                assertTrue(action.performClick())
                val destination = checkNotNull(shadowOf(activity).nextStartedActivity)
                assertEquals(io.github.romanvht.byedpi.activities.DiagnosticSessionsActivity::class.java.name,
                    destination.component?.className)
                assertFalse(destination.getBooleanExtra(
                    io.github.romanvht.byedpi.activities.DiagnosticSessionsActivity.EXTRA_RELIABILITY_CENTER, false))
            }
        } finally {
            RecoveryMode.set(context, false)
            prefs.edit().remove("auto_connect").commit()
        }
    }

    @Test fun systemDashboardAndCachedLegacyIntentDoNotStartServicesOrClearPreferences() {
        val context = RuntimeEnvironment.getApplication()
        val preferences = context.getPreferences()
        preferences.edit().putBoolean("auto_connect", true).putString("fixture_preserved", "present").commit()
        val system = Intent("android.service.quicksettings.action.QS_TILE_PREFERENCES")
            .addCategory(Intent.CATEGORY_DEFAULT).setPackage(context.packageName)
        val resolved = context.packageManager.resolveActivity(system, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
        assertEquals(LabDashboardActivity::class.java.name, resolved?.activityInfo?.name)
        Robolectric.buildActivity(io.github.romanvht.byedpi.activities.MainActivity::class.java).create().use { controller ->
            val activity = controller.get()
            val next = checkNotNull(shadowOf(activity).nextStartedActivity)
            assertEquals(LabDashboardActivity::class.java.name, next.component?.className)
            assertTrue(next.flags and Intent.FLAG_ACTIVITY_REORDER_TO_FRONT != 0)
            assertTrue(activity.isFinishing)
        }
        for (intent in listOf(system, io.github.romanvht.byedpi.utility.dashboardIntent(context))) {
            Robolectric.buildActivity(LabDashboardActivity::class.java, intent).setup().use { controller ->
                val activity = controller.get()
                assertNull(shadowOf(activity).nextStartedActivity)
                assertEquals(AppStatus.Halted, appStatus.first)
                assertTrue(preferences.getBoolean("auto_connect", false))
                assertEquals("present", preferences.getString("fixture_preserved", null))
            }
        }
    }

    @Test fun confirmedHttpRatingUsesTheLiveReportRowAndKeepsTheCardClock() {
        val app = RuntimeEnvironment.getApplication()
        val resource = ResearchResource("https://fixture.invalid/", "web")
        val initial = report(1, false, null)
        val plan = initial.plan.copy(resources = listOf(resource), profile = ResearchProfile.quick)
        val probe = ResearchProbe(resource.url, resource.category, 700L, true)
        val first = ResearchMeasurement("fixture", null, 1, ResearchPhase.VALIDATION, ResearchProfile.quick,
            listOf(probe), "fixture", 0, scoringVersion = ADAPTIVE_SCORING_VERSION)
        val pending = initial.copy(plan = plan, measurements = listOf(first))
        val cache = ResearchPresentationCache()
        assertNull(DisplayedHttpRating.from(pending, cache.ranking(pending)))
        val current = pending.copy(measurements = listOf(first, first.copy(probes = listOf(probe.copy(elapsedMs = 900L)))))
        val rows = cache.ranking(current)
        val leader = rows.single()
        assertTrue(leader.confirmed)
        val percent = checkNotNull(leader.assessment.networkRating)
        assertNotEquals(leader.assessment.successfulTrialRate, percent)
        val rating = checkNotNull(DisplayedHttpRating.from(current, rows))
        val state = ResearchStatus(current, running = true, phase = ResearchPhase.VALIDATION)
        val flow = ReflectionHelpers.getStaticField<MutableStateFlow<ResearchStatus>>(TestService::class.java, "mutableResearch")
        val published = ReflectionHelpers.getStaticField<MutableStateFlow<DisplayedHttpRating?>>(TestService::class.java, "displayedRating")
        val previous = flow.value
        val before = published.value
        try {
            published.value = null
            flow.value = state
            Robolectric.buildActivity(LabResearchActivity::class.java,
                Intent(app, LabResearchActivity::class.java)).setup().use {
                awaitUi { published.value?.forReport(current) != null }
                assertEquals(percent, published.value?.forReport(current))
                TestService.publishDisplayedRating(current.copy(id = "foreign"), emptyList())
                assertEquals(percent, published.value?.forReport(current))
            }
        } finally {
            flow.value = previous
            published.value = before
        }
        val card = checkNotNull(ResearchNotice.active(state, current.id, rating))
        assertEquals(percent, card.httpRating)
        val chip = checkNotNull(card.chipText(36, true))
        assertTrue(chip.length <= 7 && ':' !in chip)
        val shown = localizedResearchPercent(percent)
        assertEquals(shown.filterNot { it.isWhitespace() || it.category == CharCategory.FORMAT }, chip)
        val notification = card.build(app, "test", 12345L, 36, true)
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertEquals(12345L, notification.`when`)
        assertEquals(chip, NotificationCompat.getShortCriticalText(notification))
        assertTrue(notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()
            .contains(app.getString(R.string.live_confirmed_http, shown)))
        for ((sdk, allowed) in listOf(34 to true, 36 to false)) {
            val plain = card.build(app, "test", 12345L, sdk, allowed)
            assertNull(NotificationCompat.getShortCriticalText(plain))
            assertTrue(plain.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        }
        val stopped = current.copy(outcome = ResearchOutcome.STOPPED)
        val final = ResearchNotice.finished(stopped, true, true, rating)
        assertEquals(R.string.r2_stopped, final.label)
        assertEquals(percent, final.httpRating)
        assertNull(final.chipText(36, true))
        assertFalse(final.ongoing)
        assertNull(ResearchNotice.finished(stopped, false, true, rating).httpRating)
        assertNull(ResearchNotice.finished(pending.copy(outcome = ResearchOutcome.STOPPED), true, true, rating).httpRating)
        for (changed in listOf(current.copy(id = "other"), current.copy(measurements = current.measurements + first),
                current.copy(algorithmVersion = current.algorithmVersion - 1),
                current.copy(plan = plan.copy(improve = true)))) {
            val fallback = checkNotNull(ResearchNotice.active(state.copy(report = changed), changed.id, rating))
            assertNull(fallback.httpRating)
            assertNull(fallback.chipText(36, true))
        }
        assertNull(DisplayedHttpRating.from(current, listOf(leader.copy(confirmed = false))))
        for (bad in listOf(null, -1.0, 101.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertNull(DisplayedHttpRating.from(current,
                listOf(leader.copy(assessment = leader.assessment.copy(networkRating = bad)))))
        }
        val legacy = first.copy(scoringVersion = 4)
        assertNull(DisplayedHttpRating.from(current.copy(measurements = listOf(legacy)),
            listOf(leader.copy(measurement = legacy))))
        assertNull(DisplayedHttpRating.from(current.copy(plan = plan.copy(contentSearchRevision = 1)), rows))
        val preliminary = first.copy(phase = ResearchPhase.SCREENING)
        val screening = pending.copy(measurements = listOf(preliminary))
        assertNull(DisplayedHttpRating.from(screening, cache.ranking(screening)))
    }

    @Test fun promotionOnlyForExplicitLongLaboratoryRuns() {
        assertFalse(ResearchNotice.eligible(false, false, 600))
        assertFalse(ResearchNotice.eligible(true, true, 600))
        assertFalse(ResearchNotice.eligible(true, false, 30))
        assertTrue(ResearchNotice.eligible(true, false, null))
        assertTrue(ResearchNotice.eligible(true, false, 60))
        val current = report(1, false, null)
        val card = checkNotNull(ResearchNotice.active(ResearchStatus(current, running = true), current.id))
        assertFalse(card.requestPromotion(35, true))
        assertFalse(card.requestPromotion(36, false))
        assertTrue(card.requestPromotion(36, true))
        assertTrue(ResearchNotice.INTERVAL_MS >= 5000L)
    }

    @Test fun researchCardKeepsClockAndDoesNotTurnProbeSuccessIntoRating() {
        val app = RuntimeEnvironment.getApplication()
        val first = ResearchMeasurement("private-command", null, 1, ResearchPhase.SCREENING, ResearchProfile.quick,
            listOf(ResearchProbe("https://fixture.invalid/", "core", 9L, true)), "fixture", 0)
        for (improve in listOf(false, true)) {
            val snapshot = report(1, improve, null).copy(measurements = listOf(first))
            val state = ResearchStatus(snapshot, running = true, phase = ResearchPhase.SCREENING,
                candidate = "private-command", manualProgress = first, generation = 97)
            assertNull(ResearchNotice.active(state, "another-session"))
            assertNull(ResearchNotice.active(state.copy(elapsedClock =
                io.github.romanvht.byedpi.lab.ResearchElapsedClock("other", 0L, 1L)), snapshot.id))
            assertNull(ResearchNotice.active(state.copy(running = false), snapshot.id))
            val card = checkNotNull(ResearchNotice.active(state, snapshot.id))
            val n = card.build(app, "test", 12345L, 34, false)
            assertTrue(n.flags and Notification.FLAG_ONGOING_EVENT != 0)
            assertTrue(n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
            assertTrue(n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
            assertEquals(12345L, n.`when`)
            val body = n.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
            assertEquals(app.getString(R.string.live_status, app.getString(R.string.r2_screening), 1), body)
            assertFalse(listOf("%", "test network", "fixture", "private-command", "97").any { it in body })
            assertEquals(app.getString(R.string.live_open_run), n.actions.first().title.toString())
            assertEquals(n.contentIntent, n.actions.first().actionIntent)
            assertEquals(io.github.romanvht.byedpi.data.STOP_ACTION, shadowOf(n.actions.last().actionIntent).savedIntent.action)
            val intent = shadowOf(n.contentIntent).savedIntent
            assertEquals(LabResearchActivity::class.java.name, intent.component?.className)
            assertEquals(improve, intent.getBooleanExtra("improve", !improve))
            assertTrue(intent.getBooleanExtra(LabResearchActivity.EXTRA_TOP, false))
            assertEquals(if (improve) "IMPROVE" else "CREATE", intent.getStringExtra(LabResearchActivity.ENTRY_ROUTE))
            val expanded = n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()
            assertEquals(app.getString(R.string.live_run_counts, app.getString(R.string.r2_screening), 1, 1), expanded)
            assertFalse(listOf("%", "test network", "fixture", "private-command", "97").any { it in expanded })
            val updated = snapshot.copy(measurements = listOf(first, first.copy(phase = ResearchPhase.VALIDATION)))
            val changed = checkNotNull(ResearchNotice.active(state.copy(report = updated,
                phase = ResearchPhase.VALIDATION), snapshot.id))
            assertEquals(2, changed.saved)
            assertEquals(1, changed.checkedCandidates)
            val other = report(2, improve, null)
            assertNull(ResearchNotice.active(state.copy(report = other), snapshot.id))
            val empty = checkNotNull(ResearchNotice.active(state.copy(report = other), other.id))
            assertEquals(0, empty.saved)
            assertEquals(0, empty.checkedCandidates)
            assertEquals(12345L, changed.build(app, "test", 12345L, 36, false).`when`)
            assertEquals(R.string.r2_validation, changed.label)
        }
    }

    @Test fun finalResearchCardClearsPromotionAndUsesReportRouteOnlyWhenSaved() {
        val app = RuntimeEnvironment.getApplication()
        for (outcome in listOf(ResearchOutcome.STOPPED, ResearchOutcome.PAUSED, ResearchOutcome.INTERRUPTED,
                ResearchOutcome.NETWORK_CHANGED, ResearchOutcome.INFRASTRUCTURE, ResearchOutcome.TARGET)) {
            val card = ResearchNotice.finished(true, outcome, 51, true)
            assertEquals(outcome == ResearchOutcome.TARGET, card.label == R.string.live_target)
            assertFalse(card.requestPromotion(36, true))
            val n = card.build(app, "test", 0L, 36, true)
            assertEquals(0, n.flags and Notification.FLAG_ONGOING_EVENT)
            assertFalse(n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
            assertEquals(app.getString(R.string.live_open_report), n.actions.single().title.toString())
            val intent = shadowOf(n.contentIntent).savedIntent
            assertEquals(LabResearchActivity::class.java.name, intent.component?.className)
            assertTrue(intent.getBooleanExtra("improve", false))
            assertEquals("REPORT", intent.getStringExtra(LabResearchActivity.ENTRY_ROUTE))
        }
        val unsaved = ResearchNotice.finished(false, ResearchOutcome.TARGET, null, true)
        assertEquals(R.string.live_not_saved, unsaved.label)
        assertNull(unsaved.build(app, "test", 0L, 36, true).contentIntent)
        assertEquals(R.string.live_unconfirmed_stop, ResearchNotice.finished(false, ResearchOutcome.TARGET, 1, false).label)
    }

    @Test fun activeAndPausedNotificationBodiesOpenDashboardAndKeepExplicitActions() {
        val context = RuntimeEnvironment.getApplication()
        val notifications = listOf(
            io.github.romanvht.byedpi.utility.createConnectionNotification(context, "test",
                R.string.notification_title, R.string.vpn_notification_content, io.github.romanvht.byedpi.data.Mode.VPN),
            io.github.romanvht.byedpi.utility.createPauseNotification(context, "test",
                R.string.notification_title, R.string.vpn_notification_content, io.github.romanvht.byedpi.data.Mode.VPN),
        )
        for (notification in notifications) {
            val destination = shadowOf(notification.contentIntent).savedIntent
            assertEquals(LabDashboardActivity::class.java.name, destination.component?.className)
            assertTrue(destination.flags and Intent.FLAG_ACTIVITY_REORDER_TO_FRONT != 0)
            assertTrue(notification.actions.all { shadowOf(it.actionIntent).savedIntent.action != null })
        }
    }

    @Test fun recoveryScreenPreviewsTheExactFullArchiveBeforeChoosingDestination() {
        Robolectric.buildActivity(DiagnosticSessionsActivity::class.java).setup().use { controller ->
            fun activity() = controller.get()
            fun exportButton() = descendants(activity().window.decorView).filterIsInstance<TextView>()
                .firstOrNull { it.text == activity().getText(R.string.r8_full_diagnostics) }
            fun state() = androidx.lifecycle.ViewModelProvider(activity())[
                io.github.romanvht.byedpi.activities.DiagnosticExportState::class.java]
            fun preview() = (ShadowDialog.getLatestDialog() as? AlertDialog)
                ?.takeIf { it.isShowing && it.getButton(AlertDialog.BUTTON_POSITIVE)?.text ==
                    activity().getText(R.string.diagnostic_preview_save) }
            awaitUi { exportButton() != null }
            assertTrue(checkNotNull(exportButton()).performClick())
            awaitUi { preview() != null }
            assertNull(shadowOf(activity()).nextStartedActivity)
            assertNotNull(state().fullArchive)
            checkNotNull(preview()).getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertNull(state().fullArchive)
            assertNull(shadowOf(activity()).nextStartedActivity)

            assertTrue(checkNotNull(exportButton()).performClick())
            awaitUi { preview() != null }
            val frozen = checkNotNull(state().fullArchive)
            controller.recreate()
            awaitUi { preview() != null }
            assertSame(frozen, state().fullArchive)
            val dialog = checkNotNull(preview())
            val contents = descendants(checkNotNull(dialog.window).decorView)
                .filterIsInstance<TextView>().joinToString("\n") { it.text.toString() }
            assertTrue(contents.contains("manifest.json"))
            assertTrue(contents.contains("SHA256SUMS.txt"))
            assertNull(shadowOf(activity()).nextStartedActivity)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            val intent = checkNotNull(shadowOf(activity()).nextStartedActivity)
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, intent.action)
            assertEquals("application/zip", intent.type)
            assertEquals("NetEvolve_Full_Diagnostics.zip", intent.getStringExtra(Intent.EXTRA_TITLE))
            assertTrue(state().fullDocumentPending)
            assertSame(frozen, state().fullArchive)
            shadowOf(activity()).receiveResult(intent, android.app.Activity.RESULT_CANCELED, Intent())
            shadowOf(Looper.getMainLooper()).idle()
            assertNull(state().fullArchive)
            assertFalse(state().fullDocumentPending)
        }
    }

    @Test fun toolsFullDiagnosticsOpensPreviewScreenRatherThanAnExportPicker() {
        var previewIntent: Intent? = null
        Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            activity.findViewById<BottomNavigationView>(R.id.lab_navigation).selectedItemId = R.id.lab_data
            val row = descendants(activity.window.decorView).filterIsInstance<TextView>()
                .single { it.text == activity.getText(R.string.r8_full_diagnostics) }
            assertTrue(row.performClick())
            val destination = checkNotNull(shadowOf(activity).nextStartedActivity)
            assertEquals(DiagnosticSessionsActivity::class.java.name, destination.component?.className)
            assertTrue(destination.getBooleanExtra(DiagnosticSessionsActivity.EXTRA_PREVIEW_FULL, false))
            assertNull(shadowOf(activity).nextStartedActivity)
            previewIntent = destination
        }
        // Follow the actual Tools navigation, not just the destination Intent contract.
        Robolectric.buildActivity(DiagnosticSessionsActivity::class.java, checkNotNull(previewIntent)).setup().use { controller ->
            val activity = controller.get()
            val state = androidx.lifecycle.ViewModelProvider(activity)[
                io.github.romanvht.byedpi.activities.DiagnosticExportState::class.java]
            fun preview() = (ShadowDialog.getLatestDialog() as? AlertDialog)
                ?.takeIf { it.isShowing && it.getButton(AlertDialog.BUTTON_POSITIVE)?.text ==
                    activity.getText(R.string.diagnostic_preview_save) }
            awaitUi { state.fullArchive != null && preview() != null }
            val dialog = checkNotNull(preview())
            val contents = descendants(checkNotNull(dialog.window).decorView)
                .filterIsInstance<TextView>().joinToString("\n") { it.text.toString() }
            assertTrue(contents.contains("manifest.json"))
            assertTrue(contents.contains(activity.getString(R.string.diagnostic_preview_privacy)))
            assertNull(shadowOf(activity).nextStartedActivity)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertNull(state.fullArchive)
            assertFalse(state.fullDocumentPending)
            assertNull(shadowOf(activity).nextStartedActivity)
        }
    }

    @Test fun fullReportUsesFreshReadinessAndDoesNotMutateOrRecaptureHistory() {
        val context = RuntimeEnvironment.getApplication()
        val history = context.getSharedPreferences("readiness_observations_v1", android.content.Context.MODE_PRIVATE)
        val oldWifi = "1|WIFI|123|OK|ATTENTION|UNKNOWN|OK|UNKNOWN"
        history.edit().clear().putString("WIFI", oldWifi).putString("unrelated", "private-control-value").commit()
        val before = history.all.toMap()
        try {
            val intent = Intent(context, DiagnosticSessionsActivity::class.java)
                .putExtra(DiagnosticSessionsActivity.EXTRA_PREVIEW_FULL, true)
            Robolectric.buildActivity(DiagnosticSessionsActivity::class.java, intent).setup().use { controller ->
                val activity = controller.get()
                val state = androidx.lifecycle.ViewModelProvider(activity)[
                    io.github.romanvht.byedpi.activities.DiagnosticExportState::class.java]
                fun preview() = (ShadowDialog.getLatestDialog() as? AlertDialog)
                    ?.takeIf { it.isShowing && it.getButton(AlertDialog.BUTTON_POSITIVE)?.text ==
                        activity.getText(R.string.diagnostic_preview_save) }
                awaitUi { state.fullArchive != null && preview() != null }
                val frozen = checkNotNull(state.fullArchive)
                val summary = checkNotNull(frozen.readinessSummary)
                val dialog = checkNotNull(preview())
                val contents = descendants(checkNotNull(dialog.window).decorView)
                    .filterIsInstance<TextView>().joinToString("\n") { it.text.toString() }
                assertTrue(contents.contains(summary))
                val evidenceSummary = checkNotNull(frozen.evidenceSummary)
                assertTrue(contents.contains(evidenceSummary))
                assertTrue(contents.contains("device/readiness.json"))
                assertEquals(before, history.all)
                // A later screen refresh or other change must not change the previewed report.
                history.edit().putString("WIFI", "1|WIFI|456|OK|OK|OK|OK|OK").commit()
                val output = java.io.ByteArrayOutputStream()
                frozen.writeTo(output)
                val archive = linkedMapOf<String, String>()
                java.util.zip.ZipInputStream(output.toByteArray().inputStream()).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        archive[entry.name] = zip.readBytes().decodeToString()
                    }
                }
                val payload = com.google.gson.JsonParser.parseString(archive.getValue("device/readiness.json")).asJsonObject
                assertEquals(summary, payload.get("summary").asString)
                assertFalse(payload.get("externalServiceVerified").asBoolean)
                assertFalse(payload.get("rootCauseEstablished").asBoolean)
                assertEquals("NOT_MEASURED", payload.getAsJsonObject("current").get("serviceFunction").asString)
                assertTrue(payload.getAsJsonObject("current").get("observedAtMs").asLong > 123L)
                val slots = payload.getAsJsonArray("history")
                assertEquals(2, slots.size())
                val wifi = slots[0].asJsonObject
                assertEquals("WIFI", wifi.get("network").asString)
                assertEquals("HISTORICAL_ONLY", wifi.get("scope").asString)
                assertEquals(123L, wifi.getAsJsonObject("observation").get("observedAtMs").asLong)
                val counts = wifi.getAsJsonObject("observation").getAsJsonObject("androidCounts")
                assertEquals(2, counts.get("ok").asInt)
                assertEquals(1, counts.get("attention").asInt)
                assertEquals(1, counts.get("unknown").asInt)
                assertEquals("MOBILE", slots[1].asJsonObject.get("network").asString)
                assertEquals("NOT_RECORDED", slots[1].asJsonObject.get("status").asString)
                assertFalse(archive.getValue("device/readiness.json").contains("private-control-value"))
                assertTrue(archive.getValue("ANALYSIS.md").contains(summary))
                val manifest = com.google.gson.JsonParser.parseString(archive.getValue("manifest.json")).asJsonObject
                val coverage = manifest.getAsJsonObject("evidenceCoverage")
                assertEquals(evidenceSummary, coverage.get("summary").asString)
                assertTrue(archive.getValue("ANALYSIS.md").contains(evidenceSummary))
                assertEquals(frozen.eventCount, coverage.get("eventCount").asInt)
                assertEquals(frozen.sessionCount, coverage.get("sessionCount").asInt)
                assertEquals("1|WIFI|456|OK|OK|OK|OK|OK", history.getString("WIFI", null))
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
                shadowOf(Looper.getMainLooper()).idle()
                assertNull(state.fullArchive)
            }
        } finally {
            history.edit().clear().commit()
        }
    }

    @Test fun researchCloseFinishesOnceWithoutStoppingTheRunningServiceState() {
        val context = RuntimeEnvironment.getApplication()
        val flow = ReflectionHelpers.getStaticField<MutableStateFlow<ResearchStatus>>(TestService::class.java, "mutableResearch")
        val previous = flow.value
        val active = report(System.currentTimeMillis(), false, null)
        try {
            flow.value = ResearchStatus(active, running = true, recovering = true)
            Robolectric.buildActivity(LabResearchActivity::class.java,
                Intent(context, LabResearchActivity::class.java)).setup().use { controller ->
                val activity = controller.get()
                val toolbar = activity.findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.toolbar)
                val close = descendants(toolbar).first { it.contentDescription == activity.getText(android.R.string.cancel) }
                assertTrue(close.performClick())
                assertTrue(activity.isFinishing)
                assertTrue(flow.value.running)
                assertFalse(flow.value.stopping)
                assertEquals(active.id, flow.value.report?.id)
            }
        } finally {
            flow.value = previous
        }
    }

    @Test fun destroyingResearchServiceDuringJournalStartupPublishesTerminalState() {
        val context = RuntimeEnvironment.getApplication()
        val flow = ReflectionHelpers.getStaticField<MutableStateFlow<ResearchStatus>>(TestService::class.java, "mutableResearch")
        val previous = flow.value
        val report = report(System.currentTimeMillis(), false, null)
        val controller = Robolectric.buildService(TestService::class.java).create()
        try {
            flow.value = ResearchStatus(report, running = true)
            synchronized(DiagnosticRuntime.get(context)) {
                controller.get().onStartCommand(Intent(context, TestService::class.java)
                    .setAction(START_ACTION).putExtra("research", true), 0, 1)
                assertTrue(flow.value.running)
                assertNotNull(ReflectionHelpers.getField<Any>(controller.get(), "testJob"))
                controller.destroy()
            }
            awaitUi { !flow.value.running }
            assertEquals(ResearchOutcome.STOPPED, flow.value.report?.outcome)
            assertEquals(report.id, flow.value.report?.id)
            val stored = runBlocking { ResearchStore(context).history(false).single { it.id == report.id } }
            assertEquals(ResearchOutcome.STOPPED, stored.outcome)
        } finally {
            flow.value = previous
        }
    }

    @Test fun stoppingResearchStillPersistsCheckpointWhenJournalCannotWrite() {
        val context = RuntimeEnvironment.getApplication()
        val journalPath = File(context.noBackupFilesDir, "diagnostic-sessions-v1")
        val previousJournal = DiagnosticRuntime.get(context)
        fun journal(directory: File) = io.github.romanvht.byedpi.diagnostics.DiagnosticSessions(directory, DiagnosticRuntime.build(),
            System::currentTimeMillis, android.os.SystemClock::elapsedRealtime, { DiagnosticRuntime.snapshot(context) })
        val journal = journal(journalPath)
        val committedJournal = File(journalPath, "${journal.current().sessionId}.json")
        val originalBytes = committedJournal.readBytes()
        // The journal root ordinarily exists before this point on the device. Redirect only this sandbox's writer.
        val blockedPath = File(context.cacheDir, "blocked-journal").apply { writeText("unchanged") }
        val isolated = journal(blockedPath)
        val flow = ReflectionHelpers.getStaticField<MutableStateFlow<ResearchStatus>>(TestService::class.java, "mutableResearch")
        val previous = flow.value
        val report = report(System.currentTimeMillis(), false, null)
        val controller = Robolectric.buildService(TestService::class.java).create()
        try {
            ReflectionHelpers.setStaticField(DiagnosticRuntime::class.java, "sessions", isolated)
            flow.value = ResearchStatus(report, running = true)
            synchronized(isolated) {
                controller.get().onStartCommand(Intent(context, TestService::class.java)
                    .setAction(START_ACTION).putExtra("research", true), 0, 1)
                assertTrue(flow.value.running)
                TestService.stop()
            }
            awaitUi { !flow.value.running }
            assertEquals(ResearchOutcome.STOPPED, flow.value.report?.outcome)
            val stored = runBlocking { ResearchStore(context).history(false).single { it.id == report.id } }
            assertEquals(ResearchOutcome.STOPPED, stored.outcome)
            assertEquals(mapOf("DIRECTORY_UNAVAILABLE" to 1L), isolated.recentForExport(12, 100000).writer.failures)
            assertEquals("unchanged", blockedPath.readText())
            assertArrayEquals(originalBytes, committedJournal.readBytes())
        } finally {
            controller.destroy()
            ReflectionHelpers.setStaticField(DiagnosticRuntime::class.java, "sessions", previousJournal)
            flow.value = previous
        }
    }

    @Test fun persistedResetRejectsLateWriteAfterAnotherDraftIsReset() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val store = ResearchStore(context)
        val first = report(System.currentTimeMillis(), false, ResearchOutcome.STOPPED)
        val second = report(first.createdAt + 1, false, ResearchOutcome.STOPPED)
        store.write(first)
        store.resetCurrent(first)
        store.write(second)
        store.resetCurrent(second)

        ResearchStore(context).write(first)

        assertTrue(store.history(false, currentOnly = true).isEmpty())
        assertFalse(File(context.filesDir, "research_v2/${first.id}.json").exists())
    }

    @Test fun staleResetCannotHideANewerDurableCheckpointInEitherMode() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val store = ResearchStore(context)
        for (improve in listOf(false, true)) {
            val time = System.currentTimeMillis()
            val old = report(time, improve, ResearchOutcome.STOPPED)
            val newer = report(time + 1, improve, ResearchOutcome.STOPPED)
            assertTrue(store.write(old))
            assertTrue(store.write(newer))
            val marker = File(context.filesDir, "research_v2/" + if (improve) "reset-improve" else "reset-create")
            val before = marker.takeIf(File::exists)?.readText()
            assertFalse(store.resetCurrent(old))
            assertEquals(before, marker.takeIf(File::exists)?.readText())
            assertEquals(newer.id, store.history(improve, currentOnly = true).first().id)
            assertEquals(setOf(old.id, newer.id), store.history(improve).map { it.id }.toSet())
            assertTrue(store.resetCurrent(newer))
            assertTrue(store.history(improve, currentOnly = true).isEmpty())
            assertEquals(old.id, store.history(improve).single().id)
            assertFalse(store.resetCurrent(old))
        }
    }

    @Test fun malformedReportCannotReplaceAValidCheckpointAndIsKeptUnchanged() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val store = ResearchStore(context)
        val prior = report(System.currentTimeMillis(), false, ResearchOutcome.STOPPED)
        val newest = report(prior.createdAt + 1, false, ResearchOutcome.INFRASTRUCTURE)
        store.write(prior)
        val file = File(context.filesDir, "research_v2/${newest.id}.json")
        val malformed = Gson().toJson(newest).replace("\"measurements\":[]", "\"measurements\":null")
        file.writeText(malformed)

        val snapshot = store.readHistory(false, currentOnly = true)
        assertEquals(listOf(prior.id), snapshot.reports.map { it.id })
        assertEquals(1, snapshot.unreadableCount)
        assertEquals(malformed, file.readText())
    }

    @Test fun bothResearchRoutesShowSavedInfrastructureFailure() = verifyResearchEntry(unknownStage = false)

    @Test fun bothResearchRoutesHandleArchivedUnknownTransportStage() = verifyResearchEntry(unknownStage = true)

    private fun verifyResearchEntry(unknownStage: Boolean) {
        // Isolate only the process-local service state. The test still restores and reads the real store.
        val flow = ReflectionHelpers.getStaticField<MutableStateFlow<ResearchStatus>>(TestService::class.java, "mutableResearch")
        val previous = flow.value
        try {
            flow.value = ResearchStatus()
            verifyResearchEntryFromDisk(unknownStage)
        } finally {
            flow.value = previous
        }
    }

    private fun verifyResearchEntryFromDisk(unknownStage: Boolean) {
        val app = RuntimeEnvironment.getApplication()
        val checkpoint = report(System.currentTimeMillis(), false, ResearchOutcome.INFRASTRUCTURE).copy(
            lastTransportIssue = ResearchTransportIssue(ResearchPathStage.SOCKS_CONNECT, "SOCKS_BATCH", 12, 1, 12, false),
            lastWorkerStopConfirmed = true,
        )
        val rules = File(app.filesDir, "research_v2").apply { mkdirs() }
        val file = File(rules, "${checkpoint.id}.json")
        val original = Gson().toJson(checkpoint).let { raw ->
            if (unknownStage) raw.replace("\"stage\":\"SOCKS_CONNECT\"", "\"stage\":\"FUTURE_TRANSPORT_STAGE\"") else raw
        }
        file.writeText(original)
        runBlocking { TestService.restoreResearch(app) }
        Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { dashboard ->
            val activity = dashboard.get()
            activity.findViewById<BottomNavigationView>(R.id.lab_navigation).selectedItemId = R.id.lab_tools
            for (resource in listOf(R.string.r10_unified_research, R.string.r2_research_details)) {
                fun label() = descendants(activity.window.decorView).filterIsInstance<TextView>()
                    .firstOrNull { it.text.toString() == activity.getString(resource) }
                awaitUi { label() != null }
                assertTrue(generateSequence<View>(checkNotNull(label())) { it.parent as? View }.first { it.isClickable }.performClick())
                val intent = shadowOf(activity).nextStartedActivity
                assertEquals(LabResearchActivity::class.java.name, intent.component?.className)
                Robolectric.buildActivity(LabResearchActivity::class.java, intent).setup().use { screen ->
                    val view = screen.get()
                    val stage = if (unknownStage) ResearchPathStage.UNKNOWN else ResearchPathStage.SOCKS_CONNECT
                    val stageLabel = view.resources.getStringArray(R.array.r7_research_stages)[stage.ordinal]
                    val fault = view.getString(R.string.r7_research_fault, stageLabel, 1, 12, 12)
                    awaitUi { descendants(screen.get().window.decorView).filterIsInstance<TextView>().any {
                        it.text.toString() == fault
                    } }
                    val actions = view.findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.toolbar).menu
                    assertNull(actions.findItem(R.id.lab_research_resume))
                    assertNull(actions.findItem(R.id.lab_research_reset))
                    val labels = descendants(view.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }.toList()
                    assertTrue(view.getString(R.string.r5_research_reset) in labels)
                    assertEquals(!unknownStage, view.getString(R.string.r2_resume) in labels)
                    assertFalse(view.getString(R.string.r4_pause) in labels)
                    assertEquals(1, descendants(view.window.decorView).filterIsInstance<TextView>().count {
                        it.text.toString() == view.getString(R.string.r7_diagnostic_details)
                    })
                    assertFalse(TestService.isRunning)
                }
            }
        }
        assertEquals(original, file.readText())
    }

    @Test fun labShowsFirstProvisionalStrategyAndRetestOpensWithoutStarting() {
        val flow = ReflectionHelpers.getStaticField<MutableStateFlow<ResearchStatus>>(TestService::class.java, "mutableResearch")
        val previous = flow.value
        val app = RuntimeEnvironment.getApplication()
        val resource = ResearchResource("https://fixture.invalid/", "core")
        val screened = ResearchMeasurement("-s2", null, 1, ResearchPhase.SCREENING, ResearchProfile.quick,
            listOf(ResearchProbe(resource.url, resource.category, 9L, false)), "fixture", 0)
        val initial = report(System.currentTimeMillis(), false, ResearchOutcome.STOPPED)
        val saved = initial.copy(plan = initial.plan.copy(resources = listOf(resource)), measurements = listOf(screened))
        try {
            runBlocking { ResearchStore(app).write(saved) }
            flow.value = ResearchStatus(report = saved)
            Robolectric.buildActivity(LabResearchActivity::class.java).setup().use { screen ->
                val activity = screen.get()
                fun label(resourceId: Int): TextView? = descendants(activity.window.decorView).filterIsInstance<TextView>()
                    .firstOrNull { it.text.toString() == activity.getString(resourceId) }
                fun tagged(tag: String) = activity.window.decorView.findViewWithTag<View>(tag)
                awaitUi { tagged("lab-results-row-1")?.isShown == true }
                assertTrue(checkNotNull(label(R.string.r2_no_confirmed)).isShown)
                assertFalse(label(R.string.r11_results_confirmed_lead)?.isShown == true)
                assertTrue(checkNotNull(tagged("lab-results-expert")).performClick())
                assertTrue(checkNotNull(tagged("lab-results-full-table")).performClick())
                awaitUi { tagged("rank-table-header")?.isShown == true }
                assertNull(label(R.string.r10_confirmed_candidate))
                val leader = activity.window.decorView.findViewWithTag<View>("lab-ranked-leader")
                assertNotNull(leader)
                assertNotNull(activity.window.decorView.findViewWithTag<View>("rank-table-header"))
                assertNotNull(label(R.string.r10_table_rating))
                assertTrue(checkNotNull(activity.window.decorView.findViewWithTag<View>("lab-ranking-actions")).isShown)
                // No always-expanded global footer below the compact row.
                assertNull(label(R.string.r10_table_save_top))
                assertNull(label(R.string.r10_table_export))
                val toggle = checkNotNull(leader.findViewWithTag<View>("lab-rank-toggle"))
                assertFalse(checkNotNull(label(R.string.r10_candidate_recheck)).isShown)
                assertTrue(toggle.performClick())
                assertTrue(checkNotNull(label(R.string.r10_candidate_recheck)).isShown)
                assertTrue(toggle.performClick())
                assertFalse(checkNotNull(label(R.string.r10_candidate_recheck)).isShown)
                assertNull(label(R.string.r10_table_save_top))
                assertTrue(toggle.performClick())
                assertTrue(checkNotNull(label(R.string.r10_candidate_recheck)).performClick())
                val intent = shadowOf(activity).nextStartedActivity
                assertEquals(TestActivity::class.java.name, intent.component?.className)
                assertEquals(screened.command, intent.getStringExtra(TestActivity.EXTRA_COMMAND_DRAFT))
                Robolectric.buildActivity(TestActivity::class.java, intent).setup().use { manual ->
                    assertTrue(descendants(manual.get().window.decorView).filterIsInstance<EditText>()
                        .any { it.text.toString() == screened.command })
                    assertFalse(TestService.isRunning)
                }
            }
        } finally {
            flow.value = previous
        }
    }

    @Test fun manualPartialReportShowsTheOmittedStrategyWithoutScoringIt() {
        val flow = ReflectionHelpers.getStaticField<MutableStateFlow<ResearchStatus>>(TestService::class.java, "mutableResearch")
        val previous = flow.value
        val app = RuntimeEnvironment.getApplication()
        val resource = ResearchResource("https://fixture.invalid/", "core")
        val screened = ResearchMeasurement("-s2", null, 2, ResearchPhase.MANUAL, ResearchProfile.quick,
            listOf(ResearchProbe(resource.url, resource.category, 9L, true)), "fixture", 0)
        val initial = report(System.currentTimeMillis(), false, ResearchOutcome.MANUAL_PARTIAL)
        val saved = initial.copy(plan = initial.plan.copy(resources = listOf(resource), manualCommands = listOf("-s1", "-s2")),
            measurements = listOf(screened))
        try {
            runBlocking { ResearchStore(app).write(saved) }
            flow.value = ResearchStatus(report = saved)
            Robolectric.buildActivity(TestActivity::class.java).setup().use { screen ->
                val activity = screen.get()
                fun displayed(text: String) = descendants(activity.window.decorView).filterIsInstance<TextView>()
                    .any { it.text.toString() == text }
                awaitUi { displayed(activity.getString(R.string.r3_manual_partial)) }
                assertTrue(displayed(activity.getString(R.string.r3_manual_excluded, "-s1")))
                assertTrue(displayed("-s2"))
                assertFalse(displayed(activity.getString(R.string.r3_manual_complete)))
                assertFalse(TestService.isRunning)
            }
        } finally {
            flow.value = previous
        }
    }

    @Test fun startupDoesNotCrashOrRestoreDraftThroughMalformedResetMarker() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val store = ResearchStore(app)
        val checkpoint = report(System.currentTimeMillis(), improve = false, null)
        store.write(checkpoint)
        val marker = File(app.filesDir, "research_v2/reset-create")
        val malformed = """{"through":[],"discarded":null}"""
        marker.writeText(malformed)

        TestService.restoreResearch(app)

        assertNull(TestService.research.value.report)
        assertFalse(TestService.isRunning)
        assertEquals(malformed, marker.readText())
        assertTrue(File(marker.parentFile, "${checkpoint.id}.json").isFile)
    }

    @Test fun stoppedLaboratoryShowsResumeAndResetInBothWorkflows() {
        val app = RuntimeEnvironment.getApplication()
        val flow = ReflectionHelpers.getStaticField<MutableStateFlow<ResearchStatus>>(TestService::class.java, "mutableResearch")
        val previous = flow.value
        try {
            for (improve in listOf(false, true)) {
                val checkpoint = report(System.currentTimeMillis(), improve, ResearchOutcome.STOPPED)
                    .copy(lastWorkerStopConfirmed = true)
                runBlocking { assertTrue(ResearchStore(app).write(checkpoint)) }
                flow.value = ResearchStatus(checkpoint)
                val intent = Intent(app, LabResearchActivity::class.java).putExtra("improve", improve)
                Robolectric.buildActivity(LabResearchActivity::class.java, intent).setup().use { controller ->
                    val screen = controller.get()
                    fun label(id: Int) = descendants(screen.window.decorView).filterIsInstance<TextView>()
                        .firstOrNull { it.text.toString() == screen.getString(id) }
                    awaitUi { label(R.string.r2_resume)?.isEnabled == true }
                    assertNotNull(label(R.string.r5_research_reset))
                    assertNull(label(R.string.r4_pause))
                    flow.value = ResearchStatus(checkpoint, running = true)
                    awaitUi { label(R.string.test_stop) != null }
                    assertNull(label(R.string.r2_resume))
                    flow.value = ResearchStatus(checkpoint, stopConfirmed = false)
                    awaitUi { label(R.string.test_stop) == null }
                    assertNull(label(R.string.r2_resume))
                    flow.value = ResearchStatus(checkpoint)
                    awaitUi { label(R.string.r2_resume)?.isEnabled == true }
                }
            }
        } finally {
            flow.value = previous
        }
    }

    @Test fun creationEntryWithUnavailableCheckpointPreservesDraftAndAllowsRetry() {
        val app = RuntimeEnvironment.getApplication()
        val checkpoint = report(System.currentTimeMillis(), improve = false, null)
        runBlocking { ResearchStore(app).write(checkpoint) }
        val marker = File(app.filesDir, "research_v2/reset-create")
        marker.writeText("""{"through":[],"discarded":null}""")
        Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { dashboard ->
            val activity = dashboard.get()
            activity.findViewById<BottomNavigationView>(R.id.lab_navigation).selectedItemId = R.id.lab_tools
            val tileLabel = descendants(activity.window.decorView).filterIsInstance<TextView>()
                .first { it.text.toString() == activity.getString(R.string.r10_unified_research) }
            assertTrue(generateSequence<View>(tileLabel) { it.parent as? View }.first { it.isClickable }.performClick())
            val intent = shadowOf(activity).nextStartedActivity
            assertEquals(LabResearchActivity::class.java.name, intent.component?.className)
            Robolectric.buildActivity(LabResearchActivity::class.java, intent).setup().use { creation ->
                val screen = creation.get()
                fun label(id: Int) = descendants(screen.window.decorView).filterIsInstance<TextView>()
                    .firstOrNull { it.text.toString() == screen.getString(id) }
                awaitUi { label(R.string.r8_research_checkpoint_unavailable) != null }
                assertFalse(checkNotNull(label(R.string.r3_start_create)).isEnabled)
                assertFalse(TestService.isRunning)
                assertTrue(marker.isFile)
                assertTrue(File(marker.parentFile, "${checkpoint.id}.json").isFile)
                marker.writeText("""{"through":1,"discarded":null}""")
                assertTrue(checkNotNull(label(R.string.r8_retry)).performClick())
                awaitUi { label(R.string.r5_research_reset) != null }
                assertNotNull(label(R.string.r2_resume))
                assertNull(label(R.string.r4_pause))
                assertTrue(checkNotNull(label(R.string.r3_start_create)).isEnabled)
                assertFalse(TestService.isRunning)
            }
        }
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
        assertEquals(setOf(29, 19, 10, 8), factory.map { it.domains.size }.toSet())
        assertEquals(6, factory.size)
        assertEquals(86, factory.sumOf { it.domains.size })
        assertEquals(listOf("system", "light", "dark", "amoled"), app.resources.getStringArray(R.array.themes_entries).toList())
        assertEquals(4, app.resources.getStringArray(R.array.themes).size)
        app.getPreferences().edit().putString("app_theme", "amoled").apply()
        assertEquals("amoled", settings.migrateTheme(app))
        app.getPreferences().edit().putString("app_theme", "dark").apply()
        assertEquals("dark", settings.migrateTheme(app))
        assertTrue(app.getString(R.string.r2_diag_jitter, 1.25).contains(Regex("1[,.]3")))

        val legacy = util.getLists(app).first { it.id == "youtube" }
        assertFalse(factory.any { it.id == legacy.id })
        assertEquals(legacy, util.catalog(util.getLists(app), setOf(legacy.id)).first { it.id == legacy.id })
        assertTrue(util.updateList(app, legacy.id, "Personal archive", listOf("private.example")))
        assertTrue(util.addList(app, "My lists", listOf("example.org")))
        util.resetLists(app)
        val reset = util.catalog(util.getLists(app))
        assertEquals(6, reset.count { it.id in util.factoryNames })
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
            assertFalse(descendants(root).filterIsInstance<TextView>()
                .any { it.text == activity.getText(R.string.r2_profile_manage) })
            val profile = root.findViewWithTag<View>("manual-profile")
            assertTrue(profile.performClick())
            val picker = ShadowDialog.getLatestDialog() as AlertDialog
            val index = (0 until picker.listView.count).first {
                picker.listView.adapter.getItem(it).toString() == activity.getString(R.string.r2_profile_manage)
            }
            picker.listView.performItemClick(picker.listView.adapter.getView(index, null, picker.listView), index, index.toLong())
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

    @Test fun factoryNamesMigrateWithoutBreakingHistoricReferences() {
        val context = RuntimeEnvironment.getApplication()
        val catalog = io.github.romanvht.byedpi.utility.DomainListUtils
        catalog.syncLists(context)
        val before = catalog.getAllLists(context)
        val factory = before.filter { it.id in catalog.factoryNames }
        assertEquals(catalog.factoryNames.values.toSet(), factory.map { it.name }.toSet())
        val youtube = factory.single { it.id == "youtube_universal" }
        val publishedAdditions = listOf("yt4.ggpht.com", "oauth2.googleapis.com", "returnyoutubedislikeapi.com",
            "sponsor.ajay.app", "dearrow-thumb.ajay.app", "raw.githubusercontent.com", "api.aisloplist.com")
        assertEquals(publishedAdditions, youtube.domains.takeLast(7))
        assertEquals(29, youtube.domains.toSet().size)
        val targets = youtube.researchResources()
        assertEquals(87, targets.size * ResearchProfile.balanced.repeats)
        assertEquals(mapOf("core" to 7, "images" to 5, "video" to 11, "morphe-extra" to 4, "morphe-support" to 2),
            targets.groupingBy { it.category }.eachCount())
        val export = before.map {
            when (it.id) {
                youtube.id -> it.copy(name = "YouTube Universal", domains = it.domains.dropLast(7))
                "telegram_universal" -> it.copy(name = "My Telegram", isModified = true)
                else -> it
            }
        }
        catalog.saveLists(context, export)
        repeat(2) { catalog.syncLists(context) }
        val migrated = catalog.getLists(context)
        assertEquals(before.map { it.id }, migrated.map { it.id })
        assertEquals(before.map { it.domains }, migrated.map { it.domains })
        assertEquals("YouTube", migrated.single { it.id == youtube.id }.name)
        assertEquals("My Telegram", migrated.single { it.id == "telegram_universal" }.name)
        val refs = catalog.hostListReferences(migrated)
        assertEquals(youtube.domains, catalog.resolveHostList(refs, "YouTube Universal"))
        assertEquals(youtube.domains, catalog.resolveHostList(refs, "youtube_universal"))
        assertEquals(migrated.single { it.id == "youtube" }.domains, catalog.resolveHostList(refs, "YouTube"))
    }

    @Test fun researchResetClearsOnlyCurrentDraftAndDoesNotRestoreOlderRuns() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val store = ResearchStore(app)
        val time = System.currentTimeMillis()
        val archived = report(time - 500, improve = false, ResearchOutcome.TARGET)
        val draft = report(time - 100, improve = false, ResearchOutcome.PAUSED)
        val improvement = report(time - 50, improve = true, ResearchOutcome.STOPPED)
        listOf(archived, draft, improvement).forEach { store.write(it) }
        store.resetCurrent(draft)

        val reopened = ResearchStore(app)
        assertTrue(reopened.history(false, currentOnly = true).isEmpty())
        assertEquals(archived.id, reopened.history(false).single().id)
        assertEquals(improvement.id, reopened.history(true, currentOnly = true).single().id)
        reopened.write(draft)
        assertEquals(archived.id, reopened.history(false).single().id)

        val next = report(time + 100, improve = false, ResearchOutcome.TIME)
        reopened.write(next)
        assertEquals(next.id, reopened.history(false, currentOnly = true).single().id)
        reopened.resetCurrent(next, now = time + 10_000)
        assertTrue(reopened.history(false, currentOnly = true).isEmpty())
        assertEquals(setOf(archived.id, next.id), reopened.history(false).map { it.id }.toSet())
    }

    @Test fun memoryImportIsIdempotentAndRollbackKeepsLaterLocalEvidence() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val file = File(context.noBackupFilesDir, "benchmark-v1/runs/${UUID.randomUUID()}/scratch/test-adaptive-memory.db")
        check(file.parentFile!!.mkdirs())
        val memory = io.github.romanvht.byedpi.lab.AdaptiveMemoryStore.benchmark(context, file)
        val fixture = io.github.romanvht.byedpi.lab.AdaptiveKnowledgeTest
        val knowledge = io.github.romanvht.byedpi.lab.KnowledgePackage("fixture", listOf(fixture.observation()))
        val merge = io.github.romanvht.byedpi.lab.KnowledgeImportMode.MERGE
        val source = memory.epoch()
        val report = fixture.report()
        val sample = report.plan.resources.single()
        val row = io.github.romanvht.byedpi.lab.ResearchMeasurement("-s9", null, 1,
            io.github.romanvht.byedpi.lab.ResearchPhase.COMPARISON, ResearchProfile.quick,
            listOf(io.github.romanvht.byedpi.lab.ResearchProbe(sample.url, sample.category, 10, true)),
            "test", 0, report.plan.resources, io.github.romanvht.byedpi.lab.ADAPTIVE_SCORING_VERSION)

        assertEquals(1, memory.importPackage(knowledge, merge))
        assertEquals(0, memory.importPackage(knowledge, merge))
        assertEquals(io.github.romanvht.byedpi.lab.MemoryWriteResult.ROUTE_UNVERIFIED, memory.record(row, report, 0, source))
        assertEquals(1, memory.summary().observations)
        memory.recordBenchmarkFixture(row, report, 0, source)
        assertEquals(2, memory.summary().observations)
        assertTrue(memory.rollback())
        assertEquals(1, memory.summary().observations)
        assertEquals(0, memory.summary().imported)

        val prefs = context.getPreferences()
        prefs.edit().putString("fixture", "value").commit()
        prefs.edit().clear().commit()
        val reopened = io.github.romanvht.byedpi.lab.AdaptiveMemoryStore.benchmark(context, file)
        assertEquals(1, reopened.summary().observations)
        reopened.clear()
        memory.recordBenchmarkFixture(row, report, 1, source)
        assertEquals(0, reopened.summary().observations)
        assertFalse(reopened.rollback())
    }

    @Test fun localHypothesisIngestionIsIdempotentSeparateAndEpochBound() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val file = File(app.noBackupFilesDir, "benchmark-v1/runs/${UUID.randomUUID()}/scratch/test-adaptive-memory.db")
        check(file.parentFile!!.mkdirs())
        val memory = io.github.romanvht.byedpi.lab.AdaptiveMemoryStore.benchmark(app, file)
        val fixture = io.github.romanvht.byedpi.lab.LocalKnowledgeFixture
        val epoch = memory.epoch()
        val initial = fixture.report(epoch = epoch)
        val origin = fixture.origin()
        val screen = fixture.row(initial, origin, ResearchPhase.SCREENING)
        val first = fixture.row(initial, origin, ResearchPhase.VALIDATION)
        val second = fixture.row(initial, origin, ResearchPhase.VALIDATION)
        val report = initial.copy(measurements = listOf(screen, first, second))
        assertTrue(memory.ingestLocal(report, epoch))
        assertTrue(memory.ingestLocal(report, epoch))
        assertEquals(3, memory.localSummary().observations)
        assertEquals(1, memory.localSummary().revalidated)
        assertEquals(0, memory.summary().observations)
        val diagnostics = checkNotNull(memory.readExistingEvidenceSummary())
        assertEquals(4, diagnostics.databaseSchema)
        assertEquals(3, diagnostics.localHypotheses?.observations)
        assertEquals(1, diagnostics.localHypotheses?.revalidated)
        assertEquals(0, diagnostics.totals.observations)
        assertEquals(0, diagnostics.routeVerified)
        assertEquals(io.github.romanvht.byedpi.lab.MemoryWriteResult.ROUTE_UNVERIFIED,
            memory.record(screen, report, 0, epoch))
        val next = fixture.report(epoch = epoch)
        val nextScreen = fixture.row(next, fixture.origin(), ResearchPhase.SCREENING)
        val advice = memory.shadowForResearch(next.copy(measurements = listOf(nextScreen)), nextScreen, ResearchProfile.quick, 1001L)
        assertEquals(io.github.romanvht.byedpi.lab.KnowledgeLevel.L2, advice?.level)
        assertEquals(1, advice?.independentRuns)
        memory.clear()
        assertFalse(memory.ingestLocal(report, epoch))
        assertEquals(0, memory.localSummary().observations)
        assertEquals(0, memory.localSummary().revalidated)
        val cleared = checkNotNull(memory.readExistingEvidenceSummary())
        assertEquals(0, cleared.localHypotheses?.observations)
        assertEquals(0, cleared.localHypotheses?.revalidated)
    }

    @Test fun conflictingKnowledgeIdentityCannotChangeMemoryInMergeOrReplace() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val memory = io.github.romanvht.byedpi.lab.AdaptiveMemoryStore(context)
        val fixture = io.github.romanvht.byedpi.lab.AdaptiveKnowledgeTest
        val established = fixture.observation()
        val conflict = established.copy(p50Ms = 21, p95Ms = 21)
        val newEntry = established.copy(id = "f".repeat(64))
        val original = io.github.romanvht.byedpi.lab.KnowledgePackage("original", listOf(established))
        assertEquals(1, memory.importPackage(original, KnowledgeImportMode.MERGE))
        val before = memory.export()
        val history = memory.importHistory()
        for (mode in KnowledgeImportMode.entries) {
            val rejected = runCatching { memory.importPackage(
                io.github.romanvht.byedpi.lab.KnowledgePackage("collision", listOf(newEntry, conflict)), mode)
            }.exceptionOrNull()
            assertTrue(rejected is KnowledgeIdentityConflict)
            assertArrayEquals(before, memory.export())
            assertEquals(history, memory.importHistory())
        }
    }

    @Test fun memoryMigrationPreservesLegacyRowsAndTheirRollbackWithoutGrantingRouteTrust() = runBlocking {
        verifyMemoryMigration(1)
    }

    @Test fun memoryMigrationPreservesVersionTwoProvenanceAndAddsAnEmptyPairStore() = runBlocking {
        verifyMemoryMigration(2)
    }

    private suspend fun verifyMemoryMigration(version: Int) {
        val context = RuntimeEnvironment.getApplication()
        val file = File(context.noBackupFilesDir, "adaptive-memory-v1.db")
        val legacy = io.github.romanvht.byedpi.lab.AdaptiveKnowledgeTest.observation()
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val routeColumns = if (version == 2) ", build_code INTEGER, build_commit TEXT, route_context TEXT, route_evidence TEXT" else ""
            val columns = "id TEXT NOT NULL, source TEXT NOT NULL, strategy TEXT NOT NULL, context TEXT NOT NULL, imported INTEGER NOT NULL, data TEXT NOT NULL$routeColumns, PRIMARY KEY (id, source)"
            db.execSQL("CREATE TABLE observations ($columns)")
            db.execSQL("CREATE TABLE snapshot_observations ($columns)")
            db.execSQL("CREATE TABLE memory_identity (source TEXT NOT NULL)")
            db.execSQL("CREATE TABLE memory_snapshot (exists_flag INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE import_log (package_id TEXT NOT NULL, time INTEGER NOT NULL, added INTEGER NOT NULL)")
            db.execSQL("INSERT INTO memory_identity VALUES (?)", arrayOf(legacy.source))
            db.execSQL("INSERT INTO memory_snapshot VALUES (1)")
            db.execSQL("INSERT INTO observations (id, source, strategy, context, imported, data) VALUES (?, ?, ?, ?, 0, ?)",
                arrayOf(legacy.id, legacy.source, legacy.strategy, "wifi/youtube", Gson().toJson(legacy)))
            if (version == 2) db.execSQL("UPDATE observations SET build_code=1837, build_commit='0123456', route_context='test', route_evidence='old-attestation'")
            db.execSQL("INSERT INTO snapshot_observations SELECT * FROM observations")
            db.version = version
        }
        val memory = io.github.romanvht.byedpi.lab.AdaptiveMemoryStore(context)
        val before = checkNotNull(memory.readExistingEvidenceSummary())
        assertEquals(version, before.databaseSchema)
        assertNull(before.localHypotheses)
        android.database.sqlite.SQLiteDatabase.openDatabase(file.path, null,
            android.database.sqlite.SQLiteDatabase.OPEN_READONLY).use { db -> assertEquals(version, db.version) }
        assertEquals(if (version == 2) 0 else 1, before.localWithoutProvenance)
        assertEquals(if (version == 2) 1 else 0, before.routeVerified)
        assertEquals(before.totals.observations, memory.evidenceSummary().totals.observations)
        assertTrue(memory.rollback())
        val after = memory.evidenceSummary()
        assertEquals(before.localWithoutProvenance, after.localWithoutProvenance)
        assertEquals(before.routeVerified, after.routeVerified)
        assertEquals(0, memory.pairedSummary().comparisons)
        val roundtrip = io.github.romanvht.byedpi.lab.KnowledgePackageCodec.decode(memory.export().inputStream())
        assertEquals(listOf(legacy), roundtrip.observations)
    }

    @Test fun homeSelectsSavedStrategyInsideFolderWithoutStartingVpn() {
        val app = RuntimeEnvironment.getApplication()
        val preferences = app.getPreferences()
        preferences.edit().putBoolean("auto_connect", false).commit()
        val catalog = HistoryUtils(app)
        val folderName = "Test folder ${UUID.randomUUID()}"
        assertTrue(catalog.saveFolder(null, folderName, null))
        val folder = catalog.readFolders().single { it.name == folderName }
        val strategyName = "Saved strategy"
        catalog.storeStrategy(folder.id, strategyName, null, "-s1", null)
        val saved = catalog.getHistory().single { it.folderId == folder.id }
        val originalRouting = preferences.getString("applist_type", "disable")

        Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            fun text(value: CharSequence): TextView = descendants(activity.window.decorView)
                .filterIsInstance<TextView>().first { it.text == value }
            fun clickRow(value: CharSequence) {
                val view = generateSequence<View>(text(value)) { it.parent as? View }.first { it.isClickable }
                assertTrue(view.performClick())
            }
            clickRow(folderName)
            clickRow(strategyName)
            assertEquals(saved.id, catalog.selectedCommand()?.id)
            assertEquals("-s1", catalog.selectedCommand()?.text)
            assertEquals(originalRouting, preferences.getString("applist_type", "disable"))
            assertEquals(AppStatus.Halted, appStatus.first)
            assertNotNull(text(activity.getString(R.string.r5_library_selected)))
            assertNull(shadowOf(activity).nextStartedActivity)
        }
    }

    @Test fun quickPickerAddsFromLibraryAndLeavesWorkingStrategyUntouched() {
        val context = RuntimeEnvironment.getApplication()
        val library = HistoryUtils(context)
        assertTrue(library.saveFolder(null, "Video", null))
        val folder = library.readFolders().single { it.name == "Video" }
        val chosen = "-s1 -A h,t"
        library.storeStrategy(folder.id, "Test preset", null, chosen, null)
        assertEquals("  -s3\n$chosen", mergeStrategyDraft("  -s3\n", listOf(chosen, chosen), false))
        assertEquals(chosen, mergeStrategyDraft("-s3", listOf(chosen, chosen), true))
        val selected = library.selectedCommand()
        Robolectric.buildActivity(TestActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val button = descendants(activity.window.decorView).filterIsInstance<TextView>()
                .first { it.text.toString() == activity.getString(R.string.r8_picker_title) }
            assertTrue(button.performClick())
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            val list = descendants(checkNotNull(dialog.window).decorView).filterIsInstance<android.widget.ListView>()
                .first { it.adapter != null }
            val index = (0 until list.count).single { list.adapter.getItem(it).toString().contains("Test preset") }
            val row = list.adapter.getView(index, null, list) as android.widget.CheckedTextView
            assertEquals("Video · Test preset\n$chosen", row.text.toString())
            assertTrue(row.maxLines >= 2)
            assertNull(row.ellipsize)
            assertTrue(list.performItemClick(row, index, list.adapter.getItemId(index)))
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            val commands = descendants(activity.window.decorView).filterIsInstance<EditText>().first()
            assertEquals(chosen, commands.text.toString().lineSequence().last())
            assertFalse(TestService.isRunning)
            assertEquals(selected, library.selectedCommand())
        }
    }

    @Test fun dnsParametersExpandAboveTheResultsAndCanApplyARealPreset() {
        Robolectric.buildActivity(LabDashboardActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            activity.findViewById<BottomNavigationView>(R.id.lab_navigation).selectedItemId = R.id.ne_dns_tab
            val window = activity.window.decorView
            fun text(resource: Int): TextView = descendants(window).filterIsInstance<TextView>()
                .first { it.text.toString() == activity.getString(resource) }
            val toolbar = activity.findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.toolbar)
            assertTrue(toolbar.menu.performIdentifierAction(R.id.dns_workspace_parameters, 0))
            for (position in 1..8) assertNotNull(window.findViewWithTag<View>("dns-preset-$position"))
            assertNotNull(window.findViewWithTag<View>("dns-resolver-count"))
            val volume = window.findViewWithTag<TextView>("dns-query-volume")
            val before = volume.text.toString()
            val quick = window.findViewWithTag<View>("dns-preset-1")
            val research = window.findViewWithTag<View>("dns-preset-8")
            assertTrue(quick.performClick())
            assertTrue(quick.isSelected)
            assertFalse(research.isSelected)
            assertNotEquals(before, volume.text.toString())
            assertEquals(View.VISIBLE, text(R.string.r5_dns_kpi_median).visibility)
            assertTrue(toolbar.menu.performIdentifierAction(R.id.dns_workspace_parameters, 0))
            assertTrue(generateSequence<View>(quick) { it.parent as? View }
                .any { it.visibility == View.GONE })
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
