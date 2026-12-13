package io.github.romanvht.byedpi.ui

import android.os.SystemClock
import android.text.format.DateUtils
import android.widget.TextView
import com.google.android.material.progressindicator.LinearProgressIndicator
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.lab.ResearchStatus
import io.github.romanvht.byedpi.lab.displayElapsedMs
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive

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

    /** Observe only changes to the clock identity, not probe/worker/report events.
     * Suspend the ticker when stopped or frozen. Realign to the next second
     * after any delayed UI dispatch; never increment an artificial counter. */
    suspend fun tick(states: StateFlow<ResearchStatus>) {
        states.map { state -> state.elapsedClock?.takeIf { state.running && it.startedAtMs != null } }
            .distinctUntilChanged().collectLatest { clock ->
                if (clock == null) return@collectLatest
                while (currentCoroutineContext().isActive) {
                    refresh(states.value)
                    val elapsed = clock.elapsedAt(SystemClock.elapsedRealtime())
                    delay(1000L - elapsed % 1000L)
                }
            }
    }

    private fun refresh(status: ResearchStatus) {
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
            budget?.let { label ->
                if (it.contentDescription != label.text) it.contentDescription = label.text
            }
        }
    }
}
