package io.github.romanvht.byedpi.activities

import android.os.SystemClock
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.diagnostics.LocalTiming
import io.github.romanvht.byedpi.diagnostics.TimingPoint
import io.github.romanvht.byedpi.diagnostics.TimingSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One foreground dialog. No service, wake lock or scheduled work after dismissal. */
internal fun LabDashboardActivity.showLocalTiming(): AlertDialog {
    val dialog = AlertDialog.Builder(this)
        .setTitle(R.string.local_timing_title)
        .setMessage(R.string.local_timing_loading)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(R.string.local_timing_start, null)
        .show()
    val button = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
    button.isEnabled = false
    var job: Job? = null
    dialog.setOnDismissListener { job?.cancel() }
    fun show(result: TimingSnapshot) {
        if (!dialog.isShowing) return
        dialog.setMessage(result.summary(this))
        button.isEnabled = true
    }
    job = lifecycleScope.launch {
        show(withContext(Dispatchers.IO) { LocalTiming.read(applicationContext) })
    }
    button.setOnClickListener {
        button.isEnabled = false
        dialog.setMessage(getText(R.string.local_timing_running))
        job = lifecycleScope.launch {
            val capture = LocalTiming.start()
            val points = ArrayList<TimingPoint>(LocalTiming.SIZE)
            for (i in 0 until LocalTiming.SIZE) {
                delay(40)
                if (!dialog.isShowing) return@launch
                if (SystemClock.elapsedRealtimeNanos() - capture.started > LocalTiming.LIMIT_NS) {
                    show(TimingSnapshot("INCOMPLETE", "TIME_BUDGET"))
                    return@launch
                }
                points += LocalTiming.observe(capture.capture, i)
            }
            val result = withContext(Dispatchers.IO) {
                LocalTiming.save(applicationContext, capture.copy(points = points.toList()))
            }
            show(result)
        }
    }
    return dialog
}
