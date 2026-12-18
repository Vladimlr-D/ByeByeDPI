package io.github.romanvht.byedpi.services

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.activities.LabResearchActivity
import io.github.romanvht.byedpi.data.STOP_ACTION
import io.github.romanvht.byedpi.diagnostics.ResearchEntry
import io.github.romanvht.byedpi.lab.ResearchOutcome
import io.github.romanvht.byedpi.lab.ResearchPhase
import io.github.romanvht.byedpi.lab.ResearchStatus

/** Only presentation fields. ResearchStatus has no independently published confirmed rating.
 * Never derive it from score, target, provisional candidates or the ratio of successful probes. */
internal data class ResearchNotice(
    val improve: Boolean,
    val label: Int,
    val saved: Int?,
    val ongoing: Boolean,
    val canOpen: Boolean = true,
    val checkedCandidates: Int? = null,
) {
    companion object {
        const val INTERVAL_MS = 5_000L

        fun eligible(fromLab: Boolean, manual: Boolean, seconds: Int?) =
            fromLab && !manual && (seconds == null || seconds >= 60)

        fun active(status: ResearchStatus, runId: String): ResearchNotice? {
            val current = status.report ?: return null
            if (!status.running || current.isManual || current.id != runId ||
                status.elapsedClock?.let { it.runId != runId } == true) return null
            return ResearchNotice(
                improve = current.plan.improve,
                label = when {
                    status.stopping -> R.string.r2_stopping
                    status.pausing -> R.string.r4_pausing
                    status.recovering -> R.string.r7_research_recovery
                    else -> when (status.phase) {
                        ResearchPhase.CONTROL -> R.string.r2_control
                        ResearchPhase.SCREENING -> R.string.r2_screening
                        ResearchPhase.VALIDATION -> R.string.r2_validation
                        ResearchPhase.COMPARISON -> R.string.r2_comparison
                        else -> R.string.r2_running
                    }
                },
                saved = current.probesUsed, ongoing = true, checkedCandidates = current.candidatesChecked)
        }

        fun finished(improve: Boolean, outcome: ResearchOutcome?, saved: Int?, clean: Boolean) =
            ResearchNotice(improve, when {
                saved == null -> R.string.live_not_saved
                !clean -> R.string.live_unconfirmed_stop
                else -> when (outcome) {
                    ResearchOutcome.TARGET -> R.string.live_target
                    ResearchOutcome.TIME -> R.string.r2_time
                    ResearchOutcome.BUDGET -> R.string.r2_budget
                    ResearchOutcome.RESPONSE_BUDGET -> R.string.audit_response_budget_reached
                    ResearchOutcome.EXHAUSTED -> R.string.r2_exhausted
                    ResearchOutcome.STOPPED -> R.string.r2_stopped
                    ResearchOutcome.PAUSED -> R.string.r2_paused
                    ResearchOutcome.NETWORK_CHANGED, ResearchOutcome.INFRASTRUCTURE -> R.string.live_interrupted
                    else -> R.string.r2_interrupted
                }
            }, saved, ongoing = false, canOpen = saved != null)
    }

    fun requestPromotion(sdk: Int, allowed: Boolean) = ongoing && sdk >= 36 && allowed

    fun build(context: Context, channel: String, startWallMs: Long, sdk: Int, allowed: Boolean): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.r2_research_title))
            .setContentText(if (saved == null) context.getString(label)
                else context.getString(R.string.live_status, context.getString(label), saved))
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
        if (ongoing && saved != null && checkedCandidates != null) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(
                context.getString(R.string.live_run_counts, context.getString(label), saved, checkedCandidates)))
        }
        if (canOpen) {
            val route = when {
                !ongoing -> ResearchEntry.REPORT
                improve -> ResearchEntry.IMPROVE
                else -> ResearchEntry.CREATE
            }
            val intent = Intent(context, LabResearchActivity::class.java)
                .putExtra("improve", improve)
                .putExtra(LabResearchActivity.ENTRY_ROUTE, route.name)
                .putExtra(LabResearchActivity.EXTRA_TOP, true)
            val open = PendingIntent.getActivity(context, if (ongoing) 41 else 42, intent, flags)
            builder.setContentIntent(open).addAction(0, context.getString(
                if (ongoing) R.string.live_open_run else R.string.live_open_report), open)
        }
        if (ongoing) {
            builder.setWhen(startWallMs).setShowWhen(true).setUsesChronometer(true)
                .addAction(0, context.getString(R.string.test_stop), PendingIntent.getService(context, 0,
                    Intent(context, TestService::class.java).setAction(STOP_ACTION), PendingIntent.FLAG_IMMUTABLE))
            if (requestPromotion(sdk, allowed)) builder.setRequestPromotedOngoing(true)
        }
        return builder.build()
    }
}
