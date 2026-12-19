package io.github.romanvht.byedpi.activities

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.widget.ScrollView
import android.widget.HorizontalScrollView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.core.view.doOnPreDraw
import androidx.core.widget.doAfterTextChanged
import io.github.romanvht.byedpi.ui.R2Ui
import io.github.romanvht.byedpi.ui.LaboratoryWindowLayout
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
import io.github.romanvht.byedpi.ui.operationMotionEnabled
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.gson.Gson
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.data.DomainList
import io.github.romanvht.byedpi.diagnostics.DiagnosticRuntime
import io.github.romanvht.byedpi.diagnostics.EntryMilestone
import io.github.romanvht.byedpi.diagnostics.ReliabilityRuntime
import io.github.romanvht.byedpi.diagnostics.ResearchEntry
import io.github.romanvht.byedpi.diagnostics.isCrashId
import io.github.romanvht.byedpi.lab.*
import io.github.romanvht.byedpi.benchmark.CONTENT_SEARCH_ID
import io.github.romanvht.byedpi.benchmark.CONTENT_SEARCH_REVISION
import io.github.romanvht.byedpi.benchmark.contentCalibrationResources
import io.github.romanvht.byedpi.services.TestService
import io.github.romanvht.byedpi.utility.DomainListUtils
import io.github.romanvht.byedpi.utility.HistoryUtils
import io.github.romanvht.byedpi.utility.getCmdArgs
import io.github.romanvht.byedpi.utility.getPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import io.github.romanvht.byedpi.ui.ResearchElapsedViews
import io.github.romanvht.byedpi.ui.ResearchExpertViews
import io.github.romanvht.byedpi.ui.ResearchResultsPane
import io.github.romanvht.byedpi.ui.ResultsItem
import io.github.romanvht.byedpi.ui.displayExistingRating
import io.github.romanvht.byedpi.ui.resultsColumns
import io.github.romanvht.byedpi.ui.resultsState
import io.github.romanvht.byedpi.ui.AppearancePreset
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
        const val EXTRA_TOP = "research_top_workspace"
    }

    private val entryId by lazy { intent.getStringExtra(ENTRY_ID)?.takeIf(::isCrashId) ?: UUID.randomUUID().toString() }
    private val entryRoute by lazy {
        ResearchEntry.entries.firstOrNull { it.name == intent.getStringExtra(ENTRY_ROUTE) } ?: ResearchEntry.DIRECT
    }
    private var boundFirstReport = false
    private var improve = false
    private val modeDrafts = mutableMapOf<Boolean, Bundle>()
    private var catalogLoaded = false
    private lateinit var createMode: MaterialButton
    private lateinit var improveMode: MaterialButton
    private lateinit var simpleMode: MaterialButton
    private lateinit var expertMode: MaterialButton
    private lateinit var modePanel: LinearLayout
    private lateinit var workspaceTabs: LinearLayout
    private lateinit var workspaceResearch: MaterialButton
    private lateinit var workspaceLeaders: MaterialButton
    private lateinit var rankingSection: LinearLayout
    private lateinit var rankingMeta: LinearLayout
    private lateinit var rankingEmpty: TextView
    private lateinit var rankingActions: MaterialButton
    private lateinit var resultsPane: ResearchResultsPane
    private lateinit var resultsFullTable: MaterialButton
    private lateinit var rankingLegacy: LinearLayout
    private var resultsExpert = false
    private var resultsShowTable = false
    private var resultsFocusKey: String? = null
    private var resultsItems = emptyList<ResultsItem>()
    private var resultsRunning = false

    private val splitResults: Boolean
        get() = resultsColumns(windowLayout.contentDp, resources.configuration.fontScale)
    private val compactResults: Boolean
        get() = windowLayout.contentDp < 590 || resources.configuration.fontScale > 1.15f

    private val windowLayout: LaboratoryWindowLayout get() = LaboratoryWindowLayout(
        resources.configuration.screenWidthDp, resources.configuration.fontScale,
        navigation = activeAppearance.navigation, heightDp = resources.configuration.screenHeightDp)
    private val workspacePresentation get() = activeAppearance.workspace(resources.configuration.screenWidthDp)
    private val compactControls: Boolean get() = windowLayout.compactControls
    private var workspaceTop = false
    private var workspaceExplicit = false
    private fun draftKey(mode: Boolean) = "laboratory_draft_$mode"

    private fun switchLaboratory(mode: Boolean, baseline: String? = null) {
        if (mode == improve || preparing || TestService.isRunning) return
        modeDrafts[improve] = Bundle().also(::saveFormState)
        loadingDependencies?.cancel()
        improve = mode
        val draft = modeDrafts[mode]?.let { Bundle(it) }
        val restored = draft?.apply { if (baseline != null) putString("command", baseline) }
        if (baseline != null) {
            workspaceTop = false
            workspaceExplicit = true
        }
        latest = null
        lastRenderedStatus = null
        checkpointUnavailable = false
        unreadableReports = 0
        pendingRankingState = null
        form.removeAllViews()
        expertSideBySide = false
        buildForm(restored)
        if (improve && baseline != null) commandField.setText(baseline)
        styleResearchSelection(createMode, !improve)
        styleResearchSelection(improveMode, improve)
        createMode.isSelected = !improve
        improveMode.isSelected = improve
        renderStatus(TestService.research.value.forInactiveLaboratory(null))
        if (catalogLoaded && !catalogUnavailable) {
            updateResourceLabel()
            renderDependencies(loading = true, showLoading = false)
            loadingDependencies = lifecycleScope.launch {
                refreshCurrentCheckpoint()
                renderDependencies()
            }
        } else refreshDependencies()
    }

    private fun setExpertMode(enabled: Boolean) {
        advanced.isVisible = enabled
        if (expertSideBySide) {
            (advanced.layoutParams as LinearLayout.LayoutParams).also {
                it.marginStart = if (enabled) dp(8) else 0
                advanced.layoutParams = it
            }
        }
        styleResearchSelection(simpleMode, !enabled)
        styleResearchSelection(expertMode, enabled)
        simpleMode.isSelected = !enabled
        expertMode.isSelected = enabled
    }
    private val ui by lazy { R2Ui(this, researchWorkspace = true) }
    private lateinit var advanced: LinearLayout
    private lateinit var connectionLine: TextView
    private lateinit var exclusions: TextView
    private lateinit var panel: LinearLayout
    private lateinit var form: LinearLayout
    private lateinit var status: LinearLayout
    private lateinit var rankingPanel: LinearLayout
    private lateinit var rankingFilters: LinearLayout
    private var rankingFilter = 0
    private var rankingSort = RankingColumn.RANK
    private var rankingDescending = false
    private var rankingQuery = ""
    private var rankingLive = true
    private var rankingPending: ResearchReport? = null
    private var rankingRows: List<RankedRow> = emptyList()
    private val rankingSelected = linkedSetOf<String>()
    private lateinit var rankingTools: LinearLayout
    private lateinit var rankingSearch: EditText
    private lateinit var rankingUpdate: TextView
    private var rankingExport: String? = null
    private val exportTop = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val snapshot = rankingExport
        rankingExport = null
        if (uri != null && snapshot != null) lifecycleScope.launch {
            val success = withContext(Dispatchers.IO) {
                try { contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(snapshot) } != null }
                catch (_: IOException) { false }
            }
            Toast.makeText(this@LabResearchActivity, if (success) R.string.r10_table_export_done else R.string.r10_table_export_failed, Toast.LENGTH_SHORT).show()
        }
    }
    private val rankingFilterButtons = mutableListOf<MaterialButton>()
    private var expertSideBySide = false
    private var rankingRunId: String? = null
    private var pendingRankingState: Bundle? = null
    private lateinit var rankingLiveSwitch: com.google.android.material.materialswitch.MaterialSwitch
    private lateinit var rankingViewport: HorizontalScrollView
    private var rankingReport: ResearchReport? = null
    private val presentationCache = ResearchPresentationCache()
    private data class RankedRow(val key: String, val rank: Int, val confirmed: Boolean,
        val featured: Boolean, val localVerified: Boolean, val command: String, val score: String, val details: String,
        val trials: String, val coverage: String, val latency: String, val p95: String,
        val rating: String, val coverageFraction: Float, val probeFraction: Float, val lowTailConfidence: Boolean,
        val sortValue: RankingSortValue, val selected: Boolean = false,
        val unresolvedOptionalProbes: Int = 0, val optionalProbes: Int = 0)
    private data class RankedView(val row: RankedRow, val view: View)
    private val rankingViews = linkedMapOf<String, RankedView>()
    private val expandedRankingKeys = mutableSetOf<String>()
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
    private lateinit var operationProgress: LinearProgressIndicator
    private var lastRenderedStatus: ResearchStatus? = null
    private var liveProgressLabel: TextView? = null
    private val elapsedViews = ResearchElapsedViews()
    private val expertViews = ResearchExpertViews()
    private lateinit var seedField: EditText
    private lateinit var goalField: EditText
    private lateinit var durationField: EditText
    private lateinit var goalSwitch: MaterialSwitch
    private lateinit var durationSwitch: MaterialSwitch
    private lateinit var probeLimitField: EditText
    private lateinit var generationLimitField: EditText
    private lateinit var depthSummary: TextView
    private lateinit var objectiveLabel: TextView
    private var objective = 0
    private var selectedLists = linkedSetOf<String>()
    private var contentSearch = false
    private lateinit var contentSearchButton: MaterialButton
    private var availableLists = emptyList<DomainList>()
    private var factoryYoutubeResources = emptyList<ResearchResource>()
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
            runCatching { contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(exportResearchJson(report)) } }
        }
        exportReport = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ReliabilityRuntime.mark(entryId, entryRoute, EntryMilestone.ACTIVITY_CREATE)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lab)
        (findViewById<View>(R.id.lab_content).parent.parent as? View)?.setBackgroundColor(ui.color(R.color.lab_background))
        findViewById<View>(R.id.lab_navigation).isVisible = false
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            setTitle(R.string.r10_unified_research)
            setNavigationIcon(R.drawable.ic_close)
            setNavigationContentDescription(android.R.string.cancel)
            setNavigationOnClickListener { finish() }
        }
        panel = findViewById(R.id.lab_content)
        improve = savedInstanceState?.getBoolean("laboratory_mode", intent.getBooleanExtra("improve", false))
            ?: intent.getBooleanExtra("improve", false)
        for (mode in listOf(false, true)) {
            (savedInstanceState?.getBundle(draftKey(mode)) ?: intent.getBundleExtra(draftKey(mode)))
                ?.let { modeDrafts[mode] = it }
        }
        val formState = savedInstanceState ?: modeDrafts[improve]
        workspaceTop = savedInstanceState?.getBoolean("workspace_top") ?: intent.getBooleanExtra(EXTRA_TOP, false)
        workspaceExplicit = savedInstanceState?.getBoolean("workspace_explicit") ?: intent.hasExtra(EXTRA_TOP)
        rankingExport = savedInstanceState?.getString("ranking_export")
        resultsExpert = savedInstanceState?.getBoolean("results_expert") ?: false
        resultsShowTable = savedInstanceState?.getBoolean("results_full_table") ?: false
        pendingRankingState = savedInstanceState?.getBundle("ranking_ui_state")
        workspaceTabs = ui.row().apply {
            workspaceResearch = MaterialButton(this@LabResearchActivity).apply {
                setText(R.string.r10_unified_research)
                tag = "lab-workspace-research"
                isAllCaps = false
                setOnClickListener { selectWorkspace(false) }
            }
            workspaceLeaders = MaterialButton(this@LabResearchActivity).apply {
                setText(R.string.r10_table_title)
                tag = "lab-workspace-top"
                isAllCaps = false
                setOnClickListener { selectWorkspace(true) }
            }
            ui.equal(this, workspaceResearch)
            ui.equal(this, workspaceLeaders, 6)
        }.also { ui.add(panel, it, 4) }
        modePanel = ui.panel(padding = 4).apply {
            contentDescription = getString(R.string.r10_unified_mode)
            pair { left, right ->
                createMode = left.button(R.string.ne_create) { switchLaboratory(false) }
                improveMode = right.button(R.string.ne_improve) { switchLaboratory(true) }
                createMode.tag = "lab-create-mode"
                improveMode.tag = "lab-improve-mode"
                styleResearchSelection(createMode, !improve)
                styleResearchSelection(improveMode, improve)
                createMode.isSelected = !improve
                improveMode.isSelected = improve
            }
        }.also { ui.add(panel, it, 4) }
        if (windowLayout.contentDp >= 816 && !compactControls && windowLayout.railDp == 0) {
            // At medium tablet widths both selectors fit on a single row.
            panel.removeView(workspaceTabs)
            panel.removeView(modePanel)
            ui.add(panel, ui.row().apply {
                ui.equal(this, workspaceTabs)
                ui.equal(this, modePanel, 6)
            }, 4)
        }
        dependencyPanel = column().also(panel::addView)
        operationProgress = LinearProgressIndicator(this).apply {
            isVisible = false
            contentDescription = getString(R.string.r2_research_title)
        }.also { ui.add(panel, it, 4) }
        status = column().also(panel::addView)
        rankingSection = ui.column().also { ui.add(panel, it, 8) }.apply { tag = "lab-ranking-section" }
        resultsPane = ResearchResultsPane(this, ui,
            changeMode = { resultsExpert = it; resultsShowTable = false; renderResultsPane() },
            select = { key ->
                resultsFocusKey = key
                renderResultsPane()
                if (!splitResults) resultsItems.firstOrNull { it.key == key }?.let(resultsPane::openDetails)
            },
            showDetails = { key ->
                resultsFocusKey = key
                resultsExpert = true
                resultsShowTable = false
                renderResultsPane()
                if (!splitResults) resultsItems.firstOrNull { it.key == key }?.let(resultsPane::openDetails)
            },
            save = { item -> rankingReport?.let { saveRankedStrategy(it, item.command) } },
            copy = { item -> copy(item.command) },
            recheck = { item -> openRankedRecheck(item.command) },
            baseline = { item -> useAsBaseline(item.command) },
        )
        ui.add(rankingSection, resultsPane.root, 8)
        resultsFullTable = rankingSection.button(R.string.r11_results_full_table, gap = 8) {
            resultsShowTable = !resultsShowTable
            renderResultsPane()
        }.apply { tag = "lab-results-full-table"; isVisible = false }
        rankingLegacy = ui.column().also { ui.add(rankingSection, it, 4) }.apply { isVisible = false }
        rankingActions = rankingLegacy.button(R.string.r10_table_actions) { showRankingActions() }.apply {
            tag = "lab-ranking-actions"
            isVisible = false
        }
        rankingEmpty = ui.label(getText(R.string.r10_table_no_results), 14, R.color.lab_muted)
            .also { ui.add(rankingLegacy, it, 8) }
        rankingFilters = (if (compactControls) ui.column() else ui.row()).apply {
            isVisible = false
            listOf(R.string.r10_table_all, R.string.r10_table_confirmed_plural,
                R.string.r10_table_preliminary_plural).forEachIndexed { index, title ->
                val button = MaterialButton(this@LabResearchActivity).apply {
                    setText(title)
                    tag = "lab-ranking-filter-$index"
                    isAllCaps = false
                    ui.styleR3Button(this, primary = index == rankingFilter)
                    setOnClickListener {
                        if (rankingFilter == index) return@setOnClickListener
                        rankingFilter = index
                        refreshRankingFilters()
                        refreshRankingProjection()
                    }
                }
                rankingFilterButtons.add(button)
                if (compactControls) ui.add(this, button, if (index == 0) 0 else 4)
                else ui.equal(this, button, if (index == 0) 0 else 4)
            }
        }.also { ui.add(rankingLegacy, it, 4) }
        rankingTools = ui.column().apply {
            isVisible = false
            rankingSearch = EditText(this@LabResearchActivity).apply {
                hint = getString(R.string.r10_table_search)
                tag = "lab-ranking-search"
                isSingleLine = true
                contentDescription = hint
                doAfterTextChanged {
                    rankingQuery = it?.toString()?.trim().orEmpty()
                    refreshRankingProjection()
                }
            }
            ui.add(this, rankingSearch)
            if (ui.showOptionalDetails) ui.add(this, ui.label(getText(R.string.r10_table_selection_hint), 12, R.color.lab_muted), 2)
            ui.add(this, (if (compactControls) ui.column() else ui.row()).apply {
                val liveSwitch = laboratorySwitch().apply {
                    setText(R.string.r10_table_live)
                    isChecked = true
                    setOnCheckedChangeListener { _, checked ->
                        rankingLive = checked
                        if (checked) {
                            val pending = rankingPending
                            rankingPending = null
                            if (pending != null) renderRanking(pending, presentationCache.summary(pending).leaders)
                        }
                    }
                }
                rankingLiveSwitch = liveSwitch
                rankingUpdate = ui.label("", 12, R.color.lab_muted)
                if (compactControls) {
                    ui.add(this, liveSwitch)
                    ui.add(this, rankingUpdate, 4)
                } else {
                    ui.equal(this, liveSwitch)
                    ui.equal(this, rankingUpdate, 6)
                }
            }, 4)
        }
        rankingPanel = column().apply {
            isVisible = false
            tag = "lab-analytical-table"
        }
        rankingViewport = HorizontalScrollView(this).apply {
            tag = "lab-table-viewport"
            isFillViewport = true
            isHorizontalScrollBarEnabled = true
            addView(rankingPanel, android.widget.FrameLayout.LayoutParams(-2, -2))
        }
        ui.add(rankingLegacy, rankingViewport, 6)
        // Search and live-update controls remain functional, but no longer
        // push every strategy below the initial viewport.
        ui.add(rankingLegacy, rankingTools, 4)
        // Detailed run counters follow the primary readout, not the first viewport.
        rankingMeta = ui.column().also { ui.add(rankingSection, it, 8) }.apply { tag = "lab-results-run-summary" }
        form = column().also(panel::addView).apply { tag = "lab-research-form" }
        buildForm(formState)
        installWideNavigation()
        updateWorkspaceVisibility(TestService.isRunning)
        renderResultsPane()
        ReliabilityRuntime.mark(entryId, entryRoute, EntryMilestone.FORM_BOUND)
        panel.doOnPreDraw { ReliabilityRuntime.mark(entryId, entryRoute, EntryMilestone.FIRST_DRAW) }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { elapsedViews.tick(TestService.research) }
                TestService.research.collect { state ->
                    if (latest?.id == state.lastResetId) latest = null
                    if (state.report?.isManual == false && state.report.plan.improve == improve) {
                        latest = state.report
                        renderStatus(state)
                    } else {
                        renderStatus(state.forInactiveLaboratory(latest))
                    }
                }
            }
        }
    }

    private fun buildForm(formState: Bundle?) {
        val prefs = getPreferences()
        chosenProfile = formState?.getString("profile")
            ?.let { runCatching { gson.fromJson(it, ResearchProfile::class.java) }.getOrNull() }
        testProfileOverride = formState?.getBoolean("test_profile_override") ?: false
        targetPackage = if (formState?.containsKey("target_package") == true) formState.getString("target_package")
            else prefs.getString("r3_last_target_$improve", null)
        operatorProfileId = if (formState?.containsKey("operator_profile") == true) formState.getString("operator_profile")
            else prefs.getString("r3_last_network_$improve", null)
        expert = (if (formState?.containsKey("expert") == true) formState.getString("expert")
            else prefs.getString("r10_expert_$improve", null))?.let {
            runCatching { gson.fromJson(it, ResearchExpert::class.java) }.getOrNull()?.takeIf(ResearchExpert::isValid)
        }
        objective = (formState?.getInt("objective") ?: prefs.getInt("r10_objective_$improve", 0)).coerceIn(0, 4)
        selectedLists = formState?.getStringArrayList("lists")?.toCollection(linkedSetOf())
            ?: prefs.getString("r2_last_lists", "youtube_universal").orEmpty().split(',').toCollection(linkedSetOf())
        contentSearch = formState?.getBoolean("content_search") == true
        connectionLine = ui.label("", 13, R.color.lab_muted)
        ui.add(form, ui.row().apply {
            tag = "lab-settings-mode"
            simpleMode = MaterialButton(this@LabResearchActivity).apply {
                setText(R.string.r10_unified_simple)
                tag = "lab-simple-toggle"
                setOnClickListener { setExpertMode(false) }
            }
            expertMode = MaterialButton(this@LabResearchActivity).apply {
                setText(R.string.r3_professional)
                tag = "lab-expert-toggle"
                setOnClickListener { setExpertMode(true) }
            }
            ui.equal(this, simpleMode)
            ui.equal(this, expertMode, 4)
        }, 4)
        val targets = ui.panel(padding = 4)
        targets.pair { left, right ->
            networkButton = left.button(R.string.audit_operator_profiles) { chooseNetworkProfile() }
            appButton = right.button(R.string.audit_target_app) { chooseTargetApplication() }
        }
        exclusions = ui.label("", 12, R.color.lab_muted).apply { isVisible = false }
        ui.add(targets, exclusions, 2)
        targets.pair { left, right ->
            listButton = left.button(R.string.r2_resource_lists) { chooseLists() }
            profileButton = right.button(R.string.r2_profile_auto) { chooseProfile() }
        }
        contentSearchButton = targets.button(R.string.r10_content_search_enable, 2) {
            contentSearch = !contentSearch
            updateResourceLabel()
        }
        ui.add(form, targets, 4)
        if (improve) {
            val baselineCard = ui.panel(padding = 4)
            commandField = baselineCard.field(R.string.r2_baseline, formState?.getString("command")
                ?: intent.getStringExtra("command") ?: getPreferences().getCmdArgs(), numeric = false)
            commandField.maxLines = 2
            baselineCard.button(R.string.r11_baseline_actions) {
                val actions = listOf(R.string.r8_picker_title, R.string.r3_paste, R.string.r10_baseline_current,
                    R.string.r10_baseline_top, R.string.r8_language_format)
                AlertDialog.Builder(this).setTitle(R.string.r2_baseline)
                    .setItems(actions.map(::getString).toTypedArray()) { _, index ->
                        when (index) {
                            0 -> chooseCommand()
                            1 -> getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)
                                ?.coerceToText(this)?.let(commandField::setText)
                            2 -> commandField.setText(getPreferences().getCmdArgs())
                            3 -> chooseBaselineFromTop()
                            4 -> previewStrategyFormat()
                        }
                    }.setNegativeButton(android.R.string.cancel, null).show()
            }
            ui.add(form, baselineCard, 4)
        }
        val httpGoalChoice = if (formState != null) {
            if (formState.containsKey("http_goal_enabled")) formState.getBoolean("http_goal_enabled") else null
        } else if (prefs.contains("r10_http_goal_enabled_$improve")) {
            prefs.getBoolean("r10_http_goal_enabled_$improve", false)
        } else null
        val stopDraft = resolveResearchGoalDraft(httpGoalChoice,
            formState?.getBoolean("time_enabled") ?: prefs.getBoolean("r4_time_enabled_$improve", true),
            formState?.getBoolean("goal_enabled") ?: prefs.getBoolean("r4_goal_enabled_$improve", true))
        if (httpGoalChoice == null && objective == 3) objective = 0
        val goals = ui.panel(padding = 4)
        val objectiveNames = listOf(R.string.r10_objective_balance, R.string.r10_objective_stability,
            R.string.r10_objective_latency, R.string.r10_objective_target)
        objectiveLabel = goals.button(R.string.r10_objective_title) {
            AlertDialog.Builder(this).setTitle(R.string.r10_objective_title)
                .setItems(objectiveNames.map(::getString).toTypedArray()) { _, index -> setObjective(index) }
                .setNeutralButton(R.string.r4_guide) { _, _ ->
                    startActivity(GuideActivity.intent(this, "research_controls"))
                }.setNegativeButton(android.R.string.cancel, null).show()
        }
        goalSwitch = laboratorySwitch().apply {
            setText(R.string.r4_goal_enable)
            isChecked = stopDraft.httpGoalEnabled
        }
        goalField = compactValue(R.string.r4_stability_target,
            formState?.getString("goal") ?: prefs.getString("r3_last_goal_$improve", "90").orEmpty(), decimal = true)
        ui.add(goals, ui.row().apply {
            addView(goalSwitch, LinearLayout.LayoutParams(0, -2, 1f))
            addView(goalField, LinearLayout.LayoutParams(dp(84), -2))
        }, 2)
        durationSwitch = laboratorySwitch().apply {
            setText(R.string.r4_time_enable)
            isChecked = stopDraft.timeEnabled
        }
        durationField = compactValue(R.string.r2_duration_minutes,
            formState?.getString("duration") ?: prefs.getString("r3_last_duration_$improve", "10").orEmpty())
        ui.add(goals, ui.row().apply {
            addView(durationSwitch, LinearLayout.LayoutParams(0, -2, 1f))
            addView(durationField, LinearLayout.LayoutParams(dp(72), -2))
            addView(MaterialButton(this@LabResearchActivity).apply {
                setText(R.string.r11_time_presets)
                ui.styleR3Button(this, false)
                setOnClickListener {
                    val options = listOf(10, 30, 60, 180)
                    AlertDialog.Builder(this@LabResearchActivity).setTitle(R.string.r2_duration_minutes)
                        .setItems(options.map { getString(R.string.r3_smart_minutes, it.toString()) }.toTypedArray()) { _, index ->
                            durationSwitch.isChecked = true
                            durationField.setText(options[index].toString())
                        }.show()
                }
            }, LinearLayout.LayoutParams(-2, -2))
        }, 2)
        goalSwitch.setOnCheckedChangeListener { _, _ -> updateSmartMetrics() }
        durationSwitch.setOnCheckedChangeListener { _, _ -> updateSmartMetrics() }
        ui.add(form, goals, 4)
        advanced = ui.panel(padding = 4).also { ui.add(form, it, 4) }.apply {
            tag = "lab-expert-settings"
            isVisible = formState?.getBoolean("advanced") ?: false
        }
        advanced.pair { left, right ->
            bindButton = left.button(R.string.audit_bind_lists) { bindApplicationLists() }
            right.button(R.string.domain_lists) {
                startActivity(Intent(this, TestSettingsActivity::class.java).putExtra("open_fragment", "domain_lists"))
            }
        }
        advanced.pair { left, right ->
            seedField = left.field(R.string.ne_seed, formState?.getString("seed").orEmpty(), signed = true)
            right.button(R.string.r2_random_seed) { seedField.setText(Random.nextLong().toString()) }
        }
        advanced.pair { left, right ->
            probeLimitField = left.field(R.string.r10_budget_probes,
                formState?.getString("probe_limit") ?: prefs.getString("r10_probe_limit_$improve", "").orEmpty())
            generationLimitField = right.field(R.string.r10_budget_generations,
                formState?.getString("generation_limit") ?: prefs.getString("r10_generation_limit_$improve", "").orEmpty())
        }
        advanced.pair { left, right ->
            left.button(R.string.audit_expert) { editExpert() }
            right.button(R.string.audit_history_retention) { editRetention() }
        }
        advanced.button(R.string.r4_guide) { startActivity(GuideActivity.intent(this, "research_controls")) }
        depthSummary = ui.label("", 12, R.color.lab_muted)
        ui.add(advanced, depthSummary, 2)
        // Tablet: the actual form and advanced controls share the available
        // width; compact screens keep their ordinary vertical reading order.
        if (windowLayout.splitSettings) {
            val main = ui.column()
            val children = (1 until form.childCount - 1).map { form.getChildAt(it) }
            children.forEach { child ->
                val params = child.layoutParams
                form.removeView(child)
                main.addView(child, params)
            }
            form.removeView(advanced)
            ui.add(form, ui.row().apply {
                tag = "lab-settings-columns"
                gravity = android.view.Gravity.TOP
                addView(main, LinearLayout.LayoutParams(0, -2, 1f))
                addView(advanced, LinearLayout.LayoutParams(0, -2, 1f))
            }, 6)
            expertSideBySide = true
        }
        setExpertMode(advanced.isVisible)
        updateObjectiveLabel()
        startButton = form.button(if (improve) R.string.r3_start_improve else R.string.r3_start_create) { start() }
        styleResearchSelection(startButton, true)
        startButton.tag = "lab-start"
        if (windowLayout.railDp == 0) ui.add(form, ui.actionRow(R.drawable.ic_documentation, getText(R.string.r2_history)) { showHistory() }, 9)
        goalField.doAfterTextChanged { updateSmartMetrics() }
        durationField.doAfterTextChanged { updateSmartMetrics() }
        updateSmartMetrics()
        updateTargetLabels()
    }

    private fun selectWorkspace(top: Boolean) {
        workspaceExplicit = true
        if (top == workspaceTop) return
        workspaceTop = top
        updateWorkspaceVisibility(TestService.isRunning)
        lastRenderedStatus?.let { value ->
            lastRenderedStatus = null
            renderStatus(value)
        }
        findViewById<View>(R.id.lab_scroll).scrollTo(0, 0)
    }

    private fun styleResearchSelection(button: MaterialButton, selected: Boolean) {
        ui.styleR3Button(button, primary = false)
        if (!selected) return
        if (activeAppearance.accent != "classic" || activeAppearance.theme == io.github.romanvht.byedpi.ui.AppearanceTheme.AMOLED) {
            ui.styleR3Button(button, primary = true)
            return
        }
        val colors = arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf())
        button.backgroundTintList = android.content.res.ColorStateList(colors,
            intArrayOf(ui.color(R.color.lab_surface), ui.color(R.color.r10_workspace_violet_surface)))
        button.setTextColor(android.content.res.ColorStateList(colors,
            intArrayOf(ui.color(R.color.lab_muted), ui.color(R.color.r10_workspace_violet))))
        button.strokeColor = android.content.res.ColorStateList.valueOf(ui.color(R.color.r10_workspace_violet))
    }

    private fun updateWorkspaceVisibility(running: Boolean) {
        form.isVisible = !workspaceTop && !running
        rankingSection.isVisible = workspaceTop
        // When configuring a new run, put the previous checkpoint below
        // the settings rather than occupying the first screen.
        val before = panel.indexOfChild(status)
        val after = panel.indexOfChild(form)
        if (!workspaceTop && !running && before < after ||
            (workspaceTop || running) && before > panel.indexOfChild(rankingSection)) {
            val params = status.layoutParams
            panel.removeView(status)
            val index = if (!workspaceTop && !running) panel.childCount else panel.indexOfChild(rankingSection)
            panel.addView(status, index, params)
        }
        if (workspaceResearch.isSelected != !workspaceTop || workspaceLeaders.isSelected != workspaceTop) {
            styleResearchSelection(workspaceResearch, !workspaceTop)
            ui.styleR3Button(workspaceLeaders, primary = workspaceTop)
            workspaceResearch.isSelected = !workspaceTop
            workspaceLeaders.isSelected = workspaceTop
        }
    }

    /** Keep the existing Activity and controller. Reparent the existing scroll
     * view only; do not instantiate a second lab or duplicate settings. */
    private fun installWideNavigation() {
        val railWidth = windowLayout.railDp
        if (railWidth == 0) return
        val scroll = findViewById<View>(R.id.lab_scroll)
        val parent = scroll.parent as? LinearLayout ?: return
        val index = parent.indexOfChild(scroll)
        val oldParams = scroll.layoutParams
        parent.removeView(scroll)
        val workspace = ui.row().apply { gravity = android.view.Gravity.TOP }
        val rail = ui.panel(padding = 8).apply {
            tag = "lab-workspace-rail"
            ui.add(this, ui.label(getString(R.string.app_name), 18, bold = true))
            ui.add(this, ui.label("R10 · ${io.github.romanvht.byedpi.BuildConfig.VERSION_CODE}", 12, R.color.lab_muted), 3)
            // Move the existing two section buttons, not duplicate them.
            workspaceTabs.removeView(workspaceResearch)
            workspaceTabs.removeView(workspaceLeaders)
            ui.add(this, workspaceResearch, 6)
            ui.add(this, workspaceLeaders, 6)
            button(R.string.r2_history, 6) { showHistory() }
            button(R.string.r7_diagnostic_details, 6) {
                startActivity(Intent(this@LabResearchActivity, DiagnosticSessionsActivity::class.java))
            }
        }
        workspaceTabs.isVisible = false
        workspace.addView(ScrollView(this).apply {
            isFillViewport = true
            addView(rail, android.widget.FrameLayout.LayoutParams(-1, -2))
        }, LinearLayout.LayoutParams(dp(railWidth), -1).apply { marginEnd = dp(8) })
        workspace.addView(scroll, LinearLayout.LayoutParams(0, -1, 1f))
        parent.addView(workspace, index, oldParams)
    }

    override fun onResume() {
        super.onResume()
        refreshDependencies()
    }

    override fun onStop() {
        advanced.animate().cancel()
        advanced.alpha = 1f
        operationProgress.renderOperationProgress(false, 0, null)
        lastRenderedStatus = null
        super.onStop()
    }

    private fun refreshDependencies() {
        loadingDependencies?.cancel()
        renderDependencies(loading = true)
        loadingDependencies = lifecycleScope.launch {
            try {
                val (lists, factory) = withContext(Dispatchers.IO) {
                    DomainListUtils.syncLists(this@LabResearchActivity)
                    val domains = assets.open("proxytest_youtube_universal.sites").bufferedReader().useLines {
                        lines -> lines.map(String::trim).filter(String::isNotEmpty).distinct().toList()
                    }
                    DomainListUtils.getLists(this@LabResearchActivity) to
                        DomainList("youtube_universal", "YouTube", domains, isBuiltIn = true).researchResources()
                }
                availableLists = lists
                factoryYoutubeResources = factory
                catalogLoaded = true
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

    private fun renderDependencies(loading: Boolean = false, showLoading: Boolean = true) {
        dependencyPanel.removeAllViews()
        startButton.isEnabled = !loading && !catalogUnavailable && !checkpointUnavailable
        if (loading && showLoading) dependencyPanel.label(getString(R.string.r8_research_loading))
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
        val current = before.report?.takeIf { !it.isManual && it.plan.improve == improve }
        latest = current ?: saved.firstOrNull()?.afterProcessRestart()
        // The controller owns stop confirmation. Reading disk must not replace it
        // with the default true value of a newly constructed status.
        renderStatus(if (current != null) before else before.forInactiveLaboratory(latest))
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
        saveFormState(outState)
        outState.putBoolean("laboratory_mode", improve)
        modeDrafts.forEach { (mode, draft) -> outState.putBundle(draftKey(mode), draft) }
        outState.putBoolean("workspace_top", workspaceTop)
        outState.putBoolean("workspace_explicit", workspaceExplicit)
        outState.putString("ranking_export", rankingExport)
        outState.putBoolean("results_expert", resultsExpert)
        outState.putBoolean("results_full_table", resultsShowTable)
        val state = rankingRunId?.let { id ->
            Bundle().apply {
                putString("run", id)
                putInt("filter", rankingFilter)
                putString("results_focus", resultsFocusKey)
                putString("sort", rankingSort.name)
                putBoolean("descending", rankingDescending)
                putString("query", rankingQuery.take(512))
                putBoolean("live", rankingLive)
                putStringArrayList("selected", ArrayList(rankingSelected.take(10)))
                putStringArrayList("expanded", ArrayList(expandedRankingKeys.take(10)))
                putInt("horizontal", rankingViewport.scrollX)
                putInt("vertical", findViewById<View>(R.id.lab_scroll).scrollY)
            }
        } ?: pendingRankingState
        if (state != null) outState.putBundle("ranking_ui_state", state)
        super.onSaveInstanceState(outState)
    }

    private fun saveFormState(outState: Bundle) {
        outState.putStringArrayList("lists", ArrayList(selectedLists))
        outState.putBoolean("content_search", contentSearch)
        outState.putBoolean("advanced", advanced.isVisible)
        outState.putString("target_package", targetPackage)
        outState.putString("operator_profile", operatorProfileId)
        outState.putString("expert", expert?.let(gson::toJson))
        outState.putInt("objective", objective)
        outState.putString("probe_limit", probeLimitField.text.toString())
        outState.putString("generation_limit", generationLimitField.text.toString())
        if (improve) outState.putString("command", commandField.text.toString())
        outState.putString("profile", chosenProfile?.let { gson.toJson(it) })
        outState.putBoolean("test_profile_override", testProfileOverride)
        outState.putString("goal", goalField.text.toString())
        outState.putString("seed", seedField.text.toString())
        outState.putString("duration", durationField.text.toString())
        outState.putBoolean("http_goal_enabled", goalSwitch.isChecked)
        outState.putBoolean("time_enabled", durationSwitch.isChecked)
    }

    private fun chooseCommand() {
        showStrategyPicker(this, multiple = false) { selected, _ -> commandField.setText(selected.single()) }
    }

    private fun chooseBaselineFromTop() {
        lifecycleScope.launch {
            val reports = try {
                store.readHistory(null, TestService.research.value.takeIf { it.running }?.report?.id).reports
            } catch (_: ResearchStore.ResetMarkerUnavailable) {
                Toast.makeText(this@LabResearchActivity, R.string.r8_research_checkpoint_unavailable, Toast.LENGTH_LONG).show()
                return@launch
            }
            val candidates = withContext(Dispatchers.Default) {
                reports.take(20).flatMap { report ->
                    val confirmed = report.confirmed.take(10)
                    (confirmed + report.preliminaryCandidates(10 - confirmed.size,
                        confirmed.map(ResearchMeasurement::presentationStrategyKey).toSet()))
                        .map { it.command }
                }.distinct().take(30)
            }
            if (candidates.isEmpty()) {
                Toast.makeText(this@LabResearchActivity, R.string.r10_table_no_results, Toast.LENGTH_SHORT).show()
                return@launch
            }
            AlertDialog.Builder(this@LabResearchActivity).setTitle(R.string.r10_baseline_top)
                .setItems(candidates.toTypedArray()) { _, index -> commandField.setText(candidates[index]) }
                .setNegativeButton(android.R.string.cancel, null).show()
        }
    }

    private fun useAsBaseline(command: String) {
        if (preparing || TestService.isRunning) {
            Toast.makeText(this, R.string.ne_trial_busy, Toast.LENGTH_SHORT).show()
            return
        }
        if (improve) {
            commandField.setText(command)
            selectWorkspace(false)
        } else switchLaboratory(true, command)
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
            contentSearch = false
            selectedLists = current.toCollection(linkedSetOf())
            getPreferences().edit().putString("r2_last_lists", selectedLists.joinToString(",")).apply()
            updateResourceLabel()
        }.setNegativeButton(android.R.string.cancel, null).show()
    }


    private fun updateResourceLabel() {
        listButton.text = if (contentSearch) getString(R.string.r10_content_search_title) else
            getString(R.string.r2_resources_count, availableLists.count { it.id in selectedLists }, selectedResources().size)
        contentSearchButton.setText(if (contentSearch) R.string.r10_content_search_disable else R.string.r10_content_search_enable)
        val excluded = if (contentSearch) emptyList() else
            availableLists.filter { it.id in selectedLists }.flatMap { unsupportedHttpControls(it) }.distinct()
        exclusions.isVisible = contentSearch || excluded.isNotEmpty()
        if (contentSearch) exclusions.setText(R.string.r11_content_search_notice)
        else if (excluded.isNotEmpty()) exclusions.text = getString(R.string.r3_list_service_unsupported, excluded.joinToString(", "))
        updateDepthSummary()
        if (::goalField.isInitialized && ::durationField.isInitialized) updateSmartMetrics()
    }

    private fun selectedResources(): List<ResearchResource> = if (contentSearch) contentCalibrationResources() else availableLists.filter { it.id in selectedLists }
        .flatMap { it.researchResourcesWithFactoryYoutube(factoryYoutubeResources) }.uniqueGetTargets()

    private fun profileLabel(profile: ResearchProfile) = profileManager.label(profile)

    private fun allProfiles() = profileManager.profiles()

    private fun effectiveTestProfile(network: ResearchNetworkProfile?): ResearchProfile? =
        if (testProfileOverride) chosenProfile else network?.defaultTest

    private fun updateProfileLabel() {
        val network = selectedNetworkProfile(TestService.researchNetwork(this))
        val selected = effectiveTestProfile(network)
        profileButton.text = selected?.let { "${profileLabel(it)} · ${it.repeats} ×" } ?: getString(R.string.r2_profile_auto)
        updateDepthSummary()
    }

    private fun updateDepthSummary() {
        if (!::depthSummary.isInitialized) return
        val size = selectedResources().size
        val profile = effectiveTestProfile(selectedNetworkProfile(TestService.researchNetwork(this)))
        val depth = ResearchDepthPolicy.resolve(profile, ResearchReport.CURRENT_ALGORITHM, staged = true)
        val screening = depth.screening.repeats
        val comparison = depth.comparison.repeats
        val validation = depth.validation.repeats
        depthSummary.text = getString(R.string.r10_depth_summary, size, screening, size * screening,
            comparison, size * comparison, validation, size * validation)
    }

    private fun setObjective(index: Int) {
        val old = expert ?: ResearchExpert()
        expert = when (index) {
            1 -> old.copy(availabilityWeight = 30, repeatabilityWeight = 60, latencyWeight = 10)
            2 -> old.copy(availabilityWeight = 20, repeatabilityWeight = 30, latencyWeight = 50)
            else -> old.copy(availabilityWeight = 45, repeatabilityWeight = 40, latencyWeight = 15)
        }
        objective = index
        if (index == 3) goalSwitch.isChecked = true
        updateObjectiveLabel()
    }

    private fun updateObjectiveLabel() {
        val ids = listOf(R.string.r10_objective_balance, R.string.r10_objective_stability,
            R.string.r10_objective_latency, R.string.r10_objective_target, R.string.r10_objective_custom)
        objectiveLabel.text = "${getString(R.string.r10_objective_title)} · ${getString(ids[objective])}"
    }

    private fun chooseProfile() {
        val profiles = allProfiles()
        val options = listOf(getString(R.string.audit_operator_inherit), getString(R.string.r2_profile_auto)) +
            profiles.map(::profileLabel) + getString(R.string.r2_profile_manage)
        AlertDialog.Builder(this).setTitle(R.string.r3_manual_profile)
            .setItems(options.toTypedArray()) { _, row ->
                if (row == options.lastIndex) manageProfiles()
                else {
                    testProfileOverride = row != 0
                    chosenProfile = profiles.getOrNull(row - 2)
                    updateProfileLabel()
                    updateResourceLabel()
                }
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
        val workers = ResearchWorkerPolicy.laboratory
        // The service owns admission and reports actual hard blockers; do not
        // duplicate resource/certification checks on the Activity thread.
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
        val options = if (contentSearch) emptyList() else availableLists.filter { it.id in selectedLists }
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
        val byGoal = goalSwitch.isChecked && !contentSearch
        val byTime = durationSwitch.isChecked
        if (contentSearch && (!byTime || duration == null)) {
            Toast.makeText(this, R.string.r10_content_search_time_required, Toast.LENGTH_LONG).show()
            return
        }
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
        val probeText = probeLimitField.text.toString().trim()
        val generationText = generationLimitField.text.toString().trim()
        val probeLimit = probeText.toIntOrNull()
        val generationLimit = generationText.toIntOrNull()
        val stopRules = ResearchStopRules(goalTenths?.takeIf { byGoal }, duration?.takeIf { byTime }?.times(60),
            probeLimit, generationLimit)
        if (!stopRules.validExtraLimits() || probeText.isNotEmpty() && probeLimit == null ||
            generationText.isNotEmpty() && generationLimit == null) {
            setExpertMode(true)
            Toast.makeText(this, R.string.r2_invalid, Toast.LENGTH_LONG).show()
            return
        }
        val names = if (contentSearch) listOf(getString(R.string.r10_content_search_title)) else options.map(DomainList::name)
        val ids = if (contentSearch) listOf(CONTENT_SEARCH_ID) else options.map(DomainList::id)
        val plan = ResearchPlan(improve, baseline, seed, resources, names, profile,
            goalTenths?.div(10) ?: 90, duration?.times(60) ?: 600, 0, network.label, network.handle, templates,
            DomainListUtils.hostListReferences(availableLists), profile?.sni ?: "google.com",
            expert?.copy(responseBudgetKiB = null),
            ResearchContext(targetPackage, selectedNetworkProfile?.id, selectedNetworkProfile?.name,
                network.carrierCode, ids, YOUTUBE_CATALOG_VERSION.takeIf {
                    options.any { list -> list.id == "youtube_universal" && list.isBuiltIn && !list.isModified }
                }), stopRules = stopRules, workerPolicy = workers, searchSignalVersion = SEARCH_SIGNAL_VERSION,
            contentSearchRevision = CONTENT_SEARCH_REVISION.takeIf { contentSearch })
        preparing = true
        lifecycleScope.launch {
            try {
                readHistory() ?: run {
                    renderDependencies()
                    return@launch
                }
                val report = ResearchReport(UUID.randomUUID().toString(), System.currentTimeMillis(), plan)
                val start = TestService.startResearch(this@LabResearchActivity, report, userInitiated = true)
                if (start.message == null) {
                    selectWorkspace(true)
                    getPreferences().edit().putString("r3_last_goal_$improve", goalField.text.toString())
                        .putString("r3_last_duration_$improve", durationField.text.toString())
                        .putBoolean("r10_http_goal_enabled_$improve", goalSwitch.isChecked)
                        .putBoolean("r4_time_enabled_$improve", byTime)
                        .putString("r3_last_target_$improve", targetPackage)
                        .putString("r3_last_network_$improve", operatorProfileId)
                        .putString("r10_probe_limit_$improve", probeText)
                        .putString("r10_generation_limit_$improve", generationText)
                        .putInt("r10_objective_$improve", objective)
                        .putString("r10_expert_$improve", expert?.let(gson::toJson))
                        .putString("r2_last_lists", selectedLists.joinToString(",")).apply()
                } else Toast.makeText(this@LabResearchActivity, start.message, Toast.LENGTH_SHORT).show()
            } finally {
                preparing = false
            }
        }
    }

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

    private fun renderStatus(raw: ResearchStatus) {
        expertViews.refresh(TestService.research.value)
        val value = raw.laboratoryPresentation()
        // Worker readiness/PID/candidate-only events no longer rebuild cards or
        // restart the feedback animation. The service retains full telemetry.
        if (value == lastRenderedStatus) return
        val previous = lastRenderedStatus
        lastRenderedStatus = value
        resultsRunning = value.running
        if (previous != null && previous.copy(liveProgress = null) == value.copy(liveProgress = null)) {
            updateLiveProgress(value.liveProgress)
            return
        }
        operationProgress.renderOperationProgress(value.running, 0, null)
        status.removeAllViews()
        liveProgressLabel = null
        elapsedViews.clear()
        expertViews.clear()
        if (!workspaceExplicit && value.report != null) workspaceTop = true
        updateWorkspaceVisibility(value.running)
        createMode.isEnabled = !improve || !value.running && !preparing
        improveMode.isEnabled = improve || !value.running && !preparing
        val report = value.report
        if (report == null) {
            rankingPanel.removeAllViews()
            rankingPanel.isVisible = false
            rankingFilters.isVisible = false
            rankingTools.isVisible = false
            rankingActions.isVisible = false
            rankingMeta.removeAllViews()
            rankingEmpty.isVisible = true
            rankingRows = emptyList()
            rankingSelected.clear()
            rankingPending = null
            rankingViews.clear()
            expandedRankingKeys.clear()
            if (pendingRankingState?.getString("run") == value.lastResetId) pendingRankingState = null
            rankingRunId = null
            rankingReport = null
            resultsFocusKey = null
            resultsItems = emptyList()
            renderResultsPane()
            presentationCache.clear()
            if (value.running) status.label(getString(R.string.r2_research_active))
            return
        }
        if (!boundFirstReport) {
            boundFirstReport = true
            ReliabilityRuntime.mark(entryId, entryRoute, EntryMilestone.REPORT_BIND)
        }
        val summary = presentationCache.summary(report)
        val leaders = summary.leaders
        val limit = report.plan.timeLimitSeconds
        val target = report.plan.targetStability
        val elapsedSeconds = value.displayElapsedMs(SystemClock.elapsedRealtime()) / 1000L
        val time = android.text.format.DateUtils.formatElapsedTime(elapsedSeconds)
        elapsedViews.runId = report.id
        elapsedViews.limit = limit
        val mode = getText(if (report.plan.improve) R.string.ne_improve else R.string.ne_create)
        val phase = value.phase?.let(::phaseLabel)
        val generation = value.generation.takeIf { it > 0 }
            ?: report.measurements.maxOfOrNull(ResearchMeasurement::generation)
        val best = summary.bestStability
        val state = when {
            value.stopping -> R.string.r2_stopping
            value.pausing -> R.string.r4_pausing
            value.recovering -> R.string.r7_research_recovery
            value.preflighting -> R.string.r7_research_preflight
            value.running -> R.string.r2_running
            else -> outcomeString(report.outcome)
        }
        val header = ui.panel(padding = if (workspaceTop) 6 else 10, emphasized = true)
        val context = listOfNotNull(mode, report.plan.networkLabel, report.plan.context?.networkProfileName,
            report.plan.context?.targetPackage?.let(::appName)).joinToString(" · ")
        ui.add(header, ui.row().apply {
            addView(ui.icon(R.drawable.ne_flask), LinearLayout.LayoutParams(dp(26), dp(26)))
            addView(ui.label(if (workspaceTop) context else getText(R.string.r2_research_title),
                if (workspaceTop) 12 else 17, bold = true),
                LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
            addView(ui.label(getText(state), 12, R.color.lab_accent, bold = true))
        })
        if (!workspaceTop) ui.add(header, ui.label(context, 12, R.color.lab_muted), 6)
        // Compact presentation still discloses the measurement scope.
        if (ui.showOptionalDetails) {
            ui.add(header, ui.label(getText(R.string.r10_functional_not_measured), 12, R.color.lab_muted), 3)
            if (report.plan.contentSearchRevision != null)
                ui.add(header, ui.label(getText(R.string.r10_content_search_explanation), 12, R.color.lab_muted), 3)
            else if (report.plan.searchSignalVersion == SEARCH_SIGNAL_VERSION)
                ui.add(header, ui.label(getText(R.string.r10_search_signal_explanation), 12, R.color.lab_muted), 3)
        } else {
            ui.add(header, ui.label(getText(if (report.plan.contentSearchRevision != null)
                R.string.r11_content_scope else R.string.r11_http_scope), 12, R.color.lab_muted), 3)
        }
        if (!workspaceTop && report.plan.listNames.isNotEmpty()) {
            ui.add(header, ui.label(report.plan.listNames.joinToString(" · "), 12, R.color.lab_muted), 3)
        }
        if (!workspaceTop) ui.add(header, ui.row().apply {
            addView(R2MetricRing(this@LabResearchActivity).apply {
                setMeasurement(best?.let(::localizedResearchPercent) ?: "—", best?.div(100.0)?.toFloat())
            }, LinearLayout.LayoutParams(dp(108), dp(108)))
            addView(ui.column().apply {
                ui.add(this, ui.label(getText(R.string.r4_best_stability), 13, bold = true))
                ui.add(this, ui.label(getString(R.string.r4_target_value,
                    target?.let(::localizedResearchPercent) ?: getText(R.string.r4_maximum_stability)), 12), 4)
                val limitLabel = limit?.let { android.text.format.DateUtils.formatElapsedTime(it.toLong()) } ?: "∞"
                ui.add(this, ui.label(getString(R.string.r2_elapsed_budget, time, limitLabel), 12)
                    .also { elapsedViews.budget = it }, 4)
                if (phase != null) ui.add(this, ui.label(phase, 12, R.color.lab_accent, bold = true), 4)
                val original = summary.originalStability?.let(::localizedResearchPercent) ?: "—"
                val pending = summary.preliminaryStability?.let(::localizedResearchPercent) ?: "—"
                ui.add(this, ui.label(getString(R.string.r7_research_scores, original, pending), 12, R.color.lab_muted), 4)
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) })
        }, 4)
        if (workspaceTop) {
            elapsedViews.suffix = phase?.let { " · $it" } ?: ""
            ui.add(header, ui.label(
                getString(R.string.r2_elapsed_budget, time,
                    limit?.let { android.text.format.DateUtils.formatElapsedTime(it.toLong()) } ?: "∞") +
                    elapsedViews.suffix, 12, R.color.lab_muted).also { elapsedViews.budget = it }, 2)
        }
        if (limit != null) ui.add(header, LinearProgressIndicator(this).apply {
            max = limit
            progress = elapsedSeconds.coerceIn(0L, max.toLong()).toInt()
            elapsedViews.progress = this
            contentDescription = getString(R.string.r2_duration)
        }, 6)
        // A terminal/paused state remains textual; the persistent indicator
        // above is active only while the real controller is running.
        liveProgressLabel = ui.label("", 12, R.color.lab_muted).also { ui.add(header, it, 4) }
        updateLiveProgress(value.liveProgress)
        if (activeAppearance.preset == AppearancePreset.EXPERT) {
            expertViews.bind(ui, header, report, summary.probesUsed)
            expertViews.refresh(TestService.research.value)
        }
        ui.add(status, header, 6)
        if (!workspaceTop) report.memoryShadow?.let { recommendation ->
            val detail = when (recommendation.reason) {
                ShadowReason.RECHECK_GAIN -> R.string.r10_shadow_gain
                ShadowReason.RECHECK_REGRESSION -> R.string.r10_shadow_regression
                ShadowReason.REVALIDATE -> if (report.controlMode == ResearchControlMode.ADAPTIVE)
                    R.string.r10_local_hypothesis_recheck else R.string.r10_shadow_revalidate
                ShadowReason.CROSS_NETWORK_HYPOTHESIS -> R.string.r10_shadow_cross_network
                ShadowReason.NO_MATCHED_EVIDENCE, ShadowReason.NO_CONFIRMED_ROUTE -> R.string.r10_shadow_no_matches
            }
            ui.add(status, ui.label(getString(R.string.r10_shadow_trace, getText(detail), recommendation.independentRuns), 13,
                R.color.lab_muted), 6)
        }
        rankingMeta.removeAllViews()
        if (workspaceTop) {
            val metrics = listOf(
                progressMetric(R.string.r10_table_coverage, report.plan.resources.size.toString()),
                progressMetric(R.string.r2_checked_candidates, summary.candidatesChecked.toString()),
                progressMetric(R.string.r10_table_confirmed_plural, leaders.size.toString()),
                progressMetric(R.string.r4_best_stability, best?.let(::localizedResearchPercent) ?: "—"))
            metrics.chunked(if (compactControls) 2 else 4).forEach { group ->
                ui.add(rankingMeta, ui.row().apply {
                    group.forEachIndexed { index, item -> ui.equal(this, item, if (index == 0) 0 else 6) }
                }, 4)
            }
            ui.add(rankingMeta, ui.label(getString(R.string.r10_table_progress_line,
                generation?.toString() ?: "—", summary.probesUsed, report.reservedProbes), 12, R.color.lab_muted), 4)
        } else ui.add(status, ui.row().apply {
            ui.equal(this, progressMetric(R.string.r4_generation, generation?.toString() ?: "—"))
            ui.equal(this, progressMetric(R.string.r2_checked_candidates, summary.candidatesChecked.toString()), 6)
            ui.equal(this, progressMetric(R.string.r4_probes, summary.probesUsed.toString()), 6)
        }, 6)
        if (!workspaceTop) ui.add(status, ui.row().apply {
            ui.equal(this, progressMetric(R.string.r4_reserve, report.reservedProbes.toString()))
        }, 6)
        val trend = summary.trend
        if (!workspaceTop && ui.showOptionalDetails && trend.size >= 2) {
            var highest = 0.0
            val points = trend.map { highest = maxOf(highest, it); (highest / 100.0).toFloat() }
            ui.add(status, ui.panel(padding = 10).apply {
                ui.add(this, ui.label(getText(R.string.r4_stability_trend), 14, bold = true))
                addView(R2TrendView(this@LabResearchActivity, points, target?.div(100.0)?.toFloat()),
                    LinearLayout.LayoutParams(-1, dp(85)))
            }, 6)
        }
        // A stopped checkpoint still exposes Resume and Reset; on a wide
        // leaderboard the controls sit beside the compact status header.
        val controls = if (workspaceTop && windowLayout.contentDp >= 816) ui.column().also { actions ->
            status.removeView(header)
            ui.add(status, ui.row().apply {
                ui.equal(this, header)
                ui.equal(this, actions, 6)
            }, 4)
        } else status
        if (value.running) {
            controls.pair { left, right ->
                left.button(R.string.test_stop) { TestService.stop() }.isEnabled = !value.stopping && !value.resetting
                right.button(R.string.r5_research_reset) { confirmReset(report) }
                    .isEnabled = !value.stopping && !value.resetting && TestService.research.value.report?.id == report.id
            }
        } else {
            if (value.canResumeLaboratory(improve)) {
                controls.pair { left, right ->
                    left.button(R.string.r2_resume) { resumeResearch(report) }.isEnabled = !preparing
                    right.button(R.string.r5_research_reset) { confirmReset(report) }.isEnabled = !preparing
                }
            } else {
                controls.button(R.string.r5_research_reset) { confirmReset(report) }.isEnabled = !value.resetting
            }
            val fault = report.lastTransportIssue?.takeIf { report.outcome == ResearchOutcome.INFRASTRUCTURE }
            if (fault != null) {
                val stage = resources.getStringArray(R.array.r7_research_stages)[fault.stage.ordinal]
                ui.add(status, ui.panel(padding = 10, danger = true).apply {
                    ui.add(this, ui.label(getString(R.string.r7_research_fault, stage, fault.invalid, fault.completed, fault.planned), 14, bold = true))
                    val explanation = workerReason(fault.reason)
                    ui.add(this, ui.label(explanation, 12), 4)
                    button(R.string.r7_diagnostic_details, gap = 4) {
                        startActivity(Intent(this@LabResearchActivity, DiagnosticSessionsActivity::class.java))
                    }
                }, 6)
            } else if (!report.issue.isNullOrBlank()) status.label(report.issue)
        }
        renderRanking(report, leaders)
        renderResultsPane()
    }

    private fun renderResultsPane() {
        val report = rankingReport
        val resolution = resultsState(resultsRunning, report != null,
            report?.outcome == ResearchOutcome.INFRASTRUCTURE || report?.outcome == ResearchOutcome.NETWORK_CHANGED,
            resultsItems.isNotEmpty())
        resultsPane.render(resultsItems, resultsExpert, resultsFocusKey, resolution, splitResults, compactResults,
            resultsExpert && resultsShowTable)
        resultsFullTable.isVisible = resultsExpert && resultsItems.isNotEmpty()
        resultsFullTable.isSelected = resultsShowTable
        resultsFullTable.setText(if (resultsShowTable) R.string.r11_results_hide_table else R.string.r11_results_full_table)
        rankingLegacy.isVisible = resultsExpert && resultsShowTable && resultsItems.isNotEmpty()
    }

    private fun openRankedRecheck(command: String) {
        startActivity(Intent(this, TestActivity::class.java).putExtra(TestActivity.EXTRA_COMMAND_DRAFT, command))
    }

    private fun updateLiveProgress(live: ResearchLiveProgress?) {
        liveProgressLabel?.apply {
            isVisible = live != null
            text = live?.let { getString(R.string.r10_live_progress, it.measuring, it.preparing, it.closing,
                it.activeCompleted, it.activePlanned, it.observedSinceStart) }.orEmpty()
        }
    }

    private fun refreshRankingFilters() {
        rankingFilterButtons.forEachIndexed { index, button ->
            ui.styleR3Button(button, primary = index == rankingFilter)
            button.isSelected = index == rankingFilter
        }
    }

    private fun refreshRankingProjection() {
        val report = rankingReport ?: return
        renderRanking(report, presentationCache.summary(report).leaders, forceProjection = true)
    }

    private fun showRankingActions() {
        val count = rankingRows.count { it.key in rankingSelected }
        androidx.appcompat.widget.PopupMenu(this, rankingActions).apply {
            menu.add(0, 1, 0, getString(R.string.r10_table_compare_count, count)).isEnabled = count >= 2
            menu.add(0, 2, 1, R.string.r10_table_save_top).isEnabled =
                rankingRows.isNotEmpty() && (rankingSelected.isEmpty() || count > 0)
            menu.add(0, 3, 2, R.string.r10_table_export).isEnabled = rankingRows.isNotEmpty()
            menu.add(0, 4, 3, R.string.r2_history)
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> compareSelected()
                    2 -> saveSelectedTop()
                    3 -> exportVisibleTop()
                    4 -> showHistory()
                    else -> return@setOnMenuItemClickListener false
                }
                true
            }
            show()
        }
    }

    private fun compareSelected() {
        val rows = rankingRows.filter { it.key in rankingSelected }
        if (rows.size < 2) return
        val body = rows.joinToString("\n\n") { row ->
            "#${row.rank} · ${row.command}\n${row.details}\n${row.coverage}\n${row.trials}"
        }
        AlertDialog.Builder(this).setTitle(R.string.r10_table_compare)
            .setMessage(getString(R.string.r10_table_compare_warning) + "\n\n" + body)
            .setPositiveButton(android.R.string.ok, null).show()
    }

    private fun exportVisibleTop() {
        val report = rankingReport ?: return
        val rows = rankingRows
        if (rows.isEmpty()) return
        fun csv(value: Any?): String = "\"" + value.toString().replace("\"", "\"\"") + "\""
        val output = buildString {
            appendLine("run_id,rank,command,status,stability,network_rating,coverage,successful_trial_rate,p50_ms,p95_ms,optional_probes,unresolved_optional_probes")
            rows.forEach { row ->
                val x = row.sortValue
                val status = when {
                    row.confirmed -> "confirmed"
                    row.unresolvedOptionalProbes > 0 -> "preliminary_core"
                    else -> "preliminary"
                }
                appendLine(listOf(report.id, row.rank, row.command, status,
                    x.stability ?: "", x.rating ?: "", x.coverage, x.trials, x.p50 ?: "", x.p95 ?: "",
                    row.optionalProbes, row.unresolvedOptionalProbes).joinToString(",") { csv(it) })
            }
        }
        rankingExport = output
        exportTop.launch("NetEvolve-top-${report.id.take(8)}.csv")
    }

    private fun saveSelectedTop() {
        val report = rankingReport ?: return
        val rows = rankingRows.filter { rankingSelected.isEmpty() || it.key in rankingSelected }
        if (rows.isEmpty()) return
        AlertDialog.Builder(this).setTitle(R.string.r10_table_save_top)
            .setMessage(getString(R.string.r10_table_save_confirm, rows.size))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                lifecycleScope.launch {
                    val library = HistoryUtils(this@LabResearchActivity)
                    val operator = report.plan.operatorFolderName()
                    if (operator == null || !library.autoSaveByOperator) {
                        val folders = withContext(Dispatchers.IO) { library.readFolders() }
                        val names = listOf(getString(R.string.r10_table_root_folder)) + folders.map { it.name }
                        AlertDialog.Builder(this@LabResearchActivity).setTitle(R.string.r10_table_manual_save)
                            .setItems(names.toTypedArray()) { _, index ->
                                lifecycleScope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        try { library.saveResearchBatch(folders.getOrNull(index - 1)?.id, rows.map { it.command }) }
                                        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                                        catch (_: Exception) { null }
                                    }
                                    val message = if (result == null) getString(R.string.r10_table_save_failed)
                                        else getString(R.string.r10_table_batch_result, result, rows.map { it.command }.distinct().size)
                                    Toast.makeText(this@LabResearchActivity, message, Toast.LENGTH_LONG).show()
                                }
                            }.setNegativeButton(android.R.string.cancel, null).show()
                        return@launch
                    }
                    val result = withContext(Dispatchers.IO) {
                        var saved = 0
                        for (row in rows) {
                            try { if (library.saveResearchStrategy(operator, row.command) != null) saved++ }
                            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                            catch (_: Exception) { break }
                        }
                        saved
                    }
                    Toast.makeText(this@LabResearchActivity, getString(R.string.r10_table_save_result, result, rows.size), Toast.LENGTH_LONG).show()
                }
            }.show()
    }

    /** Preserve unchanged row views and expansion state; no fabricated placeholders. */
    private fun renderRanking(report: ResearchReport, leaders: List<ResearchMeasurement>, forceProjection: Boolean = false) {
        if (rankingReport?.samePresentationEvidence(report) == true && !forceProjection) return
        val newRun = rankingRunId != report.id
        if (!newRun && !rankingLive && !forceProjection) {
            rankingPending = report
            return
        }
        if (newRun) {
            rankingPanel.removeAllViews()
            rankingViews.clear()
            expandedRankingKeys.clear()
            rankingFilter = 0
            rankingSelected.clear()
            rankingPending = null
            rankingSort = RankingColumn.RANK
            rankingDescending = false
            rankingQuery = ""
            rankingReport = null
            rankingRunId = report.id
            resultsFocusKey = null
            val restored = pendingRankingState?.takeIf { it.getString("run") == report.id }
            pendingRankingState = null
            if (restored != null) {
                rankingFilter = restored.getInt("filter").coerceIn(0, 2)
                resultsFocusKey = restored.getString("results_focus")
                rankingSort = RankingColumn.entries.firstOrNull { it.name == restored.getString("sort") }
                    ?: RankingColumn.RANK
                if (rankingSort == RankingColumn.P50 && !workspacePresentation.showP50 ||
                    rankingSort == RankingColumn.P95 && !workspacePresentation.showP95) rankingSort = RankingColumn.RANK
                rankingDescending = restored.getBoolean("descending") && rankingSort != RankingColumn.RANK
                rankingQuery = restored.getString("query").orEmpty().take(512)
                rankingLive = restored.getBoolean("live", true)
                rankingSelected.addAll(restored.getStringArrayList("selected").orEmpty().take(10))
                expandedRankingKeys.addAll(restored.getStringArrayList("expanded").orEmpty().take(10))
                rankingViewport.post {
                    if (rankingRunId == report.id) {
                        rankingViewport.scrollTo(restored.getInt("horizontal").coerceAtLeast(0), 0)
                        findViewById<View>(R.id.lab_scroll).scrollTo(0, restored.getInt("vertical").coerceAtLeast(0))
                    }
                }
            } else rankingLive = true
            rankingLiveSwitch.isChecked = rankingLive
            rankingSearch.setText(rankingQuery)
            refreshRankingFilters()
        }
        rankingReport = report
        val projected = presentationCache.ranking(report, leaders)
        TestService.publishDisplayedRating(report, projected)
        val allRows = projected.mapNotNull { entry ->
            val candidate = entry.measurement
            val proven = entry.confirmed
            val assessment = entry.assessment
            val measuredRate = assessment.successfulTrialRate ?: return@mapNotNull null
            val eligibleResources = entry.eligibleResources
            val displayedRating = if (report.plan.contentSearchRevision != null) assessment.contentCalibration?.rating else assessment.networkRating
            RankedRow(candidate.presentationStrategyKey(), 0, proven, false,
                entry.localVerified, candidate.command,
                entry.displayStability?.let(::localizedResearchPercent) ?: "—",
                assessmentLabel(candidate, report),
                getString(R.string.r2_leader, assessment.successfulProbes, assessment.totalProbes, measuredRate),
                getString(R.string.r10_candidate_coverage, assessment.resourceCount, eligibleResources, candidate.profile.repeats),
                assessment.latencyP50Ms?.let { getString(R.string.r2_milliseconds, it) } ?: "—",
                assessment.latencyP95Ms?.let { getString(R.string.r2_milliseconds, it) } ?: "—",
                displayExistingRating(displayedRating),
                if (eligibleResources > 0) (assessment.resourceCount.toFloat() / eligibleResources).coerceIn(0f, 1f) else 0f,
                (measuredRate / 100).toFloat().coerceIn(0f, 1f), assessment.latencyP95LowConfidence,
                RankingSortValue(0, candidate.command, proven,
                    entry.displayStability,
                    displayedRating, if (eligibleResources > 0) assessment.resourceCount * 100.0 / eligibleResources else 0.0,
                    measuredRate, assessment.latencyP50Ms, assessment.latencyP95Ms),
                unresolvedOptionalProbes = assessment.unresolvedOptionalProbes, optionalProbes = assessment.optionalServiceProbes)
        }.mapIndexed { index, row -> row.copy(rank = index + 1, featured = index == 0,
            sortValue = row.sortValue.copy(rank = index + 1)) }
        val validKeys = allRows.map { it.key }.toSet()
        resultsItems = allRows.map {
            ResultsItem(it.key, it.rank, it.confirmed, it.localVerified, it.command, it.score,
                it.coverage, it.details, it.trials, rating = it.rating,
                ratingTitle = if (report.plan.contentSearchRevision != null)
                    R.string.r10_content_search_rating else R.string.r10_table_rating)
        }
        if (resultsFocusKey?.let { it in validKeys } != true) resultsFocusKey = null
        renderResultsPane()
        rankingSelected.retainAll(validKeys)
        expandedRankingKeys.retainAll(validKeys)
        val filtered = allRows.filter { (rankingFilter == 0 || it.confirmed == (rankingFilter == 1)) &&
            it.command.contains(rankingQuery, ignoreCase = true) }
        val rows = sortRankingRows(filtered, rankingSort, rankingDescending) { it.sortValue }
            .map { it.copy(selected = it.key in rankingSelected) }
        rankingRows = rows
        rankingFilters.isVisible = allRows.isNotEmpty()
        rankingTools.isVisible = allRows.isNotEmpty()
        rankingActions.isVisible = allRows.isNotEmpty()
        rankingEmpty.isVisible = allRows.isEmpty()
        rankingUpdate.text = getString(R.string.r10_table_updated, java.text.DateFormat.getTimeInstance().format(Date()))
        val wanted = rows.mapTo(mutableSetOf()) { it.key }
        (rankingViews.keys - wanted).forEach { key ->
            rankingViews.remove(key)?.let { rankingPanel.removeView(it.view) }
        }
        val desired = mutableListOf<View>()
        // Keep section labels separate from the ranked cards.
        fun heading(tag: String, title: Int): View =
            (rankingPanel.findViewWithTag<TextView>(tag) ?: ui.label(getText(title), 14, bold = true).apply {
                this.tag = tag
            })
        if (projected.none { it.confirmed }) desired.add(heading("rank-no-confirmed", R.string.r2_no_confirmed))
        if (rows.isNotEmpty()) desired.add(rankingTableHeader())
        else if (allRows.isNotEmpty()) desired.add(heading("rank-filter-empty", R.string.r10_table_empty_filter))
        rows.forEachIndexed { index, row ->
            if (!row.confirmed && (index == 0 || rows[index - 1].confirmed)) {
                desired.add(heading("rank-preliminary", R.string.r10_preliminary_candidates))
            }
            val old = rankingViews[row.key]
            val entry = if (old?.row == row) old else {
                val view = createRankedCard(report, row)
                old?.let { rankingPanel.removeView(it.view) }
                RankedView(row, view).also { rankingViews[row.key] = it }
            }
            desired.add(entry.view)
        }
        for (index in rankingPanel.childCount - 1 downTo 0) {
            if (rankingPanel.getChildAt(index) !in desired) rankingPanel.removeViewAt(index)
        }
        desired.forEachIndexed { index, view ->
            if (rankingPanel.getChildAt(index) !== view) {
                if (view.parent === rankingPanel) rankingPanel.removeView(view)
                rankingPanel.addView(view, index, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            }
        }
        rankingPanel.isVisible = true
        restoreAppearanceFocus()
    }

    // Shared column widths keep the header and all rows aligned. On narrow
    // screens the single horizontal viewport preserves readable type size.
    private val rankingWidths: List<Int> get() = windowLayout.rankingWidths(workspacePresentation)

    private fun LinearLayout.rankCell(index: Int, text: CharSequence, header: Boolean = false,
                                      tint: Int = R.color.lab_text, mono: Boolean = false): TextView =
        ui.label(text, if (header) 12 else 13, tint, bold = header || index in 3..4).apply {
            setPadding(dp(6), dp(6), dp(6), dp(6))
            gravity = if (index == 1 || index == 2 || index == 9) android.view.Gravity.START else android.view.Gravity.CENTER
            if (mono) typeface = android.graphics.Typeface.MONOSPACE
            if (index == 1) {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            this@rankCell.addView(this, LinearLayout.LayoutParams(dp(rankingWidths[index]), -2))
        }

    private fun rankingTableHeader(): View = ui.row().apply {
        tag = "rank-table-header"
        background = ui.surface()
        val titles = listOf("#", getString(R.string.r10_table_command), getString(R.string.r10_table_status),
            getString(R.string.r10_rank_stability), getString(if (rankingReport?.plan?.contentSearchRevision != null)
                R.string.r10_content_search_rating else R.string.r10_table_rating),
            getString(R.string.r10_table_coverage), getString(R.string.r10_table_trials),
            "P50", "P95", getString(R.string.r10_table_evidence), "⋯")
        val columns = mapOf(0 to RankingColumn.RANK, 1 to RankingColumn.COMMAND,
            3 to RankingColumn.STABILITY, 4 to RankingColumn.RATING, 5 to RankingColumn.COVERAGE,
            6 to RankingColumn.TRIALS, 7 to RankingColumn.P50, 8 to RankingColumn.P95)
        titles.forEachIndexed { index, text ->
            if (!workspacePresentation.columnVisible(index)) return@forEachIndexed
            val column = columns[index]
            val active = column == rankingSort
            val cell = rankCell(index, text + if (active) if (rankingDescending) " ↓" else " ↑" else "",
                header = true, tint = if (active) R.color.lab_accent else R.color.lab_muted)
            if (column != null) cell.tag = "lab-sort-${column.name}"
            if (column != null) ui.clickable(cell) {
                rankingDescending = if (active) !rankingDescending else column in setOf(RankingColumn.STABILITY,
                    RankingColumn.RATING, RankingColumn.COVERAGE, RankingColumn.TRIALS)
                rankingSort = column
                refreshRankingProjection()
            }
        }
    }

    private fun createRankedCard(report: ResearchReport, row: RankedRow): View =
        ui.panel(padding = 0, emphasized = row.featured && row.confirmed).apply {
            tag = if (row.featured) "lab-ranked-leader" else "lab-ranked-row"
            val evidence = if (row.unresolvedOptionalProbes > 0)
                getString(R.string.r10_optional_unresolved_short, row.unresolvedOptionalProbes)
            else getText(when {
                !row.confirmed -> R.string.r10_preliminary_candidate
                row.localVerified -> R.string.r10_local_confirmed_candidate
                else -> R.string.r10_confirmed_candidate
            })
            if (!row.featured && row.rank % 2 == 0) background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(if (activeAppearance.cornerDp == 13) 8 else activeAppearance.cornerDp).toFloat()
                setColor(ui.panelColor(R.color.r10_workspace_row_alt))
                setStroke(dp(1), ui.color(R.color.lab_border))
            }
            val detail = ui.column().apply {
                setPadding(dp(10), 0, dp(10), dp(8))
                ui.add(this, ui.label(row.command, 14).apply {
                    typeface = android.graphics.Typeface.MONOSPACE
                    setTextIsSelectable(true)
                }, 4)
                ui.add(this, ui.label(row.details, 12, R.color.lab_muted), 4)
                if (row.score == "—" && !row.confirmed) ui.add(this,
                    ui.label(getText(R.string.r10_table_single_repeat), 12, R.color.lab_muted), 4)
                pair { left, right ->
                    left.button(R.string.r2_copy) { copy(row.command) }
                    right.button(R.string.r2_save_strategy) { saveRankedStrategy(report, row.command) }
                }
                pair { left, right ->
                    left.button(R.string.r10_candidate_recheck) { openRankedRecheck(row.command) }
                    right.button(R.string.r10_baseline_use) { useAsBaseline(row.command) }
                }
                isVisible = row.key in expandedRankingKeys
            }
            val head = ui.row()
            val select = head.rankCell(0, if (row.selected) "✓ ${row.rank}" else row.rank.toString(),
                tint = if (row.selected || row.featured) R.color.lab_accent else R.color.lab_text)
            select.isSelected = row.selected
            select.tag = "lab-select-${row.rank}"
            select.contentDescription = getString(R.string.r10_table_select, row.rank)
            ui.clickable(select) {
                if (!rankingSelected.add(row.key)) rankingSelected.remove(row.key)
                select.isSelected = row.key in rankingSelected
                select.text = if (select.isSelected) "✓ ${row.rank}" else row.rank.toString()
            }
            head.rankCell(1, row.command, mono = true)
            head.rankCell(2, getText(if (row.confirmed) R.string.r10_table_confirmed else R.string.r10_table_preliminary),
                tint = if (row.confirmed) R.color.lab_success else R.color.r2_diag_warning).apply {
                background = ui.surface(emphasized = row.confirmed)
            }
            head.rankCell(3, row.score)
            head.rankCell(4, row.rating, tint = R.color.lab_accent).apply {
                background = ui.surface(emphasized = rankingSort == RankingColumn.RATING)
            }
            fun meter(index: Int, text: String, fraction: Float) {
                val cell = ui.column().apply {
                    setPadding(dp(6), dp(5), dp(6), dp(5))
                    ui.add(this, ui.label(text, 12))
                    ui.add(this, LinearProgressIndicator(this@LabResearchActivity).apply {
                        max = 100
                        progress = (fraction * 100).toInt()
                        contentDescription = text
                    }, 3)
                }
                head.addView(cell, LinearLayout.LayoutParams(dp(rankingWidths[index]), -2))
            }
            meter(5, row.coverage, row.coverageFraction)
            meter(6, row.trials, row.probeFraction)
            if (workspacePresentation.showP50) head.rankCell(7, row.latency)
            if (workspacePresentation.showP95) head.rankCell(8, row.p95 + if (row.lowTailConfidence) "*" else "")
            head.rankCell(9, evidence, tint = R.color.lab_muted)
            val disclosure = head.rankCell(10, if (detail.isVisible) "−" else "+", tint = R.color.lab_accent)
            fun toggle() {
                val open = !detail.isVisible
                if (open) expandedRankingKeys.add(row.key) else expandedRankingKeys.remove(row.key)
                detail.isVisible = open
                disclosure.text = if (open) "−" else "+"
            }
            head.tag = "lab-rank-toggle"
            ui.clickable(head, ::toggle)
            ui.add(this, head)
            addView(detail, LinearLayout.LayoutParams(dp(windowLayout.detailDp), -2).apply { topMargin = dp(3) })
        }

    private val pendingStrategySaves = mutableSetOf<Pair<String, String>>()

    private fun saveRankedStrategy(report: ResearchReport, command: String) {
        val key = report.id to command
        if (!pendingStrategySaves.add(key)) return
        val operator = report.plan.operatorFolderName()
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    HistoryUtils(this@LabResearchActivity).saveResearchStrategy(operator, command)
                }
                if (result == null) {
                    startActivity(StrategyLibraryActivity.saveIntent(this@LabResearchActivity, command))
                } else {
                    val message = if (result.alreadySaved) R.string.r10_folder_already_saved else R.string.r10_folder_saved
                    Toast.makeText(this@LabResearchActivity, getString(message, result.folderName), Toast.LENGTH_SHORT).show()
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                android.util.Log.w("LabResearch", "Strategy save failed", failure)
                Toast.makeText(this@LabResearchActivity, R.string.r10_folder_save_failed, Toast.LENGTH_LONG).show()
            } finally {
                pendingStrategySaves.remove(key)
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

    private fun resumeResearch(report: ResearchReport) {
        if (preparing || TestService.isRunning ||
            lastRenderedStatus?.takeIf { it.report?.id == report.id }?.canResumeLaboratory(improve) != true) return
        val before = TestService.research.value
        if (!before.canResumeSavedLaboratory(report)) return
        preparing = true
        // Refresh controls immediately; the guard also prevents concurrent start/reset taps.
        lastRenderedStatus?.let { current ->
            lastRenderedStatus = null
            renderStatus(current)
        }
        lifecycleScope.launch {
            try {
                val saved = readHistory(currentOnly = true)?.firstOrNull()?.afterProcessRestart()
                // Resume the current durable checkpoint, not a stale UI object or an older archive.
                if (TestService.research.value !== before || TestService.isRunning) {
                    Toast.makeText(this@LabResearchActivity, R.string.r10_research_start_busy, Toast.LENGTH_SHORT).show()
                    return@launch
                }
                if (saved?.id != report.id || !before.canResumeSavedLaboratory(saved)) {
                    Toast.makeText(this@LabResearchActivity, R.string.r2_resume_unavailable, Toast.LENGTH_LONG).show()
                    refreshCurrentCheckpoint()
                    return@launch
                }
                TestService.resumeResearch(this@LabResearchActivity, saved).message?.let {
                    Toast.makeText(this@LabResearchActivity, it, Toast.LENGTH_LONG).show()
                }
            } finally {
                preparing = false
                renderDependencies()
                lastRenderedStatus?.let { current ->
                    lastRenderedStatus = null
                    renderStatus(current)
                }
            }
        }
    }

    private fun confirmReset(report: ResearchReport) {
        if (preparing) return
        val wasRunning = TestService.research.value.running
        AlertDialog.Builder(this).setTitle(R.string.r5_research_reset)
            .setMessage(R.string.r5_research_reset_confirm)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.r5_research_reset) { _, _ ->
                lifecycleScope.launch {
                    // The dialog may outlive its report or a new resume action.
                    val current = TestService.research.value
                    if (preparing || lastRenderedStatus?.report?.id != report.id ||
                        (!wasRunning && current.running) || !current.canResetLaboratory(report)) {
                        Toast.makeText(this@LabResearchActivity, R.string.r5_research_reset_failed, Toast.LENGTH_LONG).show()
                        return@launch
                    }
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
            .setNeutralButton(R.string.r2_profile_reset) { _, _ -> expert = null; objective = 0; updateObjectiveLabel() }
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
                objective = 4
                updateObjectiveLabel()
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
                displayExistingRating(result.networkRating)))
            result.contentCalibration?.let { content ->
                appendLine()
                append(getString(R.string.r10_content_search_result, content.pagePasses, content.repeats,
                    content.imagePasses, content.repeats, displayExistingRating(content.rating)))
            }
            result.searchSignal?.let { signal ->
                appendLine()
                append(getString(R.string.r10_search_signal_result, signal.responseProbes, signal.totalProbes,
                    signal.sampleProbes, localizedResearchPercent(signal.rating)))
            }
            result.latencyP95Ms?.let {
                append(" · ")
                append(getString(R.string.r5_latency_p95, it))
            }
            if (measurement.scoringVersion == ADAPTIVE_SCORING_VERSION) {
                appendLine()
                val mandatory = report.plan.resources.count { !it.category.isOptionalResearchCategory() }
                append(getString(R.string.r10_scoring_v5_evidence, result.resourceCount, mandatory, measurement.profile.repeats))
            }
            if (result.unresolvedOptionalProbes > 0) {
                appendLine()
                append(getString(R.string.r10_optional_unresolved_detail,
                    result.unresolvedOptionalProbes, result.optionalServiceProbes))
            }
            if (result.latencyP95LowConfidence) {
                appendLine()
                append(getString(R.string.r5_p95_sample, result.successfulProbes))
            }
        }
    }

    private fun copy(text: String) {
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("NetEvolve", text))
    }

    /** The external label is the switch's only text. Explicitly disable the
     * internal thumb label layout, including on older vendor Android builds
     * where null transformed ON/OFF text can crash SwitchCompat.makeLayout. */
    private fun laboratorySwitch() = MaterialSwitch(this).apply {
        setShowText(false)
        textOn = ""
        textOff = ""
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun compactValue(label: Int, value: String, decimal: Boolean = false) =
        EditText(this).apply {
            contentDescription = getString(label)
            inputType = InputType.TYPE_CLASS_NUMBER or (if (decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0)
            setSingleLine()
            minimumHeight = dp(48)
            setText(value)
        }

    private fun updateSmartMetrics() {
        goalSwitch.isEnabled = !contentSearch
        goalField.isEnabled = !contentSearch && goalSwitch.isChecked
        durationField.isEnabled = durationSwitch.isChecked
    }

    private fun LinearLayout.pair(content: (LinearLayout, LinearLayout) -> Unit) {
        val row = LinearLayout(this@LabResearchActivity).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val left = column()
        val right = column()
        if (compactControls) {
            row.orientation = LinearLayout.VERTICAL
            row.addView(left, LinearLayout.LayoutParams(-1, -2))
            row.addView(right, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        } else {
            row.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(right, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        }
        addView(row, LinearLayout.LayoutParams(-1, -2))
        content(left, right)
    }

    private fun LinearLayout.button(resource: Int, gap: Int = 0, click: () -> Unit): MaterialButton =
        MaterialButton(this@LabResearchActivity).apply {
            setText(resource)
            isAllCaps = false
            ui.styleR3Button(this, primary = resource == R.string.r3_start_create ||
                resource == R.string.r3_start_improve || resource == R.string.r2_resume)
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
