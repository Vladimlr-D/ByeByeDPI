package io.github.romanvht.byedpi.ui

import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.lab.ResearchReport
import io.github.romanvht.byedpi.lab.ResearchStatus

/** Expert exposes actual controller fields. Never reuse another run's
 * counters or trigger ranking rebuilds on worker-only events. */
internal data class ExpertWorkerSnapshot(
    val admitted: Int?, val active: Int, val ready: Int, val busy: Int,
    val observed: Long?,
) {
    companion object {
        fun from(status: ResearchStatus, runId: String): ExpertWorkerSnapshot? {
            if (!status.running || status.report?.id != runId) return null
            return ExpertWorkerSnapshot(status.admittedWorkers, status.activeWorkers,
                status.readyWorkers, status.busyWorkers, status.liveProgress?.observedSinceStart)
        }
    }
}

internal class ResearchExpertViews {
    private var runId: String? = null
    private var live: TextView? = null
    private var last: ExpertWorkerSnapshot? = null

    fun clear() { runId = null; live = null; last = null }

    fun bind(ui: R2Ui, parent: LinearLayout, report: ResearchReport, committed: Int) {
        clear()
        runId = report.id
        val context = parent.context
        val card = ui.panel(padding = 8)
        ui.add(card, ui.label(context.getText(R.string.nps_expert_title), 13, bold = true))
        ui.add(card, ui.label(context.getString(R.string.nps_expert_contract,
            report.controlMode?.name ?: "—", report.algorithmVersion.toString(),
            report.plan.resources.size.toString()), 12, R.color.lab_muted), 3)
        ui.add(card, ui.label(context.getString(R.string.nps_expert_budget,
            committed.toString(), report.reservedProbes.toString(), report.reservedHttpBytes.toString()),
            12, R.color.lab_muted), 3)
        live = ui.label("", 12, R.color.lab_muted).apply { isVisible = false }
            .also { ui.add(card, it, 3) }
        ui.add(parent, card, 4)
    }

    fun refresh(status: ResearchStatus) {
        val label = live ?: return
        val id = runId ?: return
        val value = ExpertWorkerSnapshot.from(status, id)
        if (value == last && label.isVisible == (value != null)) return
        last = value
        label.isVisible = value != null
        label.text = value?.let {
            label.context.getString(R.string.nps_expert_workers,
                it.admitted?.toString() ?: "—", it.active.toString(),
                it.ready.toString(), it.busy.toString(), it.observed?.toString() ?: "—")
        }.orEmpty()
    }
}
