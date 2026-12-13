package io.github.romanvht.byedpi.ui

import android.os.SystemClock
import android.text.format.DateUtils
import android.widget.TextView
import com.google.android.material.progressindicator.LinearProgressIndicator
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.lab.ResearchStatus
import io.github.romanvht.byedpi.lab.displayElapsedMs

/** Main-thread view binding only; never publishes reports or rebuilds ranking rows. */
internal class ResearchElapsedViews {
    var runId: String? = null
    var value: TextView? = null
    var budget: TextView? = null
    var progress: LinearProgressIndicator? = null
    var limit: Int? = null
    var suffix: String = ""

    fun clear() {
        runId = null
        value = null
        budget = null
        progress = null
        limit = null
        suffix = ""
    }

    fun refresh(status: ResearchStatus) {
        if (runId == null || status.report?.id != runId) return
        val seconds = status.displayElapsedMs(SystemClock.elapsedRealtime()) / 1000L
        val duration = DateUtils.formatElapsedTime(seconds)
        value?.let { if (it.text.toString() != duration) it.text = duration }
        budget?.let {
            val text = it.context.getString(R.string.r2_elapsed_budget, duration,
                limit?.let { n -> DateUtils.formatElapsedTime(n.toLong()) } ?: "∞") + suffix
            if (it.text.toString() != text) it.text = text
        }
        progress?.let {
            val next = seconds.coerceIn(0L, it.max.toLong()).toInt()
            if (it.progress != next) it.progress = next
            budget?.let { label -> it.contentDescription = label.text }
        }
    }
}
