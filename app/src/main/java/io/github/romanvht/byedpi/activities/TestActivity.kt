package io.github.romanvht.byedpi.activities

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatEditText
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.gson.Gson
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.data.DomainList
import io.github.romanvht.byedpi.benchmark.CONTENT_CALIBRATION_ID
import io.github.romanvht.byedpi.benchmark.CONTENT_CALIBRATION_REVISION
import io.github.romanvht.byedpi.benchmark.contentCalibrationResources
import io.github.romanvht.byedpi.lab.*
import io.github.romanvht.byedpi.services.TestService
import io.github.romanvht.byedpi.ui.R2Ui
import io.github.romanvht.byedpi.ui.TestProfileManager
import io.github.romanvht.byedpi.ui.mergeStrategyDraft
import io.github.romanvht.byedpi.ui.showStrategyPicker
import io.github.romanvht.byedpi.utility.DomainListUtils
import io.github.romanvht.byedpi.utility.getCmdArgs
import io.github.romanvht.byedpi.utility.getPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URI
import java.text.DateFormat
import java.util.Date
import java.util.UUID

class TestActivity : BaseActivity() {
    internal companion object {
        const val EXTRA_COMMAND_DRAFT = "netevolve.test.commandDraft"
    }
    private val ui by lazy { R2Ui(this) }
    private val store by lazy { ResearchStore(this) }
    private val prefs by lazy { getPreferences() }
    private val gson = Gson()
    private val profileManager by lazy { TestProfileManager(this) }
    private lateinit var start: MaterialButton
    private lateinit var commands: AppCompatEditText
    private lateinit var catalog: LinearLayout
    private lateinit var resultBox: LinearLayout
    private lateinit var profileButton: TextView
    private lateinit var planned: TextView
    private var lists = emptyList<DomainList>()
    private var factoryYoutubeResources = emptyList<ResearchResource>()
    private var picked = mutableSetOf<String>()
    private var contentCalibration = false
    private var profile = ResearchProfile.balanced
    private var latest: ResearchReport? = null
    private var expanded = mutableSetOf<Int>()
    private var pendingExport: String? = null
    private val export = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val data = pendingExport
        pendingExport = null
        if (uri != null && data != null) lifecycleScope.launch {
            val written = withContext(Dispatchers.IO) {
                runCatching { contentResolver.openOutputStream(uri)?.writer()?.use { it.write(data) } != null }.getOrDefault(false)
            }
            if (!written) toast(R.string.r3_manual_export_failed)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lab)
        findViewById<View>(R.id.lab_navigation).visibility = View.GONE
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            setTitle(R.string.r3_manual_title)
            setNavigationIcon(R.drawable.ic_close)
            setNavigationContentDescription(android.R.string.cancel)
            setNavigationOnClickListener { finish() }
        }
        val panel = findViewById<LinearLayout>(R.id.lab_content)
        picked = savedInstanceState?.getStringArrayList("lists")?.toMutableSet()
            ?: prefs.getStringSet("r3_manual_lists", setOf("youtube_universal")).orEmpty().toMutableSet()
        contentCalibration = savedInstanceState?.getBoolean("content_calibration") == true
        profile = (savedInstanceState?.getString("profile") ?: prefs.getString("r3_manual_profile", null))
            ?.let { runCatching { gson.fromJson(it, ResearchProfile::class.java) }.getOrNull() }
            ?: ResearchProfile.balanced
        expanded = savedInstanceState?.getIntegerArrayList("expanded")?.toMutableSet() ?: mutableSetOf()
        pendingExport = savedInstanceState?.getString("export")

        start = button(R.string.test_start, ::startOrStop).apply { id = R.id.startStopButton }
        ui.add(panel, start)
        val inputCard = ui.panel()
        ui.add(inputCard, ui.row().apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(ui.label(getText(R.string.r3_manual_commands), bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(button(R.string.r8_picker_title) {
                showStrategyPicker(this@TestActivity, multiple = true) { selected, replace ->
                    commands.setText(mergeStrategyDraft(commands.text.toString(), selected, replace))
                }
            })
        })
        commands = AppCompatEditText(this).apply {
            minLines = 3
            maxLines = 8
            gravity = android.view.Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            typeface = Typeface.MONOSPACE
            setText(savedInstanceState?.getString("commands")
                ?: intent.getStringExtra(EXTRA_COMMAND_DRAFT)
                ?: prefs.getString("r3_manual_commands", null)
                ?: prefs.getCmdArgs())
        }
        commands.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { if (::planned.isInitialized) updatePlan() }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })
        ui.add(inputCard, commands)
        ui.add(panel, inputCard, 9)
        catalog = ui.panel()
        ui.add(panel, catalog, 9)
        val profiles = ui.panel()
        profileButton = button(R.string.r3_manual_profile, ::selectProfile)
        planned = ui.label("", 13, R.color.lab_muted)
        ui.add(profiles, profileButton)
        ui.add(profiles, button(R.string.r2_profile_manage) {
            profileManager.show { previous, updated ->
                if (previous == profile.name && updated != null) {
                    profile = updated
                } else if (updated == null && (previous == null || previous == profile.name)) {
                    profile = profileManager.profiles().firstOrNull { it.name == profile.name }
                        ?: ResearchProfile.balanced
                }
                updatePlan()
            }
        })
        ui.add(profiles, planned)
        ui.add(panel, profiles, 9)
        resultBox = ui.column()
        ui.add(panel, resultBox, 9)
        ui.add(panel, button(R.string.r2_history, ::history), 9)
        updatePlan()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                TestService.research.collect(::render)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            val (loadedLists, factory) = withContext(Dispatchers.IO) {
                DomainListUtils.syncLists(this@TestActivity)
                val domains = assets.open("proxytest_youtube_universal.sites").bufferedReader().useLines {
                    lines -> lines.map(String::trim).filter(String::isNotEmpty).distinct().toList()
                }
                DomainListUtils.getLists(this@TestActivity) to
                    DomainList("youtube_universal", "YouTube", domains, isBuiltIn = true).researchResources()
            }
            lists = loadedLists
            factoryYoutubeResources = factory
            renderCatalog()
            if (latest == null) latest = store.history(improve = null, manual = true).firstOrNull()?.afterProcessRestart()
            render(TestService.research.value)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putStringArrayList("lists", ArrayList(picked))
        outState.putBoolean("content_calibration", contentCalibration)
        outState.putIntegerArrayList("expanded", ArrayList(expanded))
        outState.putString("profile", gson.toJson(profile))
        outState.putString("commands", commands.text.toString())
        outState.putString("export", pendingExport?.takeIf { it.length < 50_000 })
        super.onSaveInstanceState(outState)
    }

    private fun renderCatalog() {
        catalog.removeAllViews()
        ui.add(catalog, ui.label(getText(R.string.r2_resource_lists), bold = true))
        ui.add(catalog, CheckBox(this).apply {
            setText(R.string.r10_content_calibration_title)
            isChecked = contentCalibration
            setOnCheckedChangeListener { _, checked ->
                contentCalibration = checked
                renderCatalog()
            }
        }, 4)
        if (contentCalibration) {
            ui.add(catalog, ui.label(getText(R.string.r10_content_calibration_hint), 12, R.color.lab_muted), 2)
        }
        val visible = if (contentCalibration) emptyList() else DomainListUtils.catalog(lists, picked)
        for (pair in visible.chunked(2)) {
            ui.add(catalog, ui.row().apply {
                for ((index, list) in pair.withIndex()) {
                    ui.equal(this, CheckBox(this@TestActivity).apply {
                        text = "${list.name} · ${list.domains.size}"
                        textSize = 12f
                        minHeight = ui.dp(44)
                        isChecked = list.id in picked
                        setOnCheckedChangeListener { _, checked ->
                            if (checked) picked.add(list.id) else picked.remove(list.id)
                            updatePlan()
                        }
                    }, if (index == 0) 0 else 6)
                }
            })
        }
        ui.add(catalog, button(R.string.domain_lists) {
            startActivity(Intent(this, TestSettingsActivity::class.java).putExtra("open_fragment", "domain_lists"))
        })
        updatePlan()
    }

    private fun selectProfile() {
        val available = profileManager.profiles()
        AlertDialog.Builder(this).setTitle(R.string.r3_manual_profile)
            .setItems(available.map(::profileLabel).toTypedArray()) { _, index ->
                profile = available[index]
                updatePlan()
            }.show()
    }

    private fun profileLabel(item: ResearchProfile): String {
        val name = profileManager.label(item)
        return "$name · ${item.delaySeconds}/${item.repeats}/${item.parallelism}/${item.timeoutSeconds}"
    }

    private fun requestedCommands() = commands.text?.toString().orEmpty().lineSequence().map(String::trim).filter(String::isNotEmpty).toList()

    private fun selectedResources() = if (contentCalibration) contentCalibrationResources()
        else lists.filter { it.id in picked }
            .flatMap { it.researchResourcesWithFactoryYoutube(factoryYoutubeResources) }.uniqueGetTargets()

    private fun updatePlan() {
        val count = selectedResources().size
        profileButton.text = profileLabel(profile)
        val excluded = if (contentCalibration) emptyList() else
            lists.filter { it.id in picked }.flatMap { unsupportedHttpControls(it) }.distinct()
        val totals = getString(R.string.r3_manual_plan, count, count * profile.repeats, requestedCommands().size)
        planned.text = if (excluded.isEmpty()) totals else "$totals\n${getString(R.string.r3_list_service_unsupported, excluded.joinToString(", "))}"
    }

    private fun startOrStop() {
        val current = TestService.research.value
        if (current.running && current.report?.isManual == true) {
            TestService.stop()
            return
        }
        val network = TestService.researchNetwork(this)
        if (network == null || TestService.isRunning) {
            toast(R.string.ne_trial_busy)
            return
        }
        val selected = if (contentCalibration) emptyList() else lists.filter { it.id in picked }
        val resources = selectedResources()
        val input = requestedCommands()
        val count = input.size.toLong() * resources.size * profile.repeats
        if (input.isEmpty() || input.size > 40 || resources.isEmpty() || resources.size > 200 ||
            count > 12_000 || selected.any { ResourceList.parse(it.domains.joinToString("\n"), ResourceKind.HTTP).invalidLines.isNotEmpty() }) {
            toast(R.string.r3_manual_invalid)
            return
        }
        for ((index, command) in input.withIndex()) {
            val parsed = runCatching { StrategyArguments.parse(command) }.getOrNull()
            if (parsed == null || parsed.options.isEmpty() || parsed.blockedFlags.isNotEmpty()) {
                commands.error = getString(R.string.r3_manual_invalid_command, index + 1)
                return
            }
        }
        prefs.edit().putString("r3_manual_commands", commands.text.toString())
            .putStringSet("r3_manual_lists", picked.toSet()).putString("r3_manual_profile", gson.toJson(profile)).apply()
        val names = if (contentCalibration) listOf(getString(R.string.r10_content_calibration_title)) else selected.map(DomainList::name)
        val ids = if (contentCalibration) listOf(CONTENT_CALIBRATION_ID) else selected.map(DomainList::id)
        val plan = ResearchPlan(false, "", 0, resources, names, profile, 100,
            1_800, (count * 2).coerceAtMost(12_000).toInt() +
                input.size * ResearchControlEndpoint.MAX_PROBES_PER_BATCH, network.label, network.handle,
            emptyList(), DomainListUtils.hostListReferences(lists), profile.sni,
            context = ResearchContext(null, null, null, network.carrierCode, ids,
                YOUTUBE_CATALOG_VERSION.takeIf { selected.any { list -> list.id == "youtube_universal" && list.isBuiltIn && !list.isModified } }),
            manualCommands = input, contentCalibrationRevision = CONTENT_CALIBRATION_REVISION.takeIf { contentCalibration })
        val report = ResearchReport(UUID.randomUUID().toString(), System.currentTimeMillis(), plan)
        TestService.startResearch(this, report).message?.let { toast(it) }
    }

    private fun render(value: ResearchStatus) {
        if (value.report?.isManual == true) latest = value.report
        val active = value.running && value.report?.isManual == true
        start.setText(if (active) R.string.test_stop else R.string.test_start)
        start.isEnabled = !value.stopping && (!TestService.isRunning || active)
        commands.isEnabled = !active
        resultBox.removeAllViews()
        val report = latest
        if (report == null) {
            ui.add(resultBox, ui.label(getText(R.string.r2_dns_empty), 13, R.color.lab_muted))
            return
        }
        val draft = if (active) value.manualProgress else report.manualPending
        val status = when {
            active && value.stopping -> R.string.r3_manual_stopping
            active -> R.string.r2_research_active
            else -> when (report.outcome) {
                ResearchOutcome.MANUAL_COMPLETE -> R.string.r3_manual_complete
                ResearchOutcome.MANUAL_PARTIAL -> R.string.r3_manual_partial
                ResearchOutcome.NETWORK_CHANGED -> R.string.lab_dns_network_change
                ResearchOutcome.INFRASTRUCTURE -> R.string.r2_infrastructure
                ResearchOutcome.STOPPED -> R.string.r2_stopped
                ResearchOutcome.TIME -> R.string.r2_time
                ResearchOutcome.BUDGET, ResearchOutcome.RESPONSE_BUDGET -> R.string.r2_budget
                else -> R.string.r2_interrupted
            }
        }
        ui.add(resultBox, ui.label(getText(status), bold = true))
        if (report.controlMode == ResearchControlMode.STANDARD)
            ui.add(resultBox, ui.label(getText(R.string.r10_control_standard), 13, R.color.lab_muted), 4)
        ui.add(resultBox, ui.label(report.plan.networkLabel, 12, R.color.lab_muted), 2)
        ui.add(resultBox, ui.label(getText(R.string.r10_functional_not_measured), 12, R.color.lab_muted), 3)
        if (report.plan.contentCalibrationRevision == CONTENT_CALIBRATION_REVISION)
            ui.add(resultBox, ui.label(getText(R.string.r10_content_calibration_hint), 12, R.color.lab_muted), 3)
        if (report.outcome == ResearchOutcome.MANUAL_PARTIAL) {
            val measured = report.measurements.filter { it.phase == ResearchPhase.MANUAL }.map(ResearchMeasurement::generation).toSet()
            report.plan.manualCommands.orEmpty().forEachIndexed { index, command ->
                if (index + 1 !in measured)
                    ui.add(resultBox, ui.label(getString(R.string.r3_manual_excluded, command), 13, R.color.lab_muted), 4)
            }
        }
        report.lastTransportIssue?.takeIf { report.outcome == ResearchOutcome.INFRASTRUCTURE ||
            report.outcome == ResearchOutcome.MANUAL_PARTIAL }?.let { fault ->
            val text = when (fault.reason) {
                "EXTERNAL_ROUTE_UNATTESTED" -> getText(R.string.r9_route_unattested)
                "EXTERNAL_CONTROL_NOT_CONFIGURED" -> getText(R.string.r10_control_missing)
                "EXTERNAL_CONTROL_INVALID" -> getText(R.string.r10_control_invalid)
                else -> fault.technicalMessage
            }
            ui.add(resultBox, ui.label(text, 13, R.color.lab_muted), 4)
        }
        val results = report.measurements + listOfNotNull(draft)
        if (results.isEmpty() && !active) ui.add(resultBox, ui.label(getText(R.string.r3_manual_no_probes), 13), 4)
        for (row in results) {
            val card = ui.panel()
            val expected = report.plan.resources.size * row.profile.repeats
            ui.add(card, ui.label(row.command, 13, bold = true).apply { typeface = Typeface.MONOSPACE })
            val assessment = report.assessment(row)
            val label = if (row.origin != null && assessment.validity != MeasurementValidity.VALID)
                getString(R.string.r9_raw_probe_progress, row.total, expected)
            else getString(R.string.r3_manual_results, row.total, expected, row.successes)
            ui.add(card, ui.label(label, 13), 5)
            if (assessment.validity == MeasurementValidity.VALID) {
                if (assessment.optionalServiceProbes > 0) ui.add(card, ui.label(getString(R.string.r8_morphe_optional_probes,
                    assessment.successfulOptionalServiceProbes, assessment.optionalServiceProbes), 12, R.color.lab_muted), 2)
                val stability = assessment.stability?.let(::localizedResearchPercent).orEmpty()
                val availability = assessment.availability?.let(::localizedResearchPercent).orEmpty()
                ui.add(card, ui.label(getString(R.string.r5_manual_scoring, stability, availability), 12, R.color.lab_muted), 2)
                assessment.searchSignal?.let { signal ->
                    ui.add(card, ui.label(getString(R.string.r10_search_signal_result, signal.responseProbes,
                        signal.totalProbes, signal.sampleProbes, localizedResearchPercent(signal.rating)), 12, R.color.lab_muted), 2)
                }
                assessment.contentCalibration?.let { content ->
                    ui.add(card, ui.label(getString(R.string.r10_content_search_result, content.pagePasses, content.repeats,
                        content.imagePasses, content.repeats, localizedResearchPercent(content.rating)), 12, R.color.lab_muted), 2)
                }
                val p50 = assessment.latencyP50Ms
                val p95 = assessment.latencyP95Ms
                if (p50 != null && p95 != null) {
                    ui.add(card, ui.label(getString(R.string.lab_dns_percentiles, p50, p95), 12, R.color.lab_muted), 2)
                    if (assessment.latencyP95LowConfidence) ui.add(card,
                        ui.label(getString(R.string.r5_p95_sample, assessment.successfulProbes), 12, R.color.lab_muted), 2)
                }
            }
            ui.add(card, LinearProgressIndicator(this).apply {
                max = expected.coerceAtLeast(1)
                progress = row.total.coerceIn(0, max)
            }, 4)
            ui.add(card, button(if (row.generation in expanded) R.string.r3_manual_hide else R.string.r3_manual_details) {
                if (!expanded.add(row.generation)) expanded.remove(row.generation)
                render(TestService.research.value)
            })
            if (row.generation in expanded) for (probe in row.probes) {
                val protocol = runCatching { URI(probe.url).scheme.uppercase() }.getOrDefault("")
                val result = probe.failure?.name ?: probe.statusCode?.toString().orEmpty()
                ui.add(card, ui.label("${probe.url} · $protocol · ${probe.elapsedMs} ms · $result", 12), 2)
                if (assessment.validity == MeasurementValidity.VALID)
                    probe.contentObservation?.let { observation ->
                        ui.add(card, ui.label(getString(R.string.r10_content_calibration_result,
                            observation.contractId, observation.contentCheck), 12, R.color.lab_muted), 2)
                    }
            }
            ui.add(resultBox, card, 8)
        }
        if (!active && report.canResume) ui.add(resultBox, button(R.string.r2_resume) {
            TestService.startResearch(this, report).message?.let { toast(it) }
        })
        if (!active) {
            val actions = ui.row()
            ui.equal(actions, button(R.string.r2_copy) {
                getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                    ClipData.newPlainText(getString(R.string.r3_manual_title), gson.toJson(report)),
                )
            })
            ui.equal(actions, button(R.string.r2_export) {
                pendingExport = gson.toJson(report)
                export.launch("NetEvolve-manual-${report.id}.json")
            }, 7)
            ui.add(resultBox, actions, 6)
        }
    }

    private fun history() {
        lifecycleScope.launch {
            val reports = store.history(improve = null, manual = true)
            AlertDialog.Builder(this@TestActivity).setTitle(R.string.r2_history)
                .setItems(reports.map { DateFormat.getDateTimeInstance().format(Date(it.createdAt)) }.toTypedArray()) { _, index ->
                    if (TestService.research.value.running) return@setItems
                    latest = reports[index].afterProcessRestart()
                    render(ResearchStatus())
                }.setNegativeButton(android.R.string.cancel, null).show()
        }
    }

    private fun button(title: Int, action: () -> Unit) = MaterialButton(this).apply {
        setText(title)
        isAllCaps = false
        ui.styleR3Button(this, primary = title == R.string.test_start)
        setOnClickListener { action() }
    }

    private fun toast(text: Int) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
}
