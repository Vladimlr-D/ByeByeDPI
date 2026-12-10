package io.github.romanvht.byedpi.activities

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.widget.ScrollView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.core.view.doOnPreDraw
import androidx.core.widget.doAfterTextChanged
import io.github.romanvht.byedpi.ui.R2Ui
import io.github.romanvht.byedpi.ui.guideHelp
import io.github.romanvht.byedpi.ui.R2MetricRing
import io.github.romanvht.byedpi.ui.R2TrendView
import io.github.romanvht.byedpi.ui.ApplicationPicker
import io.github.romanvht.byedpi.ui.TestProfileManager
import io.github.romanvht.byedpi.ui.showStrategyPicker
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import io.github.romanvht.byedpi.ui.renderOperationProgress
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.data.DomainList
import io.github.romanvht.byedpi.diagnostics.DiagnosticRuntime
import io.github.romanvht.byedpi.diagnostics.EntryMilestone
import io.github.romanvht.byedpi.diagnostics.ReliabilityRuntime
import io.github.romanvht.byedpi.diagnostics.ResearchEntry
import io.github.romanvht.byedpi.diagnostics.isCrashId
import io.github.romanvht.byedpi.lab.*
import io.github.romanvht.byedpi.services.TestService
import io.github.romanvht.byedpi.utility.DomainListUtils
import io.github.romanvht.byedpi.utility.HistoryUtils
import io.github.romanvht.byedpi.utility.ResearchLibrarySave
import io.github.romanvht.byedpi.utility.StrategyLibraryBackup
import io.github.romanvht.byedpi.utility.StrategyLibraryFormat
import androidx.core.widget.NestedScrollView
import io.github.romanvht.byedpi.utility.getCmdArgs
import io.github.romanvht.byedpi.utility.getPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.util.Date
import java.util.UUID
import kotlin.random.Random

class LabResearchActivity : BaseActivity() {
    internal companion object {
        const val ENTRY_ID = "research_entry_id"
        const val ENTRY_ROUTE = "research_entry_route"
    }

    private val entryId by lazy { intent.getStringExtra(ENTRY_ID)?.takeIf(::isCrashId) ?: UUID.randomUUID().toString() }
    private val entryRoute by lazy {
        ResearchEntry.entries.firstOrNull { it.name == intent.getStringExtra(ENTRY_ROUTE) } ?: ResearchEntry.DIRECT
    }
    private var boundFirstReport = false
    private var expandedRunId: String? = null
    private val expandedCandidates = linkedSetOf<String>()
    private var lastRenderedStatus: ResearchStatus? = null
    private var librarySnapshot: StrategyLibraryBackup? = null
    private val library by lazy { HistoryUtils(this) }
    private val improve by lazy { intent.getBooleanExtra("improve", false) }
    private val ui by lazy { R2Ui(this) }
    private lateinit var advanced: LinearLayout
    private lateinit var summaryGoal: TextView
    private lateinit var summaryTime: TextView
    private lateinit var summaryProfile: TextView
    private lateinit var connectionLine: TextView
    private lateinit var exclusions: TextView
    private lateinit var panel: LinearLayout
    private lateinit var form: LinearLayout
    private lateinit var status: LinearLayout
    private lateinit var dependencyPanel: LinearLayout
    private lateinit var startButton: MaterialButton
    private lateinit var networkButton: MaterialButton
    private lateinit var appButton: MaterialButton
    private lateinit var bindButton: MaterialButton
    private var targetPackage: String? = null
    private var operatorProfileId: String? = null
    private var expert: ResearchExpert? = null
    private val preferences by lazy { ResearchPreferences(this) }
    private lateinit var listButton: MaterialButton
    private lateinit var profileButton: MaterialButton
    private lateinit var commandField: EditText
    private var workerSetup: MaterialButton? = null
    private lateinit var seedField: EditText
    private lateinit var goalField: EditText
    private lateinit var durationField: EditText
    private lateinit var goalSwitch: MaterialSwitch
    private lateinit var durationSwitch: MaterialSwitch
    private lateinit var stopSummary: TextView
    private var selectedLists = linkedSetOf<String>()
    private var availableLists = emptyList<DomainList>()
    private var chosenProfile: ResearchProfile? = null
    private var testProfileOverride = false
    private val profileManager by lazy { TestProfileManager(this) }
    private var exportReport: ResearchReport? = null
    private var latest: ResearchReport? = null
    private var preparing = false
    private var loadingDependencies: Job? = null
    private var catalogUnavailable = false
    private var checkpointUnavailable = false
    private var unreadableReports = 0
    private val store by lazy { ResearchStore(this) }
    private val gson = Gson()
    private val export = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val report = exportReport
        if (uri != null && report != null) lifecycleScope.launch(Dispatchers.IO) {
            runCatching { contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(exportJson(report)) } }
        }
        exportReport = null
    }

    private val openExternalControl = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) lifecycleScope.launch {
            val imported = withContext(Dispatchers.IO) {
                runCatching {
                    val document = requireNotNull(contentResolver.openInputStream(uri)).use(ResearchExternalControl::readDocument)
                    document to ResearchExternalControl.parse(document)
                }.getOrNull()
            }
            if (imported == null) {
                Toast.makeText(this@LabResearchActivity, R.string.r10_control_invalid, Toast.LENGTH_LONG).show()
            } else {
                val (document, contract) = imported
                AlertDialog.Builder(this@LabResearchActivity).setTitle(R.string.r10_control_title)
                    .setMessage(getString(R.string.r10_control_permission, contract.endpoint.host, contract.fingerprint))
                    .setPositiveButton(R.string.r10_control_authorize) { _, _ -> saveExternalControl(document) }
                    .setNegativeButton(android.R.string.cancel, null).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ReliabilityRuntime.mark(entryId, entryRoute, EntryMilestone.ACTIVITY_CREATE)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lab)
        expandedRunId = savedInstanceState?.getString("expanded_run_id")
        expandedCandidates.addAll(savedInstanceState?.getStringArrayList("expanded_candidates").orEmpty())
        findViewById<View>(R.id.lab_navigation).isVisible = false
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            setTitle(if (improve) R.string.ne_improve else R.string.ne_create)
            setNavigationIcon(R.drawable.ic_close)
            setNavigationContentDescription(android.R.string.cancel)
            setNavigationOnClickListener { finish() }
        }
        panel = findViewById(R.id.lab_content)
        dependencyPanel = column().also(panel::addView)
        status = column().also(panel::addView)
        form = column().also(panel::addView)
        val prefs = getPreferences()
        chosenProfile = savedInstanceState?.getString("profile")
            ?.let { runCatching { gson.fromJson(it, ResearchProfile::class.java) }.getOrNull() }
        testProfileOverride = savedInstanceState?.getBoolean("test_profile_override") ?: false
        targetPackage = savedInstanceState?.getString("target_package") ?: prefs.getString("r3_last_target_$improve", null)
        operatorProfileId = savedInstanceState?.getString("operator_profile") ?: prefs.getString("r3_last_network_$improve", null)
        expert = savedInstanceState?.getString("expert")?.let {
            runCatching { gson.fromJson(it, ResearchExpert::class.java) }.getOrNull()
        }
        selectedLists = savedInstanceState?.getStringArrayList("lists")?.toCollection(linkedSetOf())
            ?: prefs.getString("r2_last_lists", "youtube_universal").orEmpty().split(',').toCollection(linkedSetOf())
        val intro = ui.panel()
        ui.add(intro, ui.label(getText(R.string.r3_smart_intro), 15, bold = true))
        connectionLine = ui.label("", 13, R.color.lab_muted)
        ui.add(intro, connectionLine, 5)
        ui.add(form, intro, 8)
        appButton = form.button(R.string.audit_target_app) { chooseTargetApplication() }
        exclusions = ui.label("", 12, R.color.lab_muted).apply { isVisible = false }
        ui.add(form, exclusions, 4)
        ui.add(form, ui.row().apply {
            ui.equal(this, smartMetric(R.string.r2_goal, { summaryGoal = it }) { goalSwitch.requestFocus() })
            ui.equal(this, smartMetric(R.string.r2_duration_minutes, { summaryTime = it }) { durationSwitch.requestFocus() }, 6)
            ui.equal(this, smartMetric(R.string.r3_manual_profile, { summaryProfile = it }, ::chooseProfile), 6)
        }, 8)
        if (improve) {
            val baselineCard = ui.panel()
            commandField = baselineCard.field(R.string.r2_baseline, savedInstanceState?.getString("command")
                ?: intent.getStringExtra("command") ?: getPreferences().getCmdArgs(), numeric = false)
            baselineCard.pair { left, right ->
                left.button(R.string.r8_picker_title) { chooseCommand() }
                right.button(R.string.r3_paste) {
                    val text = getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.coerceToText(this)
                    if (text != null) commandField.setText(text)
                }
            }
            baselineCard.button(R.string.r8_language_format) { previewStrategyFormat() }
            ui.add(form, baselineCard, 8)
        }
        val goals = ui.panel(padding = 10)
        ui.add(goals, ui.row().apply {
            addView(ui.label(getText(R.string.r4_research_conditions), 15, bold = true),
                LinearLayout.LayoutParams(0, -2, 1f))
            addView(guideHelp(this@LabResearchActivity, "targets"), LinearLayout.LayoutParams(dp(54), -2))
        })
        goals.pair { left, right ->
            goalSwitch = MaterialSwitch(this).apply {
                setText(R.string.r4_goal_enable)
                isChecked = savedInstanceState?.getBoolean("goal_enabled")
                    ?: prefs.getBoolean("r4_goal_enabled_$improve", true)
                ui.add(left, this)
            }
            goalField = left.field(R.string.r4_stability_target,
                savedInstanceState?.getString("goal") ?: prefs.getString("r3_last_goal_$improve", "90").orEmpty())
            goalField.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            durationSwitch = MaterialSwitch(this).apply {
                setText(R.string.r4_time_enable)
                isChecked = savedInstanceState?.getBoolean("time_enabled")
                    ?: prefs.getBoolean("r4_time_enabled_$improve", true)
                ui.add(right, this)
            }
            durationField = right.field(R.string.r2_duration_minutes,
                savedInstanceState?.getString("duration") ?: prefs.getString("r3_last_duration_$improve", "10").orEmpty())
        }
        ui.add(goals, ui.row().apply {
            for ((index, minutes) in listOf(10, 30, 60, 180).withIndex()) {
                ui.equal(this, MaterialButton(this@LabResearchActivity).apply {
                    ui.styleR3Button(this, primary = false)
                    text = minutes.toString()
                    contentDescription = getString(R.string.r3_smart_minutes, minutes.toString())
                    setOnClickListener {
                        durationSwitch.isChecked = true
                        durationField.setText(minutes.toString())
                    }
                }, if (index == 0) 0 else 4)
            }
        }, 4)
        stopSummary = ui.label("", 13, R.color.lab_muted).also { ui.add(goals, it, 6) }
        goalSwitch.setOnCheckedChangeListener { _, _ -> updateSmartMetrics() }
        durationSwitch.setOnCheckedChangeListener { _, _ -> updateSmartMetrics() }
        ui.add(form, goals, 8)
        startButton = form.button(if (improve) R.string.r3_start_improve else R.string.r3_start_create) { start() }
        workerSetup = form.button(R.string.r4_workers) { showWorkerPolicy() }.apply {
            text = workerPolicyLabel()
        }
        ui.add(form, ui.actionRow(R.drawable.baseline_settings_24, getText(R.string.r3_professional)) {
            advanced.isVisible = !advanced.isVisible
        }, 9)
        advanced = ui.panel().also { ui.add(form, it, 8) }.apply {
            isVisible = savedInstanceState?.getBoolean("advanced") ?: false
        }
        networkButton = advanced.button(R.string.audit_operator_profiles) { chooseNetworkProfile() }
        advanced.pair { left, right ->
            listButton = left.button(R.string.r2_resource_lists) { chooseLists() }
            bindButton = right.button(R.string.audit_bind_lists) { bindApplicationLists() }
        }
        advanced.pair { left, right ->
            left.button(R.string.domain_lists) {
                startActivity(Intent(this, TestSettingsActivity::class.java).putExtra("open_fragment", "domain_lists"))
            }
            right.button(R.string.r2_profile_manage) { manageProfiles() }
        }
        profileButton = advanced.button(R.string.r2_profile_auto) { chooseProfile() }
        advanced.pair { left, right ->
            seedField = left.field(R.string.ne_seed, savedInstanceState?.getString("seed").orEmpty(), signed = true)
            right.button(R.string.r2_random_seed) { seedField.setText(Random.nextLong().toString()) }
        }
        advanced.button(R.string.audit_expert) { editExpert() }
        ui.add(advanced, ui.label(getText(R.string.r2_metric_contract), 12, R.color.lab_muted), 6)
        advanced.button(R.string.audit_history_retention) { editRetention() }
        ui.add(form, ui.actionRow(R.drawable.ic_documentation, getText(R.string.r2_history)) { showHistory() }, 9)
        goalField.doAfterTextChanged { updateSmartMetrics() }
        durationField.doAfterTextChanged { updateSmartMetrics() }
        updateSmartMetrics()
        updateTargetLabels()
        ReliabilityRuntime.mark(entryId, entryRoute, EntryMilestone.FORM_BOUND)
        panel.doOnPreDraw { ReliabilityRuntime.mark(entryId, entryRoute, EntryMilestone.FIRST_DRAW) }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                TestService.research.collect { state ->
                    if (latest?.id == state.lastResetId) latest = null
                    if (state.report?.isManual == false && state.report.plan.improve == improve) {
                        latest = state.report
                        renderStatus(state)
                    } else {
                        renderStatus(ResearchStatus(latest, running = state.running, stopping = state.stopping, resetting = state.resetting))
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshDependencies()
        lifecycleScope.launch {
            refreshLibrarySnapshot()
        }
        lifecycleScope.launch {
            certifiedWorkerLevel = withContext(Dispatchers.IO) {
                WorkerIsolationStore(this@LabResearchActivity).availableLevels().lastOrNull() ?: 0
            }
            workerSetup?.text = workerPolicyLabel()
        }
    }

    private fun refreshDependencies() {
        loadingDependencies?.cancel()
        renderDependencies(loading = true)
        loadingDependencies = lifecycleScope.launch {
            try {
                availableLists = withContext(Dispatchers.IO) {
                    DomainListUtils.syncLists(this@LabResearchActivity)
                    DomainListUtils.getLists(this@LabResearchActivity)
                }
                catalogUnavailable = false
            } catch (failure: IOException) {
                catalogUnavailable = true
                DiagnosticRuntime.researchDependencyUnavailable(this@LabResearchActivity, "RESEARCH_ENTRY", "RESOURCE_CATALOG", failure)
            }
            updateResourceLabel()
            updateTargetLabels()
            refreshCurrentCheckpoint()
            renderDependencies()
            ReliabilityRuntime.mark(entryId, entryRoute, EntryMilestone.LOAD_FINISHED)
        }
    }

    override fun onDestroy() {
        if (isFinishing) ReliabilityRuntime.mark(entryId, entryRoute, EntryMilestone.EXIT)
        super.onDestroy()
    }

    private fun renderDependencies(loading: Boolean = false) {
        dependencyPanel.removeAllViews()
        startButton.isEnabled = !loading && !catalogUnavailable && !checkpointUnavailable
        if (loading) dependencyPanel.label(getString(R.string.r8_research_loading))
        if (loading || !catalogUnavailable && !checkpointUnavailable && unreadableReports == 0) return
        if (catalogUnavailable) dependencyPanel.label(getString(R.string.r8_research_catalog_unavailable))
        if (checkpointUnavailable) dependencyPanel.label(getString(R.string.r8_research_checkpoint_unavailable))
        if (unreadableReports > 0) dependencyPanel.label(getString(R.string.r9_checkpoint_unreadable, unreadableReports))
        dependencyPanel.button(R.string.r8_retry) { refreshDependencies() }
        dependencyPanel.button(R.string.r7_diagnostic_details) {
            startActivity(Intent(this, DiagnosticSessionsActivity::class.java))
        }
    }

    private suspend fun refreshCurrentCheckpoint() {
        val before = TestService.research.value
        val saved = readHistory(currentOnly = true) ?: return
        if (TestService.research.value !== before || TestService.isRunning) return
        latest = before.report?.takeIf { !it.isManual && it.plan.improve == improve }
            ?: saved.firstOrNull()?.afterProcessRestart()
        renderStatus(ResearchStatus(latest))
    }

    private suspend fun readHistory(currentOnly: Boolean = false): List<ResearchReport>? = try {
        store.readHistory(improve, TestService.research.value.takeIf { it.running }?.report?.id, currentOnly = currentOnly)
            .also { checkpointUnavailable = false; unreadableReports = it.unreadableCount }.reports
    } catch (failure: ResearchStore.ResetMarkerUnavailable) {
        checkpointUnavailable = true
        DiagnosticRuntime.researchDependencyUnavailable(this, "RESEARCH_ENTRY",
            if (improve) "IMPROVE_RESET_MARKER" else "CREATE_RESET_MARKER", failure)
        null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("expanded_run_id", expandedRunId)
        outState.putStringArrayList("expanded_candidates", ArrayList(expandedCandidates))
        outState.putStringArrayList("lists", ArrayList(selectedLists))
        outState.putBoolean("advanced", advanced.isVisible)
        outState.putString("target_package", targetPackage)
        outState.putString("operator_profile", operatorProfileId)
        outState.putString("expert", expert?.let(gson::toJson))
        if (improve) outState.putString("command", commandField.text.toString())
        outState.putString("profile", chosenProfile?.let { gson.toJson(it) })
        outState.putBoolean("test_profile_override", testProfileOverride)
        outState.putString("goal", goalField.text.toString())
        outState.putString("seed", seedField.text.toString())
        outState.putString("duration", durationField.text.toString())
        outState.putBoolean("goal_enabled", goalSwitch.isChecked)
        outState.putBoolean("time_enabled", durationSwitch.isChecked)
        super.onSaveInstanceState(outState)
    }

    private fun chooseCommand() {
        showStrategyPicker(this, multiple = false) { selected, _ -> commandField.setText(selected.single()) }
    }

    private fun previewStrategyFormat() {
        val previous = commandField.text.toString()
        val parsed = try {
            StrategyArguments.parse(previous)
        } catch (_: IllegalArgumentException) {
            commandField.error = getString(R.string.r2_invalid)
            return
        }
        val formatted = parsed.formatted()
        if (formatted == previous) {
            Toast.makeText(this, R.string.r8_language_format_same, Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this).setTitle(R.string.r8_language_format).setMessage(formatted)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                commandField.setText(formatted)
                com.google.android.material.snackbar.Snackbar.make(panel, R.string.r8_language_draft_formatted,
                    com.google.android.material.snackbar.Snackbar.LENGTH_LONG).setAction(R.string.r8_undo) {
                    if (commandField.text.toString() == formatted) commandField.setText(previous)
                }.show()
            }.show()
    }

    private fun chooseLists() {
        val catalog = DomainListUtils.catalog(availableLists, selectedLists)
        if (catalog.isEmpty()) return
        val current = selectedLists.toMutableSet()
        AlertDialog.Builder(this).setTitle(R.string.r2_resource_lists).setMultiChoiceItems(
            catalog.map { "${it.name} · ${it.domains.size}" }.toTypedArray(),
            catalog.map { it.id in selectedLists }.toBooleanArray(),
        ) { _, position, checked ->
            val id = catalog[position].id
            if (checked) current.add(id) else current.remove(id)
        }.setPositiveButton(android.R.string.ok) { _, _ ->
            selectedLists = current.toCollection(linkedSetOf())
            getPreferences().edit().putString("r2_last_lists", selectedLists.joinToString(",")).apply()
            updateResourceLabel()
        }.setNegativeButton(android.R.string.cancel, null).show()
    }


    private fun updateResourceLabel() {
        listButton.text = getString(R.string.r2_resources_count, availableLists.count { it.id in selectedLists },
            selectedResources().size)
        val excluded = availableLists.filter { it.id in selectedLists }.flatMap { unsupportedHttpControls(it) }.distinct()
        exclusions.isVisible = excluded.isNotEmpty()
        if (excluded.isNotEmpty()) exclusions.text = getString(R.string.r3_list_service_unsupported, excluded.joinToString(", "))
    }

    private fun selectedResources(): List<ResearchResource> = availableLists.filter { it.id in selectedLists }
        .flatMap(DomainList::researchResources).uniqueGetTargets()

    private fun profileLabel(profile: ResearchProfile) = profileManager.label(profile)

    private fun allProfiles() = profileManager.profiles()

    private fun effectiveTestProfile(network: ResearchNetworkProfile?): ResearchProfile? =
        if (testProfileOverride) chosenProfile else network?.defaultTest

    private fun updateProfileLabel() {
        val network = selectedNetworkProfile(TestService.researchNetwork(this))
        val selected = effectiveTestProfile(network)
        profileButton.text = selected?.let { "${profileLabel(it)} · ${it.repeats} ×" } ?: getString(R.string.r2_profile_auto)
        summaryProfile.text = selected?.let(::profileLabel) ?: getString(R.string.r3_short_auto)
    }

    private fun chooseProfile() {
        val profiles = allProfiles()
        val options = listOf(getString(R.string.audit_operator_inherit), getString(R.string.r2_profile_auto)) +
            profiles.map(::profileLabel)
        AlertDialog.Builder(this).setTitle(R.string.r2_profile_manage)
            .setItems(options.toTypedArray()) { _, row ->
                testProfileOverride = row != 0
                chosenProfile = profiles.getOrNull(row - 2)
                updateProfileLabel()
                updateResourceLabel()
            }.show()
    }

    private fun manageProfiles() {
        profileManager.show { previous, updated ->
            if (updated != null || previous == null || chosenProfile?.name == previous) {
                chosenProfile = updated
                testProfileOverride = updated != null
            }
            updateProfileLabel()
            updateResourceLabel()
        }
    }

    private fun start() {
        if (preparing) return
        val workers = workerPolicy()
        val admission = workers.admission(productionWorkerLimits(this, certifiedWorkerLevel))
        if (!admission.allowed) {
            Toast.makeText(this, workerReason(admission.blocker),
                Toast.LENGTH_LONG).show()
            return
        }
        val network = TestService.researchNetwork(this)
        if (network == null || TestService.isRunning) {
            Toast.makeText(this, R.string.ne_trial_busy, Toast.LENGTH_LONG).show()
            return
        }
        val baseline = if (improve) commandField.text.toString() else ""
        val command = runCatching { StrategyArguments.parse(baseline) }.getOrElse {
            if (improve) commandField.error = it.message ?: getString(R.string.r2_invalid)
            return
        }
        if (improve && (command.options.isEmpty() || command.blockedFlags.isNotEmpty())) {
            commandField.error = getString(R.string.r2_invalid_options, command.blockedFlags.joinToString(" "))
            return
        }
        val resources = selectedResources()
        val options = availableLists.filter { it.id in selectedLists }
        if (resources.isEmpty() || resources.size > 200 ||
            options.any { ResourceList.parse(it.domains.joinToString("\n"), ResourceKind.HTTP).invalidLines.isNotEmpty() }) {
            Toast.makeText(this, R.string.r2_invalid_resources, Toast.LENGTH_LONG).show()
            return
        }
        val seedInput = seedField.text.toString().trim()
        val seed = if (seedInput.isEmpty()) Random.nextLong() else seedInput.toLongOrNull()
        val goalTenths = goalField.text.toString().trim().replace(',', '.').toBigDecimalOrNull()
            ?.let { runCatching { it.movePointRight(1).intValueExact() }.getOrNull() }?.takeIf { it in 500..1000 }
        val duration = durationField.text.toString().toIntOrNull()?.takeIf { it in 1..1440 }
        val byGoal = goalSwitch.isChecked
        val byTime = durationSwitch.isChecked
        if (seed == null || byGoal && goalTenths == null || byTime && duration == null) {
            Toast.makeText(this, R.string.r2_invalid, Toast.LENGTH_LONG).show()
            return
        }
        val selectedNetworkProfile = selectedNetworkProfile(network)
        if (operatorProfileId != null && selectedNetworkProfile?.matches(network) != true) {
            Toast.makeText(this, R.string.audit_network_mismatch, Toast.LENGTH_LONG).show()
            return
        }
        seedField.setText(seed.toString())
        val profile = effectiveTestProfile(selectedNetworkProfile)
        val templates = if (improve) emptyList() else HistoryUtils(this).getHistory().map { it.text } +
            assets.open("proxytest_strategies.list").bufferedReader().useLines { it.filter(String::isNotBlank).take(100).toList() }
        val stopRules = ResearchStopRules(goalTenths?.takeIf { byGoal }, duration?.takeIf { byTime }?.times(60))
        val plan = ResearchPlan(improve, baseline, seed, resources, options.map(DomainList::name), profile,
            goalTenths?.div(10) ?: 90, duration?.times(60) ?: 600, 0, network.label, network.handle, templates,
            DomainListUtils.hostListReferences(availableLists), profile?.sni ?: "google.com",
            expert?.copy(responseBudgetKiB = null),
            ResearchContext(targetPackage, selectedNetworkProfile?.id, selectedNetworkProfile?.name,
                network.carrierCode, options.map(DomainList::id), YOUTUBE_CATALOG_VERSION.takeIf {
                    options.any { list -> list.id == "youtube_universal" && list.isBuiltIn && !list.isModified }
                }), stopRules = stopRules, workerPolicy = workers)
        preparing = true
        lifecycleScope.launch {
            try {
                readHistory() ?: run {
                    renderDependencies()
                    return@launch
                }
                val report = ResearchReport(UUID.randomUUID().toString(), System.currentTimeMillis(), plan)
                val start = TestService.startResearch(this@LabResearchActivity, report)
                if (start.message == null) {
                    getPreferences().edit().putString("r3_last_goal_$improve", goalField.text.toString())
                        .putString("r3_last_duration_$improve", durationField.text.toString())
                        .putBoolean("r4_goal_enabled_$improve", byGoal)
                        .putBoolean("r4_time_enabled_$improve", byTime)
                        .putString("r3_last_target_$improve", targetPackage)
                        .putString("r3_last_network_$improve", operatorProfileId)
                        .putString("r2_last_lists", selectedLists.joinToString(",")).apply()
                } else Toast.makeText(this@LabResearchActivity, start.message, Toast.LENGTH_SHORT).show()
            } finally {
                preparing = false
            }
        }
    }

    private val workerPreferenceKey: String get() = if (improve) "r7_workers_improve" else "r7_workers_create"

    private fun workerPolicy() = ResearchWorkerPolicy.fromPreference(getPreferences().all[workerPreferenceKey])

    private var certifiedWorkerLevel = 0

    private fun workerReason(code: String?): CharSequence {
        val text = when (code) {
            "INVALID_WORKER_REQUEST" -> R.string.r9_workers_invalid
            "WORKER_ROUTE_PROOF_REQUIRED" -> R.string.r10_workers_route_required
            "WORKER_MANUAL_UNCERTIFIED" -> R.string.r10_workers_manual_preflight
            "WORKER_RESOURCE_LIMIT", "WORKER_MANUAL_ABOVE_RECOMMENDATION" -> R.string.r10_workers_recommendation
            "WORKER_CAPABILITY_LIMIT" -> R.string.r10_workers_capacity
            "WORKER_SYSTEM_MEMORY_LOW" -> R.string.r10_workers_low_memory
            "WORKER_THERMAL_CRITICAL" -> R.string.r10_workers_thermal
            "WORKER_CERTIFICATION_REQUIRED" -> R.string.r10_workers_local_required
            "WORKER_LOCAL_ISOLATION_FAILED", "WORKER_PROCESS_NOT_ISOLATED" -> R.string.r10_workers_isolation_failed
            "WORKER_MANUAL_PREFLIGHT_TIMEOUT" -> R.string.r10_workers_preflight_timeout
            "WORKER_RESOURCE_STATE_UNAVAILABLE", "WORKER_HARD_LIMIT" -> R.string.r10_workers_hard_unknown
            "EXTERNAL_ROUTE_UNATTESTED" -> R.string.r9_route_unattested
            "EXTERNAL_CONTROL_NOT_CONFIGURED" -> R.string.r10_control_missing
            "EXTERNAL_CONTROL_INVALID" -> R.string.r10_control_invalid
            else -> return code.orEmpty()
        }
        return getText(text)
    }

    private fun workerPolicyLabel(
        policy: ResearchWorkerPolicy = workerPolicy(),
        status: ResearchStatus? = null,
    ): String {
        if (!policy.validRequest) return getString(R.string.r9_workers_invalid)
        val mode = getString(if (policy.fixed) R.string.r10_workers_manual else R.string.r10_workers_automatic)
        val limits = productionWorkerLimits(this, certifiedWorkerLevel)
        val admission = policy.admission(limits)
        val admitted = status?.admittedWorkers ?: admission.count
        val label = getString(R.string.r7_worker_policy, mode, policy.requested, admitted, status?.activeWorkers ?: 0)
        val context = getString(R.string.r9_worker_limits, limits.capability, limits.certified, limits.runtime, limits.route)
        val state = getString(R.string.r10_workers_state, limits.hardLimit, status?.readyWorkers ?: 0, status?.busyWorkers ?: 0)
        val reason = workerReason(status?.workerAdmissionReason ?: admission.blocker ?: admission.notice)
        val phase = when {
            status?.phase == ResearchPhase.VALIDATION -> getText(R.string.r10_workers_final)
            status?.preflighting == true -> getText(R.string.r7_research_preflight)
            status?.recovering == true -> getText(R.string.r7_research_recovery)
            else -> ""
        }
        return listOf(label, context, state, reason, phase).filter(CharSequence::isNotBlank).joinToString("\n")
    }

    private fun showExternalControl() {
        lifecycleScope.launch {
            val (mode, loaded) = withContext(Dispatchers.IO) {
                val settings = ResearchExternalControlSettings(this@LabResearchActivity)
                settings.mode() to runCatching { settings.load() }
            }
            val contract = loaded.getOrNull()
            val active = getString(if (mode == ResearchControlMode.STANDARD) R.string.r10_control_standard
                else R.string.r10_control_strict)
            val detail = when {
                contract != null -> getString(R.string.r10_control_current, contract.endpoint.host, contract.fingerprint)
                loaded.isFailure -> getString(R.string.r10_control_invalid)
                else -> getString(R.string.r10_control_missing)
            }
            val content = android.widget.LinearLayout(this@LabResearchActivity).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setPadding(dp(20), dp(12), dp(20), dp(12))
                addView(android.widget.TextView(context).apply {
                    text = "$active\n\n$detail"
                })
            }
            val dialog = AlertDialog.Builder(this@LabResearchActivity).setTitle(R.string.r10_control_title)
                .setView(content).setNegativeButton(android.R.string.cancel, null).create()
            fun option(title: Int, action: () -> Unit) {
                content.addView(com.google.android.material.button.MaterialButton(this@LabResearchActivity).apply {
                    setText(title)
                    setOnClickListener {
                        dialog.dismiss()
                        action()
                    }
                })
            }
            if (mode != ResearchControlMode.STANDARD) option(R.string.r10_control_use_standard) {
                updateExternalControl { selectMode(ResearchControlMode.STANDARD) }
            }
            if (mode != ResearchControlMode.STRICT && contract != null) option(R.string.r10_control_use_strict) {
                updateExternalControl { selectMode(ResearchControlMode.STRICT) }
            }
            option(R.string.r10_control_choose) { openExternalControl.launch(arrayOf("application/json", "application/octet-stream")) }
            if (contract != null || loaded.isFailure) option(R.string.r10_control_remove) { saveExternalControl(null) }
            dialog.show()
        }
    }

    private fun saveExternalControl(document: String?) = updateExternalControl { authorize(document) }

    private fun updateExternalControl(update: ResearchExternalControlSettings.() -> Boolean) {
        if (TestService.isRunning) {
            Toast.makeText(this, R.string.ne_trial_busy, Toast.LENGTH_SHORT).show()
            return
        }
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching { ResearchExternalControlSettings(this@LabResearchActivity).update() }.getOrDefault(false)
            }
            if (!saved) Toast.makeText(this@LabResearchActivity, R.string.r10_control_not_saved, Toast.LENGTH_LONG).show()
        }
    }

    private fun showWorkerPolicy() {
        var selection = workerPolicy().takeIf { it.validRequest } ?: ResearchWorkerPolicy(false, 1)
        val content = ui.column().apply { setPadding(dp(20), dp(6), dp(20), dp(6)) }
        val modeRow = ui.row()
        val manual = MaterialButton(this).apply { setText(R.string.r10_workers_manual) }
        val automatic = MaterialButton(this).apply { setText(R.string.r10_workers_automatic) }
        ui.equal(modeRow, manual)
        ui.equal(modeRow, automatic)
        ui.add(content, modeRow)
        val caption = ui.label("", 14, bold = true)
        ui.add(content, caption, 6)
        val levels = ResearchWorkerPolicy.levels.chunked(4).flatMap { row ->
            val buttons = ui.row()
            val choices = row.map { level ->
                val choice = MaterialButton(this).apply {
                    text = level.toString()
                    minimumWidth = 0
                    minWidth = 0
                }
                ui.equal(buttons, choice)
                level to choice
            }
            ui.add(content, buttons)
            choices
        }
        val explanation = ui.label("", 13, R.color.lab_muted)
        ui.add(content, explanation, 8)
        val external = MaterialButton(this).apply {
            setText(R.string.r10_control_title)
            ui.styleR3Button(this, primary = false)
        }
        ui.add(content, external, 8)
        fun update() {
            ui.styleR3Button(manual, selection.fixed)
            ui.styleR3Button(automatic, !selection.fixed)
            manual.isSelected = selection.fixed
            automatic.isSelected = !selection.fixed
            caption.text = getText(if (selection.fixed) R.string.r10_workers_count else R.string.r10_workers_max)
            for ((level, button) in levels) {
                val selected = level == selection.requested
                button.isSelected = selected
                ui.styleR3Button(button, selected)
            }
            explanation.text = workerPolicyLabel(selection)
        }
        manual.setOnClickListener { selection = selection.copy(fixed = true); update() }
        automatic.setOnClickListener { selection = selection.copy(fixed = false); update() }
        for ((level, button) in levels) button.setOnClickListener { selection = selection.copy(requested = level); update() }
        update()
        val view = android.widget.ScrollView(this).apply { addView(content) }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.r4_workers).setView(view)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val mode = if (selection.fixed) "manual" else "auto"
                getPreferences().edit().putString(workerPreferenceKey, "$mode-${selection.requested}").apply()
                workerSetup?.text = workerPolicyLabel()
                renderStatus(TestService.research.value.takeIf { it.report?.plan?.improve == improve } ?: ResearchStatus(latest))
            }
            .setNeutralButton(R.string.r9_verify_worker_isolation) { _, _ ->
                startActivity(Intent(this, AppBenchmarkActivity::class.java).putExtra(AppBenchmarkActivity.EXTRA_BT14, true)
                    .putExtra(AppBenchmarkActivity.EXTRA_BT14_MANUAL, selection.fixed))
            }.setNegativeButton(android.R.string.cancel, null).show()
        external.setOnClickListener {
            dialog.dismiss()
            showExternalControl()
        }
    }

    private fun renderStatus(value: ResearchStatus) {
        val scroll = findViewById<NestedScrollView>(R.id.lab_scroll)
        val preserveScroll = value.report?.id != null && value.report.id == lastRenderedStatus?.report?.id
        val oldScroll = if (preserveScroll) scroll.scrollY else 0
        lastRenderedStatus = value
        if (expandedRunId != value.report?.id) {
            expandedRunId = value.report?.id
            expandedCandidates.clear()
        }
        status.removeAllViews()
        form.isVisible = !value.running
        val report = value.report
        if (report == null) {
            if (value.running) status.label(getString(R.string.r2_research_active))
            return
        }
        if (!boundFirstReport) {
            boundFirstReport = true
            ReliabilityRuntime.mark(entryId, entryRoute, EntryMilestone.REPORT_BIND)
        }
        if (report.controlMode == ResearchControlMode.STANDARD) {
            status.label(getString(R.string.r10_control_standard))
        }
        val leaders = report.confirmed
        val limit = report.plan.timeLimitSeconds
        val target = report.plan.targetStability
        val time = android.text.format.DateUtils.formatElapsedTime(maxOf(report.elapsedMs, value.liveElapsedMs ?: 0L) / 1000)
        val mode = getText(if (report.plan.improve) R.string.ne_improve else R.string.ne_create)
        val phase = value.phase?.let(::phaseLabel)
        val generation = value.generation.takeIf { it > 0 }
            ?: report.measurements.maxOfOrNull(ResearchMeasurement::generation)
        val best = leaders.mapNotNull { report.assessment(it).stability }.maxOrNull()
        val baseline = report.measurements.lastOrNull { it.phase == ResearchPhase.CONTROL && it.command == report.plan.baseline }
        val preliminaryRows = report.preliminaryCandidates(10)
        val preliminary = preliminaryRows.maxByOrNull { report.assessment(it).stability ?: -1.0 }
        val provisionalBest = preliminary?.let { report.assessment(it).stability }
        val visibleBest = best ?: provisionalBest
        val state = when {
            value.stopping -> R.string.r2_stopping
            value.pausing -> R.string.r4_pausing
            value.workerProgress.any { it.stage == ResearchWorkerStage.MEASURING } -> R.string.r2_running
            value.recovering -> R.string.r7_research_recovery
            value.preflighting -> R.string.r7_research_preflight
            value.running -> R.string.r2_running
            else -> outcomeString(report.outcome)
        }
        val header = ui.panel(padding = 10, emphasized = true)
        ui.add(header, ui.row().apply {
            addView(ui.icon(R.drawable.ne_flask), LinearLayout.LayoutParams(dp(26), dp(26)))
            addView(ui.label(getText(R.string.r2_research_title), 17, bold = true),
                LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
            addView(ui.label(getText(state), 12, R.color.lab_accent, bold = true))
        })
        val context = listOfNotNull(mode, report.plan.networkLabel, report.plan.context?.networkProfileName,
            report.plan.context?.targetPackage?.let(::appName)).joinToString(" · ")
        ui.add(header, ui.label(context, 12, R.color.lab_muted), 6)
        if (report.plan.listNames.isNotEmpty()) {
            ui.add(header, ui.label(report.plan.listNames.joinToString(" · "), 12, R.color.lab_muted), 3)
        }
        ui.add(header, ui.row().apply {
            addView(R2MetricRing(this@LabResearchActivity).apply {
                setMeasurement(visibleBest?.let(::localizedResearchPercent) ?: "—", visibleBest?.div(100.0)?.toFloat())
            }, LinearLayout.LayoutParams(dp(108), dp(108)))
            addView(ui.column().apply {
                ui.add(this, ui.label(getText(if (best != null) R.string.r10_lab_confirmed_stability
                    else R.string.r10_lab_screening_stability), 13, bold = true))
                ui.add(this, ui.label(getString(R.string.r4_target_value,
                    target?.let(::localizedResearchPercent) ?: getText(R.string.r4_maximum_stability)), 12), 4)
                val limitLabel = limit?.let { android.text.format.DateUtils.formatElapsedTime(it.toLong()) } ?: "∞"
                ui.add(this, ui.label(getString(R.string.r2_elapsed_budget, time, limitLabel), 12), 4)
                if (phase != null) ui.add(this, ui.label(phase, 12, R.color.lab_accent, bold = true), 4)
                val original = baseline?.let { report.assessment(it).stability }?.let(::localizedResearchPercent) ?: "—"
                val pending = provisionalBest?.let(::localizedResearchPercent) ?: "—"
                ui.add(this, ui.label(getString(R.string.r10_lab_confirmed_value, best?.let(::localizedResearchPercent) ?: "—"), 12, R.color.lab_muted), 4)
                val eligible = report.plan.resources.count { resource ->
                    (preliminary?.scoringVersion ?: 0) < 3 || !resource.category.isOptionalResearchCategory()
                }
                ui.add(this, ui.label(getString(R.string.r10_lab_screening_value, pending,
                    preliminary?.let { report.assessment(it).resourceCount } ?: 0, eligible), 12, R.color.lab_muted), 2)
                if (baseline != null) ui.add(this, ui.label(getString(R.string.r10_lab_baseline_value, original,
                    report.assessment(baseline).resourceCount, report.plan.resources.count { resource ->
                        (baseline.scoringVersion ?: 0) < 3 || !resource.category.isOptionalResearchCategory()
                    }), 12, R.color.lab_muted), 2)
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) })
        }, 4)
        if (limit != null) ui.add(header, LinearProgressIndicator(this).apply {
            max = limit
            progress = (maxOf(report.elapsedMs, value.liveElapsedMs ?: 0L) / 1000L).toInt().coerceIn(0, max)
            contentDescription = getString(R.string.r2_duration)
        }, 6)
        ui.add(status, header, 6)
        report.memoryShadow?.let { recommendation ->
            val detail = when (recommendation.reason) {
                ShadowReason.RECHECK_GAIN -> R.string.r10_shadow_gain
                ShadowReason.RECHECK_REGRESSION -> R.string.r10_shadow_regression
                ShadowReason.REVALIDATE -> R.string.r10_shadow_revalidate
                ShadowReason.CROSS_NETWORK_HYPOTHESIS -> R.string.r10_shadow_cross_network
                ShadowReason.NO_MATCHED_EVIDENCE, ShadowReason.NO_CONFIRMED_ROUTE -> R.string.r10_shadow_no_matches
            }
            ui.add(status, ui.label(getString(R.string.r10_shadow_trace, getText(detail), recommendation.independentRuns), 13,
                R.color.lab_muted), 6)
        }
        ui.add(status, ui.row().apply {
            ui.equal(this, progressMetric(R.string.r4_generation, generation?.toString() ?: "—"))
            ui.equal(this, progressMetric(R.string.r2_checked_candidates, report.candidatesChecked.toString()), 6)
            ui.equal(this, progressMetric(R.string.r4_probes, report.probesUsed.toString()), 6)
        }, 6)
        ui.add(status, ui.row().apply {
            ui.equal(this, progressMetric(R.string.r4_workers, value.activeWorkers.toString()))
            ui.equal(this, progressMetric(R.string.r4_duplicates, "—"), 6)
            ui.equal(this, progressMetric(R.string.r4_reserve, report.reservedProbes.toString()), 6)
        }, 6)
        ui.add(status, ui.actionRow(R.drawable.baseline_settings_24, getText(R.string.r4_workers),
            workerPolicyLabel(report.plan.workerPolicy ?: ResearchWorkerPolicy(false, 1), value)) { showWorkerPolicy() }, 6)
        ui.add(status, io.github.romanvht.byedpi.ui.guideHelp(this, "research_workers"), 2)
        val trend = leaders.groupBy(ResearchMeasurement::generation).toSortedMap().values.mapNotNull { confirmed ->
            confirmed.mapNotNull { report.assessment(it).stability }.maxOrNull()
        }
        if (trend.size >= 2) {
            var highest = 0.0
            val points = trend.map { highest = maxOf(highest, it); (highest / 100.0).toFloat() }
            ui.add(status, ui.panel(padding = 10).apply {
                ui.add(this, ui.label(getText(R.string.r4_stability_trend), 14, bold = true))
                addView(R2TrendView(this@LabResearchActivity, points, target?.div(100.0)?.toFloat()),
                    LinearLayout.LayoutParams(-1, dp(85)))
            }, 6)
        }
        if (value.running) {
            ui.add(status, ui.panel(padding = 10).apply {
                ui.add(this, ui.label(getText(R.string.r4_worker_tasks), 14, bold = true))
                val worker = when {
                    value.stopping -> getText(R.string.r2_stopping)
                    value.pausing -> getText(R.string.r4_pausing)
                    value.workerProgress.any { it.stage == ResearchWorkerStage.MEASURING } ->
                        getString(R.string.r10_feedback_workers_busy, value.busyWorkers, value.readyWorkers)
                    value.recovering -> getText(R.string.r7_research_recovery)
                    value.preflighting -> getText(R.string.r7_research_preflight)
                    value.busyWorkers > 0 -> getString(R.string.r10_feedback_workers_busy, value.busyWorkers, value.readyWorkers)
                    value.readyWorkers > 0 -> getString(R.string.r10_feedback_workers_idle, value.readyWorkers)
                    else -> getText(R.string.r4_worker_starting)
                }
                ui.add(this, ui.label(worker, 13, R.color.lab_muted), 4)
                if (value.preflighting || value.recovering || value.stopping || value.pausing) {
                    ui.add(this, LinearProgressIndicator(this@LabResearchActivity).apply {
                        renderOperationProgress(true, 0, null)
                    }, 3)
                }
                val observedAt = value.workerStatusAtMs
                value.workerProgress.forEach { attempt ->
                    val stage = getText(when (attempt.stage) {
                        ResearchWorkerStage.STARTING -> R.string.r10_worker_stage_starting
                        ResearchWorkerStage.LOCAL_CONTROL -> R.string.r10_worker_stage_local
                        ResearchWorkerStage.BEFORE -> R.string.r10_worker_stage_before
                        ResearchWorkerStage.MEASURING -> R.string.r10_worker_stage_measuring
                        ResearchWorkerStage.AFTER -> R.string.r10_worker_stage_after
                        ResearchWorkerStage.CLEANUP -> R.string.r10_worker_stage_cleanup
                    })
                    val elapsed = observedAt?.let { ((it - attempt.stageStartedMs).coerceAtLeast(0L) / 1000L).toInt() } ?: 0
                    ui.add(this, ui.row().apply {
                        ui.equal(this, ui.label(attempt.slot?.let { "W$it" } ?: "—", 12, bold = true))
                        ui.equal(this, ui.label(stage, 12, R.color.lab_muted), 4)
                        ui.equal(this, ui.label("${attempt.completed}/${attempt.planned}", 12), 4)
                        ui.equal(this, ui.label(getString(R.string.r10_worker_stage_seconds, elapsed), 12), 4)
                    }, 4)
                    if (attempt.stage == ResearchWorkerStage.MEASURING) ui.add(this,
                        LinearProgressIndicator(this@LabResearchActivity).apply {
                            max = attempt.planned.coerceAtLeast(1)
                            progress = attempt.completed.coerceIn(0, max)
                        }, 2)
                }
                if (value.recovering && value.workerProgress.any { it.stage == ResearchWorkerStage.MEASURING })
                    ui.add(this, ui.label(getText(R.string.r7_research_recovery), 12, R.color.lab_muted), 4)
                value.candidate?.takeIf(String::isNotBlank)?.let { ui.add(this, ui.label(it, 12), 4) }
            }, 6)
        }
        if (value.running) {
            status.pair { left, right ->
                left.button(R.string.r4_pause) { TestService.pauseResearch() }.isEnabled = !value.stopping && !value.pausing
                right.button(R.string.test_stop) { TestService.stop() }.isEnabled = !value.stopping
            }
        } else {
            val fault = report.lastTransportIssue?.takeIf { report.outcome == ResearchOutcome.INFRASTRUCTURE }
            if (fault != null) {
                val stage = resources.getStringArray(R.array.r7_research_stages)[fault.stage.ordinal]
                ui.add(status, ui.panel(padding = 10, danger = true).apply {
                    ui.add(this, ui.label(getString(R.string.r7_research_fault, stage, fault.invalid, fault.completed, fault.planned), 14, bold = true))
                    val explanation = workerReason(fault.reason)
                    ui.add(this, ui.label(explanation, 12), 4)
                    if (fault.reason in setOf("EXTERNAL_CONTROL_NOT_CONFIGURED", "EXTERNAL_CONTROL_INVALID")) {
                        button(R.string.r10_control_title, gap = 4) { showExternalControl() }
                    }
                    button(R.string.r7_diagnostic_details, gap = 4) {
                        startActivity(Intent(this@LabResearchActivity, DiagnosticSessionsActivity::class.java))
                    }
                }, 6)
            } else if (!report.issue.isNullOrBlank()) status.label(report.issue)
            if (report.canResume) {
                status.button(R.string.r2_resume) {
                    lifecycleScope.launch {
                        if (readHistory(currentOnly = true)?.any { it.id == report.id } == true) {
                            TestService.startResearch(this@LabResearchActivity, report).message?.let {
                                Toast.makeText(this@LabResearchActivity, it, Toast.LENGTH_LONG).show()
                            }
                        }
                        renderDependencies()
                    }
                }
            }
        }
        status.button(R.string.r5_research_reset) { confirmReset(report) }
            .isEnabled = !value.resetting && (!value.running || TestService.research.value.report?.id == report.id)
        ui.add(status, ui.label(getText(R.string.r2_best_candidates), 14, bold = true), 8)
        val confirmed = leaders.distinctBy(ResearchMeasurement::presentationStrategyKey).take(10)
        val confirmedKeys = confirmed.map(ResearchMeasurement::presentationStrategyKey).toSet()
        val preliminaryTop = preliminaryRows.filter { it.presentationStrategyKey() !in confirmedKeys }.take(10 - confirmed.size)
        val saved = librarySnapshot?.let { StrategyLibraryFormat.savedResearchKeys(it, report.plan.context?.targetPackage) }.orEmpty()
        if (confirmed.isEmpty()) status.label(getString(R.string.r2_no_confirmed))
        val table = ui.panel(padding = 6)
        var position = 0
        if (confirmed.isNotEmpty()) {
            ui.add(table, ui.label(getText(R.string.r10_lab_confirmed_stability), 12, bold = true))
            addCandidateHeader(table)
            confirmed.forEach { displayCandidate(table, report, it, true, ++position, saved) }
        }
        if (preliminaryTop.isNotEmpty()) {
            ui.add(table, ui.label(getText(R.string.r10_preliminary_candidates), 12, bold = true), 6)
            addCandidateHeader(table)
            preliminaryTop.forEach { displayCandidate(table, report, it, false, ++position, saved) }
        }
        if (position > 0) ui.add(status, table, 6)
        if (oldScroll > 0) scroll.doOnPreDraw {
            if (lastRenderedStatus === value) scroll.scrollTo(0, oldScroll)
        }
    }

    private fun addCandidateHeader(table: LinearLayout) {
        ui.add(table, ui.row().apply {
            addView(ui.label("#", 11, R.color.lab_muted), LinearLayout.LayoutParams(dp(54), -2))
            ui.equal(this, ui.label(getText(R.string.r10_lab_column_stability), 11, R.color.lab_muted), 4)
            ui.equal(this, ui.label(getText(R.string.r10_lab_column_resources), 11, R.color.lab_muted), 4)
            ui.equal(this, ui.label("P50", 11, R.color.lab_muted), 4)
            addView(View(this@LabResearchActivity), LinearLayout.LayoutParams(dp(24), 1))
        }, 4)
    }

    private fun displayCandidate(table: LinearLayout, report: ResearchReport, candidate: ResearchMeasurement,
                                 isConfirmed: Boolean, position: Int, saved: Set<String>) {
        val assessment = report.assessment(candidate)
        val measuredRate = assessment.successfulTrialRate ?: return
        val eligibleResources = report.plan.resources.count { resource ->
            (candidate.scoringVersion ?: 0) < 3 || !resource.category.isOptionalResearchCategory()
        }
        val key = candidate.presentationStrategyKey()
        val savedHere = key in saved
        val card = ui.panel(padding = 6)
        val details = ui.column().apply {
            isVisible = key in expandedCandidates
            label(getString(if (isConfirmed) R.string.r10_confirmed_candidate else R.string.r10_preliminary_candidate))
            label(getString(R.string.r2_leader, assessment.successfulProbes, assessment.totalProbes, measuredRate))
            label(getString(R.string.r10_candidate_coverage, assessment.resourceCount, eligibleResources, candidate.profile.repeats))
            label(assessmentLabel(candidate, report))
            label(candidate.command)
            pair { left, right ->
                left.button(R.string.r2_copy) { copy(candidate.command) }
                right.button(if (savedHere) R.string.r10_lab_already_saved else R.string.r10_lab_save_library) {
                    saveCandidate(report, candidate)
                }
            }
            button(R.string.r10_candidate_recheck) {
                startActivity(Intent(this@LabResearchActivity, TestActivity::class.java)
                    .putExtra(TestActivity.EXTRA_COMMAND_DRAFT, candidate.command))
            }
        }
        val arrow = ui.label(if (details.isVisible) "⌃" else "⌄", 18, R.color.lab_accent)
        val summary = ui.row().apply {
            minimumHeight = dp(48)
            addView(ui.label("#$position", 13, bold = true), LinearLayout.LayoutParams(dp(54), -2))
            ui.equal(this, ui.label(assessment.stability?.let(::localizedResearchPercent) ?: "—", 13,
                if (isConfirmed) R.color.lab_success else R.color.lab_text, bold = true), 4)
            ui.equal(this, ui.label("${assessment.resourceCount}/$eligibleResources", 12), 4)
            ui.equal(this, ui.label(assessment.latencyP50Ms?.let { getString(R.string.r10_lab_latency_ms, it) } ?: "—", 12), 4)
            addView(arrow, LinearLayout.LayoutParams(dp(24), -2))
            setOnClickListener {
                if (!expandedCandidates.add(key)) expandedCandidates.remove(key)
                details.isVisible = key in expandedCandidates
                arrow.text = if (details.isVisible) "⌃" else "⌄"
            }
        }
        ui.add(card, summary)
        if (savedHere) ui.add(card, ui.label(getText(R.string.r10_lab_already_saved), 11, R.color.lab_success))
        ui.add(card, details)
        ui.add(table, card, 3)
    }

    private suspend fun refreshLibrarySnapshot() {
        librarySnapshot = withContext(Dispatchers.IO) { runCatching { library.snapshot() }.getOrNull() }
        lastRenderedStatus?.let(::renderStatus)
    }

    private fun saveCandidate(report: ResearchReport, candidate: ResearchMeasurement,
                              automatic: Boolean = true, destination: String? = null) {
        val target = report.plan.context?.targetPackage
        val app = target?.let(::appName)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { library.saveResearchCandidate(candidate.command, target, app, automatic, destination) }
            }.getOrElse {
                Toast.makeText(this@LabResearchActivity, R.string.r10_lab_save_failed, Toast.LENGTH_LONG).show()
                return@launch
            }
            if (result == ResearchLibrarySave.CHOOSE_FOLDER) {
                val folders = withContext(Dispatchers.IO) { runCatching { library.readFolders() }.getOrNull() }
                if (folders == null) {
                    Toast.makeText(this@LabResearchActivity, R.string.r10_lab_save_failed, Toast.LENGTH_LONG).show()
                    return@launch
                }
                val choices = listOf(getString(R.string.ne_unfiled)) + folders.map { it.name }
                AlertDialog.Builder(this@LabResearchActivity).setTitle(R.string.r2_library_save_in_folder)
                    .setItems(choices.toTypedArray()) { _, index ->
                        saveCandidate(report, candidate, automatic = false, destination = folders.getOrNull(index - 1)?.id)
                    }.setNegativeButton(android.R.string.cancel, null).show()
            } else {
                Toast.makeText(this@LabResearchActivity,
                    if (result == ResearchLibrarySave.SAVED) R.string.r10_lab_saved else R.string.r10_lab_already_saved,
                    Toast.LENGTH_SHORT).show()
                refreshLibrarySnapshot()
            }
        }
    }

    private fun progressMetric(label: Int, value: String): View = ui.panel(padding = 7).apply {
        ui.add(this, ui.label(value, 16, R.color.lab_accent, bold = true))
        ui.add(this, ui.label(getText(label), 11, R.color.lab_muted), 2)
    }

    private fun phaseLabel(phase: ResearchPhase): CharSequence = getText(when (phase) {
        ResearchPhase.CONTROL -> R.string.r2_control
        ResearchPhase.SCREENING -> R.string.r2_screening
        ResearchPhase.VALIDATION -> R.string.r2_validation
        ResearchPhase.COMPARISON -> R.string.r2_comparison
        ResearchPhase.MANUAL -> R.string.r3_manual_title
    })

    private fun confirmReset(report: ResearchReport) {
        AlertDialog.Builder(this).setTitle(R.string.r5_research_reset)
            .setMessage(R.string.r5_research_reset_confirm)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.r5_research_reset) { _, _ ->
                lifecycleScope.launch {
                    if (!TestService.resetResearch(this@LabResearchActivity, report)) {
                        Toast.makeText(this@LabResearchActivity, R.string.r5_research_reset_failed, Toast.LENGTH_LONG).show()
                    }
                }
            }.show()
    }

    private fun outcomeString(value: ResearchOutcome?): Int = when (value) {
        ResearchOutcome.TARGET -> R.string.r2_target
        ResearchOutcome.MANUAL_COMPLETE -> R.string.r3_manual_complete
        ResearchOutcome.MANUAL_PARTIAL -> R.string.r3_manual_partial
        ResearchOutcome.TIME -> R.string.r2_time
        ResearchOutcome.BUDGET -> R.string.r2_budget
        ResearchOutcome.RESPONSE_BUDGET -> R.string.audit_response_budget_reached
        ResearchOutcome.EXHAUSTED -> R.string.r2_exhausted
        ResearchOutcome.STOPPED -> R.string.r2_stopped
        ResearchOutcome.PAUSED -> R.string.r2_paused
        ResearchOutcome.NETWORK_CHANGED -> R.string.r2_paused
        ResearchOutcome.INFRASTRUCTURE -> R.string.r2_infrastructure
        ResearchOutcome.INTERRUPTED, null -> R.string.r2_interrupted
    }

    private fun showHistory() = lifecycleScope.launch {
        val rows = readHistory()?.map { it.afterProcessRestart() } ?: run {
            renderDependencies()
            return@launch
        }
        AlertDialog.Builder(this@LabResearchActivity).setTitle(R.string.r2_history).setItems(
            rows.map { "${java.text.DateFormat.getDateTimeInstance().format(Date(it.createdAt))} · ${it.plan.networkLabel} · ${it.candidatesChecked}" }
                .toTypedArray(),
        ) { _, position -> showReport(rows[position]) }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun showReport(report: ResearchReport) {
        val text = buildString {
            appendLine(getString(outcomeString(report.outcome)))
            appendLine(getString(R.string.r2_network, report.plan.networkLabel))
            appendLine("Seed: ${report.plan.seed} · ByeDPI ${report.engineVersion}")
            appendLine(report.plan.listNames.joinToString(", "))
            if (report.plan.baseline.isNotBlank()) appendLine(report.plan.baseline)
            val comparisons = report.pairedDecisions()
            if (comparisons.isNotEmpty()) {
                appendLine(getString(R.string.r10_confirmation_history, comparisons.size,
                    comparisons.count { it.second.assessedLook == ConfirmationLook.FINAL },
                    comparisons.count { it.second.earlyRejection }))
            }
            report.informationGainShadow?.let { advice ->
                appendLine(getString(R.string.r10_information_history, advice.generation, advice.resourceOrdinal,
                    advice.expectedBits))
            }
            for (row in report.measurements.takeLast(20)) {
                appendLine("G${row.generation} · ${profileLabel(row.profile)} · ${row.successes}/${row.total} · ${row.command}")
                if (row.phase == ResearchPhase.VALIDATION) appendLine(assessmentLabel(row, report))
            }
        }
        AlertDialog.Builder(this).setTitle(R.string.r2_history).setMessage(text)
            .setNeutralButton(R.string.r2_remove) { _, _ ->
                if (TestService.research.value.running && TestService.research.value.report?.id == report.id) return@setNeutralButton
                AlertDialog.Builder(this).setMessage(R.string.r2_remove_confirm)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        if (TestService.research.value.takeIf { it.running }?.report?.id != report.id) {
                            lifecycleScope.launch {
                                store.delete(report)
                                if (latest?.id == report.id && !TestService.isRunning) {
                                    refreshCurrentCheckpoint()
                                    renderDependencies()
                                }
                            }
                        }
                    }.show()
            }.setPositiveButton(R.string.r2_export) { _, _ ->
                exportReport = report
                export.launch("netevolve-${report.id}.json")
            }.setNegativeButton(R.string.r2_copy) { _, _ -> copy(text) }.show()
    }

    private fun selectedNetworkProfile(connection: ResearchConnection?): ResearchNetworkProfile? {
        val profiles = preferences.networks()
        val selected = operatorProfileId
        return if (selected == null) connection?.let { ResearchNetworkProfile.automatic(profiles, it) }
        else profiles.firstOrNull { it.id == selected }
    }

    private fun updateTargetLabels() {
        val connection = TestService.researchNetwork(this)
        val profile = selectedNetworkProfile(connection)
        connectionLine.text = listOfNotNull(profile?.name, connection?.label).joinToString(" · ")
            .ifBlank { getString(R.string.lab_transport_none) }
        networkButton.text = getString(R.string.audit_operator_active, connectionLine.text)
        updateProfileLabel()
        bindButton.isEnabled = targetPackage != null
        appButton.text = targetPackage?.let { getString(R.string.audit_target_selected, appName(it)) }
            ?: getString(R.string.audit_target_app)
    }

    private fun appName(id: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(id, 0)).toString()
    }.getOrDefault(id)

    private fun chooseTargetApplication() {
        val dialog = AlertDialog.Builder(this).setTitle(R.string.r4_picker_title)
            .setNegativeButton(android.R.string.cancel, null).create()
        val picker = ApplicationPicker(this, lifecycleScope, setOfNotNull(targetPackage), multiple = false) { chosen ->
            dialog.dismiss()
            val old = targetPackage
            val next = chosen.singleOrNull()
            targetPackage = next
            getPreferences().edit().putString("r3_last_target_$improve", next).apply()
            if (next != null && next != old) {
                selectedLists = preferences.listsFor(next).filter { id -> availableLists.any { it.id == id } }
                    .toCollection(linkedSetOf())
                if (selectedLists.isEmpty()) chooseLists()
            }
            updateTargetLabels()
            updateResourceLabel()
        }
        val listHeight = ui.dp((resources.configuration.screenHeightDp - 292).coerceIn(56, 440))
        dialog.setView(picker.view(listHeight))
        dialog.show()
    }

    private fun bindApplicationLists() {
        val packageId = targetPackage
        if (packageId == null) {
            chooseTargetApplication()
            return
        }
        preferences.bindLists(packageId, selectedLists)
        Toast.makeText(this, R.string.audit_bound_lists, Toast.LENGTH_SHORT).show()
    }

    private fun chooseNetworkProfile() {
        val connection = TestService.researchNetwork(this)
        val profiles = preferences.networks()
        val choices = listOf(getString(R.string.audit_operator_auto)) +
            profiles.map { profile ->
                "${profile.name} · ${profile.carrierCode ?: profile.transport}" +
                    if (connection?.let(profile::matches) == true) "" else " · ${getString(R.string.audit_network_mismatch)}"
            }
        AlertDialog.Builder(this).setTitle(R.string.audit_operator_profiles).setItems(choices.toTypedArray()) { _, i ->
            operatorProfileId = profiles.getOrNull(i - 1)?.id
            updateTargetLabels()
        }.setPositiveButton(R.string.audit_operator_add) { _, _ ->
            if (connection != null) editNetworkProfile(connection, null)
            else Toast.makeText(this, R.string.ne_trial_busy, Toast.LENGTH_LONG).show()
        }.setNeutralButton(R.string.audit_operator_manage) { _, _ ->
            AlertDialog.Builder(this).setTitle(R.string.audit_operator_manage)
                .setItems(profiles.map { it.name }.toTypedArray()) { _, i -> editNetworkProfile(connection, profiles[i]) }
                .setNegativeButton(android.R.string.cancel, null).show()
        }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun editNetworkProfile(connection: ResearchConnection?, existing: ResearchNetworkProfile?) {
        val transport = existing?.transport ?: connection?.transport ?: return
        val code = if (existing != null) existing.carrierCode else connection?.carrierCode
        val body = column()
        val name = body.field(R.string.r2_profile_name, existing?.name ?: "", numeric = false)
        val testProfiles = listOf(null) + allProfiles()
        val profileChoices = testProfiles.map { it?.let(::profileLabel) ?: getString(R.string.r2_profile_auto) }
        val spinner = android.widget.Spinner(this).apply {
            adapter = android.widget.ArrayAdapter(this@LabResearchActivity, android.R.layout.simple_spinner_dropdown_item, profileChoices)
            setSelection(testProfiles.indexOf(existing?.defaultTest ?: chosenProfile).coerceAtLeast(0))
        }
        body.label(getString(R.string.audit_operator_match, code ?: transport))
        body.label(getString(R.string.audit_operator_default_test))
        body.addView(spinner)
        val builder = AlertDialog.Builder(this).setTitle(R.string.audit_operator_profiles).setView(body)
            .setPositiveButton(android.R.string.ok, null).setNegativeButton(android.R.string.cancel, null)
        if (existing != null) builder.setNeutralButton(R.string.r2_remove) { _, _ ->
            AlertDialog.Builder(this).setMessage(R.string.audit_operator_remove).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    preferences.deleteNetwork(existing.id)
                    if (operatorProfileId == existing.id) operatorProfileId = null
                    updateTargetLabels()
                }.show()
        }
        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = name.text.toString().trim()
                if (value.isEmpty() || value.length > 60) {
                    name.error = getString(R.string.r2_invalid)
                    return@setOnClickListener
                }
                val id = existing?.id ?: UUID.randomUUID().toString()
                preferences.saveNetwork(ResearchNetworkProfile(id, value, transport, code, testProfiles[spinner.selectedItemPosition]))
                operatorProfileId = id
                updateTargetLabels()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun editExpert() {
        val current = expert ?: ResearchExpert()
        val column = column()
        column.label(getString(R.string.audit_expert_explain))
        val avail = column.field(R.string.audit_weight_availability, current.availabilityWeight.toString())
        val repeat = column.field(R.string.audit_weight_repeatability, current.repeatabilityWeight.toString())
        val latency = column.field(R.string.audit_weight_latency, current.latencyWeight.toString())
        val generation = column.field(R.string.audit_generation_size, current.generationSize?.toString().orEmpty())
        val parents = column.field(R.string.audit_parent_count, current.parentCount.toString())
        val finalists = column.field(R.string.audit_finalist_count, current.finalistCount.toString())
        val flags = column.field(R.string.audit_fixed_flags, current.fixedFlags, numeric = false)
        val blocks = if (improve) column.field(R.string.r10_paired_blocks, current.confirmationBlocks?.toString().orEmpty()) else null
        val margin = if (improve) column.field(R.string.r10_paired_margin, current.pairedMarginBasisPoints?.toString().orEmpty()) else null
        val dialog = AlertDialog.Builder(this).setTitle(R.string.audit_expert)
            .setView(ScrollView(this).apply { addView(column) })
            .setNeutralButton(R.string.r2_profile_reset) { _, _ -> expert = null }
            .setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                fun EditText.number() = text.toString().toIntOrNull()
                val value = ResearchExpert(avail.number() ?: -1, repeat.number() ?: -1, latency.number() ?: -1,
                    generation.number(), parents.number() ?: -1, finalists.number() ?: -1,
                    flags.text.toString().filterNot(Char::isWhitespace), confirmationBlocks = blocks?.number(),
                    pairedMarginBasisPoints = margin?.number())
                if (!value.isValid() || listOfNotNull(generation, blocks, margin).any { it.text.isNotBlank() && it.number() == null }) {
                    Toast.makeText(this, R.string.audit_expert_invalid, Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                expert = value
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun editRetention() {
        val days = listOf(0, 7, 30, 90, 365)
        val choices = days.map { if (it == 0) getString(R.string.audit_history_forever) else getString(R.string.audit_history_days, it) }
        AlertDialog.Builder(this).setTitle(R.string.audit_history_retention)
            .setSingleChoiceItems(choices.toTypedArray(), days.indexOf(preferences.retentionDays(improve))) { dialog, index ->
                dialog.dismiss()
                AlertDialog.Builder(this).setMessage(R.string.audit_history_confirm)
                    .setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok) { _, _ ->
                        preferences.setRetentionDays(improve, days[index])
                        lifecycleScope.launch {
                            if (!TestService.isRunning) {
                                refreshCurrentCheckpoint()
                                renderDependencies()
                            }
                        }
                    }.show()
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun assessmentLabel(measurement: ResearchMeasurement, report: ResearchReport): String {
        val result = report.assessment(measurement)
        val number = java.text.NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }
        fun percent(value: Double?) = value?.let { "${number.format(it)}%" } ?: getString(R.string.r2_metric_empty)
        return buildString {
            append(getString(R.string.audit_assessment, percent(result.availability), percent(result.stability),
                result.latencyP50Ms?.let { getString(R.string.r2_milliseconds, it) } ?: getString(R.string.r2_metric_empty),
                percent(result.networkRating)))
            result.latencyP95Ms?.let {
                append(" · ")
                append(getString(R.string.r5_latency_p95, it))
            }
            if (result.latencyP95LowConfidence) {
                appendLine()
                append(getString(R.string.r5_p95_sample, result.successfulProbes))
            }
        }
    }

    private fun exportJson(report: ResearchReport): String {
        val writer = GsonBuilder().serializeNulls().create()
        val json = writer.toJsonTree(report).asJsonObject
        json.remove("memoryEpoch")
        val policy = report.plan.expert ?: ResearchExpert()
        json.add("networkAssessmentPolicy", writer.toJsonTree(policy))
        json.addProperty("adaptiveScoringVersion", ADAPTIVE_SCORING_VERSION)
        json.add("networkAssessments", writer.toJsonTree(report.measurements.map(report::assessment)))
        json.add("pairedDecisions", writer.toJsonTree(report.pairedDecisions()))
        json.add("functionalStability", com.google.gson.JsonNull.INSTANCE)
        json.add("throughput", com.google.gson.JsonNull.INSTANCE)
        return writer.toJson(json)
    }

    private fun copy(text: String) {
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("NetEvolve", text))
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun smartMetric(caption: Int, metric: (TextView) -> Unit, click: () -> Unit): View =
        ui.panel(padding = 9).apply {
            minimumHeight = dp(69)
            val value = ui.label("", 16, R.color.lab_accent, true)
            metric(value)
            ui.add(this, value)
            ui.add(this, ui.label(getText(caption), 11, R.color.lab_muted), 3)
            ui.clickable(this, click)
        }

    private fun updateSmartMetrics() {
        val goal = goalField.text.toString()
        val time = durationField.text.toString()
        goalField.isEnabled = goalSwitch.isChecked
        durationField.isEnabled = durationSwitch.isChecked
        summaryGoal.text = when {
            !goalSwitch.isChecked -> getText(R.string.r4_maximum_stability)
            goal.isBlank() -> "—"
            else -> "$goal%"
        }
        summaryTime.text = when {
            !durationSwitch.isChecked -> "∞"
            time.isBlank() -> "—"
            else -> getString(R.string.r3_smart_minutes, time)
        }
        stopSummary.setText(when {
            goalSwitch.isChecked && durationSwitch.isChecked -> R.string.r4_stop_either
            goalSwitch.isChecked -> R.string.r4_stop_target
            durationSwitch.isChecked -> R.string.r4_stop_time
            else -> R.string.r4_stop_manually
        })
    }

    private fun LinearLayout.pair(content: (LinearLayout, LinearLayout) -> Unit) {
        val row = LinearLayout(this@LabResearchActivity).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val left = column()
        val right = column()
        row.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(right, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        addView(row, LinearLayout.LayoutParams(-1, -2))
        content(left, right)
    }

    private fun LinearLayout.button(resource: Int, gap: Int = 0, click: () -> Unit): MaterialButton =
        MaterialButton(this@LabResearchActivity).apply {
            setText(resource)
            isAllCaps = false
            ui.styleR3Button(this, primary = resource == R.string.r3_start_create || resource == R.string.r3_start_improve)
            setOnClickListener { click() }
            ui.add(this@button, this, gap)
        }

    private fun LinearLayout.label(value: String) {
        addView(TextView(this@LabResearchActivity).apply {
            text = value
            textSize = 15f
            setPadding(0, dp(6), 0, dp(6))
        })
    }

    private fun LinearLayout.field(label: Int, value: String, numeric: Boolean = true, signed: Boolean = false): EditText {
        label(getString(label))
        return EditText(this@LabResearchActivity).apply {
            contentDescription = getString(label)
            inputType = if (numeric) InputType.TYPE_CLASS_NUMBER or if (signed) InputType.TYPE_NUMBER_FLAG_SIGNED else 0
            else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setText(value)
            this@field.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
}
