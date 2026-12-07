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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.gson.Gson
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
    private lateinit var panel: LinearLayout
    private lateinit var form: LinearLayout
    private lateinit var status: LinearLayout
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
    private var customProfiles = emptyList<ResearchProfile>()
    private var exportReport: ResearchReport? = null
    private var latest: ResearchReport? = null
    private val store by lazy { ResearchStore(this) }
    private val gson = Gson()
    private val export = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val report = exportReport
        if (uri != null && report != null) lifecycleScope.launch(Dispatchers.IO) {
            runCatching { contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(gson.toJson(report)) } }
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
        selectedLists = savedInstanceState?.getStringArrayList("lists")?.toCollection(linkedSetOf())
            ?: prefs.getString("r2_last_lists", "youtube_universal").orEmpty().split(',').toCollection(linkedSetOf())
        if (improve) {
            commandField = form.field(R.string.r2_baseline, savedInstanceState?.getString("command")
                ?: intent.getStringExtra("command") ?: getPreferences().getCmdArgs(), numeric = false)
            form.button(R.string.r2_saved_strategies) { chooseCommand() }
        }
        form.label(getString(R.string.r2_network, TestService.researchNetwork(this)?.second ?: "—"))
        listButton = form.button(R.string.r2_resource_lists) { chooseLists() }
        form.button(R.string.domain_lists) {
            startActivity(Intent(this, TestSettingsActivity::class.java).putExtra("open_fragment", "domain_lists"))
        }
        profileButton = form.button(R.string.r2_profile_auto) { chooseProfile() }
        updateProfileLabel()
        form.button(R.string.r2_profile_manage) { manageProfiles() }
        seedField = form.field(R.string.ne_seed, savedInstanceState?.getString("seed").orEmpty(), signed = true)
        form.button(R.string.r2_random_seed) { seedField.setText(Random.nextLong().toString()) }
        goalField = form.field(R.string.r2_goal, savedInstanceState?.getString("goal") ?: "90")
        durationField = form.field(R.string.r2_duration_minutes, savedInstanceState?.getString("duration") ?: "10")
        maxProbesField = form.field(R.string.r2_probe_budget, savedInstanceState?.getString("probes") ?: "1200")
        form.label(getString(R.string.r2_metric_contract))
        form.button(R.string.ne_begin) { start() }
        panel.button(R.string.r2_history) { showHistory() }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                TestService.research.collect { state ->
                    if (state.report?.plan?.improve == improve) {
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
            if (latest == null) {
                latest = store.history(improve).firstOrNull()
                if (!TestService.isRunning) renderStatus(ResearchStatus(latest))
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putStringArrayList("lists", ArrayList(selectedLists))
        if (improve) outState.putString("command", commandField.text.toString())
        outState.putString("profile", chosenProfile?.let { gson.toJson(it) })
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
    }

    private fun selectedResources(): List<ResearchResource> = availableLists.filter { it.id in selectedLists }
        .flatMap { list ->
            list.domains.mapIndexedNotNull { index, value ->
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
        }.distinctBy { it.url }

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

    private fun updateProfileLabel() {
        profileButton.text = chosenProfile?.let { "${profileLabel(it)} · ${it.repeats} ×" } ?: getString(R.string.r2_profile_auto)
    }

    private fun chooseProfile() {
        val profiles = allProfiles()
        AlertDialog.Builder(this).setTitle(R.string.r2_profile_manage)
            .setItems((listOf(getString(R.string.r2_profile_auto)) + profiles.map(::profileLabel)).toTypedArray()) { _, row ->
                chosenProfile = profiles.getOrNull(row - 1)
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
        seedField.setText(seed.toString())
        val profile = chosenProfile
        val templates = if (improve) emptyList() else HistoryUtils(this).getHistory().map { it.text } +
            assets.open("proxytest_strategies.list").bufferedReader().useLines { it.filter(String::isNotBlank).take(100).toList() }
        val plan = ResearchPlan(improve, baseline, seed, resources, options.map(::listLabel), profile,
            goal, duration * 60, maxProbes, network.second, network.first, templates,
            availableLists.associate { it.name to it.domains }, profile?.sni ?: "google.com")
        TestService.startResearch(this, ResearchReport(UUID.randomUUID().toString(), System.currentTimeMillis(), plan))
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
            }
            status.label(getString(R.string.r2_generation, value.generation, getString(label)))
            if (!value.candidate.isNullOrBlank()) status.label(value.candidate)
        }
        if (value.running) {
            status.button(R.string.test_stop) { TestService.stop() }.isEnabled = !value.stopping
        } else {
            status.label(getString(outcomeString(report.outcome)))
            if (!report.issue.isNullOrBlank()) status.label(report.issue)
            if (report.outcome in setOf(null, ResearchOutcome.STOPPED, ResearchOutcome.INTERRUPTED, ResearchOutcome.NETWORK_CHANGED)) {
                status.button(R.string.r2_resume) {
                    if (!TestService.startResearch(this, report)) Toast.makeText(this, R.string.r2_resume_network, Toast.LENGTH_LONG).show()
                }
            }
        }
        if (report.confirmed.isEmpty()) status.label(getString(R.string.r2_no_confirmed))
        for (leader in report.confirmed.take(3)) {
            status.label(getString(R.string.r2_leader, leader.successes, leader.total, leader.score))
            status.label(leader.command)
            status.button(R.string.r2_copy) { copy(leader.command) }
            status.button(R.string.r2_save_strategy) { startActivity(StrategyLibraryActivity.saveIntent(this, leader.command)) }
        }
    }

    private fun outcomeString(value: ResearchOutcome?): Int = when (value) {
        ResearchOutcome.TARGET -> R.string.r2_target
        ResearchOutcome.TIME -> R.string.r2_time
        ResearchOutcome.BUDGET -> R.string.r2_budget
        ResearchOutcome.EXHAUSTED -> R.string.r2_exhausted
        ResearchOutcome.STOPPED -> R.string.r2_stopped
        ResearchOutcome.NETWORK_CHANGED -> R.string.r2_paused
        ResearchOutcome.INFRASTRUCTURE -> R.string.r2_infrastructure
        ResearchOutcome.INTERRUPTED, null -> R.string.r2_interrupted
    }

    private fun showHistory() = lifecycleScope.launch {
        val rows = store.history(improve)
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
                appendLine("G${row.generation} · ${row.successes}/${row.total} · ${row.command}")
            }
        }
        AlertDialog.Builder(this).setTitle(R.string.r2_history).setMessage(text)
            .setNeutralButton(R.string.r2_remove) { _, _ ->
                if (TestService.research.value.running && TestService.research.value.report?.id == report.id) return@setNeutralButton
                AlertDialog.Builder(this).setMessage(R.string.r2_remove_confirm)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        lifecycleScope.launch { store.delete(report) }
                    }.show()
            }.setPositiveButton(R.string.r2_export) { _, _ ->
                exportReport = report
                export.launch("netevolve-${report.id}.json")
            }.setNegativeButton(R.string.r2_copy) { _, _ -> copy(text) }.show()
    }

    private fun copy(text: String) {
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("NetEvolve", text))
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun LinearLayout.button(resource: Int, click: () -> Unit): MaterialButton =
        MaterialButton(this@LabResearchActivity).apply {
            setText(resource)
            isAllCaps = false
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
