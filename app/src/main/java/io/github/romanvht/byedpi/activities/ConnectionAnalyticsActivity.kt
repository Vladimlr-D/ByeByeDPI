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
import io.github.romanvht.byedpi.ui.guideHelp
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import io.github.romanvht.byedpi.lab.monitorResources
import io.github.romanvht.byedpi.utility.DomainListUtils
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
        ui.add(settingsCard, ui.row().apply {
            addView(ui.label(getText(R.string.r3_monitor_settings), bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(guideHelp(this@ConnectionAnalyticsActivity, "stability"), LinearLayout.LayoutParams(ui.dp(54), -2))
        })
        val enabled = CheckBox(this).apply { setText(R.string.r3_monitor_enable); isEnabled = false }
        val background = CheckBox(this).apply { setText(R.string.r3_monitor_background); isEnabled = false }
        settingsCard.addView(enabled)
        settingsCard.addView(background)
        ui.add(settingsCard, ui.actionRow(R.drawable.ic_autorenew, getText(R.string.r3_monitor_refresh)) {
            lifecycleScope.launch(Dispatchers.IO) { store.editSettings { it.copy(refreshAt = System.currentTimeMillis()) } }
        })
        ui.add(settingsCard, ui.actionRow(R.drawable.ic_folder, getText(R.string.r4_monitor_catalog)) {
            lifecycleScope.launch {
                val (settings, catalog) = withContext(Dispatchers.IO) {
                    store.settings() to DomainListUtils.catalog(DomainListUtils.getLists(this@ConnectionAnalyticsActivity))
                }
                val selected = settings.targetListIds.orEmpty().toMutableSet()
                AlertDialog.Builder(this@ConnectionAnalyticsActivity).setTitle(R.string.r4_monitor_catalog)
                    .setMultiChoiceItems(catalog.map { it.name }.toTypedArray(),
                        catalog.map { it.id in selected }.toBooleanArray()) { _, index, checked ->
                        if (checked) selected.add(catalog[index].id) else selected.remove(catalog[index].id)
                    }.setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        lifecycleScope.launch {
                            if (monitorResources(selected, catalog).size > 200) {
                                android.widget.Toast.makeText(this@ConnectionAnalyticsActivity,
                                    R.string.r2_invalid_resources, android.widget.Toast.LENGTH_LONG).show()
                            } else withContext(Dispatchers.IO) {
                                store.editSettings { it.copy(targetListIds = selected.toSet(),
                                    refreshAt = System.currentTimeMillis()) }
                            }
                        }
                    }.show()
            }
        }, 4)
        ui.add(settingsCard, ui.actionRow(R.drawable.r2_latency, getText(R.string.r10_monitor_archive_interval)) {
            lifecycleScope.launch {
                val minutes = listOf(1, 5, 15, 30, 60, 180)
                val current = withContext(Dispatchers.IO) { store.settings().intervalMinutes ?: 5 }
                AlertDialog.Builder(this@ConnectionAnalyticsActivity).setTitle(R.string.r10_monitor_archive_interval)
                    .setSingleChoiceItems(minutes.map { getString(R.string.r3_smart_minutes, it.toString()) }.toTypedArray(),
                        minutes.indexOf(current)) { dialog, index ->
                        dialog.dismiss()
                        lifecycleScope.launch(Dispatchers.IO) {
                            store.editSettings { it.copy(intervalMinutes = minutes[index], refreshAt = System.currentTimeMillis()) }
                        }
                    }.setNegativeButton(android.R.string.cancel, null).show()
            }
        }, 4)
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
                    store.editSettings { it.copy(enabled = enabledValue, background = backgroundValue) }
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
                        val observed = info.endpointObservations
                        ui.add(results, ui.label(getString(R.string.r10_monitor_http_history,
                            label(observed?.resourceAvailability), label(observed?.resourceRepeatability),
                            observed?.httpStatusLatencyP50Ms?.toString() ?: "—"), 13), 5)
                        ui.add(results, ui.label(getString(R.string.r3_monitor_statistics, label(info.availability),
                            label(info.stability), info.latencyP50Ms?.toString() ?: "—", info.latencyP95Ms?.toString() ?: "—")), 5)
                        if (info.latencyP95LowConfidence) ui.add(results,
                            ui.label(getString(R.string.r5_p95_sample, info.successfulProbes), 12, R.color.lab_muted), 2)
                        ui.add(results, ui.label(getString(R.string.r3_manual_results, newest.measured.total,
                            newest.measured.total, newest.measured.successes), 13), 5)
                        val sameWorker = cycles.filter { it.workerPid == newest.workerPid && it.networkHandle == newest.networkHandle &&
                            it.network == newest.network && it.strategyFingerprint == newest.strategyFingerprint &&
                            it.catalogIds == newest.catalogIds &&
                            it.measured.profile == newest.measured.profile &&
                            it.measured.expectedResources == newest.measured.expectedResources }.asReversed()
                        val trend = sameWorker.mapNotNull { it.measured.assessment().endpointObservations
                            ?.resourceAvailability?.toFloat()?.div(100) }
                        if (trend.size >= 2) {
                            ui.add(results, ui.label(getText(R.string.r10_http_availability), 12, R.color.lab_muted), 7)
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
