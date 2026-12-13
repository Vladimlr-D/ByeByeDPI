package io.github.romanvht.byedpi.activities

import io.github.romanvht.byedpi.ui.guideHelp
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatButton
import io.github.romanvht.byedpi.ui.R2Ui
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.progressindicator.LinearProgressIndicator
import io.github.romanvht.byedpi.ui.renderOperationProgress
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.lab.AllowlistFinding
import io.github.romanvht.byedpi.lab.ALLOWLIST_CLASSIFIER_V2
import io.github.romanvht.byedpi.lab.authenticatedReachability
import io.github.romanvht.byedpi.lab.DiagnosticExit
import io.github.romanvht.byedpi.lab.DiagnosticRoute
import io.github.romanvht.byedpi.lab.DiagnosticRun
import io.github.romanvht.byedpi.lab.DiagnosticSample
import io.github.romanvht.byedpi.lab.DiagnosticTransport
import io.github.romanvht.byedpi.lab.ProbeError
import io.github.romanvht.byedpi.lab.ResourceKind
import io.github.romanvht.byedpi.lab.ResourceList
import io.github.romanvht.byedpi.lab.classifyAllowlist
import io.github.romanvht.byedpi.lab.resourceListEditor
import io.github.romanvht.byedpi.utility.getPreferences
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

internal object AllowlistPanel {
    fun bind(activity: BaseActivity, container: LinearLayout) {
        AllowlistView(activity, container).mount()
    }
}

private class AllowlistView(activity: BaseActivity, private val container: LinearLayout) : DiagnosticViews(activity) {
    private val model = ViewModelProvider(activity)[DiagnosticsModel::class.java]
    private val prefs = activity.getPreferences()
    private var custom = loadCustom()
    private val root = column()
    private val connection = card()
    private val routeLines = column()
    private val summary = card()
    private val findingIcon = label("", 26f, true).apply { gravity = Gravity.CENTER }
    private val finding = label("", 20f, true).apply { gravity = Gravity.CENTER }
    private val explanation = label("", 12f).muted().apply { gravity = Gravity.CENTER }
    private val completedAt = label("", 12f)
    private val progress = LinearProgressIndicator(activity).apply {
        trackColor = color(R.color.lab_border)
        setIndicatorColor(color(R.color.lab_accent))
    }
    private val button = AppCompatButton(activity).apply {
        isAllCaps = false
        setTextColor(Color.WHITE)
        textSize = 14f
        elevation = dp(7).toFloat()
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xff07867a.toInt(), 0xff06413d.toInt())).apply {
            shape = GradientDrawable.OVAL
            setStroke(dp(3), color(R.color.lab_accent))
        }
        setPadding(dp(13), 0, dp(13), 0)
    }
    private val totals = listOf(label("", 16f, true), label("", 16f, true), label("", 16f, true))
    private var groups = emptyList<AllowlistGroupView>()
    private var current: DiagnosticRun? = null

    fun mount() {
        container.addView(root)
        connection.addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label(activity.getString(R.string.r2_diag_connection), 15f, true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(guideHelp(activity, "whitelist"), LinearLayout.LayoutParams(dp(54), -2))
        })
        connection.addView(routeLines)
        root.addView(connection, blockParams())
        root.addView(button, LinearLayout.LayoutParams(dp(116), dp(116)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(10)
            bottomMargin = dp(17)
        })
        root.addView(progress, blockParams())
        button.setOnClickListener {
            if (current != null && current?.exit == null) {
                model.stop()
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                if (!model.startAllowlist(custom)) showNetworkError(finding)
            }
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) button.isEnabled = false

        summary.addView(findingIcon)
        summary.addView(finding)
        summary.addView(explanation)
        summary.addView(completedAt)
        root.addView(summary, blockParams())
        root.addView(metricTiles(), blockParams())
        val sources = model.builtIn.map { it.resources } + listOf(custom)
        groups = sources.mapIndexed { index, resources ->
            AllowlistGroupView(activity, index, resources).also { root.addView(it.card, blockParams()) }
        }
        root.addView(action(R.string.r2_diag_edit_custom) { editCustom() }, blockParams())
        root.addView(action(R.string.r2_diag_history) { showHistory() }, blockParams())
        root.addView(label(activity.getString(R.string.r5_white_method), 12f).muted(), blockParams())
        showRoute(null)
        render(model.state.value?.takeIf { it.presetVersion != null } ?: model.lastAllowlist.value)
        observe(root) {
            combine(model.state, model.lastAllowlist) { live, last -> live?.takeIf { it.presetVersion != null } ?: last }
                .collect { render(it) }
        }
        observe(root) {
            routeChanges().collect { showRoute(current) }
        }
    }

    private fun metricTiles(): LinearLayout {
        val strip = LinearLayout(activity)
        val titles = listOf(R.string.r2_diag_metric_access, R.string.r2_diag_metric_latency, R.string.r2_diag_metric_share)
        for ((index, value) in totals.withIndex()) {
            val tile = card(dp(10))
            tile.addView(value)
            tile.addView(label(activity.getString(titles[index]), 12f).muted())
            strip.addView(tile, LinearLayout.LayoutParams(0, -1, 1f).apply {
                if (index > 0) marginStart = dp(6)
            })
        }
        return strip
    }

    private fun render(run: DiagnosticRun?) {
        current = run
        val inProgress = run != null && run.exit == null
        button.setText(if (inProgress) R.string.r2_diag_stop else R.string.r2_diag_run)
        progress.renderOperationProgress(inProgress, run?.samples?.size?.toLong() ?: 0L, run?.expectedCount?.toLong())
        showRoute(run)
        if (run == null) {
            completedAt.setText(R.string.r2_diag_no_measurements)
            renderFinding(R.string.r2_diag_no_measurements, R.color.lab_muted, false)
            completedAt.isVisible = false
            totals.forEach { it.text = "—" }
            groups.forEach { it.update(emptyList()) }
            return
        }

        val v2 = run.classifierVersion == ALLOWLIST_CLASSIFIER_V2
        fun reached(sample: DiagnosticSample): Boolean =
            if (v2) sample.result.authenticatedReachability() else sample.result.accessible
        completedAt.isVisible = true
        completedAt.text = activity.getString(
            R.string.r2_diag_progress_date, run.samples.size, run.expectedCount, date(run.startedAt),
        )
        when (run.exit) {
            null -> renderFinding(R.string.r2_diag_in_progress, R.color.lab_accent, false)
            DiagnosticExit.STOPPED -> renderFinding(R.string.r2_diag_stopped, R.color.lab_muted, false)
            DiagnosticExit.NETWORK_CHANGED -> renderFinding(R.string.r2_diag_changed, R.color.lab_muted, false)
            DiagnosticExit.FAILED -> renderFinding(R.string.r2_diag_failed, R.color.lab_muted, false)
            DiagnosticExit.DONE -> when (classifyAllowlist(run)) {
                AllowlistFinding.REACHABLE -> renderFinding(R.string.r2_diag_reachable, R.color.lab_success, true,
                    when {
                        v2 -> R.string.r5_white_reachable_detail
                        run.classifierVersion == null -> R.string.r3_white_reachable_detail
                        else -> R.string.r4_white_reachable_detail
                    })
                AllowlistFinding.SELECTIVE -> renderFinding(R.string.r2_diag_selective, R.color.r2_danger, false,
                    if (run.classifierVersion == null) R.string.r3_white_selective_detail else R.string.r4_white_selective_detail)
                AllowlistFinding.OFFLINE -> renderFinding(
                    if (v2) R.string.r5_white_undecided else if (run.classifierVersion == null)
                        R.string.r2_diag_insufficient else R.string.r4_white_incomplete,
                    R.color.r2_diag_warning, false, R.string.r2_diag_offline)
                AllowlistFinding.INSUFFICIENT -> {
                    val archive = run.classifierVersion == null
                    val reason = when {
                        archive && !run.route.verifiedCellular -> R.string.r3_white_noncellular
                        !archive && !run.route.directAllowlistRoute -> R.string.r4_white_direct_required
                        v2 && run.route.captivePortal == true -> R.string.r5_white_portal
                        v2 -> R.string.r5_white_undecided_detail
                        else -> R.string.r3_white_inconclusive
                    }
                    val title = if (archive) R.string.r2_diag_insufficient else if (v2 && run.samples.size == run.expectedCount)
                        R.string.r5_white_undecided else R.string.r4_white_incomplete
                    renderFinding(title,
                        R.color.r2_diag_warning, false, reason)
                }
            }
        }

        val checked = run.samples.groupBy { it.group to it.resource }
        val reachable = checked.values.count { attempts -> attempts.all(::reached) }
        val passes = run.samples.filter(::reached)
        val mean = passes.takeIf { it.isNotEmpty() }?.map { it.result.times.values.sum() }?.average()
        totals[0].text = if (checked.isEmpty()) "—" else activity.getString(R.string.r2_diag_count, reachable, checked.size)
        totals[1].text = mean?.let { activity.getString(R.string.r2_diag_ms, it.toLong()) } ?: "—"
        totals[2].text = if (checked.isEmpty()) "—" else activity.getString(
            R.string.r2_diag_percent, reachable * 100 / checked.size,
        )
        val byGroup = run.samples.groupBy(DiagnosticSample::group)
        for ((index, group) in groups.withIndex()) {
            val results = byGroup[index].orEmpty()
            if (index == CUSTOM) group.setResources((custom + run.groups.getOrNull(CUSTOM)?.resources.orEmpty()).distinct())
            group.update(results, v2)
        }
    }

    private fun renderFinding(title: Int, @ColorRes tint: Int, success: Boolean, detail: Int? = null) {
        findingIcon.text = if (success) "✓" else "◇"
        findingIcon.setTextColor(color(tint))
        finding.setText(title)
        finding.setTextColor(color(tint))
        explanation.isVisible = detail != null
        detail?.let(explanation::setText)
        summary.background = shape(color(if (success) R.color.r2_highlight_surface else R.color.lab_surface), color(tint))
    }

    private fun showHistory() {
        val history = model.allowlistHistory.value
        val active = current?.let { it.exit == null } == true
        val builder = AlertDialog.Builder(activity).setTitle(R.string.r2_diag_history)
            .setNegativeButton(android.R.string.cancel, null)
        if (history.isEmpty()) builder.setMessage(R.string.r2_diag_no_measurements)
        else builder.setItems(history.map { "${date(it.startedAt)} · ${it.route.transport}${it.route.operator?.let { name -> " · $name" }.orEmpty()}" }.toTypedArray()) { _, index ->
            if (!active && current?.let { it.exit == null } != true) render(history[index])
        }
        builder.show()
    }

    private fun showRoute(run: DiagnosticRun?) {
        val deviceRoute = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) model.currentRoute() else null
        drawRoute(routeLines, deviceRoute, run?.route)
    }

    private fun loadCustom(): List<String> {
        val legacy = prefs.getString("netevolve_allowlist_hosts_v2", null)
        val raw = legacy ?: prefs.getString("netevolve_allowlist_hosts", "").orEmpty()
        return ResourceList.parse(raw, ResourceKind.HTTP, legacyCommaSeparated = legacy == null)
            .entries.distinct().take(CUSTOM_LIMIT)
    }

    private fun editCustom() {
        val editor = resourceListEditor(activity, custom.joinToString("\n")).apply {
            setHint(R.string.r2_diag_custom_hint)
        }
        val panel = column().apply {
            setPadding(dp(20), 0, dp(20), 0)
            addView(editor)
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.r2_diag_custom)
            .setView(panel)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.r2_diag_save, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val parsed = ResourceList.parse(editor.text.toString(), ResourceKind.HTTP)
                when {
                    parsed.invalidLines.isNotEmpty() -> editor.error = activity.getString(
                        R.string.r2_diag_invalid_lines, parsed.invalidLines.joinToString(", "),
                    )
                    parsed.entries.size > CUSTOM_LIMIT -> editor.error = activity.getString(R.string.r2_diag_resource_limit, CUSTOM_LIMIT)
                    else -> {
                        custom = parsed.entries
                        prefs.edit().putString("netevolve_allowlist_hosts_v2", custom.joinToString("\n")).apply()
                        groups[CUSTOM].setResources(custom)
                        render(current)
                        dialog.dismiss()
                    }
                }
            }
        }
        dialog.show()
    }

    private companion object {
        const val CUSTOM = 3
        const val CUSTOM_LIMIT = 40
    }
}

private class AllowlistGroupView(
    activity: BaseActivity, private val index: Int, resources: List<String>,
) : DiagnosticViews(activity) {
    val card = card()
    private val title = label(activity.getString(groupNames[index]), 15f, true)
    private val count = label("", 12f).muted()
    private val disclosure = label("", 18f, true).apply {
        gravity = Gravity.CENTER
        setTextColor(color(R.color.lab_accent))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val header = LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(column().apply {
            addView(title)
            addView(count)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(disclosure, LinearLayout.LayoutParams(dp(26), -2))
    }
    private val details = column().apply { isVisible = false }
    private var expanded = false
    private var openResource: String? = null
    private var resources = resources
    private var previous: List<DiagnosticSample> = emptyList()

    init {
        header.minimumHeight = dp(40)
        header.setOnClickListener {
            expanded = !expanded
            details.isVisible = expanded
            drawHeader()
            if (expanded) drawResources()
        }
        card.addView(header)
        card.addView(details)
        drawHeader()
    }

    fun setResources(value: List<String>) {
        if (resources == value) return
        resources = value
        drawHeader()
        if (expanded) drawResources()
    }

    private var verified = false

    private fun reached(sample: DiagnosticSample): Boolean =
        if (verified) sample.result.authenticatedReachability() else sample.result.accessible

    fun update(samples: List<DiagnosticSample>, verified: Boolean = false) {
        if (samples == previous && this.verified == verified) return
        this.verified = verified
        previous = samples
        drawHeader()
        if (expanded) drawResources()
    }

    private fun drawHeader() {
        val unique = previous.groupBy(DiagnosticSample::resource)
        val counts = if (unique.isEmpty()) activity.getString(R.string.r2_diag_resource_count, resources.size) else {
            activity.getString(R.string.r2_diag_group_count, unique.values.count { all -> all.all(::reached) }, unique.size, resources.size)
        }
        count.text = counts
        disclosure.text = if (expanded) "⌄" else "›"
    }

    private fun drawResources() {
        details.removeAllViews()
        if (resources.isEmpty()) {
            details.addView(label(activity.getString(R.string.r2_diag_empty_custom), 13f).muted())
            return
        }
        val grouped = previous.groupBy(DiagnosticSample::resource)
        for (resource in resources) {
            val attempts = grouped[resource].orEmpty()
            val status = when {
                attempts.isEmpty() -> activity.getString(R.string.r2_diag_pending)
                attempts.all(::reached) -> {
                    val sum = attempts.map { it.result.times.values.sum() }.average().toLong()
                    activity.getString(R.string.r2_diag_row_reached, sum)
                }
                attempts.any(::reached) -> activity.getString(R.string.r2_diag_unstable)
                attempts.any { it.result.status != null } -> activity.getString(R.string.r2_diag_row_http, attempts.lastOrNull { it.result.status != null }?.result?.status)
                else -> activity.getString(R.string.r2_diag_row_unreachable)
            }
            val row = label("$resource  ·  $status", 13f).apply {
                minHeight = dp(48)
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(color(if (attempts.isNotEmpty() && attempts.all(::reached)) R.color.lab_success else R.color.lab_text))
            }
            details.addView(row)
            if (attempts.isNotEmpty()) row.setOnClickListener {
                openResource = if (openResource == resource) null else resource
                drawResources()
            }
            if (openResource == resource) {
                val detail = label(attempts.sortedBy(DiagnosticSample::attempt).joinToString("\n", transform = ::sampleText), 12f).muted()
                details.addView(detail)
            }
        }
    }

    private companion object {
        val groupNames = listOf(R.string.r2_diag_controls, R.string.r2_diag_regional, R.string.r2_diag_external, R.string.r2_diag_custom)
    }
}

internal open class DiagnosticViews(protected val activity: BaseActivity) {
    private val appearanceUi = R2Ui(activity)
    protected fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density + .5f).toInt()
    protected fun color(@ColorRes resource: Int): Int = appearanceUi.color(resource)
    protected fun column() = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    protected fun shape(background: Int, stroke: Int) = GradientDrawable().apply {
        cornerRadius = dp(if (activity.activeAppearance.cornerDp == 13) 14 else activity.activeAppearance.cornerDp).toFloat()
        setColor(background)
        setStroke(dp(1), stroke)
    }
    protected fun card(padding: Int = dp(activity.activeAppearance.spacing(12))) = column().apply {
        setPadding(padding, padding, padding, padding)
        background = shape(appearanceUi.panelColor(R.color.lab_surface), color(R.color.lab_border))
    }
    protected fun blockParams() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) }
    protected fun label(value: String, size: Float, bold: Boolean = false) = TextView(activity).apply {
        text = value
        textSize = size
        setTextColor(color(R.color.lab_text))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }
    protected fun TextView.muted(): TextView = apply { setTextColor(color(R.color.lab_muted)) }
    protected fun action(text: Int, click: () -> Unit) = AppCompatButton(activity).apply {
        setText(text)
        isAllCaps = false
        setTextColor(color(R.color.lab_text))
        backgroundTintList = ColorStateList.valueOf(color(R.color.lab_surface))
        setOnClickListener { click() }
    }

    protected fun date(timestamp: Long) = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(timestamp))

    protected fun showNetworkError(label: TextView) {
        label.setText(if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) R.string.ne_api else R.string.r2_diag_cannot_start)
    }

    protected fun drawRoute(panel: LinearLayout, route: DiagnosticRoute?, measured: DiagnosticRoute?) {
        panel.removeAllViews()
        if (route == null) {
            panel.addView(label(activity.getString(R.string.ne_api), 13f).muted())
            return
        }
        panel.addView(label(routeLabel(route), 14f, true))
        if (route.dns.isNotEmpty()) panel.addView(label(activity.getString(R.string.r2_diag_dns, route.dns.joinToString(", ")), 12f).muted())
        if (!route.directAllowlistRoute) panel.addView(label(activity.getString(R.string.r4_white_direct_required), 12f).apply {
            setTextColor(color(R.color.r2_diag_warning))
        })
        if (measured != null) {
            panel.addView(label(activity.getString(R.string.r2_diag_measurement_path, routeLabel(measured)), 12f).muted())
        }
    }

    private fun routeLabel(route: DiagnosticRoute): String {
        val type = activity.getString(when (route.transport) {
            DiagnosticTransport.CELLULAR -> R.string.r2_diag_cellular
            DiagnosticTransport.WIFI -> R.string.r2_diag_wifi
            DiagnosticTransport.VPN -> R.string.r2_diag_vpn
            DiagnosticTransport.ETHERNET -> R.string.r2_diag_ethernet
            DiagnosticTransport.OFFLINE -> R.string.r2_diag_no_network
            DiagnosticTransport.OTHER -> R.string.r2_diag_other
        })
        val verdict = if (route.transport == DiagnosticTransport.OFFLINE) null else activity.getString(
            if (route.validated) R.string.r2_diag_validated else R.string.r2_diag_unvalidated,
        )
        return listOfNotNull(type, route.operator, verdict).joinToString(" · ")
    }

    protected fun sampleText(sample: DiagnosticSample): String {
        val result = sample.result
        val phases = result.times.map { (stage, duration) -> activity.getString(R.string.r2_diag_stage_duration, stage.name, duration) }
        val state = result.status?.let { "HTTP $it" } ?: result.error?.let { error ->
            val reason = activity.getString(when (error) {
                ProbeError.TIMEOUT -> R.string.lab_dns_response_timeout
                ProbeError.CERTIFICATE -> R.string.ne_certificate
                ProbeError.RESPONSE -> R.string.ne_bad_response
                ProbeError.NAME -> R.string.r2_diag_name_error
                ProbeError.IO -> R.string.ne_io
            })
            "${result.failedStage?.name.orEmpty()}: $reason"
        }.orEmpty()
        return listOf(activity.getString(R.string.r2_diag_attempt, sample.attempt), state)
            .filter(String::isNotBlank).plus(phases).joinToString(" · ")
    }

    // One observer per attached panel; replacing a dashboard tab detaches its view, not the measurement.
    protected fun observe(root: View, block: suspend () -> Unit) {
        var job: Job? = null
        fun start() {
            if (job?.isActive == true) return
            job = activity.lifecycleScope.launch {
                activity.repeatOnLifecycle(Lifecycle.State.STARTED) { block() }
            }
        }
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = start()
            override fun onViewDetachedFromWindow(view: View) { job?.cancel(); job = null }
        })
        if (root.isAttachedToWindow) start()
    }

    protected fun routeChanges() = callbackFlow {
        val manager = activity.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val callback = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) { trySend(Unit) }
            override fun onLost(network: android.net.Network) { trySend(Unit) }
            override fun onCapabilitiesChanged(network: android.net.Network, capabilities: android.net.NetworkCapabilities) { trySend(Unit) }
        }
        trySend(Unit)
        val registered = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching { manager.registerDefaultNetworkCallback(callback) }.isSuccess
        } else false
        awaitClose { if (registered) runCatching { manager.unregisterNetworkCallback(callback) } }
    }
}
