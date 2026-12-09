package io.github.romanvht.byedpi.activities

import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.progressindicator.LinearProgressIndicator
import io.github.romanvht.byedpi.ui.renderOperationProgress
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.lab.DiagnosticExit
import io.github.romanvht.byedpi.lab.DiagnosticRun
import io.github.romanvht.byedpi.lab.DiagnosticSample
import io.github.romanvht.byedpi.lab.ProbeStage
import io.github.romanvht.byedpi.lab.ProbeTarget
import io.github.romanvht.byedpi.lab.ResourceKind
import io.github.romanvht.byedpi.lab.ResourceList
import io.github.romanvht.byedpi.lab.diagnosticStats
import io.github.romanvht.byedpi.lab.resourceListEditor
import io.github.romanvht.byedpi.utility.getPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class NetworkDiagnosticsActivity : BaseActivity() {
    private var exportPayload: String? = null
    private val exporter = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val json = exportPayload
        exportPayload = null
        if (uri == null || json == null) return@registerForActivityResult
        lifecycleScope.launch {
            val written = withContext(Dispatchers.IO) {
                runCatching { contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(json); true } ?: false }
                    .getOrDefault(false)
            }
            Toast.makeText(this@NetworkDiagnosticsActivity, if (written) R.string.r2_diag_saved else R.string.r2_diag_save_failed, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        exportPayload = savedInstanceState?.getString(EXPORT_KEY)
        val allowlist = intent.getBooleanExtra("allowlist", false)
        setContentView(R.layout.activity_lab)
        findViewById<View>(R.id.lab_navigation).isVisible = false
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            setTitle(if (allowlist) R.string.ne_allowlist else R.string.ne_latency)
            setNavigationIcon(R.drawable.ic_close)
            setNavigationContentDescription(android.R.string.cancel)
            setNavigationOnClickListener { finish() }
        }
        val panel = findViewById<LinearLayout>(R.id.lab_content)
        if (allowlist) AllowlistPanel.bind(this, panel) else LatencyPanel(this, panel) { json ->
            exportPayload = json
            exporter.launch("NetEvolve-latency.json")
        }.mount()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(EXPORT_KEY, exportPayload)
        super.onSaveInstanceState(outState)
    }

    private companion object { const val EXPORT_KEY = "diagnostic-export-json" }
}

private class LatencyPanel(
    activity: NetworkDiagnosticsActivity,
    private val container: LinearLayout,
    private val export: (String) -> Unit,
) : DiagnosticViews(activity) {
    private val model = ViewModelProvider(activity)[DiagnosticsModel::class.java]
    private val prefs = activity.getPreferences()
    private val routeLines = column()
    private val configuration = card()
    private val results = card()
    private val status = label("", 13f, true)
    private val progress = LinearProgressIndicator(activity).apply {
        trackColor = color(R.color.lab_border)
        setIndicatorColor(color(R.color.lab_accent))
    }
    private val button = action(R.string.r2_diag_latency_run, ::startOrStop)
    private val historyButton = action(R.string.r2_diag_history, ::showHistory)
    private val exportButton = action(R.string.r2_diag_export) { selected?.let { export(model.json(it)) } }
    private val input = resourceListEditor(activity, prefs.getString("r2-latency-targets", "example.org").orEmpty()).apply {
        setHint(R.string.r2_diag_custom_hint)
    }
    private val requests = numberField(R.string.r2_diag_requests, "r2-latency-repeats", 5)
    private val pause = numberField(R.string.r2_diag_interval, "r2-latency-interval", 250)
    private val timeout = numberField(R.string.r2_diag_timeout, "r2-latency-timeout", 3000)
    private val methods = listOf(ProbeStage.HTTP, ProbeStage.DNS, ProbeStage.TCP, ProbeStage.TLS)
    private val method = Spinner(activity).apply {
        adapter = ArrayAdapter(
            activity, android.R.layout.simple_spinner_dropdown_item,
            listOf(R.string.r2_diag_method_http, R.string.r2_diag_method_dns, R.string.r2_diag_method_tcp, R.string.r2_diag_method_tls)
                .map { activity.getString(it) },
        )
        setSelection(prefs.getInt("r2-latency-method", 0).coerceIn(methods.indices))
        minimumHeight = dp(48)
    }
    private val plot = LatencyPlot(activity)
    private var active: DiagnosticRun? = null
    private var selected: DiagnosticRun? = null
    private var showingHistory = false

    fun mount() {
        val root = column()
        container.addView(root)
        val route = card()
        route.addView(label(activity.getString(R.string.r2_diag_connection), 16f, true))
        route.addView(routeLines)
        root.addView(route, blockParams())

        configuration.addView(label(activity.getString(R.string.r2_diag_parameters), 16f, true))
        configuration.addView(input)
        configuration.addView(action(R.string.r2_diag_research_preset) {
            input.setText(activity.assets.open("round2_allowlist/latency_research.txt").bufferedReader().use { it.readText().trim() })
        })
        configuration.addView(method)
        configuration.addView(label(activity.getString(R.string.audit_latency_protocols), 12f).muted())
        val numbers = LinearLayout(activity)
        listOf(requests, pause, timeout).forEach {
            numbers.addView(it, LinearLayout.LayoutParams(0, -2, 1f))
        }
        configuration.addView(numbers)
        val controls = LinearLayout(activity)
        listOf(button, historyButton, exportButton).forEach {
            controls.addView(it, LinearLayout.LayoutParams(0, -2, 1f))
        }
        if (activity.resources.configuration.screenWidthDp >= 720) {
            val split = LinearLayout(activity)
            split.addView(configuration, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(10) })
            split.addView(results, LinearLayout.LayoutParams(0, -2, 1.2f))
            root.addView(controls, blockParams())
            root.addView(status, blockParams())
            root.addView(progress, blockParams())
            root.addView(split, blockParams())
        } else {
            root.addView(configuration, blockParams())
            root.addView(controls, blockParams())
            root.addView(status, blockParams())
            root.addView(progress, blockParams())
            root.addView(results, blockParams())
        }

        render(null)
        observe(root) {
            model.state.collect { run ->
                active = run
                if (run != null) {
                    showingHistory = false
                    render(run)
                }
            }
        }
        observe(root) {
            model.latencyHistory.collect {
                historyButton.isEnabled = it.isNotEmpty()
                if (active == null && !showingHistory) render(it.firstOrNull())
            }
        }
        observe(root) {
            routeChanges().collect { showRoute(selected) }
        }
    }

    private fun startOrStop() {
        if (active != null && active?.exit == null) {
            model.stop()
            return
        }
        val parsed = ResourceList.parse(input.text.toString(), ResourceKind.HTTP)
        if (parsed.invalidLines.isNotEmpty() || parsed.entries.isEmpty() || parsed.entries.size > 24) {
            input.error = if (parsed.invalidLines.isNotEmpty()) activity.getString(
                R.string.r2_diag_invalid_lines, parsed.invalidLines.joinToString(", "),
            ) else activity.getString(R.string.r2_diag_resource_limit, 24)
            return
        }
        val repetitions = readNumber(requests, 1..30) ?: return
        val interval = readNumber(pause, 0..5000) ?: return
        val limit = readNumber(timeout, 250..10_000) ?: return
        val phase = methods[method.selectedItemPosition]
        if (phase == ProbeStage.TLS && parsed.entries.any { ProbeTarget.parse(it)?.secure != true }) {
            input.error = activity.getString(R.string.r2_diag_tls_requires_https)
            return
        }
        if (parsed.entries.size * repetitions > 120) {
            requests.error = activity.getString(R.string.r2_diag_attempt_limit, 120)
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            showNetworkError(status)
            return
        }
        if (!model.startLatency(parsed.entries, repetitions, limit, interval, phase)) {
            showNetworkError(status)
            return
        }
        prefs.edit().putString("r2-latency-targets", parsed.entries.joinToString("\n"))
            .putInt("r2-latency-repeats", repetitions)
            .putInt("r2-latency-interval", interval)
            .putInt("r2-latency-timeout", limit)
            .putInt("r2-latency-method", method.selectedItemPosition)
            .apply()
    }

    private fun readNumber(input: EditText, range: IntRange): Int? {
        val value = input.text.toString().trim().toIntOrNull()
        if (value == null || value !in range) {
            input.error = activity.getString(R.string.r2_diag_numeric_range, range.first, range.last)
            return null
        }
        return value
    }

    private fun numberField(title: Int, key: String, default: Int): EditText = EditText(activity).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        setHint(title)
        contentDescription = activity.getString(title)
        setText(prefs.getInt(key, default).toString())
        setSingleLine()
    }

    private fun showRoute(run: DiagnosticRun?) {
        val route = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) model.currentRoute() else null
        drawRoute(routeLines, route, run?.route)
    }

    private fun render(run: DiagnosticRun?) {
        selected = run
        button.setText(if (active != null && active?.exit == null) R.string.r2_diag_stop else R.string.r2_diag_latency_run)
        progress.renderOperationProgress(run != null && run.exit == null, run?.samples?.size?.toLong() ?: 0L, run?.expectedCount?.toLong())
        exportButton.isEnabled = run != null && run.exit != null
        historyButton.isEnabled = model.latencyHistory.value.isNotEmpty()
        showRoute(run)
        results.removeAllViews()
        results.addView(label(activity.getString(R.string.r2_diag_latency_results), 16f, true))
        if (run == null) {
            status.text = ""
            results.addView(label(activity.getString(R.string.r2_diag_no_measurements), 14f).muted())
            return
        }
        val state = when (run.exit) {
            DiagnosticExit.DONE -> R.string.r2_diag_complete
            DiagnosticExit.STOPPED -> R.string.r2_diag_stopped
            DiagnosticExit.NETWORK_CHANGED -> R.string.r2_diag_changed
            DiagnosticExit.FAILED -> R.string.r2_diag_failed
            null -> R.string.r2_diag_in_progress
        }
        status.text = activity.getString(state) + " · " + activity.getString(
            R.string.r2_diag_progress_date, run.samples.size, run.expectedCount, date(run.startedAt),
        )
        val failures = run.samples.count { !it.result.successful }
        val summary = if (run.samples.isEmpty()) activity.getString(R.string.r2_diag_no_measurements) else activity.getString(
            R.string.r2_diag_failures, failures, run.samples.size, failures * 100 / run.samples.size,
        )
        results.addView(label(summary, 14f).muted())
        (plot.parent as? LinearLayout)?.removeView(plot)
        plot.samples = run.samples
        plot.contentDescription = activity.getString(R.string.r2_diag_chart)
        if (run.samples.isNotEmpty()) results.addView(plot, LinearLayout.LayoutParams(-1, dp(135)))
        val phases = ProbeStage.entries.filter { stage -> run.samples.any { stage in it.result.times } }
        for (stage in phases) {
            val statistics = diagnosticStats(run.samples, stage) ?: continue
            val line = activity.getString(
                R.string.r2_diag_latency_stats, stage.name, statistics.p50, statistics.p95, statistics.minimum, statistics.maximum,
            )
            results.addView(label(line, 13f, true).apply { setTextColor(plot.phaseColor(stage)) })
            val jitter = statistics.meanSuccessiveDifference
            if (jitter?.isFinite() == true) {
                results.addView(label(activity.getString(R.string.r2_diag_jitter, jitter), 12f).muted())
            }
        }
        if (phases.isNotEmpty()) results.addView(label(activity.getString(R.string.r2_diag_jitter_formula), 11f).muted())
        for ((resource, samples) in run.samples.groupBy(DiagnosticSample::resource)) {
            val toggle = label("$resource  ›", 14f, true).apply {
                minHeight = dp(42)
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            val detail = label(samples.sortedBy(DiagnosticSample::attempt).joinToString("\n", transform = ::sampleText), 12f).muted().apply {
                isVisible = false
            }
            toggle.setOnClickListener { detail.isVisible = !detail.isVisible }
            results.addView(toggle)
            results.addView(detail)
        }
    }

    private fun showHistory() {
        val choices = model.latencyHistory.value
        if (choices.isEmpty()) return
        AlertDialog.Builder(activity)
            .setTitle(R.string.r2_diag_history)
            .setItems(choices.map { run ->
                "${date(run.startedAt)} · ${run.method.name} · ${run.samples.size}/${run.expectedCount}"
            }.toTypedArray()) { _, position ->
                showingHistory = true
                render(choices[position])
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}

private class LatencyPlot(context: android.content.Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var samples: List<DiagnosticSample> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    fun phaseColor(stage: ProbeStage) = ContextCompat.getColor(context, when (stage) {
        ProbeStage.DNS -> R.color.lab_accent
        ProbeStage.TCP -> R.color.lab_success
        ProbeStage.TLS -> R.color.r2_diag_secondary
        ProbeStage.HTTP -> R.color.r2_diag_warning
    })

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (samples.isEmpty()) return
        val density = resources.displayMetrics.density
        val left = 26 * density
        val right = width - 10 * density
        val top = 14 * density
        val bottom = height - 19 * density
        if (right <= left || bottom <= top) return
        paint.strokeWidth = density
        paint.color = ContextCompat.getColor(context, R.color.lab_border)
        for (step in 0..4) {
            val y = top + (bottom - top) * step / 4
            canvas.drawLine(left, y, right, y, paint)
        }
        val maximum = samples.flatMap { it.result.times.values }.maxOrNull()?.coerceAtLeast(1) ?: 1L
        paint.textSize = 9 * resources.displayMetrics.scaledDensity
        paint.color = ContextCompat.getColor(context, R.color.lab_muted)
        canvas.drawText(maximum.toString(), 0f, top, paint)
        canvas.drawText("0", 0f, bottom, paint)
        val slots = samples.size.coerceAtLeast(2)
        for (phase in ProbeStage.entries) {
            paint.color = phaseColor(phase)
            paint.strokeWidth = 2 * density
            var previous: Pair<Float, Float>? = null
            for ((index, sample) in samples.withIndex()) {
                val duration = sample.result.times[phase]
                if (duration == null) {
                    previous = null
                    continue
                }
                val x = left + (right - left) * index / (slots - 1)
                val y = bottom - (bottom - top) * duration.toFloat() / maximum
                previous?.let { (lastX, lastY) -> canvas.drawLine(lastX, lastY, x, y, paint) }
                canvas.drawCircle(x, y, 2.4f * density, paint)
                previous = x to y
            }
        }
        paint.color = ContextCompat.getColor(context, R.color.lab_muted)
        canvas.drawText("1", left, height - 3 * density, paint)
        val total = samples.size.toString()
        canvas.drawText(total, right - paint.measureText(total), height - 3 * density, paint)
    }
}
