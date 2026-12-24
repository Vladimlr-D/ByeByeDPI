package io.github.romanvht.byedpi.activities

import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.format.Formatter
import android.view.Gravity
import android.view.MenuItem
import android.view.ViewGroup
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SearchView
import androidx.core.view.isVisible
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import io.github.romanvht.byedpi.BuildConfig
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.utility.PlaybackCacheSettings
import io.github.romanvht.byedpi.benchmark.*
import io.github.romanvht.byedpi.data.AppStatus
import io.github.romanvht.byedpi.lab.MORPHE_FUNCTIONAL_PROFILE_ID
import io.github.romanvht.byedpi.lab.MORPHE_FUNCTIONAL_PROFILE_REVISION
import io.github.romanvht.byedpi.lab.MORPHE_OWNER_OBSERVATION_REVISION
import io.github.romanvht.byedpi.lab.OwnerObservationOutcome
import io.github.romanvht.byedpi.lab.assessOwnerFunctionalObservation
import io.github.romanvht.byedpi.lab.morpheFunctionalScenarios
import io.github.romanvht.byedpi.lab.localizedResearchPercent
import io.github.romanvht.byedpi.services.TestService
import io.github.romanvht.byedpi.services.appStatus
import io.github.romanvht.byedpi.ui.R2Ui
import io.github.romanvht.byedpi.ui.AdaptiveWorkspace
import io.github.romanvht.byedpi.ui.InlineOperationFeedback
import io.github.romanvht.byedpi.ui.benchmarkEvidence
import io.github.romanvht.byedpi.ui.benchmarkTitle
import io.github.romanvht.byedpi.ui.guideHelp
import io.github.romanvht.byedpi.ui.renderOperationProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class AppBenchmarkActivity : BaseActivity() {
    companion object {
        const val EXTRA_BT14 = "preview_bt14"
        const val EXTRA_BT14_MANUAL = "preview_bt14_manual"
    }

    private val ui by lazy { R2Ui(this) }
    private lateinit var model: BenchmarkViewModel
    private lateinit var board: LinearLayout
    private lateinit var workspace: LinearLayout
    private lateinit var scenarioPane: LinearLayout
    private lateinit var resultsPane: LinearLayout
    private lateinit var resultsColumn: LinearLayout
    private lateinit var scenarioScroll: NestedScrollView
    private lateinit var resultsScroll: NestedScrollView
    private lateinit var settingsAction: MenuItem
    private lateinit var fileFeedback: InlineOperationFeedback
    private var wide = false
    private var showScenario = true
    private val benchmark get() = model.benchmark
    private val importFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) benchmark.import(uri)
    }
    private val exportJson = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json"), ::save)
    private val exportZip = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip"), ::save)
    private val profiles = listOf("quick", "standard", "full", "load", "regression", "custom")
    private val profileLabels = listOf(R.string.r6_quick, R.string.r6_standard, R.string.r6_full,
        R.string.r6_load, R.string.r6_regression, R.string.r6_custom)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        model = ViewModelProvider(this)[BenchmarkViewModel::class.java]
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_BT14, false)) {
            val id = if (intent.getBooleanExtra(EXTRA_BT14_MANUAL, false)) "BT14-M" else "BT14"
            benchmark.useFactory(factoryBenchmarks.single { it.id == id })
        }
        showScenario = savedInstanceState?.getBoolean("showScenario", true) ?: true
        val root = ui.column().apply { setBackgroundColor(ui.color(R.color.lab_background)) }
        root.addView(MaterialToolbar(this).apply {
            title = getText(R.string.r6_benchmark)
            setTitleTextColor(ui.color(R.color.lab_text))
            logo = getDrawable(R.drawable.netevolve_dns_mark)
            setNavigationIconTint(ui.color(R.color.lab_accent))
            setNavigationIcon(R.drawable.ic_r2_library_back)
            navigationContentDescription = getText(R.string.r5_dns_back)
            setNavigationOnClickListener { finish() }
            settingsAction = menu.add(R.string.r10_benchmark_hide_scenario).apply {
                setIcon(R.drawable.ic_tune)
                setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
                setOnMenuItemClickListener {
                    showScenario = !showScenario
                    layoutWorkspace()
                    true
                }
            }
        }, LinearLayout.LayoutParams(-1, ui.dp(56)))
        board = ui.column().apply { setPadding(ui.dp(12), 0, ui.dp(12), ui.dp(4)) }
        root.addView(board, LinearLayout.LayoutParams(-1, -2))
        fileFeedback = InlineOperationFeedback(this).apply { setPadding(ui.dp(12), 0, ui.dp(12), 0) }
        ui.add(root, fileFeedback)
        scenarioPane = ui.column().apply { tag = "benchmark-scenario" }
        resultsPane = ui.column().apply { tag = "benchmark-results" }
        resultsColumn = ui.column().apply { addView(resultsPane) }
        scenarioScroll = NestedScrollView(this).apply { setPadding(ui.dp(12), 0, ui.dp(5), ui.dp(12)) }
        resultsScroll = NestedScrollView(this).apply {
            setPadding(ui.dp(12), 0, ui.dp(12), ui.dp(12))
            addView(resultsColumn)
        }
        workspace = ui.row().apply {
            tag = "benchmark-workspace"
            gravity = Gravity.TOP
            addView(scenarioScroll)
            addView(resultsScroll)
        }
        root.addView(workspace, LinearLayout.LayoutParams(-1, 0, 1f))
        layoutWorkspace()
        root.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            val split = AdaptiveWorkspace.split(this, right - left, 39, 265, 360)
            if (wide != split) {
                wide = split
                layoutWorkspace()
            }
        }
        setContentView(root)
        if (savedInstanceState != null) root.post {
            scenarioScroll.scrollTo(0, savedInstanceState.getInt("scenarioScroll"))
            resultsScroll.scrollTo(0, savedInstanceState.getInt("resultScroll"))
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                benchmark.state.collect(::draw)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("showScenario", showScenario)
        outState.putInt("scenarioScroll", scenarioScroll.scrollY)
        outState.putInt("resultScroll", resultsScroll.scrollY)
    }

    private fun layoutWorkspace() {
        workspace.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        scenarioScroll.isVisible = wide && showScenario
        scenarioPane.isVisible = showScenario
        settingsAction.setTitle(if (showScenario) R.string.r10_benchmark_hide_scenario else R.string.r10_benchmark_show_scenario)
        val parent = if (wide) scenarioScroll else resultsColumn
        if (scenarioPane.parent !== parent) {
            val focused = scenarioPane.findFocus()
            (scenarioPane.parent as? ViewGroup)?.removeView(scenarioPane)
            parent.addView(scenarioPane, 0)
            if (showScenario) focused?.requestFocus()
        }
        scenarioScroll.layoutParams = LinearLayout.LayoutParams(0, -1, 39f)
        resultsScroll.layoutParams = LinearLayout.LayoutParams(if (wide) 0 else -1, -1, if (wide) 61f else 0f)
    }

    private fun draw(state: BenchmarkUiState) {
        val scenarioOffset = scenarioScroll.scrollY
        val resultsOffset = resultsScroll.scrollY
        board.removeAllViews()
        val imported = state.imported
        val scenario = imported?.scenario
        val top = ui.panel(padding = 10)
        ui.add(top, ui.row().apply {
            addView(ui.icon(R.drawable.r2_latency), LinearLayout.LayoutParams(ui.dp(32), ui.dp(32)))
            addView(ui.column().apply {
                ui.add(this, ui.label(getText(R.string.r6_device), 16, bold = true))
                ui.add(this, ui.label(getString(R.string.r6_build, BuildConfig.VERSION_CODE,
                    Build.MODEL.orEmpty(), Build.VERSION.SDK_INT), 12, R.color.lab_muted), 2)
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(8) })
            addView(guideHelp(this@AppBenchmarkActivity, "app_benchmark"), LinearLayout.LayoutParams(ui.dp(50), -2))
        })
        ui.add(top, ui.label(getString(R.string.r6_context, currentNetwork(), connectionState()), 12, R.color.lab_muted), 3)
        ui.add(board, top)
        val left = scenarioPane.apply { removeAllViews() }
        val right = resultsPane.apply { removeAllViews() }
        val source = panel(left, R.string.r6_scenario)
        ui.add(source, button(R.string.r8_benchmark_library, enabled = !state.running) { openLibrary() }, 4)
        ui.add(source, button(R.string.r6_import, enabled = !state.running) { importFile.launch(arrayOf("*/*")) }, 4)
        ui.add(source, button(R.string.r6_capabilities) {
            action {
                model.pendingFile = benchmark.capabilities()
                exportJson.launch("NetEvolve-capabilities-${BuildConfig.VERSION_CODE}.json")
            }
        })
        ui.add(source, button(R.string.r6_profile, enabled = !state.running) { chooseProfile() })
        ui.add(source, button(R.string.playback_cache_settings, enabled = !state.running) {
            PlaybackCacheSettings.show(this)
        }, 4)
        state.notice?.let { notice ->
            ui.add(source, ui.label(getString(R.string.r6_reason, noticeText(notice)), 13, R.color.r2_danger), 4)
        }
        if (scenario == null) ui.add(source, ui.label(getText(R.string.r6_empty_scenario), 13, R.color.lab_muted))
        else {
            ui.add(source, ui.label(scenario.name, 16, bold = true), 5)
            val index = profiles.indexOf(scenario.profile).coerceAtLeast(0)
            ui.add(source, ui.label(getString(R.string.r6_preview, profileLabels[index].let(::getString),
                scenario.schemaVersion, scenario.steps.size), 13), 3)
            ui.add(source, ui.label(imported.hash, 11, R.color.lab_muted), 3)
            val ready = scenario.steps.count { BenchmarkRegistry.find(it.action)?.unavailable(it.params) == null }
            ui.add(source, ui.label(getString(R.string.r6_availability, ready, scenario.steps.size - ready), 12, R.color.lab_muted), 4)
            ui.add(source, button(R.string.r6_steps) { planDetails(scenario, state.selected) })
            if (!imported.verifiedPublicContract && !state.includeOriginal && !state.running) {
                ui.add(source, button(R.string.r7_original_offer) {
                    AlertDialog.Builder(this).setTitle(R.string.r7_original_offer)
                        .setMessage(getString(R.string.r7_original_approval, scenario.name, scenario.scenarioId,
                            scenario.steps.joinToString { it.id }))
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(android.R.string.ok) { _, _ -> benchmark.approveOriginal() }.show()
                })
            }
            ui.add(source, ui.label(getText(if (imported.verifiedPublicContract || state.includeOriginal)
                R.string.r7_original_preserved else R.string.r7_original_aliased), 12, R.color.lab_muted), 3)
            ui.add(source, button(R.string.r6_selection, enabled = !state.running) { selectSteps(scenario, state.selected) })
            val plan = panel(left, R.string.r6_sandbox, gap = 8)
            ui.add(plan, ui.label(getText(R.string.r6_sandbox_body), 13, R.color.lab_muted), 3)
            if (scenario.profile == "regression" && scenario.steps.any { it.action == BenchmarkCapability.REPORT.id }) {
                ui.add(plan, ui.label(getText(R.string.r6_adaptive_report), 12, R.color.lab_muted), 4)
            }
            val budget = scenario.budgets
            val maxReport = minOf(budget.maxReportBytes, BenchmarkRunner.REPORT_HARD_LIMIT)
            ui.add(plan, ui.label(getString(R.string.r6_budget, budget.maxDurationSeconds, budget.maxProbes,
                Formatter.formatShortFileSize(this, budget.maxTrafficBytes.toLong()),
                Formatter.formatShortFileSize(this, maxReport.toLong())), 12), 4)
            if (maxReport < BenchmarkRunner.requiredReportBytes(scenario.steps.size)) {
                ui.add(plan, ui.label(getText(R.string.r6_low_report), 12, R.color.r2_danger), 4)
            }
            ui.add(plan, button(R.string.r6_start, primary = true, enabled = !state.running && !state.clearingHistory) {
                val catalogStep = scenario.steps.singleOrNull { BenchmarkRegistry.find(it.action)?.catalogProfile != null }
                if (catalogStep != null) {
                    AlertDialog.Builder(this).setTitle(benchmarkTitle(catalogStep)).setMessage(R.string.r10_catalog_audit_consent)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.r6_start) { _, _ -> benchmark.start(catalogAuditConsent = true) }.show()
                } else if (scenario.profile == "load") {
                    AlertDialog.Builder(this).setTitle(R.string.r6_load).setMessage(R.string.r6_load_consent)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.r6_start) { _, _ -> benchmark.start() }.show()
                } else benchmark.start()
            })
        }

        val progress = panel(right, R.string.r6_progress)
        val report = state.current
        ui.add(progress, ui.label(state.transition?.let(::noticeText)
            ?: report?.state?.let(::stateText) ?: getText(R.string.r6_empty_run), 14, bold = true), 4)
        if (state.transition == "PREFLIGHT") ui.add(progress, LinearProgressIndicator(this).apply {
            renderOperationProgress(true, 0, null)
        }, 4)
        if (state.running) ui.add(progress, ui.row().apply {
            ui.equal(this, button(if (report?.state == BenchmarkState.PAUSED || state.transition == "PAUSING")
                R.string.r6_resume else R.string.r6_pause, enabled = state.transition != "STOPPING") { benchmark.pauseOrResume() })
            ui.equal(this, button(R.string.r6_stop, enabled = state.transition != "STOPPING") { benchmark.stop() }, 6)
        }, 4)
        state.manual?.let { prompt ->
            val manual = panel(right, R.string.r6_manual_title, gap = 8)
            val instruction = if (prompt.calibration) R.string.r11_owner_playback_instruction else R.string.r6_manual_instruction
            ui.add(manual, ui.label(getString(instruction, prompt.windowSeconds), 13), 4)
            ui.add(manual, button(R.string.r6_manual_record) { manualDialog(prompt.attemptId, prompt.calibration) })
            ui.add(manual, button(R.string.r6_manual_skip) {
                if (prompt.calibration) benchmark.submitMorpheCalibration(prompt.attemptId, null)
                else benchmark.submitManual(prompt.attemptId, null, null)
            })
        }
        if (report != null) {
            val done = report.results.size
            val planned = report.plan.steps.size
            ui.add(progress, ui.label(getString(R.string.r6_progress_count, done, planned), 18, R.color.lab_accent, true), 4)
            ui.add(progress, LinearProgressIndicator(this).apply {
                max = planned.coerceAtLeast(1)
                setProgressCompat(done, false)
            }, 4)
            report.activeStep?.let { ui.add(progress, ui.label(benchmarkTitle(it), 12, R.color.lab_muted), 5) }
            val results = panel(right, R.string.r6_results, gap = 8)
            val rows = report.counts()
            val passed = rows.getValue("PASS")
            val resolved = passed + rows.getValue("FAIL")
            val evaluated = if (resolved > 0) "$passed/$resolved" else "—"
            ui.add(results, ui.label(getString(R.string.r6_rates, "$passed/$planned", evaluated), 13), 4)
            ui.add(results, ui.label(Verdict.entries.joinToString(" · ") { "${it.name} ${rows.getValue(it.name)}" }, 13), 4)
            drawLocalFacts(results, report)
            report.raw.lastOrNull { it.testId == "manual.morphe.user-observation.v1" }?.let { evidence ->
                val data = evidence.fixture.takeIf { it.isJsonObject }?.asJsonObject
                val profileMatches = data?.get("functionalProfileId")?.let {
                    it.isJsonPrimitive && it.asJsonPrimitive.isString && it.asString == MORPHE_FUNCTIONAL_PROFILE_ID
                } == true && data?.get("functionalProfileRevision")?.let {
                    it.isJsonPrimitive && it.asJsonPrimitive.isNumber && it.asString == MORPHE_FUNCTIONAL_PROFILE_REVISION.toString()
                } == true
                if (profileMatches) {
                    val observations = data?.get("functionalObservations")?.takeIf { it.isJsonObject }?.asJsonObject
                    val values = morpheFunctionalScenarios.associate { scenario ->
                        scenario.id to observations?.get(scenario.id)?.takeIf {
                            it.isJsonPrimitive && it.asJsonPrimitive.isBoolean
                        }?.asBoolean
                    }
                    val result = assessOwnerFunctionalObservation(morpheFunctionalScenarios, values)
                    val quality = result.reportedQualityPercent?.let(::localizedResearchPercent) ?: "—"
                    ui.add(results, ui.label(getString(R.string.r10_owner_functional_score, quality,
                        result.observedFunctions, result.requiredFunctions), 13, R.color.lab_muted), 4)
                }
            }
            report.raw.lastOrNull { it.testId == OWNER_PLAYBACK_TEST_ID }?.fixture
                ?.takeIf { it.isJsonObject }?.asJsonObject?.let { fixture ->
                    val revision = fixture["revision"]?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asString
                    val values = fixture["ownerObservations"]?.takeIf { it.isJsonObject }?.asJsonObject
                    if (revision == MORPHE_OWNER_OBSERVATION_REVISION.toString() && values != null) {
                        ui.add(results, ui.label(getText(R.string.r11_owner_playback_result_hint), 13, R.color.lab_muted), 4)
                        ownerPlaybackPrompts.forEach { (id, label) ->
                            val name = values[id]?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
                            val outcome = OwnerObservationOutcome.entries.firstOrNull { it.name == name }
                                ?: OwnerObservationOutcome.UNOBSERVED
                            ui.add(results, ui.label(getString(R.string.r11_owner_playback_row,
                                getString(label), getString(ownerOutcomeLabel(outcome))), 13), 2)
                            if (id == OWNER_CONTINUITY_ID) {
                                val detailName = fixture["continuityObservation"]?.takeIf { it.isJsonObject }
                                    ?.asJsonObject?.get("detail")
                                    ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
                                val detail = OwnerContinuityDetail.entries.firstOrNull {
                                    it.name == detailName && it != OwnerContinuityDetail.UNSPECIFIED && it.fits(outcome)
                                }
                                detail?.let {
                                    ui.add(results, ui.label(getString(R.string.r11_owner_playback_row,
                                        getString(R.string.r11_owner_continuity_detail_title),
                                        getString(continuityDetailLabel(it))), 13, R.color.lab_muted), 2)
                                }
                            }
                        }
                    }
                }
            report.results.takeLast(4).forEach { row ->
                val title = resultTitle(report, row)
                val subtitle = listOfNotNull(benchmarkEvidence(row), row.reasonCode?.let(::noticeText)).joinToString("\n")
                ui.add(results, ui.actionRow(R.drawable.ic_description, title, subtitle, row.status.name) {
                    resultDetails(title, row)
                }, 3)
            }
            if (report.results.size > 4) ui.add(results, button(R.string.r6_steps) { selectResult(report) })
            if (report.terminal && !state.running) {
                if (report.metrics.isNotEmpty()) ui.add(results, button(R.string.r6_resources) {
                    showJson(getString(R.string.r6_resources), report.metrics)
                })
                ui.add(results, button(R.string.r6_export) { exportReport(report, false) })
                ui.add(results, button(R.string.r6_export_compact) { exportReport(report, true) })
                ui.add(results, button(R.string.r6_share) { share(report) })
                state.baseline?.let { older ->
                    ui.add(results, button(R.string.r6_compare) {
                        showJson(getString(R.string.r6_compare), BenchmarkReport.compare(older, report))
                    })
                }
            }
        }
        ui.add(right, button(R.string.r6_coverage) {
            action {
                val proof = benchmark.coverage(report)
                AlertDialog.Builder(this@AppBenchmarkActivity).setTitle(R.string.r6_coverage)
                    .setMessage(getString(R.string.r6_coverage_summary, proof.linked, proof.inherited, proof.witnessed))
                    .setPositiveButton(android.R.string.ok, null).show()
            }
        }, 8)
        ui.add(right, button(R.string.r6_history, enabled = state.history.isNotEmpty() && !state.running && !state.clearingHistory) {
            history(state.history)
        }, 8)
        ui.add(right, button(R.string.r10_clear_history, enabled = !state.running && !state.clearingHistory) {
            AlertDialog.Builder(this@AppBenchmarkActivity).setTitle(R.string.r10_clear_history)
                .setMessage(R.string.r10_clear_benchmark_history_confirm)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.r10_clear_history) { _, _ -> benchmark.clearHistory() }.show()
        }, 4)

        workspace.post {
            scenarioScroll.scrollTo(0, scenarioOffset)
            resultsScroll.scrollTo(0, resultsOffset)
        }
    }

    private fun drawLocalFacts(results: LinearLayout, report: BenchmarkSnapshot) {
        val facts = report.localFacts()
        if (facts.planned == 0) return
        ui.add(results, ui.label(getText(R.string.local_facts_title), 15, bold = true), 8)
        ui.add(results, ui.label(getText(R.string.local_facts_scope), 12, R.color.lab_muted), 3)
        ui.add(results, ui.label(getString(R.string.local_facts_coverage, facts.observed, facts.planned), 13, bold = true), 4)
        ui.add(results, ui.label(getString(R.string.local_facts_counts,
            facts.succeeded, facts.failed, facts.missing, facts.invalid, facts.blocked), 13), 3)
        val steps = report.plan.steps.associateBy(BenchmarkStep::id)
        fun description(row: LocalBenchmarkFact): String {
            val status = when (row.status) {
                LocalFactStatus.MEASURED_SUCCESS -> R.string.local_facts_success
                LocalFactStatus.MEASURED_FAILURE -> R.string.local_facts_failure
                LocalFactStatus.NOT_MEASURED -> R.string.local_facts_missing
                LocalFactStatus.INVALID -> R.string.local_facts_invalid
                LocalFactStatus.BLOCKED -> R.string.local_facts_blocked
            }
            val outcome = when (row.observedOutcome) {
                "MATCHED_PIXELS" -> R.string.local_facts_pixels_match
                "DIFFERENT_PIXELS" -> R.string.local_facts_pixels_different
                "DECODE_FAILED" -> R.string.local_facts_decode_failed
                "COMPLETE" -> R.string.local_facts_body_complete
                "TRUNCATED" -> R.string.local_facts_body_truncated
                "CORRUPTED" -> R.string.local_facts_body_corrupted
                else -> null
            }
            val bytes = row.expectedBytes?.let {
                getString(R.string.local_facts_bytes, row.receivedBytes?.toString() ?: "—", it)
            }
            return listOfNotNull(
                benchmarkTitle(steps[row.stepId], row.action),
                getString(R.string.local_facts_control, row.controlVerdict?.name ?: "—"),
                getString(status),
                outcome?.let(::getString), bytes,
                row.reasonCode?.let(::noticeText),
            ).joinToString(" · ")
        }
        facts.rows.take(6).forEach { row ->
            ui.add(results, ui.label(description(row), 13), 4)
        }
        if (facts.planned > 6) ui.add(results, button(R.string.local_facts_all) {
            AlertDialog.Builder(this).setTitle(R.string.local_facts_title)
                .setItems(facts.rows.map(::description).toTypedArray()) { _, _ -> }
                .setPositiveButton(android.R.string.ok, null).show()
        }, 4)
    }

    private fun connectionState(): String =
        getString(when {
            TestService.isRunning -> R.string.r6_research_active
            appStatus.first == AppStatus.Running -> R.string.r6_connection_active
            else -> R.string.r6_connection_idle
        })

    private fun currentNetwork(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return getString(R.string.r6_network_unknown)
        val manager = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork?.let(manager::getNetworkCapabilities)
        return getString(when {
            network == null -> R.string.r6_network_unknown
            network.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> R.string.r2_diag_vpn
            network.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> R.string.r2_diag_wifi
            network.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> R.string.r2_diag_cellular
            else -> R.string.r2_diag_other
        })
    }

    private val ownerPlaybackPrompts = listOf(
        "playback_4k_start" to R.string.r11_owner_playback_start,
        OWNER_CONTINUITY_ID to R.string.r11_owner_playback_continuity,
        "thumbnails" to R.string.r6_manual_previews,
        "startup_feed" to R.string.r10_manual_startup_feed,
        "seek" to R.string.r10_manual_seek_switch,
        "sponsorblock" to R.string.r11_owner_playback_optional,
    )
    private val ownerOutcomes = listOf(OwnerObservationOutcome.UNOBSERVED, OwnerObservationOutcome.PASS,
        OwnerObservationOutcome.PARTIAL, OwnerObservationOutcome.FAIL)

    private fun ownerOutcomeLabel(outcome: OwnerObservationOutcome) = when (outcome) {
        OwnerObservationOutcome.UNOBSERVED -> R.string.r11_owner_playback_unobserved
        OwnerObservationOutcome.PASS -> R.string.r6_yes
        OwnerObservationOutcome.PARTIAL -> R.string.r11_owner_playback_partial
        OwnerObservationOutcome.FAIL -> R.string.r6_no
    }

    private fun continuityDetailLabel(detail: OwnerContinuityDetail) = when (detail) {
        OwnerContinuityDetail.UNSPECIFIED -> R.string.r11_owner_continuity_unspecified
        OwnerContinuityDetail.STALLED -> R.string.r11_owner_continuity_stalled
        OwnerContinuityDetail.QUALITY_DROPPED -> R.string.r11_owner_continuity_quality_dropped
        OwnerContinuityDetail.WINDOW_NOT_COMPLETED -> R.string.r11_owner_continuity_window_not_completed
        OwnerContinuityDetail.OTHER -> R.string.r11_owner_continuity_other
    }

    private fun manualDialog(attemptId: String, calibration: Boolean = false) {
        val fields = ui.column()
        val hint = if (calibration) R.string.r11_owner_playback_result_hint else R.string.r10_owner_functional_hint
        ui.add(fields, ui.label(getText(hint), 13, R.color.lab_muted), 4)
        val prompts = if (calibration) ownerPlaybackPrompts.map { it.second } else
            listOf(R.string.r6_manual_playback, R.string.r10_manual_stall_free, R.string.r6_manual_previews,
                R.string.r10_manual_startup_feed, R.string.r10_manual_seek_switch)
        val options = if (calibration) ownerOutcomes.map { getString(ownerOutcomeLabel(it)) } else
            listOf(getString(R.string.r10_manual_unknown), getString(R.string.r6_yes), getString(R.string.r6_no))
        var detailInput: Spinner? = null
        var detailOptions = emptyList<OwnerContinuityDetail>()
        val inputs = prompts.map { prompt ->
            ui.add(fields, ui.label(getText(prompt), 14), 8)
            Spinner(this).apply {
                adapter = ArrayAdapter(this@AppBenchmarkActivity, android.R.layout.simple_spinner_item, options).also {
                    it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                }
                contentDescription = getString(prompt)
                setSelection(0)
                ui.add(fields, this, 2)
            }.also { input ->
                if (calibration && prompt == R.string.r11_owner_playback_continuity) {
                    val detailFields = ui.column()
                    val label = getText(R.string.r11_owner_continuity_detail_title)
                    val detail = Spinner(this).apply { contentDescription = label }
                    detailInput = detail
                    ui.add(detailFields, ui.label(label, 13, R.color.lab_muted), 4)
                    ui.add(detailFields, detail, 2)
                    ui.add(fields, detailFields, 2)
                    fun updateDetailOptions() {
                        val outcome = ownerOutcomes.getOrElse(input.selectedItemPosition) { OwnerObservationOutcome.UNOBSERVED }
                        val next = OwnerContinuityDetail.entries.filter { it.fits(outcome) }
                        detailFields.isVisible = next.size > 1
                        if (next == detailOptions) return
                        detailOptions = next
                        detail.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item,
                            next.map { getString(continuityDetailLabel(it)) }).also {
                            it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                        }
                        detail.setSelection(0)
                    }
                    input.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) =
                            updateDetailOptions()
                        override fun onNothingSelected(parent: AdapterView<*>?) = updateDetailOptions()
                    }
                    updateDetailOptions()
                }
            }
        }
        val scroll = NestedScrollView(this).apply {
            isFillViewport = true
            addView(fields)
        }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.r6_manual_title).setView(scroll)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.r6_manual_record, null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (calibration) {
                    val values = ownerPlaybackPrompts.zip(inputs).associate { (prompt, field) ->
                        prompt.first to ownerOutcomes.getOrElse(field.selectedItemPosition) { OwnerObservationOutcome.UNOBSERVED }
                    }
                    val detail = detailOptions.getOrNull(detailInput?.selectedItemPosition ?: -1)
                        ?: OwnerContinuityDetail.UNSPECIFIED
                    benchmark.submitMorpheCalibration(attemptId, OwnerPlaybackAnswers(values, detail))
                    dialog.dismiss()
                    return@setOnClickListener
                }
                val values = inputs.map { when (it.selectedItemPosition) { 1 -> true; 2 -> false; else -> null } }
                if (values[0] == null || values[2] == null) {
                    Toast.makeText(this, R.string.r10_manual_core_required, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                benchmark.submitManual(attemptId, values[0], values[2], values[1], values[3], values[4])
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun openLibrary() = action {
        val myScenarios = benchmark.savedScenarios()
        val prefs = getSharedPreferences("benchmark_library", MODE_PRIVATE)
        val favorites = prefs.getStringSet("favorites", emptySet()).orEmpty().toMutableSet()
        data class Row(val key: String, val title: String, val gap: String?, val load: (() -> Unit)?)
        val factory = factoryBenchmarks.map { entry ->
            Row(entry.id, "${entry.id} · ${getString(entry.title)}", entry.gap?.let(::getString),
                if (entry.asset != null) ({ benchmark.useFactory(entry) }) else null)
        }
        val mine = myScenarios.map { scenario ->
            Row(scenario.hash, "${scenario.scenario.name} · ${scenario.hash.take(8)}", null, { benchmark.useSaved(scenario) })
        }
        val search = SearchView(this).apply {
            isIconified = false
            queryHint = getString(R.string.r8_benchmark_search)
        }
        val rows = ListView(this)
        var tab = 0
        var visible = factory
        fun render() {
            visible = when (tab) {
                1 -> mine
                2 -> (factory + mine).filter { it.key in favorites }
                else -> factory
            }.filter { it.title.contains(search.query.toString().trim(), ignoreCase = true) }
            rows.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, visible.map { entry ->
                val mark = if (entry.key in favorites) "★ " else ""
                val status = when {
                    entry.load == null -> getString(R.string.r8_benchmark_blocked)
                    entry.gap != null -> getString(R.string.r8_benchmark_partial)
                    else -> ""
                }
                listOf(mark + entry.title, status).filter(String::isNotBlank).joinToString(" · ")
            })
        }
        val content = ui.column().apply {
            ui.add(this, ui.row().apply {
                listOf(R.string.r8_benchmark_factory, R.string.r8_benchmark_mine, R.string.r8_benchmark_favorites)
                    .forEachIndexed { index, title -> ui.equal(this, button(title) { tab = index; render() }, if (index == 0) 0 else 4) }
            })
            ui.add(this, search)
            addView(rows, LinearLayout.LayoutParams(-1, ui.dp((resources.configuration.screenHeightDp - 260).coerceIn(120, 470))))
        }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.r8_benchmark_library).setView(content)
            .setNegativeButton(android.R.string.cancel, null).create()
        rows.setOnItemClickListener { _, _, position, _ ->
            val entry = visible[position]
            AlertDialog.Builder(this).setTitle(entry.title).apply {
                entry.gap?.let(::setMessage)
                entry.load?.let { load -> setPositiveButton(R.string.r8_benchmark_preview) { _, _ -> dialog.dismiss(); load() } }
                setNeutralButton(if (entry.key in favorites) R.string.cmd_history_unpin else R.string.cmd_history_pin) { _, _ ->
                    if (!favorites.add(entry.key)) favorites.remove(entry.key)
                    prefs.edit().putStringSet("favorites", favorites.toSet()).apply()
                    render()
                }
                setNegativeButton(android.R.string.cancel, null)
            }.show()
        }
        search.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String): Boolean = true
            override fun onQueryTextChange(newText: String): Boolean {
                render()
                return true
            }
        })
        render()
        dialog.show()
    }

    private fun chooseProfile() = AlertDialog.Builder(this).setTitle(R.string.r6_profile)
        .setItems(profileLabels.map(::getText).toTypedArray()) { _, index -> benchmark.useBuiltIn(profiles[index]) }
        .setNegativeButton(android.R.string.cancel, null).show()

    private fun selectSteps(scenario: BenchmarkScenario, selected: Set<String>?) {
        val choices = scenario.steps
        val flags = BooleanArray(choices.size) { selected == null || choices[it].id in selected }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.r6_selection).setMessageForLargePlan()
            .setMultiChoiceItems(choices.map { benchmarkTitle(it) }.toTypedArray(), flags) { _, index, value -> flags[index] = value }
            .setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok, null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val picked = choices.filterIndexed { index, _ -> flags[index] }.map(BenchmarkStep::id).toSet()
                if (picked.isEmpty()) toast(R.string.r6_select_required)
                else {
                    benchmark.selection(picked.takeUnless { it.size == choices.size })
                    dialog.dismiss()
                }
            }
        }
        dialog.show()
    }

    private fun AlertDialog.Builder.setMessageForLargePlan(): AlertDialog.Builder =
        setNeutralButton(R.string.r6_prerequisites) { _, _ ->
            AlertDialog.Builder(this@AppBenchmarkActivity).setMessage(R.string.r6_prerequisites_body)
                .setPositiveButton(android.R.string.ok, null).show()
        }

    private fun planDetails(scenario: BenchmarkScenario, selected: Set<String>?) {
        val plan = scenario.steps.joinToString("\n\n") { step ->
            val known = BenchmarkRegistry.find(step.action)
            val dependency = step.dependsOn.joinToString().takeIf(String::isNotBlank)?.let {
                "\n${getString(R.string.r6_depends, it)}"
            }.orEmpty()
            val availability = known?.unavailable(step.params)?.let { "\n${noticeText(it)}" }.orEmpty()
            val excluded = if (selected != null && step.id !in selected) "\n${getString(R.string.r6_not_selected)}" else ""
            "${benchmarkTitle(step)}\n${step.id} · ${step.action} · ${step.timeoutSeconds}s$dependency$availability$excluded"
        }
        AlertDialog.Builder(this).setTitle(R.string.r6_steps).setMessage(plan)
            .setPositiveButton(android.R.string.ok, null).show()
    }

    private fun history(rows: List<BenchmarkSnapshot>) {
        AlertDialog.Builder(this).setTitle(R.string.r6_history)
            .setItems(rows.map { "${it.startedAtUtc} · #${it.build.versionCode} · ${stateText(it.state)}" }.toTypedArray()) { _, index ->
                val row = rows[index]
                val labels = listOf(R.string.r6_open, R.string.r6_baseline, R.string.r6_repeat, R.string.r6_delete)
                AlertDialog.Builder(this).setItems(labels.map(::getText).toTypedArray()) { _, action ->
                    when (action) {
                        0 -> benchmark.showHistory(row)
                        1 -> benchmark.selectBaseline(row)
                        2 -> benchmark.restoreScenario(row)
                        3 -> AlertDialog.Builder(this).setMessage(R.string.r6_delete_confirm)
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(R.string.r6_delete) { _, _ -> benchmark.delete(row) }.show()
                    }
                }.setNegativeButton(android.R.string.cancel, null).show()
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun selectResult(snapshot: BenchmarkSnapshot) = AlertDialog.Builder(this)
        .setTitle(R.string.r6_results).setItems(snapshot.results.map {
            "${it.status} · ${resultTitle(snapshot, it)}\n${benchmarkEvidence(it)}"
        }.toTypedArray()) { _, index ->
            val row = snapshot.results[index]
            resultDetails(resultTitle(snapshot, row), row)
        }.setNegativeButton(android.R.string.cancel, null).show()

    private fun resultTitle(snapshot: BenchmarkSnapshot, row: BenchmarkResult): String =
        benchmarkTitle(snapshot.plan.steps.firstOrNull { it.id == row.stepId }, row.action)

    private fun resultDetails(title: String, row: BenchmarkResult) = showJson("${row.status} · $title", row)

    private fun showJson(title: String, data: Any) {
        val text = com.google.gson.GsonBuilder().setPrettyPrinting().serializeNulls().create().toJson(data)
        AlertDialog.Builder(this).setTitle(title).setMessage(text)
            .setPositiveButton(android.R.string.ok, null).show()
    }

    private fun exportReport(report: BenchmarkSnapshot, compact: Boolean) = action {
        model.pendingFile = benchmark.report(report, compact)
        exportZip.launch("NetEvolve_Benchmark_${report.build.versionCode}_${report.runId}.zip")
    }

    private fun share(report: BenchmarkSnapshot) = action {
        val uri = benchmark.shareFile(report)
        val target = Intent(Intent.ACTION_SEND).setType("application/zip")
            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(target, getText(R.string.r6_share)))
    }

    private fun save(uri: Uri?) {
        val bytes = model.pendingFile
        model.pendingFile = null
        if (uri != null && bytes != null) action {
            benchmark.write(uri, bytes)
            toast(R.string.r2_diag_saved)
        }
    }

    private fun action(block: suspend () -> Unit) {
        lifecycleScope.launch {
            try { fileFeedback.during(R.string.r10_feedback_benchmark_data, block) } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                toast(R.string.r6_file_error)
            }
        }
    }

    private fun noticeText(code: String): String = when (code) {
        "PREFLIGHT" -> getString(R.string.r6_preflight)
        "STOPPING" -> getString(R.string.r6_stopping)
        "PAUSING" -> getString(R.string.r6_pausing)
        "LOW_STORAGE" -> getString(R.string.r6_low_storage)
        "REPORT_BUDGET_TOO_SMALL" -> getString(R.string.r6_low_report)
        "HISTORY_QUOTA" -> getString(R.string.r6_history_full)
        "CLEAR_HISTORY_BUSY" -> getString(R.string.r10_clear_history_busy)
        "CLEAR_HISTORY_DONE" -> getString(R.string.r10_clear_history_done)
        "CLEAR_HISTORY_PARTIAL" -> getString(R.string.r10_clear_history_partial)
        "CLEAR_HISTORY_FAILED" -> getString(R.string.r10_clear_history_failed)
        "SCENARIO_LIBRARY_FULL" -> getString(R.string.r8_benchmark_full)
        "ANDROID_BACKGROUND_UNAVAILABLE" -> getString(R.string.r6_background_unavailable)
        else -> code
    }

    private fun stateText(state: BenchmarkState) = getString(when (state) {
        BenchmarkState.RUNNING -> R.string.r6_running
        BenchmarkState.PAUSED -> R.string.r6_paused
        BenchmarkState.COMPLETED -> R.string.r6_completed
        BenchmarkState.ABORTED -> R.string.r6_aborted
        BenchmarkState.ERROR -> R.string.r6_file_error
        BenchmarkState.INTERRUPTED -> R.string.r6_interrupted
    })

    private fun panel(parent: LinearLayout, title: Int, gap: Int = 0): LinearLayout =
        ui.panel().also { child ->
            ui.add(child, ui.label(getText(title), 15, bold = true))
            ui.add(parent, child, gap)
        }

    private fun button(title: Int, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) =
        MaterialButton(this).apply {
            setText(title)
            isAllCaps = false
            isEnabled = enabled
            ui.styleR3Button(this, primary)
            setOnClickListener { onClick() }
        }

    private fun toast(message: Int) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
