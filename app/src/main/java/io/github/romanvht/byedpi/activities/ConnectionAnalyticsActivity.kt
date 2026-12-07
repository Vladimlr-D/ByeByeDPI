package io.github.romanvht.byedpi.activities

import android.os.Bundle
import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import com.google.android.material.appbar.MaterialToolbar
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.lab.ConnectionMonitorStore
import io.github.romanvht.byedpi.lab.assessment
import io.github.romanvht.byedpi.ui.R2TrendView
import io.github.romanvht.byedpi.ui.R2Ui
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

class ConnectionAnalyticsActivity : BaseActivity() {
    private val ui by lazy { R2Ui(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lab)
        findViewById<View>(R.id.lab_navigation).visibility = View.GONE
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            setTitle(R.string.r3_monitor_title)
            setNavigationIcon(R.drawable.ic_close)
            setNavigationContentDescription(android.R.string.cancel)
            setNavigationOnClickListener { finish() }
        }
        val content = findViewById<LinearLayout>(R.id.lab_content)
        val store = ConnectionMonitorStore(this)
        val settingsCard = ui.panel()
        ui.add(settingsCard, ui.label(getText(R.string.r3_monitor_settings), bold = true))
        val enabled = CheckBox(this).apply { setText(R.string.r3_monitor_enable); isEnabled = false }
        val background = CheckBox(this).apply { setText(R.string.r3_monitor_background); isEnabled = false }
        settingsCard.addView(enabled)
        settingsCard.addView(background)
        ui.add(settingsCard, ui.actionRow(R.drawable.ic_autorenew, getText(R.string.r3_monitor_refresh)) {
            lifecycleScope.launch(Dispatchers.IO) { store.saveSettings(store.settings().copy(refreshAt = System.currentTimeMillis())) }
        })
        ui.add(content, settingsCard, 6)
        val results = ui.panel()
        ui.add(content, results, 8)
        lifecycleScope.launch {
            val settings = withContext(Dispatchers.IO) { store.settings() }
            enabled.isChecked = settings.enabled
            background.isChecked = settings.background
            enabled.isEnabled = true
            background.isEnabled = true
            val change = android.widget.CompoundButton.OnCheckedChangeListener { _, _ ->
                val enabledValue = enabled.isChecked
                val backgroundValue = background.isChecked
                lifecycleScope.launch(Dispatchers.IO) {
                    store.saveSettings(store.settings().copy(enabled = enabledValue, background = backgroundValue))
                }
            }
            enabled.setOnCheckedChangeListener(change)
            background.setOnCheckedChangeListener(change)
            var lastTimestamp: Long? = null
            do {
                val cycles = withContext(Dispatchers.IO) { store.history() }
                val newest = cycles.firstOrNull()
                if (lastTimestamp != (newest?.capturedAt ?: 0L)) {
                    lastTimestamp = newest?.capturedAt ?: 0L
                    results.removeAllViews()
                    if (newest == null) ui.add(results, ui.label(getText(R.string.r2_dns_empty)))
                    else {
                        val info = newest.measured.assessment()
                        val percent = NumberFormat.getPercentInstance()
                        fun label(value: Double?) = value?.let { percent.format(it / 100) } ?: "—"
                        ui.add(results, ui.label("${newest.network} · ${DateFormat.getDateTimeInstance().format(Date(newest.capturedAt))}"))
                        ui.add(results, ui.label(getString(R.string.r3_monitor_statistics, label(info.availability),
                            label(info.repeatability), info.latencyP50Ms?.toString() ?: "—", info.latencyP95Ms?.toString() ?: "—")), 5)
                        ui.add(results, ui.label(getString(R.string.r3_manual_results, newest.measured.total,
                            newest.measured.total, newest.measured.successes), 13), 5)
                        val sameWorker = cycles.filter { it.workerPid == newest.workerPid && it.networkHandle == newest.networkHandle &&
                            it.network == newest.network }.asReversed()
                        val trend = sameWorker.mapNotNull { it.measured.assessment().availability?.toFloat()?.div(100) }
                        if (trend.size >= 2) {
                            ui.add(results, ui.label(getText(R.string.r2_availability), 12, R.color.lab_muted), 7)
                            results.addView(R2TrendView(this@ConnectionAnalyticsActivity, trend),
                                LinearLayout.LayoutParams(-1, ui.dp(85)))
                        }
                    }
                }
                delay(5_000)
            } while (true)
        }
    }
}
