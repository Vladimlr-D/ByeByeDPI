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
import io.github.romanvht.byedpi.lab.ADAPTIVE_SCORING_VERSION
import io.github.romanvht.byedpi.lab.MeasurementValidity
import io.github.romanvht.byedpi.lab.ResearchRankedEvidence
import io.github.romanvht.byedpi.lab.ResearchReport
import io.github.romanvht.byedpi.lab.localizedResearchPercent
import io.github.romanvht.byedpi.lab.samePresentationEvidence

/** A view of the already ranked report. No assessment, ranking or history lookup here. */
internal class DisplayedHttpRating private constructor(
    private val snapshot: ResearchReport, private val percent: Double,
) {
    fun forReport(report: ResearchReport): Double? =
        percent.takeIf { snapshot.samePresentationEvidence(report) }

    companion object {
        fun from(report: ResearchReport, rows: List<ResearchRankedEvidence>): DisplayedHttpRating? {
            if (report.isManual || report.plan.contentSearchRevision != null ||
                report.algorithmVersion != ResearchReport.CURRENT_ALGORITHM) return null
            // The report orders confirmed leaders before provisional rows, independent of UI filters.
            val leader = rows.firstOrNull()?.takeIf { it.confirmed } ?: return null
            val measurement = leader.measurement
            if (measurement.phase != ResearchPhase.VALIDATION ||
                measurement.scoringVersion != ADAPTIVE_SCORING_VERSION ||
                measurement.workerTask?.let { it.runId != report.id } == true ||
                report.measurements.none { it === measurement } ||
                leader.assessment.validity != MeasurementValidity.VALID) return null
            val value = leader.assessment.networkRating ?: return null
            if (!value.isFinite() || value !in 0.0..100.0) return null
            return DisplayedHttpRating(report, value)
        }
    }
}
internal data class ResearchNotice(
    val improve: Boolean,
    val label: Int,
    val saved: Int?,
    val ongoing: Boolean,
    val canOpen: Boolean = true,
    val checkedCandidates: Int? = null,
    val httpRating: Double? = null,
) {
    companion object {
        const val INTERVAL_MS = 5_000L

        fun eligible(fromLab: Boolean, manual: Boolean, seconds: Int?) =
            fromLab && !manual && (seconds == null || seconds >= 60)

        fun active(status: ResearchStatus, runId: String, displayed: DisplayedHttpRating? = null): ResearchNotice? {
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
                httpRating = displayed?.forReport(current)?.takeUnless { status.resetting || status.restoredFromDisk },
                saved = current.probesUsed, ongoing = true, checkedCandidates = current.candidatesChecked)
        }

        fun finished(report: ResearchReport, persisted: Boolean, clean: Boolean, displayed: DisplayedHttpRating?) =
            finished(report.plan.improve, report.outcome, if (persisted) report.probesUsed else null, clean)
                .copy(httpRating = if (persisted && clean) displayed?.forReport(report) else null)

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

    fun chipText(sdk: Int, allowed: Boolean): String? = httpRating
        ?.takeIf { requestPromotion(sdk, allowed) && it.isFinite() && it in 0.0..100.0 }
        ?.let(::localizedResearchPercent)?.filterNot { it.isWhitespace() || it.category == CharCategory.FORMAT }
        ?.takeIf { it.length in 1..7 }

    fun build(context: Context, channel: String, startWallMs: Long, sdk: Int, allowed: Boolean): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val rating = httpRating?.takeIf { it.isFinite() && it in 0.0..100.0 }
            ?.let { context.getString(R.string.live_confirmed_http, localizedResearchPercent(it)) }
        val status = if (saved == null) context.getString(label)
            else context.getString(R.string.live_status, context.getString(label), saved)
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.r2_research_title))
            .setContentText(if (rating == null) status else "$status · $rating")
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
        if (ongoing && saved != null && checkedCandidates != null || rating != null) {
            val details = if (ongoing && saved != null && checkedCandidates != null)
                context.getString(R.string.live_run_counts, context.getString(label), saved, checkedCandidates)
            else status
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(
                if (rating == null) details else "$details\n$rating"))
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
            if (requestPromotion(sdk, allowed)) {
                builder.setRequestPromotedOngoing(true)
                // Short critical text takes precedence in the chip only. The card keeps the clock.
                chipText(sdk, allowed)?.let { builder.setShortCriticalText(it) }
            }
        }
        return builder.build()
    }
}
