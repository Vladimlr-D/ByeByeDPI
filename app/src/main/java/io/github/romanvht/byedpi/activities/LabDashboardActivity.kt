package io.github.romanvht.byedpi.activities

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.core.view.doOnPreDraw
import io.github.romanvht.byedpi.diagnostics.DashboardTiming
import io.github.romanvht.byedpi.diagnostics.DashboardTimingKind
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.navigationrail.NavigationRailView
import io.github.romanvht.byedpi.ui.WorkspaceNavigationPolicy
import io.github.romanvht.byedpi.ui.NativeAppearance
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import io.github.romanvht.byedpi.BuildConfig
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.diagnostics.FullDiagnostics
import io.github.romanvht.byedpi.diagnostics.EntryMilestone
import io.github.romanvht.byedpi.diagnostics.ReliabilityRuntime
import io.github.romanvht.byedpi.diagnostics.RecoveryMode
import io.github.romanvht.byedpi.diagnostics.ResearchEntry
import io.github.romanvht.byedpi.data.AppStatus
import io.github.romanvht.byedpi.data.Command
import io.github.romanvht.byedpi.data.Mode
import io.github.romanvht.byedpi.data.TestState
import io.github.romanvht.byedpi.lab.ResearchControlMode
import io.github.romanvht.byedpi.lab.SEARCH_SIGNAL_VERSION
import io.github.romanvht.byedpi.lab.ResearchOutcome
import io.github.romanvht.byedpi.lab.ConnectionMonitorStore
import io.github.romanvht.byedpi.lab.MonitorCycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import io.github.romanvht.byedpi.lab.assessment
import io.github.romanvht.byedpi.lab.localizedResearchPercent
import io.github.romanvht.byedpi.lab.canResume
import io.github.romanvht.byedpi.lab.ResearchProfile
import io.github.romanvht.byedpi.lab.ResearchPhase
import io.github.romanvht.byedpi.lab.ResearchStatus
import io.github.romanvht.byedpi.lab.displayElapsedMs
import io.github.romanvht.byedpi.ui.ResearchElapsedViews
import io.github.romanvht.byedpi.lab.ResearchReport
import io.github.romanvht.byedpi.lab.ResearchDashboardEvidence
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import io.github.romanvht.byedpi.lab.ResearchLiveProgress
import io.github.romanvht.byedpi.lab.samePresentationEvidence
import io.github.romanvht.byedpi.ui.LaboratoryWindowLayout
import io.github.romanvht.byedpi.ui.AppearancePreset
import io.github.romanvht.byedpi.ui.ResearchExpertViews
import io.github.romanvht.byedpi.services.NativeEngine
import io.github.romanvht.byedpi.services.ServiceManager
import io.github.romanvht.byedpi.services.ServiceManager.ConnectionPhase
import io.github.romanvht.byedpi.services.TestService
import io.github.romanvht.byedpi.services.appStatus
import io.github.romanvht.byedpi.services.appStatusState
import io.github.romanvht.byedpi.ui.R2MetricRing
import io.github.romanvht.byedpi.ui.R2PowerBackdrop
import io.github.romanvht.byedpi.ui.R2TrendView
import io.github.romanvht.byedpi.ui.R2Ui
import io.github.romanvht.byedpi.ui.AdaptivePaneGroup
import io.github.romanvht.byedpi.ui.renderOperationProgress
import io.github.romanvht.byedpi.utility.HistoryUtils
import io.github.romanvht.byedpi.utility.DiagnosticExport
import java.io.OutputStream
import io.github.romanvht.byedpi.utility.ClipboardUtils
import io.github.romanvht.byedpi.utility.getCmdArgs
import io.github.romanvht.byedpi.utility.getCmdEnable
import io.github.romanvht.byedpi.utility.getPreferences
import io.github.romanvht.byedpi.utility.getSelectedApps
import io.github.romanvht.byedpi.utility.mode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LabDashboardActivity : BaseActivity() {
    private val ui by lazy { R2Ui(this) }
    private lateinit var content: LinearLayout
    private lateinit var scroll: NestedScrollView
    private lateinit var navigation: BottomNavigationView
    private var sideNavigation: NavigationRailView? = null
    private lateinit var toolbar: MaterialToolbar
    private var currentSection: Int = R.id.lab_home
    private val expandedFolders = mutableSetOf<String>()
    private var connection: TextView? = null
    private var powerLabel: TextView? = null
    private var powerButton: View? = null
    private var powerBackdrop: R2PowerBackdrop? = null
    private var connectionProgress: LinearProgressIndicator? = null
    private var transport: TextView? = null
    private var repeatabilityMetric: R2MetricRing? = null
    private var monitoringLine: TextView? = null
    private var monitorCycle: MonitorCycle? = null
    private var responseMetric: R2MetricRing? = null
    private var responseColumn: View? = null
    private var latencyMetric: R2MetricRing? = null
    private var latencyColumn: View? = null
    private var researchPanel: LinearLayout? = null
    private var inlineRankingPanel: LinearLayout? = null
    private var inlineRankingReport: ResearchReport? = null
    private var retainedLeaderboard: LinearLayout? = null
    private var inlineRankingPendingLabel: TextView? = null
    private var navigationSerial = 0L
    private enum class ProjectionState { READY, LOADING, FAILED }
    private var inlineRankingState: ProjectionState? = null
    private var lastDashboardProjectionState: ProjectionState? = null
    private var dashboardEvidence: ResearchDashboardEvidence? = null
    private var failedProjection: ResearchReport? = null
    private var projectionJob: Job? = null
    private var lastDashboardResearch: ResearchStatus? = null
    private var dashboardLiveLabel: TextView? = null
    private val elapsedViews = ResearchElapsedViews()
    private val expertViews = ResearchExpertViews()
    private val networkManager by lazy { getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager }

    private val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) ServiceManager.start(this, Mode.VPN)
        else Toast.makeText(this, R.string.vpn_permission_denied, Toast.LENGTH_SHORT).show()
    }

    private val diagnosticExport = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { file ->
        if (file != null) saveReport(file) { it.write(diagnosticSummary().toByteArray(Charsets.UTF_8)) }
    }

    private val logsExport = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { file ->
        if (file != null) saveReport(file) { it.write(DiagnosticExport.journal().toByteArray(Charsets.UTF_8)) }
    }

    private val fullExport = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { file ->
        if (file != null) saveReport(file) { output -> FullDiagnostics.write(this, output) }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = refreshNetwork()
        override fun onLost(network: Network) = refreshNetwork()
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = refreshNetwork()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lab)
        expandedFolders.addAll(savedInstanceState?.getStringArrayList("expandedFolders").orEmpty())
        content = findViewById(R.id.lab_content)
        scroll = findViewById(R.id.lab_scroll)
        toolbar = findViewById(R.id.toolbar)
        navigation = findViewById(R.id.lab_navigation)
        navigation.isItemActiveIndicatorEnabled = false
        toolbar.menu.add(0, android.R.id.button1, 0, R.string.title_settings).apply {
            setIcon(R.drawable.baseline_settings_24)
            setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        }
        toolbar.menu.add(0, android.R.id.button2, 0, R.string.theme_settings).apply {
            setIcon(R.drawable.ic_palette)
            setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        }
        toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == android.R.id.button2) showThemeChooser() else openSettings()
            true
        }
        navigation.setOnItemSelectedListener { item ->
            if (item.itemId != currentSection) {
                selectSection(item.itemId)
                scroll.scrollTo(0, 0)
            }
            true
        }
        val section = savedInstanceState?.getInt("section", R.id.lab_home) ?: R.id.lab_home
        navigation.menu.findItem(section)?.isChecked = true
        selectSection(section)
        installAdaptiveNavigation()
        val restoredScroll = savedInstanceState?.getInt("section_scroll", 0) ?: 0
        scroll.post { if (currentSection == section) scroll.scrollTo(0, restoredScroll.coerceAtLeast(0)) }

        val launchedFromIcon = intent?.let {
            it.action == Intent.ACTION_MAIN && (it.hasCategory(Intent.CATEGORY_LAUNCHER) || it.hasCategory(Intent.CATEGORY_LEANBACK_LAUNCHER))
        } == true
        if (savedInstanceState == null && launchedFromIcon && getPreferences().getBoolean("auto_connect", false) && !RecoveryMode.enabled(this) &&
            NativeEngine.running(this) == null && appStatus.first == AppStatus.Halted && !TestService.isRunning) {
            toggleConnection()
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { elapsedViews.tick(TestService.research) }
                launch {
                    TestService.state.collect { snapshot ->
                        renderMetrics(snapshot)
                        if (!snapshot.isLoaded && !snapshot.isRunning) TestService.loadResults(this@LabDashboardActivity)
                    }
                }
                launch {
                    TestService.restoreResearch(this@LabDashboardActivity)
                    TestService.research.collect { research ->
                        renderMetrics(TestService.state.value, research)
                    }
                }
                launch { appStatusState.collect { renderConnection(); renderMetrics(TestService.state.value) } }
                launch { ServiceManager.connectionPhase.collect { renderConnection() } }
                launch {
                    val monitor = ConnectionMonitorStore(this@LabDashboardActivity)
                    while (isActive) {
                        val cycle = withContext(Dispatchers.IO) {
                            val pid = NativeEngine.running(this@LabDashboardActivity)?.second
                            val active = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) networkManager.activeNetwork?.networkHandle else null
                            val settings = monitor.settings()
                            val catalogs = settings.targetListIds?.sorted()
                            if (!settings.enabled) null else monitor.history().firstOrNull {
                                it.workerPid == pid && it.networkHandle == active &&
                                    it.catalogIds == catalogs && it.capturedAt >= settings.refreshAt
                            }
                        }
                        if (cycle != monitorCycle || cycle != null && System.currentTimeMillis() - cycle.capturedAt >= 600_000L) {
                            monitorCycle = cycle
                            renderMetrics(TestService.state.value)
                        }
                        delay(5_000L)
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        networkManager.registerNetworkCallback(
            NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
            networkCallback,
        )
        ServiceManager.refresh(this)
    }

    override fun onResume() {
        super.onResume()
        if (currentSection == R.id.lab_home) refreshHome()
    }

    override fun onStop() {
        networkManager.unregisterNetworkCallback(networkCallback)
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("section", currentSection)
        outState.putInt("section_scroll", scroll.scrollY)
        outState.putStringArrayList("expandedFolders", ArrayList(expandedFolders))
        super.onSaveInstanceState(outState)
    }

    private fun installAdaptiveNavigation() {
        val root = scroll.parent as? LinearLayout ?: return
        val dnsHost = findViewById<View>(R.id.r2_embedded_tab)
        val index = root.indexOfChild(scroll)
        val scrollParams = scroll.layoutParams
        val dnsParams = dnsHost.layoutParams
        root.removeView(scroll)
        root.removeView(dnsHost)
        val panes = ui.column().apply {
            addView(scroll, scrollParams)
            addView(dnsHost, dnsParams)
        }
        val rail = NavigationRailView(this).apply {
            tag = "lab-main-navigation-rail"
            inflateMenu(R.menu.menu_lab)
            itemIconTintList = navigation.itemIconTintList
            itemTextColor = navigation.itemTextColor
            isItemActiveIndicatorEnabled = true
            NativeAppearance.styleNavigation(this, activeAppearance)
            menu.findItem(currentSection)?.isChecked = true
            setOnItemSelectedListener { item ->
                if (item.itemId != currentSection) {
                    selectSection(item.itemId)
                    scroll.scrollTo(0, 0)
                }
                true
            }
        }
        sideNavigation = rail
        val workspace = ui.row()
        workspace.addView(rail, LinearLayout.LayoutParams(ui.dp(154), -1))
        workspace.addView(panes, LinearLayout.LayoutParams(0, -1, 1f))
        root.addView(workspace, index, LinearLayout.LayoutParams(-1, 0, 1f))
        fun reflow(widthDp: Int, heightDp: Int) {
            val useRail = WorkspaceNavigationPolicy.railDp(widthDp,
                resources.configuration.fontScale,
                activeAppearance.navigation, heightDp) > 0
            val changed = rail.isVisible != useRail
            if (changed) rail.isVisible = useRail
            if (navigation.isVisible == useRail) navigation.isVisible = !useRail
            if (changed) {
                // Invalidate geometry, not evidence. The detached table is
                // also invalidated when another tab owns the visible window.
                inlineRankingState = null
                if (inlineRankingPanel != null) renderMetrics(TestService.state.value)
            }
        }
        val config = resources.configuration
        reflow(config.screenWidthDp, config.screenHeightDp)
        root.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            val density = resources.displayMetrics.density
            if (density > 0f) reflow(((right - left) / density).toInt(), ((bottom - top) / density).toInt())
        }
    }

    private fun selectSection(section: Int) {
        val serial = ++navigationSerial
        val started = SystemClock.elapsedRealtime()
        currentSection = section
        navigation.menu.findItem(section)?.isChecked = true
        sideNavigation?.menu?.findItem(section)?.isChecked = true
        connection = null
        powerLabel = null
        powerButton = null
        powerBackdrop = null
        connectionProgress = null
        transport = null
        repeatabilityMetric = null
        monitoringLine = null
        responseMetric = null
        responseColumn = null
        latencyMetric = null
        latencyColumn = null
        researchPanel = null
        inlineRankingPanel = null
        lastDashboardResearch = null
        lastDashboardProjectionState = null
        dashboardLiveLabel = null
        elapsedViews.clear()
        expertViews.clear()
        content.removeAllViews()
        val dnsHost = findViewById<View>(R.id.r2_embedded_tab)
        val isDns = section == R.id.ne_dns_tab
        dnsHost.isVisible = isDns
        scroll.isVisible = !isDns
        toolbar.logo = when {
            isDns -> getDrawable(R.drawable.netevolve_dns_mark)
            section == R.id.lab_home -> getDrawable(R.drawable.netevolve_mark)
            else -> null
        }
        toolbar.navigationIcon = if (isDns) getDrawable(R.drawable.ic_r2_library_back) else null
        toolbar.navigationContentDescription = if (isDns) getText(R.string.r5_dns_back) else null
        toolbar.setNavigationOnClickListener {
            if (currentSection == R.id.ne_dns_tab) selectSection(R.id.lab_home)
        }
        toolbar.menu.findItem(android.R.id.button1)?.isVisible = !isDns
        toolbar.menu.findItem(android.R.id.button2)?.isVisible = isDns
        toolbar.menu.setGroupVisible(R.id.dns_workspace_actions, isDns)
        toolbar.setTitle(when (section) {
            R.id.ne_dns_tab -> R.string.lab_dns
            R.id.ne_allowlist_tab -> R.string.ne_allowlist
            R.id.lab_tools -> R.string.lab_tools
            R.id.lab_data -> R.string.ne_tools
            else -> R.string.app_name
        })
        when (section) {
            R.id.ne_dns_tab -> showDns()
            R.id.ne_allowlist_tab -> AllowlistPanel.bind(this, content)
            R.id.lab_tools -> showLab()
            R.id.lab_data -> showTools()
            else -> showHome()
        }
        renderConnection()
        renderMetrics(TestService.state.value)
        if (section == R.id.lab_tools) {
            DashboardTiming.record(DashboardTimingKind.SECTION_BIND, started)
            window.decorView.doOnPreDraw {
                if (navigationSerial == serial && currentSection == section && !isDestroyed)
                    DashboardTiming.record(DashboardTimingKind.SECTION_PRE_DRAW, started)
            }
        }
    }

    private fun showDns() {
        if (supportFragmentManager.findFragmentByTag(DNS_FRAGMENT) == null) {
            supportFragmentManager.beginTransaction()
                .add(R.id.r2_embedded_tab, DnsBenchmarkFragment(), DNS_FRAGMENT)
                .commitNow()
        }
    }

    private fun showHome() {
        val hero = ui.column()
        val folders = ui.column()
        val options = activeAppearance.workspace(resources.configuration.screenWidthDp)
        val network = ui.row()
        transport = chip(network, R.drawable.ic_network, "")
        connection = chip(network, R.drawable.ic_vpn_key, "").apply {
            maxLines = 2
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        ui.add(hero, network)
        ui.add(hero, powerControl(), 2)
        connectionProgress = LinearProgressIndicator(this).also { indicator ->
            indicator.isVisible = false
            ui.add(hero, indicator, 2)
        }

        val prefs = getPreferences()
        val history = HistoryUtils(this)
        val commands = history.getHistory()
        val current = if (prefs.getCmdEnable()) prefs.getCmdArgs() else null
        val selected = history.selectedCommand()
        val currentName = selected?.name?.takeIf(String::isNotBlank)
        ui.add(hero, ui.actionRow(
            R.drawable.ic_terminal,
            currentName ?: getText(R.string.r2_current_strategy),
            current ?: getText(R.string.ui_editor),
        ) { openSettings(fragment = "strategies") }, 3)

        val rings = ui.row()
        val analytics = { startActivity(Intent(this, ConnectionAnalyticsActivity::class.java)); Unit }
        ui.equal(rings, metric(R.string.audit_repeatability_short) { repeatabilityMetric = it }.also { ui.clickable(it, analytics) })
        val response = metric(R.string.r2_availability, onRing = { responseMetric = it })
        responseColumn = response
        ui.clickable(response, analytics)
        ui.equal(rings, response, 4)
        latencyColumn = metric(R.string.r2_latency, R.color.r2_secondary) { latencyMetric = it }
        val latencyView = checkNotNull(latencyColumn)
        ui.clickable(latencyView, analytics)
        ui.equal(rings, latencyView, 4)
        if (options.showHomeMetrics) ui.add(hero, rings, 6)
        else {
            repeatabilityMetric = null
            responseMetric = null
            responseColumn = null
            latencyMetric = null
            latencyColumn = null
            ui.add(hero, ui.actionRow(R.drawable.ic_check, getText(R.string.nps_open_metrics)) { analytics() }, 6)
        }
        monitoringLine = ui.label("", 12, R.color.lab_muted).also { ui.add(hero, it, 4) }

        val filter = when (prefs.getString("applist_type", "disable")) {
            "whitelist" -> R.string.lab_apps_allow
            "blacklist" -> R.string.lab_apps_deny
            else -> R.string.lab_apps_disabled
        }
        ui.add(folders, ui.actionRow(
            R.drawable.r2_route,
            getText(R.string.r2_routing),
            getString(R.string.r2_routing_summary, getString(filter), prefs.getSelectedApps().size),
        ) { openSettings(fragment = "routing") })

        val folderHeader = ui.row()
        val heading = ui.label(getText(R.string.ne_folders), 16, bold = true)
        folderHeader.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        folderHeader.addView(iconButton(android.R.drawable.ic_menu_search, R.string.r2_search_folders) {
            startActivity(StrategyLibraryActivity.searchIntent(this))
        })
        folderHeader.addView(iconButton(android.R.drawable.ic_input_add, R.string.ne_add_folder) {
            startActivity(StrategyLibraryActivity.createFolderIntent(this))
        })
        folderHeader.addView(iconButton(R.drawable.ic_filter_list, R.string.r2_all_strategies) {
            startActivity(Intent(this, StrategyLibraryActivity::class.java))
        })
        ui.add(folders, folderHeader, 8)
        val savedFolders = history.readFolders()
        for (folder in savedFolders) {
            val strategyList = commands.filter { it.folderId == folder.id }
            val expanded = folder.id in expandedFolders
            val folderRow = ui.row()
            val title = if (folder.pinned) getString(R.string.r5_library_pinned_folder, folder.name) else folder.name
            folderRow.addView(ui.actionRow(
                R.drawable.ic_folder, title, folder.description?.takeIf(String::isNotBlank),
                "${strategyList.size} ${if (expanded) "▴" else "▾"}",
            ) {
                if (!expandedFolders.add(folder.id)) expandedFolders.remove(folder.id)
                refreshHome()
            }, LinearLayout.LayoutParams(0, -2, 1f))
            val menu = iconButton(android.R.drawable.ic_menu_more, R.string.r5_library_folder_actions) {}
            menu.setOnClickListener {
                PopupMenu(this, menu).apply {
                    val pin = if (folder.pinned) R.string.cmd_history_unpin else R.string.cmd_history_pin
                    this.menu.add(pin).setOnMenuItemClickListener {
                        history.toggleFolderPin(folder.id)
                        refreshHome()
                        true
                    }
                    this.menu.add(R.string.r5_library_open).setOnMenuItemClickListener {
                        startActivity(StrategyLibraryActivity.folderIntent(this@LabDashboardActivity, folder.id))
                        true
                    }
                }.show()
            }
            folderRow.addView(menu)
            ui.add(folders, folderRow, 4)
            if (expanded) {
                val nested = ui.column().apply { setPadding(ui.dp(14), 0, 0, 0) }
                if (strategyList.isEmpty()) ui.add(nested, ui.label(getText(R.string.r5_library_empty_folder), 13))
                for (command in strategyList) {
                    val name = command.name?.takeIf(String::isNotBlank) ?: command.text
                    val strategyRow = ui.row()
                    strategyRow.addView(ui.actionRow(R.drawable.ic_terminal, name, command.description,
                        if (selected?.id == command.id) getText(R.string.r5_library_selected) else "›",
                    ) { selectHomeStrategy(history, command) }, LinearLayout.LayoutParams(0, -2, 1f))
                    val actions = iconButton(android.R.drawable.ic_menu_more, R.string.r5_library_strategy_actions) {}
                    actions.setOnClickListener {
                        PopupMenu(this, actions).apply {
                            this.menu.add(R.string.cmd_history_copy).setOnMenuItemClickListener {
                                ClipboardUtils.copy(this@LabDashboardActivity, command.text)
                                true
                            }
                            this.menu.add(R.string.r5_library_open).setOnMenuItemClickListener {
                                startActivity(StrategyLibraryActivity.folderIntent(this@LabDashboardActivity, folder.id))
                                true
                            }
                        }.show()
                    }
                    strategyRow.addView(actions)
                    ui.add(nested, strategyRow, 3)
                }
                ui.add(folders, nested)
            }
        }
        if (savedFolders.isEmpty()) {
            ui.add(folders, ui.actionRow(R.drawable.ic_folder, getText(R.string.r2_all_strategies),
                getText(R.string.r2_folders_empty), commands.size.toString()
            ) { startActivity(Intent(this, StrategyLibraryActivity::class.java)) }, 3)
        }

        val first = if (options.libraryFirst) folders else hero
        val second = if (options.libraryFirst) hero else folders
        ui.add(content, AdaptivePaneGroup(this, first, second, startPercent = 50, horizontalGapDp = 16))
    }

    private fun refreshHome() {
        val offset = scroll.scrollY
        selectSection(R.id.lab_home)
        scroll.post { if (currentSection == R.id.lab_home) scroll.scrollTo(0, offset) }
    }

    private fun selectHomeStrategy(history: HistoryUtils, command: Command) {
        if (TestService.isRunning || appStatus.first != AppStatus.Halted || NativeEngine.running(this) != null) {
            Toast.makeText(this, R.string.r5_library_stop_to_select, Toast.LENGTH_LONG).show()
            return
        }
        history.select(command)
        refreshHome()
    }

    private fun chip(row: LinearLayout, glyph: Int, text: String): TextView {
        val chip = ui.row().apply {
            background = ui.surface()
            minimumHeight = ui.dp(32)
            setPadding(ui.dp(7), 0, ui.dp(7), 0)
        }
        chip.addView(ui.icon(glyph), LinearLayout.LayoutParams(ui.dp(15), ui.dp(15)).apply {
            marginEnd = ui.dp(5)
        })
        val label = ui.label(text, 12, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        chip.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
        ui.equal(row, chip, if (row.childCount == 0) 0 else 6)
        return label
    }

    private fun powerControl(): View {
        val frame = FrameLayout(this)
        val backdrop = R2PowerBackdrop(this)
        frame.addView(backdrop, FrameLayout.LayoutParams(-1, ui.dp(180)))
        powerBackdrop = backdrop
        val button = object : LinearLayout(this) {
            override fun getAccessibilityClassName(): CharSequence = android.widget.Button::class.java.name
        }.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            val oval = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
            foreground = RippleDrawable(ColorStateList.valueOf(0x55FFFFFF), null, oval)
            setOnClickListener { toggleConnection() }
        }
        powerButton = button
        button.addView(ui.icon(R.drawable.ic_power, R.color.r2_power_text),
            LinearLayout.LayoutParams(ui.dp(45), ui.dp(45)))
        powerLabel = ui.label(getText(R.string.r2_start), 15, R.color.r2_power_text, true).apply {
            gravity = Gravity.CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        ui.add(button, checkNotNull(powerLabel), 5)
        frame.addView(button, FrameLayout.LayoutParams(ui.dp(142), ui.dp(142), Gravity.CENTER))
        return frame
    }

    private fun metric(
        title: Int,
        tint: Int = R.color.lab_accent,
        onRing: ((R2MetricRing) -> Unit)? = null,
    ): View = ui.column().apply {
        gravity = Gravity.CENTER_HORIZONTAL
        val ring = R2MetricRing(this@LabDashboardActivity).apply {
            accent = ui.color(tint)
            setMeasurement(getString(R.string.r2_metric_empty))
        }
        addView(ring, LinearLayout.LayoutParams(ui.dp(78), ui.dp(78)))
        ui.add(this, ui.label(getText(title), 12, R.color.lab_muted).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            minLines = 2
        })
        contentDescription = getString(R.string.r2_metric_unavailable, getString(title))
        onRing?.invoke(ring)
    }

    private fun showLab() {
        val actions = ui.row()
        ui.equal(actions, ui.tile(R.drawable.ne_flask, getText(R.string.r10_unified_research), true) {
            openResearch(TestService.research.value.report?.takeIf { !it.isManual }?.plan?.improve ?: false, top = false)
        })
        ui.equal(actions, ui.tile(R.drawable.ic_check, getText(R.string.r3_manual_title)) {
            startActivity(Intent(this, TestActivity::class.java))
        }, 6)
        ui.equal(actions, ui.tile(R.drawable.ic_folder, getText(R.string.domain_lists)) { openCatalog() }, 6)
        ui.add(content, actions)
        val options = activeAppearance.workspace(resources.configuration.screenWidthDp)
        val status = ui.column()
        researchPanel = status
        val leaderboard = if (options.showLeaderboard)
            retainedLeaderboard ?: ui.column().apply { tag = "lab-dashboard-leaderboard" }
                .also { retainedLeaderboard = it }
        else null
        inlineRankingPanel = leaderboard
        if (options.leaderboardFirst && leaderboard != null) ui.add(content, leaderboard, 8)
        ui.add(content, status, 8)
        if (!options.leaderboardFirst && leaderboard != null) ui.add(content, leaderboard, 8)
    }

    private fun openCatalog() {
        startActivity(Intent(this, TestSettingsActivity::class.java).putExtra("open_fragment", "domain_lists"))
    }

    private fun openResearch(improve: Boolean, entry: ResearchEntry = if (improve) ResearchEntry.IMPROVE else ResearchEntry.CREATE,
                             top: Boolean? = null) {
        val operation = java.util.UUID.randomUUID().toString()
        ReliabilityRuntime.mark(operation, entry, EntryMilestone.REQUESTED)
        startActivity(Intent(this, LabResearchActivity::class.java).putExtra("improve", improve)
            .putExtra(LabResearchActivity.ENTRY_ID, operation).putExtra(LabResearchActivity.ENTRY_ROUTE, entry.name)
            .apply { if (top != null) putExtra(LabResearchActivity.EXTRA_TOP, top) })
    }

    private fun showTools() {
        val backup = ui.actionRow(R.drawable.r2_database, getText(R.string.lab_backup_title),
            getText(R.string.r2_backup_explanation), trailing = "") {
            val choices = listOf(R.string.r2_import to "import", R.string.r2_export to "export", R.string.r2_reset to "reset")
            AlertDialog.Builder(this).setTitle(R.string.lab_backup_title)
                .setItems(choices.map { getText(it.first) }.toTypedArray()) { _, index ->
                    openSettings(backup = choices[index].second)
                }.setNegativeButton(android.R.string.cancel, null).show()
        }
        val library = ui.actionRow(R.drawable.r2_database, getText(R.string.r3_data_title),
            getText(R.string.r3_data_total), trailing = "") {
            startActivity(Intent(this, DataManagerActivity::class.java))
        }
        val benchmark = ui.actionRow(R.drawable.ne_flask, getText(R.string.r6_benchmark),
            getText(R.string.r6_entry_subtitle), trailing = "") {
            startActivity(Intent(this, AppBenchmarkActivity::class.java))
        }
        val memory = ui.actionRow(R.drawable.r2_database, getText(R.string.r5_memory),
            getText(R.string.r5_memory_protected), trailing = "") {
            startActivity(Intent(this, AdaptiveMemoryActivity::class.java))
        }
        val latency = ui.actionRow(R.drawable.ic_speed, getText(R.string.ne_latency),
            getText(R.string.r2_latency_subtitle), trailing = "") {
            startActivity(Intent(this, NetworkDiagnosticsActivity::class.java))
        }
        val connection = ui.actionRow(R.drawable.ic_computer, getText(R.string.lab_vpn),
            getText(R.string.r2_connection_subtitle), trailing = "") {
            startActivity(Intent(this, ConnectionControlsActivity::class.java))
        }
        val licenses = ui.actionRow(R.drawable.ic_code, getText(R.string.ne_source),
            getText(R.string.r2_licenses_subtitle), trailing = "") {
            startActivity(Intent(this, ToolsDetailsActivity::class.java).putExtra("licenses", true))
        }
        val guide = ui.actionRow(R.drawable.ic_documentation, getText(R.string.r4_guide),
            getText(R.string.r4_guide_hint), trailing = "") {
            startActivity(GuideActivity.intent(this))
        }
        val toolRows = listOf(backup to connection, library to licenses, benchmark to guide, memory to latency)
        for ((left, right) in toolRows) {
            ui.add(content, ui.row().apply {
                ui.equal(this, left)
                ui.equal(this, right, 8)
                for (tile in listOf(left, right)) tile.layoutParams.height = LinearLayout.LayoutParams.MATCH_PARENT
            }, if (left === backup) 0 else 8)
        }
        val reports = ui.panel(padding = 10).apply {
            ui.add(this, ui.label(getText(R.string.r4_diagnostic_reports), 15, bold = true))
            ui.add(this, ui.label(getText(R.string.r4_diagnostic_subtitle), 12, R.color.lab_muted), 2)
            ui.add(this, MaterialButton(this@LabDashboardActivity).apply {
                setText(R.string.r8_full_diagnostics)
                ui.styleR3Button(this, primary = true)
                setOnClickListener { fullExport.launch("NetEvolve_Full_Diagnostics.zip") }
            }, 8)
            ui.add(this, ui.actionRow(R.drawable.r2_database, getText(R.string.r7_diagnostic_sessions),
                getText(R.string.r7_diagnostic_sessions_hint)) {
                startActivity(Intent(this@LabDashboardActivity, DiagnosticSessionsActivity::class.java))
            }, 6)
            ui.add(this, ui.row().apply {
                ui.equal(this, ui.tile(R.drawable.ic_description,
                    "${getString(R.string.r4_diagnostic_summary)}\n${getString(R.string.r4_diagnostic_summary_hint)}") {
                    diagnosticExport.launch("netevolve-diagnostics.txt")
                })
                ui.equal(this, ui.tile(R.drawable.ic_documentation,
                    "${getString(R.string.r4_diagnostic_journal)}\n${getString(R.string.r4_diagnostic_journal_hint)}") {
                    logsExport.launch("netevolve-logs.txt")
                }, 6)
            }, 8)
        }
        val stop = ui.actionRow(
            R.drawable.ic_close, getText(R.string.close_app), trailing = "", danger = true,
        ) { confirmStop() }
        ui.add(content, ui.actionRow(R.drawable.r2_latency, getText(R.string.r9_reliability_center),
            getText(R.string.r9_reliability_center_hint)) {
            startActivity(Intent(this, DiagnosticSessionsActivity::class.java)
                .putExtra(DiagnosticSessionsActivity.EXTRA_RELIABILITY_CENTER, true))
        }, 8)
        ui.add(content, reports, 8)
        ui.add(content, stop, 14)
    }

    private fun renderMetrics(snapshot: TestState, research: ResearchStatus = TestService.research.value) {
        if (researchPanel != null) {
            renderResearchStatus(snapshot, research)
            return
        }
        // Connection scoring is unnecessary on DNS, Tools and Allowlist.
        if (currentSection != R.id.lab_home) return
        val running = appStatus.first == AppStatus.Running
        val cycle = monitorCycle.takeIf { running }
        val fresh = cycle?.takeIf { System.currentTimeMillis() - it.capturedAt < 600_000L }
        val metrics = fresh?.measured?.assessment()
        monitoringLine?.text = when {
            fresh != null -> getString(R.string.r3_monitor_updated, java.text.DateFormat.getTimeInstance().format(java.util.Date(fresh.capturedAt)))
            cycle != null -> getString(R.string.r3_monitor_old)
            else -> getString(R.string.r3_monitor_waiting)
        }
        val empty = getString(R.string.r2_metric_empty)
        val percent = java.text.NumberFormat.getPercentInstance()
        fun renderPercent(ring: R2MetricRing?, value: Double?) {
            ring?.setMeasurement(value?.let { percent.format(it / 100) } ?: empty, value?.toFloat()?.div(100))
        }
        renderPercent(repeatabilityMetric, metrics?.stability)
        renderPercent(responseMetric, metrics?.availability)
        val latency = metrics?.latencyP50Ms?.let { getString(R.string.r2_milliseconds, it) } ?: empty
        latencyMetric?.setMeasurement(latency)
        latencyColumn?.contentDescription = getString(R.string.r2_metric_result, getString(R.string.r2_latency), latency)
        val availability = metrics?.availability?.let { percent.format(it / 100) } ?: empty
        responseColumn?.contentDescription = getString(R.string.r2_metric_result, getString(R.string.r2_availability), availability)
    }

    /** At most one immutable evidence calculation is in flight. CPU-heavy
     * scoring stays off Main; tab changes never discard completed evidence.
     * Render only if the latest run/evidence still matches the result. */
    private fun requestDashboardEvidence(report: ResearchReport): ResearchDashboardEvidence? {
        dashboardEvidence?.takeIf { it.matches(report) }?.let { return it }
        if (failedProjection?.samePresentationEvidence(report) == true || projectionJob?.isActive == true)
            return null
        projectionJob = lifecycleScope.launch {
            try {
                val calculated = withContext(Dispatchers.Default) {
                    val started = SystemClock.elapsedRealtime()
                    try { ResearchDashboardEvidence.compute(report) }
                    finally { DashboardTiming.record(DashboardTimingKind.EVIDENCE_COMPUTE, started) }
                }
                dashboardEvidence = calculated
                failedProjection = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                failedProjection = report
                android.util.Log.w("NetEvolveDashboard", "Evidence projection failed: " + failure.javaClass.simpleName)
            } finally {
                projectionJob = null
            }
            if (currentSection == R.id.lab_tools && researchPanel != null)
                renderMetrics(TestService.state.value, TestService.research.value)
        }
        return null
    }

    private fun renderResearchStatus(snapshot: TestState, research: ResearchStatus) {
        val target = researchPanel ?: return
        val report = research.report?.takeUnless { it.id == research.lastResetId }
        val visibleReport = report?.takeUnless { it.isManual }
        val needsCard = report != null && (!snapshot.isRunning || research.running)
        val evidence = if (report != null && (needsCard || visibleReport != null))
            requestDashboardEvidence(report) else null
        val projectionState = when {
            report == null || evidence != null -> ProjectionState.READY
            failedProjection?.samePresentationEvidence(report) == true -> ProjectionState.FAILED
            else -> ProjectionState.LOADING
        }
        renderInlineLeaderboard(visibleReport, evidence, if (visibleReport == null) ProjectionState.READY else projectionState)
        if (needsCard) {
            // Candidate/PID and live probe events must not rebuild the table or summary.
            val projection = research.copy(candidate = null, workerPid = null, manualProgress = null,
                activeWorkers = 0, readyWorkers = 0, busyWorkers = 0)
            if (lastDashboardProjectionState == projectionState &&
                lastDashboardResearch?.copy(liveProgress = null) == projection.copy(liveProgress = null)) {
                updateDashboardLive(research.liveProgress)
                expertViews.refresh(research)
                return
            }
            lastDashboardResearch = projection
            lastDashboardProjectionState = projectionState
            target.removeAllViews()
            dashboardLiveLabel = null
            elapsedViews.clear()
            expertViews.clear()
            ui.add(target, researchCard(projection, evidence, projectionState))
            expertViews.refresh(research)
            return
        }
        lastDashboardResearch = null
        dashboardLiveLabel = null
        elapsedViews.clear()
        expertViews.clear()
        target.removeAllViews()
        val state = when {
            snapshot.isStopping -> R.string.r2_stopping
            snapshot.isRunning -> R.string.r2_running
            snapshot.failed -> R.string.r2_failed
            snapshot.wasInterrupted -> R.string.r2_interrupted
            snapshot.strategies.any { it.isCompleted } -> R.string.r2_finished
            else -> R.string.r2_idle
        }
        val card = ui.panel(emphasized = snapshot.isRunning)
        ui.add(card, ui.label(getText(R.string.lab_test_title), 16, bold = true))
        ui.add(card, ui.label(getText(state), 13, R.color.lab_muted), 3)
        val completed = snapshot.strategies.count { it.isCompleted && it.currentProgress == it.totalRequests && it.totalRequests > 0 }
        if (snapshot.strategies.isNotEmpty()) {
            ui.add(card, ui.label(getString(R.string.lab_done, completed, snapshot.strategies.size), 14, bold = true), 7)
        }
        if (snapshot.isRunning) {
            ui.add(card, ui.actionRow(R.drawable.ic_close, getText(R.string.r2_safe_stop), trailing = "", danger = true) {
                if (!snapshot.isStopping) TestService.stop()
            }, 8)
        }
        ui.add(target, card)
    }

    /** Overview uses the same measured cohort as the detailed table; no new
     * ranking engine, no mixing of reports or promotion of single-repeat results. */
    private fun renderInlineLeaderboard(report: ResearchReport?, evidence: ResearchDashboardEvidence?, state: ProjectionState) {
        val target = inlineRankingPanel ?: return
        if (inlineRankingState == state && target.childCount > 0 &&
            (report == null && inlineRankingReport == null ||
                report != null && inlineRankingReport?.samePresentationEvidence(report) == true)) {
            if (state == ProjectionState.READY) inlineRankingPendingLabel?.isVisible = false
            return
        }
        // Keep only a clearly labelled previous snapshot of the SAME run
        // while a newer projection is computing. Never retain across run IDs.
        if (state != ProjectionState.READY && report != null && inlineRankingReport?.id == report.id &&
            inlineRankingState == ProjectionState.READY && inlineRankingPendingLabel != null) {
            inlineRankingPendingLabel?.apply {
                text = getText(if (state == ProjectionState.FAILED) R.string.r10_projection_previous_failed
                    else R.string.r10_projection_previous_loading)
                isVisible = true
            }
            return
        }
        val started = SystemClock.elapsedRealtime()
        try {
            bindInlineLeaderboard(target, report, evidence, state)
        } finally {
            DashboardTiming.record(DashboardTimingKind.TABLE_BIND, started)
        }
    }

    private fun bindInlineLeaderboard(target: LinearLayout, report: ResearchReport?,
                                      evidence: ResearchDashboardEvidence?, state: ProjectionState) {
        inlineRankingReport = report
        inlineRankingState = state
        inlineRankingPendingLabel = null
        target.removeAllViews()
        val card = ui.panel(padding = 4).apply { tag = "lab-dashboard-top10" }
        ui.add(target, card)
        val title = ui.row().apply {
            addView(ui.label(getText(R.string.r10_table_title), 17, bold = true),
                LinearLayout.LayoutParams(0, -2, 1f))
            if (report != null) addView(MaterialButton(this@LabDashboardActivity).apply {
                setText(R.string.r2_research_details)
                isAllCaps = false
                ui.styleR3Button(this, primary = false)
                setOnClickListener { openResearch(report.plan.improve, ResearchEntry.REPORT, top = true) }
            })
        }
        ui.add(card, title)
        if (state != ProjectionState.READY) {
            ui.add(card, ui.label(getText(if (state == ProjectionState.FAILED) R.string.r10_projection_failed
                else R.string.r10_projection_loading), 13, R.color.lab_muted), 4)
            return
        }
        val rows = if (report != null && evidence?.matches(report) == true) evidence.rows else emptyList()
        inlineRankingPendingLabel = ui.label("", 12, R.color.lab_muted).apply { isVisible = false }
            .also { ui.add(card, it, 3) }
        if (rows.isEmpty()) {
            ui.add(card, ui.label(getText(R.string.r10_table_no_results), 13, R.color.lab_muted), 4)
            return
        }
        if (rows.none { it.confirmed }) ui.add(card, ui.label(getText(R.string.r2_no_confirmed), 12, R.color.lab_muted))
        val options = activeAppearance.workspace(resources.configuration.screenWidthDp)
        val layout = LaboratoryWindowLayout(resources.configuration.screenWidthDp,
            resources.configuration.fontScale, allowRail = sideNavigation?.isVisible == true,
            navigation = activeAppearance.navigation, heightDp = resources.configuration.screenHeightDp)
        val widths = layout.rankingWidths(options)
        fun cell(row: LinearLayout, index: Int, label: CharSequence, header: Boolean = false,
                 color: Int = R.color.lab_text): TextView = ui.label(label, if (header) 12 else 13,
            color, bold = header || index in 3..4).apply {
            gravity = if (index in listOf(1, 2, 9)) Gravity.START else Gravity.CENTER
            setPadding(ui.dp(4), ui.dp(6), ui.dp(4), ui.dp(6))
            if (index == 1) {
                typeface = android.graphics.Typeface.MONOSPACE
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            row.addView(this, LinearLayout.LayoutParams(ui.dp(widths[index]), -2))
        }
        val table = ui.column()
        val header = ui.row().apply { background = ui.surface() }
        val titles = listOf("#", getString(R.string.r10_table_command), getString(R.string.r10_table_status),
            getString(R.string.r10_rank_stability), getString(if (report?.plan?.contentSearchRevision != null)
                R.string.r10_content_search_rating else R.string.r10_table_rating), getString(R.string.r10_table_coverage),
            getString(R.string.r10_table_trials), "P50", "P95", getString(R.string.r10_table_evidence), "⋯")
        titles.forEachIndexed { index, text ->
            if (options.columnVisible(index)) cell(header, index, text, true, R.color.lab_muted)
        }
        ui.add(table, header)
        rows.forEachIndexed { index, entry ->
            val sample = entry.measurement
            val score = entry.assessment
            val row = ui.row().apply {
                tag = "lab-dashboard-rank-${index + 1}"
                background = ui.surface(emphasized = index == 0 && entry.confirmed)
            }
            val percent = { value: Double? -> value?.let(::localizedResearchPercent) ?: "—" }
            val milliseconds = { value: Long? -> value?.let { getString(R.string.r2_milliseconds, it) } ?: "—" }
            cell(row, 0, (index + 1).toString())
            cell(row, 1, sample.command)
            cell(row, 2, getText(if (entry.confirmed) R.string.r10_table_confirmed else R.string.r10_table_preliminary),
                color = if (entry.confirmed) R.color.lab_success else R.color.r2_diag_warning)
            cell(row, 3, percent(entry.displayStability))
            cell(row, 4, percent(if (report?.plan?.contentSearchRevision != null) score.contentCalibration?.rating
                else score.networkRating), color = R.color.lab_accent)
            cell(row, 5, getString(R.string.r10_candidate_coverage, score.resourceCount, entry.eligibleResources, sample.profile.repeats))
            cell(row, 6, getString(R.string.r2_leader, score.successfulProbes, score.totalProbes, score.successfulTrialRate ?: 0.0))
            if (options.showP50) cell(row, 7, milliseconds(score.latencyP50Ms))
            if (options.showP95) cell(row, 8, milliseconds(score.latencyP95Ms) + if (score.latencyP95LowConfidence) "*" else "")
            cell(row, 9, if (score.unresolvedOptionalProbes > 0)
                getString(R.string.r10_optional_unresolved_short, score.unresolvedOptionalProbes)
            else getText(when {
                !entry.confirmed -> R.string.r10_preliminary_candidate
                entry.localVerified -> R.string.r10_local_confirmed_candidate
                else -> R.string.r10_confirmed_candidate
            }), color = R.color.lab_muted)
            cell(row, 10, "⧉", color = R.color.lab_accent).apply {
                contentDescription = getString(R.string.r2_copy)
                ui.clickable(this) { ClipboardUtils.copy(this@LabDashboardActivity, sample.command, getString(R.string.r2_best_candidates)) }
            }
            ui.add(table, row, 2)
        }
        ui.add(card, HorizontalScrollView(this).apply {
            isFillViewport = true
            addView(table, FrameLayout.LayoutParams(-2, -2))
        }, 4)
        ui.add(card, ui.label(getText(R.string.r10_dashboard_rank_hint), 11, R.color.lab_muted), 3)
    }

    private fun updateDashboardLive(live: ResearchLiveProgress?) {
        dashboardLiveLabel?.apply {
            isVisible = live != null
            text = live?.let { getString(R.string.r10_live_progress, it.measuring, it.preparing, it.closing,
                it.activeCompleted, it.activePlanned, it.observedSinceStart) }.orEmpty()
        }
    }

    private fun researchCard(research: ResearchStatus, evidence: ResearchDashboardEvidence?, state: ProjectionState): View {
        val report = checkNotNull(research.report)
        val card = ui.panel(padding = 10, emphasized = research.running)
        val mode = when {
            report.isManual -> R.string.r3_manual_title
            report.plan.improve -> R.string.ne_improve
            else -> R.string.ne_create
        }
        val title = ui.row()
        title.addView(ui.icon(R.drawable.ne_flask),
            LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)).apply { marginEnd = ui.dp(8) })
        title.addView(ui.label(getText(mode), 16, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        val status = when {
            research.stopping -> R.string.r2_stopping
            research.pausing -> R.string.r4_pausing
            research.recovering -> R.string.r7_research_recovery
            research.preflighting -> R.string.r7_research_preflight
            research.running -> R.string.r2_running
            report.outcome == ResearchOutcome.INFRASTRUCTURE -> R.string.r2_failed
            report.outcome == ResearchOutcome.INTERRUPTED -> R.string.r2_interrupted
            report.outcome == ResearchOutcome.STOPPED -> R.string.r2_stopped
            report.outcome == ResearchOutcome.NETWORK_CHANGED -> R.string.lab_dns_network_change
            report.canResume -> R.string.r2_paused
            report.outcome != null -> R.string.r2_finished
            else -> R.string.r2_idle
        }
        title.addView(ui.label(getText(status), 12, R.color.lab_success, true))
        ui.add(card, title)
        ui.add(card, ui.label(report.plan.networkLabel, 12, R.color.lab_muted), 3)
        if (report.controlMode == ResearchControlMode.STANDARD)
            ui.add(card, ui.label(getText(R.string.r10_control_standard), 12, R.color.lab_muted), 3)
        val summary = evidence?.summary
        val elapsedSeconds = research.displayElapsedMs(SystemClock.elapsedRealtime()) / 1000L
        elapsedViews.runId = report.id
        val bestText = evidence?.weakestReachability?.let { java.text.NumberFormat.getPercentInstance().format(it / 100.0) }
            ?: getString(R.string.r2_metric_empty)
        val targetText = report.plan.targetStability?.let(::localizedResearchPercent)
            ?: getString(R.string.r4_maximum_stability)
        val duration = android.text.format.DateUtils.formatElapsedTime(elapsedSeconds)
        val stat = ui.row().apply {
            gravity = Gravity.TOP
            ui.equal(this, researchMetric(getText(R.string.audit_weakest_category), bestText))
            ui.equal(this, researchMetric(getText(R.string.r2_goal), targetText), 4)
            ui.equal(this, researchMetric(getText(R.string.r2_checked_candidates), summary?.candidatesChecked?.toString() ?: "—"), 4)
            ui.equal(this, researchMetric(getText(R.string.r2_elapsed), duration) { elapsedViews.value = it }, 4)
        }
        ui.add(card, stat, 8)
        ui.add(card, ui.label(getText(R.string.r10_functional_not_measured), 12, R.color.lab_muted), 3)
        if (report.plan.contentSearchRevision != null)
            ui.add(card, ui.label(getText(R.string.r10_content_search_explanation), 12, R.color.lab_muted), 3)
        else if (report.plan.searchSignalVersion == SEARCH_SIGNAL_VERSION)
            ui.add(card, ui.label(getText(R.string.r10_search_signal_explanation), 12, R.color.lab_muted), 3)
        val timeLimit = report.plan.timeLimitSeconds
        elapsedViews.limit = timeLimit
        if (timeLimit == null) {
            ui.add(card, ui.label(getString(R.string.r2_elapsed_budget, duration, "∞"), 12, R.color.lab_muted)
                .also { elapsedViews.budget = it }, 7)
        } else {
            val elapsedProgress = LinearProgressIndicator(this).apply {
                max = timeLimit.coerceAtLeast(1)
                progress = elapsedSeconds.coerceAtMost(max.toLong()).toInt()
                trackColor = ui.color(R.color.lab_border)
                setIndicatorColor(ui.color(R.color.lab_accent), ui.color(R.color.r2_secondary))
                trackCornerRadius = ui.dp(3)
                trackThickness = ui.dp(6)
                contentDescription = getString(R.string.r2_elapsed_budget, duration, android.text.format.DateUtils.formatElapsedTime(max.toLong()))
            }
            elapsedViews.progress = elapsedProgress
            ui.add(card, ui.label(elapsedProgress.contentDescription, 12, R.color.lab_muted)
                .also { elapsedViews.budget = it }, 7)
            ui.add(card, elapsedProgress, 4)
        }
        if (summary != null) {
            val generation = research.generation.takeIf { it > 0 } ?: (evidence?.maxGeneration ?: 0)
            ui.add(card, ui.label(getString(R.string.r10_table_progress_line, generation.toString(), summary.probesUsed,
                report.reservedProbes), 12, R.color.lab_muted), 5)
            ui.add(card, ui.label(getString(R.string.r10_dashboard_stats, report.plan.resources.size,
                summary.leaders.size, research.admittedWorkers?.toString() ?: "—",
                summary.bestStability?.let(::localizedResearchPercent) ?: "—"), 12, R.color.lab_muted), 4)
            if (activeAppearance.preset == AppearancePreset.EXPERT)
                expertViews.bind(ui, card, report, summary.probesUsed)
        } else {
            ui.add(card, ui.label(getText(if (state == ProjectionState.FAILED) R.string.r10_projection_failed
                else R.string.r10_projection_loading), 12, R.color.lab_muted), 5)
        }
        dashboardLiveLabel = ui.label("", 12, R.color.lab_muted).also { ui.add(card, it, 4) }
        updateDashboardLive(research.liveProgress)
        if (!research.running && report.outcome == ResearchOutcome.INFRASTRUCTURE) {
            report.lastTransportIssue?.reason?.let { ui.add(card, ui.label(it, 12, R.color.r2_danger), 4) }
        }
        research.phase?.let { phase ->
            val stage = when (phase) {
                ResearchPhase.CONTROL -> R.string.r2_phase_control
                ResearchPhase.SCREENING -> R.string.r2_phase_screening
                ResearchPhase.VALIDATION -> R.string.r2_phase_validation
                ResearchPhase.COMPARISON -> R.string.r2_phase_comparison
                ResearchPhase.MANUAL -> R.string.r3_manual_title
            }
            ui.add(card, ui.label(getText(stage), 13, bold = true), 4)
        }
        // Only confirmed, comparable observations may feed the trend.
        // The dashboard table below is the complete Top10; no duplicate cards.
        if (activeAppearance.showOptionalDetails && summary != null && summary.trend.size >= 2) {
            var high = 0.0
            val points = summary.trend.map { high = maxOf(high, it); (high / 100).toFloat() }
            ui.add(card, ui.label(getText(R.string.r2_confirmed_trend), 12, R.color.lab_muted), 4)
            card.addView(R2TrendView(this, points), LinearLayout.LayoutParams(-1, ui.dp(36)))
        }
        if (research.running) {
            val stop = ui.actionRow(R.drawable.ic_close, getText(R.string.r2_safe_stop), trailing = "", danger = true) {
                if (!research.stopping) TestService.stop()
            }.apply { isEnabled = !research.stopping }
            ui.add(card, stop, 9)
        }
        return card
    }

    private fun researchMetric(title: CharSequence, value: String, bindValue: ((TextView) -> Unit)? = null): View = ui.panel(padding = 5).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        ui.add(this, ui.label(title, 11, R.color.lab_muted).apply {
            minLines = 2
            gravity = Gravity.CENTER
        })
        ui.add(this, ui.label(value, 14, bold = true).apply { gravity = Gravity.CENTER }
            .also { bindValue?.invoke(it) }, 2)
    }

    private fun refreshNetwork() = runOnUiThread { renderConnection() }

    internal fun connectionLabel(status: AppStatus, mode: Mode): Int = when {
        status != AppStatus.Running -> R.string.lab_disconnected
        mode == Mode.VPN -> R.string.lab_vpn_active
        else -> R.string.lab_proxy_active
    }

    private fun renderConnection() {
        val (status, mode) = appStatus
        val phase = ServiceManager.connectionPhase.value
        val running = phase == ConnectionPhase.CONNECTED
        val initializing = phase == ConnectionPhase.INITIALIZING
        val stopping = phase == ConnectionPhase.STOPPING
        val label = if (running || initializing || stopping) R.string.r2_disconnect else R.string.r2_start
        powerLabel?.setText(label)
        powerButton?.contentDescription = getText(label)
        powerButton?.isEnabled = !stopping
        powerBackdrop?.active = running
        connectionProgress?.renderOperationProgress(initializing || stopping, 0, null)
        connection?.setText(when (phase) {
            ConnectionPhase.INITIALIZING -> R.string.r10_connection_starting
            ConnectionPhase.STOPPING -> R.string.r10_connection_stopping
            ConnectionPhase.FAILED -> R.string.r10_connection_failed
            ConnectionPhase.IDLE, ConnectionPhase.CONNECTED -> connectionLabel(status, mode)
        })
        connection?.setTextColor(ui.color(when (phase) {
            ConnectionPhase.CONNECTED -> R.color.lab_success
            ConnectionPhase.FAILED -> R.color.r2_danger
            else -> R.color.lab_text
        }))
        transport?.setText(activeTransport(networkManager))
    }

    private fun toggleConnection() {
        if (appStatus.first == AppStatus.Running) {
            ServiceManager.stop()
            return
        }
        if (TestService.isRunning) {
            Toast.makeText(this, R.string.test_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        val mode = getPreferences().mode()
        val consent = if (mode == Mode.VPN) VpnService.prepare(this) else null
        if (consent == null) ServiceManager.start(this, mode) else vpnPermission.launch(consent)
    }

    private fun openSettings(fragment: String? = null, backup: String? = null) {
        val blocked = when {
            TestService.isRunning -> R.string.test_unavailable
            appStatus.first == AppStatus.Running -> R.string.settings_unavailable
            else -> null
        }
        if (blocked != null) {
            Toast.makeText(this, blocked, Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(Intent(this, SettingsActivity::class.java)
            .putExtra("open_fragment", fragment).putExtra("backup_action", backup))
    }

    private fun diagnosticSummary(): String {
        val (status, mode) = appStatus
        val capabilities = networkManager.activeNetwork?.let(networkManager::getNetworkCapabilities)
        val transports = listOf(NetworkCapabilities.TRANSPORT_WIFI to "wifi",
            NetworkCapabilities.TRANSPORT_CELLULAR to "cellular", NetworkCapabilities.TRANSPORT_ETHERNET to "ethernet",
            NetworkCapabilities.TRANSPORT_VPN to "vpn")
        val enabled = transports.filter { capabilities?.hasTransport(it.first) == true }.joinToString(",") { it.second }
        val test = TestService.research.value
        return buildString {
            appendLine("product=NetEvolve")
            appendLine("version=${BuildConfig.VERSION_NAME}")
            appendLine("version_code=${BuildConfig.VERSION_CODE}")
            appendLine("commit=${BuildConfig.BENCHMARK_SOURCE_COMMIT.ifBlank { "unknown" }}")
            appendLine("research_run_id=${test.report?.id ?: "unknown"}")
            appendLine("android_api=${Build.VERSION.SDK_INT}")
            appendLine("connection=$status")
            appendLine("mode=$mode")
            appendLine("transport=${enabled.ifEmpty { "unknown" }}")
            appendLine("validated=${capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)}")
            appendLine("test_running=${TestService.isRunning}")
            appendLine("test_stopping=${TestService.state.value.isStopping || test.stopping}")
            appendLine("research_outcome=${test.report?.outcome ?: "none"}")
            appendLine("research_candidates=${test.report?.candidatesChecked ?: "unknown"}")
            appendLine("research_probes=${test.report?.probesUsed ?: "unknown"}")
        }
    }

    private fun saveReport(uri: android.net.Uri, write: (OutputStream) -> Unit) {
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching { checkNotNull(contentResolver.openOutputStream(uri)).use(write) }.isSuccess
            }
            Toast.makeText(this@LabDashboardActivity,
                if (saved) R.string.lab_dns_exported else R.string.ne_export_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun confirmStop() {
        AlertDialog.Builder(this).setMessage(R.string.ne_stop_confirmation)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                TestService.stop()
                lifecycleScope.launch {
                    TestService.awaitStopped()
                    ServiceManager.waitStop()
                    finishAffinity()
                }
            }.show()
    }

    private fun iconButton(glyph: Int, title: Int, action: () -> Unit): View =
        FrameLayout(this).apply {
            minimumHeight = ui.dp(48)
            minimumWidth = ui.dp(46)
            contentDescription = getText(title)
            addView(ui.icon(glyph), FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER))
            ui.clickable(this, action)
        }

    private companion object {
        const val DNS_FRAGMENT = "dns_benchmark"
    }
}

@Suppress("DEPRECATION")
internal fun activeTransport(manager: ConnectivityManager): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        val caps = manager.getNetworkCapabilities(manager.activeNetwork)
        when {
            caps == null -> R.string.lab_transport_none
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> R.string.lab_transport_vpn
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> R.string.lab_transport_wifi
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> R.string.lab_transport_cellular
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> R.string.lab_transport_ethernet
            else -> R.string.lab_transport_other
        }
    } else when (manager.activeNetworkInfo?.takeIf { it.isConnected }?.type) {
        ConnectivityManager.TYPE_WIFI -> R.string.lab_transport_wifi
        ConnectivityManager.TYPE_MOBILE -> R.string.lab_transport_cellular
        ConnectivityManager.TYPE_ETHERNET -> R.string.lab_transport_ethernet
        null -> R.string.lab_transport_none
        else -> R.string.lab_transport_other
    }
