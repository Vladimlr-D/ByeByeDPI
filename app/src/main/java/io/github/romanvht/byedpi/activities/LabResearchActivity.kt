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
import androidx.core.widget.doAfterTextChanged
import io.github.romanvht.byedpi.ui.R2Ui
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.data.DomainList
import io.github.romanvht.byedpi.lab.*
import io.github.romanvht.byedpi.services.TestService
import io.github.romanvht.byedpi.utility.DomainListUtils
import io.github.romanvht.byedpi.utility.HistoryUtils
import io.github.romanvht.byedpi.utility.getCmdArgs
import io.github.romanvht.byedpi.utility.getPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.random.Random

class LabResearchActivity : BaseActivity() {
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
    private lateinit var seedField: EditText
    private lateinit var goalField: EditText
    private lateinit var durationField: EditText
    private lateinit var maxProbesField: EditText
    private var selectedLists = linkedSetOf<String>()
    private var availableLists = emptyList<DomainList>()
    private var chosenProfile: ResearchProfile? = null
    private var testProfileOverride = false
    private var customProfiles = emptyList<ResearchProfile>()
    private var exportReport: ResearchReport? = null
    private var latest: ResearchReport? = null
    private var preparing = false
    private val store by lazy { ResearchStore(this) }
    private val gson = Gson()
    private val export = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val report = exportReport
        if (uri != null && report != null) lifecycleScope.launch(Dispatchers.IO) {
            runCatching { contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(exportJson(report)) } }
        }
        exportReport = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lab)
        findViewById<View>(R.id.lab_navigation).isVisible = false
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            setTitle(if (improve) R.string.ne_improve else R.string.ne_create)
            setNavigationIcon(R.drawable.ic_close)
            setNavigationContentDescription(android.R.string.cancel)
            setNavigationOnClickListener { finish() }
        }
        panel = findViewById(R.id.lab_content)
        status = column().also(panel::addView)
        form = column().also(panel::addView)
        val prefs = getPreferences()
        customProfiles = runCatching {
            gson.fromJson(prefs.getString("r2_profiles", "[]"), Array<ResearchProfile>::class.java).toList()
        }.getOrDefault(emptyList())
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
            ui.equal(this, smartMetric(R.string.r2_goal, { summaryGoal = it }, ::revealAdvanced))
            ui.equal(this, smartMetric(R.string.r2_duration_minutes, { summaryTime = it }, ::revealAdvanced), 6)
            ui.equal(this, smartMetric(R.string.r3_manual_profile, { summaryProfile = it }, ::chooseProfile), 6)
        }, 8)
        if (improve) {
            val baselineCard = ui.panel()
            commandField = baselineCard.field(R.string.r2_baseline, savedInstanceState?.getString("command")
                ?: intent.getStringExtra("command") ?: getPreferences().getCmdArgs(), numeric = false)
            baselineCard.pair { left, right ->
                left.button(R.string.r2_saved_strategies) { chooseCommand() }
                right.button(R.string.r3_paste) {
                    val text = getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.coerceToText(this)
                    if (text != null) commandField.setText(text)
                }
            }
            ui.add(form, baselineCard, 8)
        }
        form.button(if (improve) R.string.r3_start_improve else R.string.r3_start_create) { start() }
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
        advanced.pair { left, right ->
            goalField = left.field(R.string.r2_goal, savedInstanceState?.getString("goal") ?: prefs.getString("r3_last_goal_$improve", "90").orEmpty())
            durationField = right.field(R.string.r2_duration_minutes, savedInstanceState?.getString("duration") ?: prefs.getString("r3_last_duration_$improve", "10").orEmpty())
        }
        advanced.pair { left, right ->
            maxProbesField = left.field(R.string.r2_probe_budget, savedInstanceState?.getString("probes") ?: prefs.getString("r3_last_probes_$improve", "1200").orEmpty())
            right.button(R.string.audit_expert) { editExpert() }
        }
        ui.add(advanced, ui.label(getText(R.string.r2_metric_contract), 12, R.color.lab_muted), 6)
        advanced.button(R.string.audit_history_retention) { editRetention() }
        ui.add(form, ui.actionRow(R.drawable.ic_documentation, getText(R.string.r2_history)) { showHistory() }, 9)
        goalField.doAfterTextChanged { updateSmartMetrics() }
        durationField.doAfterTextChanged { updateSmartMetrics() }
        updateSmartMetrics()
        if (savedInstanceState == null && intent.getBooleanExtra("manage_profiles", false)) panel.post { manageProfiles() }
        updateTargetLabels()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                TestService.research.collect { state ->
                    if (state.report?.isManual == false && state.report.plan.improve == improve) {
                        latest = state.report
                        renderStatus(state)
                    } else {
                        renderStatus(ResearchStatus(latest, running = state.running, stopping = state.stopping))
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            availableLists = withContext(Dispatchers.IO) {
                DomainListUtils.syncLists(this@LabResearchActivity)
                DomainListUtils.getLists(this@LabResearchActivity)
            }
            updateResourceLabel()
            updateTargetLabels()
            if (latest == null) {
                latest = loadHistory().firstOrNull()
                if (!TestService.isRunning) renderStatus(ResearchStatus(latest))
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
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
        outState.putString("probes", maxProbesField.text.toString())
        super.onSaveInstanceState(outState)
    }

    private fun chooseCommand() {
        val commands = HistoryUtils(this).getHistory()
        AlertDialog.Builder(this).setTitle(R.string.r2_saved_strategies)
            .setItems(commands.map { it.name ?: it.text }.toTypedArray()) { _, index ->
                commandField.setText(commands[index].text)
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun chooseLists() {
        if (availableLists.isEmpty()) return
        val current = selectedLists.toMutableSet()
        AlertDialog.Builder(this).setTitle(R.string.r2_resource_lists).setMultiChoiceItems(
            availableLists.map { "${listLabel(it)} · ${it.domains.size}" }.toTypedArray(),
            availableLists.map { it.id in selectedLists }.toBooleanArray(),
        ) { _, position, checked ->
            val id = availableLists[position].id
            if (checked) current.add(id) else current.remove(id)
        }.setPositiveButton(android.R.string.ok) { _, _ ->
            selectedLists = current.toCollection(linkedSetOf())
            getPreferences().edit().putString("r2_last_lists", selectedLists.joinToString(",")).apply()
            updateResourceLabel()
        }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun listLabel(list: DomainList) = if (list.isBuiltIn && !list.isModified) when (list.id) {
        "youtube_universal" -> "YouTube Universal"
        "telegram_universal" -> "Telegram Universal"
        "speedtest_universal" -> "Speedtest Universal"
        else -> list.name
    } else list.name

    private fun updateResourceLabel() {
        listButton.text = getString(R.string.r2_resources_count, availableLists.count { it.id in selectedLists },
            selectedResources().size)
        val excluded = availableLists.filter { it.id in selectedLists }.flatMap { unsupportedHttpControls(it) }.distinct()
        exclusions.isVisible = excluded.isNotEmpty()
        if (excluded.isNotEmpty()) exclusions.text = getString(R.string.r3_list_service_unsupported, excluded.joinToString(", "))
    }

    private fun selectedResources(): List<ResearchResource> = availableLists.filter { it.id in selectedLists }
        .flatMap { list ->
            val unsupported = unsupportedHttpControls(list)
            list.domains.mapIndexedNotNull { index, value ->
                if (value in unsupported) return@mapIndexedNotNull null
                // Keep original category boundaries only for the unmodified supplied preset.
                val category = if (list.id == "youtube_universal" && list.isBuiltIn && !list.isModified) {
                    when (index) {
                        in 7..10 -> "images"
                        in 11..21 -> "video"
                        else -> "core"
                    }
                } else list.id
                ResourceList.parse(value, ResourceKind.HTTP).entries.firstOrNull()?.let { entry ->
                    val url = if (entry.startsWith("http://") || entry.startsWith("https://")) entry else "https://$entry"
                    ResearchResource(url, category)
                }
            }
        }.distinctBy { it.category to it.url }

    private fun profileLabel(profile: ResearchProfile) : String {
        return getString(when (profile.name) {
        "quick" -> R.string.r2_profile_quick
        "balanced" -> R.string.r2_profile_balanced
        "precise" -> R.string.r2_profile_precise
        "exploratory" -> R.string.r2_profile_exploratory
        else -> return profile.name
        })
    }

    private fun allProfiles(): List<ResearchProfile> = ResearchProfile.builtIns.map { base ->
        customProfiles.firstOrNull { it.name == base.name } ?: base
    } + customProfiles.filter { custom -> ResearchProfile.builtIns.none { it.name == custom.name } }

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
        val profiles = allProfiles()
        val create = getString(R.string.r2_profile_new)
        val reset = getString(R.string.r2_profile_reset)
        AlertDialog.Builder(this).setTitle(R.string.r2_profile_manage)
            .setItems((listOf(create) + profiles.map(::profileLabel) + reset).toTypedArray()) { _, row ->
                when (row) {
                    0 -> editProfile(null)
                    profiles.size + 1 -> AlertDialog.Builder(this).setMessage(R.string.r2_profile_reset)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            saveProfiles(emptyList())
                            chosenProfile = null
                            testProfileOverride = false
                            updateProfileLabel()
                        }.show()
                    else -> editProfile(profiles[row - 1])
                }
            }.show()
    }

    private fun editProfile(existing: ResearchProfile?) {
        val preset = existing ?: ResearchProfile.balanced
        val layout = column().apply { setPadding(dp(20), 0, dp(20), 0) }
        val name = layout.field(R.string.r2_profile_name, existing?.name.orEmpty(), numeric = false)
        val delay = layout.field(R.string.r2_profile_delay, preset.delaySeconds.toString())
        val repeats = layout.field(R.string.r2_profile_repeats, preset.repeats.toString())
        val parallel = layout.field(R.string.r2_profile_parallel, preset.parallelism.toString())
        val timeout = layout.field(R.string.r2_profile_timeout, preset.timeoutSeconds.toString())
        val sni = layout.field(R.string.r2_profile_sni, preset.sni, numeric = false)
        val scroll = android.widget.ScrollView(this).also { it.addView(layout) }
        val dialog = AlertDialog.Builder(this).setView(scroll).setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
        if (existing != null && ResearchProfile.builtIns.none { it.name == existing.name }) {
            dialog.setNeutralButton(R.string.r2_remove) { _, _ ->
                saveProfiles(customProfiles.filterNot { it.name == existing.name })
                if (chosenProfile?.name == existing.name) chosenProfile = null
                updateProfileLabel()
            }
        }
        val shown = dialog.create()
        shown.setOnShowListener {
            shown.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val title = name.text.toString().trim()
                val wait = delay.text.toString().toIntOrNull()?.takeIf { it in 0..30 }
                val count = repeats.text.toString().toIntOrNull()?.takeIf { it in 1..10 }
                val limit = parallel.text.toString().toIntOrNull()?.takeIf { it in 1..16 }
                val seconds = timeout.text.toString().toIntOrNull()?.takeIf { it in 1..30 }
                val host = ResourceList.parse(sni.text.toString(), ResourceKind.HOST).entries.singleOrNull()
                if (title.isBlank() || title.length > 40 || wait == null || count == null || limit == null ||
                    seconds == null || host == null) {
                    Toast.makeText(this, R.string.r2_invalid, Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                val profile = ResearchProfile(title, wait, count, limit, seconds, host)
                saveProfiles(customProfiles.filterNot { it.name == title } + profile)
                chosenProfile = profile
                testProfileOverride = true
                updateProfileLabel()
                updateResourceLabel()
                shown.dismiss()
            }
        }
        shown.show()
    }

    private fun saveProfiles(profiles: List<ResearchProfile>) {
        customProfiles = profiles
        getPreferences().edit().putString("r2_profiles", gson.toJson(profiles)).apply()
    }

    private fun start() {
        if (preparing) return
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
        val goal = goalField.text.toString().toIntOrNull()?.takeIf { it in 1..100 }
        val duration = durationField.text.toString().toIntOrNull()?.takeIf { it in 1..1440 }
        val maxProbes = maxProbesField.text.toString().toIntOrNull()?.takeIf { it in 2..12_000 }
        if (seed == null || goal == null || duration == null || maxProbes == null) {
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
        val plan = ResearchPlan(improve, baseline, seed, resources, options.map(::listLabel), profile,
            goal, duration * 60, maxProbes, network.label, network.handle, templates,
            availableLists.associate { it.name to it.domains }, profile?.sni ?: "google.com", expert,
            ResearchContext(targetPackage, selectedNetworkProfile?.id, selectedNetworkProfile?.name,
                network.carrierCode, options.map(DomainList::id)))
        preparing = true
        lifecycleScope.launch {
            try {
                val known = if (improve) emptyList() else compatibleResearchLeaders(store.history(null), plan)
                val report = ResearchReport(UUID.randomUUID().toString(), System.currentTimeMillis(),
                    plan.copy(priorCommands = known.takeIf { it.isNotEmpty() }))
                if (TestService.startResearch(this@LabResearchActivity, report)) {
                    getPreferences().edit().putString("r3_last_goal_$improve", goal.toString())
                        .putString("r3_last_duration_$improve", duration.toString())
                        .putString("r3_last_probes_$improve", maxProbes.toString())
                        .putString("r3_last_target_$improve", targetPackage)
                        .putString("r3_last_network_$improve", operatorProfileId)
                        .putString("r2_last_lists", selectedLists.joinToString(",")).apply()
                } else Toast.makeText(this@LabResearchActivity, R.string.ne_trial_busy, Toast.LENGTH_SHORT).show()
            } finally {
                preparing = false
            }
        }
    }

    private fun renderStatus(value: ResearchStatus) {
        status.removeAllViews()
        form.isVisible = !value.running
        val report = value.report
        if (report == null) {
            if (value.running) status.label(getString(R.string.r2_research_active))
            return
        }
        status.label(getString(if (report.plan.improve) R.string.ne_improve else R.string.ne_create))
        status.label(getString(R.string.r2_network, report.plan.networkLabel))
        report.plan.context?.networkProfileName?.let { status.label(getString(R.string.audit_operator_active, it)) }
        report.plan.context?.targetPackage?.let { status.label(getString(R.string.audit_target_selected, it)) }
        status.label(getString(R.string.r2_research_summary, report.candidatesChecked, report.probesUsed,
            report.elapsedMs / 1000L, report.plan.durationSeconds, report.plan.targetPercent))
        status.addView(LinearProgressIndicator(this).apply {
            max = report.plan.durationSeconds
            progress = (report.elapsedMs / 1000L).toInt().coerceIn(0, max)
            contentDescription = getString(R.string.r2_duration)
        }, LinearLayout.LayoutParams(-1, dp(6)))
        val phase = value.phase
        if (value.running && phase != null) {
            val label = when (phase) {
                ResearchPhase.CONTROL -> R.string.r2_control
                ResearchPhase.SCREENING -> R.string.r2_screening
                ResearchPhase.VALIDATION -> R.string.r2_validation
                ResearchPhase.COMPARISON -> R.string.r2_comparison
                ResearchPhase.MANUAL -> R.string.r3_manual_title
            }
            status.label(getString(R.string.r2_generation, value.generation, getString(label)))
            if (!value.candidate.isNullOrBlank()) status.label(value.candidate)
        }
        if (value.running) {
            status.button(R.string.test_stop) { TestService.stop() }.isEnabled = !value.stopping
        } else {
            status.label(getString(outcomeString(report.outcome)))
            if (!report.issue.isNullOrBlank()) status.label(report.issue)
            if (report.canResume) {
                status.button(R.string.r2_resume) {
                    if (!TestService.startResearch(this, report)) Toast.makeText(this, R.string.r2_resume_network, Toast.LENGTH_LONG).show()
                }
            }
        }
        if (report.confirmed.isEmpty()) status.label(getString(R.string.r2_no_confirmed))
        for (leader in report.confirmed.take(3)) {
            status.label(getString(R.string.r2_leader, leader.successes, leader.total, leader.score))
            status.label(assessmentLabel(leader, report))
            status.label(leader.command)
            status.button(R.string.r2_copy) { copy(leader.command) }
            status.button(R.string.r2_save_strategy) { startActivity(StrategyLibraryActivity.saveIntent(this, leader.command)) }
        }
    }

    private fun outcomeString(value: ResearchOutcome?): Int = when (value) {
        ResearchOutcome.TARGET -> R.string.r2_target
        ResearchOutcome.MANUAL_COMPLETE -> R.string.r3_manual_complete
        ResearchOutcome.TIME -> R.string.r2_time
        ResearchOutcome.BUDGET -> R.string.r2_budget
        ResearchOutcome.RESPONSE_BUDGET -> R.string.audit_response_budget_reached
        ResearchOutcome.EXHAUSTED -> R.string.r2_exhausted
        ResearchOutcome.STOPPED -> R.string.r2_stopped
        ResearchOutcome.NETWORK_CHANGED -> R.string.r2_paused
        ResearchOutcome.INFRASTRUCTURE -> R.string.r2_infrastructure
        ResearchOutcome.INTERRUPTED, null -> R.string.r2_interrupted
    }

    private fun showHistory() = lifecycleScope.launch {
        val rows = loadHistory()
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
                                    latest = loadHistory().firstOrNull()
                                    renderStatus(ResearchStatus(latest))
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
        appButton.text = targetPackage?.let { getString(R.string.audit_target_selected, it) }
            ?: getString(R.string.audit_target_app)
    }

    private fun chooseTargetApplication() = lifecycleScope.launch {
        val apps = withContext(Dispatchers.IO) {
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            packageManager.queryIntentActivities(launcher, 0)
                .filterNot { it.activityInfo.packageName == packageName }
                .distinctBy { it.activityInfo.packageName }
                .sortedBy { it.loadLabel(packageManager).toString().lowercase(Locale.ROOT) }
        }
        val choices = listOf(getString(R.string.audit_target_none)) +
            apps.map { "${it.loadLabel(packageManager)} · ${it.activityInfo.packageName}" }
        AlertDialog.Builder(this@LabResearchActivity).setTitle(R.string.audit_target_app).setItems(choices.toTypedArray()) { _, i ->
            targetPackage = apps.getOrNull(i - 1)?.activityInfo?.packageName
            targetPackage?.let { packageId ->
                selectedLists = preferences.listsFor(packageId).filter { id -> availableLists.any { it.id == id } }
                    .toCollection(linkedSetOf())
                if (selectedLists.isEmpty()) chooseLists()
            }
            updateTargetLabels()
            updateResourceLabel()
        }.setNegativeButton(android.R.string.cancel, null).show()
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
        val budget = column.field(R.string.audit_response_budget, current.responseBudgetKiB?.toString().orEmpty())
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
                    flags.text.toString().filterNot(Char::isWhitespace), budget.number())
                if (!value.isValid() || (generation.text.isNotBlank() && generation.number() == null) ||
                    (budget.text.isNotBlank() && budget.number() == null)) {
                    Toast.makeText(this, R.string.audit_expert_invalid, Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                expert = value
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private suspend fun loadHistory(): List<ResearchReport> =
        store.history(improve, TestService.research.value.takeIf { it.running }?.report?.id)
            .map { it.afterProcessRestart() }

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
                                latest = loadHistory().firstOrNull()
                                renderStatus(ResearchStatus(latest))
                            }
                        }
                    }.show()
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun assessmentLabel(measurement: ResearchMeasurement, report: ResearchReport): String {
        val result = measurement.assessment(report.plan.expert ?: ResearchExpert())
        val number = java.text.NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }
        fun percent(value: Double?) = value?.let { "${number.format(it)}%" } ?: getString(R.string.r2_metric_empty)
        return getString(R.string.audit_assessment, percent(result.availability), percent(result.repeatability),
            result.latencyP50Ms?.let { getString(R.string.r2_milliseconds, it) } ?: getString(R.string.r2_metric_empty),
            percent(result.networkRating))
    }

    private fun exportJson(report: ResearchReport): String {
        val writer = GsonBuilder().serializeNulls().create()
        val json = writer.toJsonTree(report).asJsonObject
        val policy = report.plan.expert ?: ResearchExpert()
        json.add("networkAssessmentPolicy", writer.toJsonTree(policy))
        json.add("networkAssessments", writer.toJsonTree(report.measurements.map { measurement ->
            measurement.assessment(policy)
        }))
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

    private fun revealAdvanced() { advanced.isVisible = true }

    private fun updateSmartMetrics() {
        val goal = goalField.text.toString()
        summaryGoal.text = if (goal.isBlank()) "—" else "$goal%"
        val time = durationField.text.toString()
        summaryTime.text = if (time.isBlank()) "—" else getString(R.string.r3_smart_minutes, time)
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

    private fun LinearLayout.button(resource: Int, click: () -> Unit): MaterialButton =
        MaterialButton(this@LabResearchActivity).apply {
            setText(resource)
            isAllCaps = false
            ui.styleR3Button(this, primary = resource == R.string.r3_start_create || resource == R.string.r3_start_improve)
            setOnClickListener { click() }
            this@button.addView(this, LinearLayout.LayoutParams(-1, -2))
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
