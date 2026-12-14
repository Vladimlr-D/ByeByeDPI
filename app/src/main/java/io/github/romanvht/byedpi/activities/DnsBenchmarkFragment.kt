package io.github.romanvht.byedpi.activities

import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatEditText
import androidx.appcompat.widget.TooltipCompat
import io.github.romanvht.byedpi.ui.R2Ui
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.widget.NestedScrollView
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.gson.Gson
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.lab.DnsAddressFamily
import io.github.romanvht.byedpi.lab.DnsBenchmarkCatalog
import io.github.romanvht.byedpi.lab.DnsBenchmarkConfig
import io.github.romanvht.byedpi.lab.DnsBenchmarkRun
import io.github.romanvht.byedpi.lab.DnsBenchmarkViewModel
import io.github.romanvht.byedpi.lab.DnsEndpoint
import io.github.romanvht.byedpi.lab.DnsObservation
import io.github.romanvht.byedpi.lab.DnsOutcome
import io.github.romanvht.byedpi.lab.DnsProviderCategory
import io.github.romanvht.byedpi.lab.DnsQueryType
import io.github.romanvht.byedpi.lab.DnsRouteType
import io.github.romanvht.byedpi.lab.DnsRunEvidence
import io.github.romanvht.byedpi.lab.DnsRunStatus
import io.github.romanvht.byedpi.lab.DnsSummary
import io.github.romanvht.byedpi.lab.DnsTransport
import io.github.romanvht.byedpi.lab.ResourceKind
import io.github.romanvht.byedpi.lab.ResourceList
import io.github.romanvht.byedpi.lab.resourceListEditor
import io.github.romanvht.byedpi.lab.toCsv
import io.github.romanvht.byedpi.ui.AdaptiveControlGrid
import io.github.romanvht.byedpi.ui.AdaptiveWorkspace
import io.github.romanvht.byedpi.ui.renderOperationProgress
import io.github.romanvht.byedpi.ui.showGuideHelp
import io.github.romanvht.byedpi.utility.getPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

class DnsBenchmarkFragment : Fragment() {
    private var appearanceUi: R2Ui? = null
    private fun tokens(): R2Ui = appearanceUi ?: R2Ui(requireContext()).also { appearanceUi = it }
    private lateinit var model: DnsBenchmarkViewModel
    private lateinit var workspace: LinearLayout
    private lateinit var parameterScroll: NestedScrollView
    private lateinit var parameters: LinearLayout
    private lateinit var results: LinearLayout
    private lateinit var resultScroll: NestedScrollView
    private lateinit var selectors: LinearLayout
    private lateinit var providerScroll: NestedScrollView
    private lateinit var resultList: LinearLayout
    private lateinit var graphSummary: LinearLayout
    private lateinit var graphLegend: TextView
    private lateinit var presetButtons: Map<Int, MaterialButton>
    private lateinit var presetState: TextView
    private lateinit var resolverCount: TextView
    private lateinit var filterPanel: LinearLayout
    private lateinit var reset: MaterialButton
    private lateinit var plan: TextView
    private lateinit var status: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var activityTime: TextView
    private lateinit var failure: TextView
    private lateinit var domainButton: MaterialButton
    private lateinit var useParameters: MaterialButton
    private lateinit var parameterAction: MenuItem
    private lateinit var familyButtons: Map<DnsAddressFamily, MaterialButton>
    private lateinit var transportButtons: Map<DnsTransport, MaterialButton>
    private lateinit var categoryButtons: Map<DnsProviderCategory, MaterialButton>
    private lateinit var start: MaterialButton
    private lateinit var stop: MaterialButton
    private lateinit var csv: MaterialButton
    private lateinit var json: MaterialButton
    private lateinit var repeats: AppCompatEditText
    private lateinit var timeout: AppCompatEditText
    private lateinit var parallel: AppCompatEditText
    private lateinit var warmups: AppCompatEditText
    private lateinit var a: CheckBox
    private lateinit var majorFilter: CheckBox
    private lateinit var firstFilter: CheckBox
    private lateinit var aaaa: CheckBox

    private val selected = mutableSetOf<String>()
    private val openProviders = mutableSetOf<String>()
    private val openEndpoints = mutableSetOf<String>()
    private val openDetails = mutableSetOf<Triple<String, String, DnsQueryType>>()
    private var custom = emptyList<DnsEndpoint>()
    private var domains = listOf("example.org", "www.iana.org")
    private var transports = DnsTransport.entries.filterNot { it == DnsTransport.DOQ }.toSet()
    private var families = DnsAddressFamily.entries.toSet()
    private var categories = DnsProviderCategory.entries.toSet()
    private var onlyMajor = false
    private var firstAddress = false
    private var narrowParameters = false
    private var wideParameters = true
    private var compactParameters = false
    private var wide = false
    private var kpiColumns = 2
    private var selectedPreset = 0
    private var sortBy = 0
    private var search = ""
    private val createCsv = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv"), ::writeExport)
    private val createJson = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json"), ::writeExport)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        model = ViewModelProvider(requireActivity())[DnsBenchmarkViewModel::class.java]
        val root = column().apply { setBackgroundColor(color(R.color.lab_background)) }
        narrowParameters = state?.getBoolean("parametersExpanded") ?: narrowParameters
        wideParameters = state?.getBoolean("wideParameters", true) ?: wideParameters
        // The owner-approved desktop-like density is local to the left pane.
        // On phones and at enlarged text sizes retain the accessible full-size controls.
        compactParameters = resources.configuration.screenWidthDp >= 720 &&
            resources.configuration.fontScale <= 1.2f
        selectedPreset = state?.getInt("selectedPreset") ?: selectedPreset
        sortBy = state?.getInt("sortBy") ?: sortBy
        search = state?.getString("search") ?: search
        workspace = LinearLayout(requireContext()).apply { tag = "dns-workspace" }
        root.addView(workspace, LinearLayout.LayoutParams(-1, 0, 1f))
        val inset = dp(AdaptiveWorkspace.PANEL_INSET_DP)
        parameters = column().apply {
            tag = "dns-parameter-content"
            setPadding(inset, 0, inset, dp(2))
        }
        results = column().apply {
            tag = "dns-result-content"
            setPadding(inset, 0, inset, inset)
        }
        parameterScroll = NestedScrollView(requireContext()).apply {
            tag = "dns-parameters"
        }
        resultScroll = scroll(results).apply { tag = "dns-results" }
        workspace.addView(parameterScroll)
        workspace.addView(resultScroll)
        val saved = model.savedConfiguration()
        custom = model.customEndpoints()
        val restored = saved ?: researchConfiguration().also {
            configureResearchFilters()
            if (state == null) selectedPreset = 8
        }
        families = state?.getStringArrayList("families")?.let { values -> DnsAddressFamily.entries.filter { it.name in values }.toSet() } ?: families
        transports = state?.getStringArrayList("transports")?.let { values -> DnsTransport.entries.filter { it.name in values }.toSet() } ?: transports
        categories = state?.getStringArrayList("categories")?.let { values -> DnsProviderCategory.entries.filter { it.name in values }.toSet() } ?: categories
        onlyMajor = state?.getBoolean("onlyMajor") ?: onlyMajor
        firstAddress = state?.getBoolean("firstAddress") ?: firstAddress
        openProviders.addAll(state?.getStringArrayList("openProviders").orEmpty())
        openEndpoints.addAll(state?.getStringArrayList("openEndpoints").orEmpty())
        state?.getStringArrayList("openDetails").orEmpty().chunked(3).forEach { fields ->
            if (fields.size == 3) DnsQueryType.entries.find { it.name == fields[2] }?.let { type ->
                openDetails.add(Triple(fields[0], fields[1], type))
            }
        }
        domains = state?.getStringArrayList("domains") ?: restored.domains
        selected.clear()
        selected.addAll(state?.getStringArrayList("selectedEndpoints") ?: restored.endpoints.map { it.id })
        setupParameters(parameters, restored.copy(types = state?.getStringArrayList("queryTypes")?.let { values ->
            DnsQueryType.entries.filter { it.name in values }
        } ?: restored.types))
        state?.getStringArrayList("fields")?.let { savedFields ->
            listOf(repeats, timeout, parallel, warmups).zip(savedFields).forEach { (field, raw) -> field.setText(raw) }
        }
        setupResults(results)
        root.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            val newWide = AdaptiveWorkspace.split(requireContext(), right - left, 31, 220, 360)
            val needsRelayout = wide != newWide
            wide = newWide
            if (needsRelayout) updatePanes()
        }
        resultScroll.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            val newColumns = if (right - left >= dp(575) * resources.configuration.fontScale.coerceAtLeast(1f)) 4 else 2
            if (newColumns != kpiColumns) {
                kpiColumns = newColumns
                renderResults(model.run.value)
            }
        }
        parameters.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> resizeProviderList() }
        parameterScroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> resizeProviderList() }
        state?.let { savedState ->
            root.doOnPreDraw {
                parameterScroll.scrollTo(0, savedState.getInt("parameterScroll"))
                resultScroll.scrollTo(0, savedState.getInt("resultScroll"))
                providerScroll.scrollTo(0, savedState.getInt("providerScroll"))
                savedState.getString("focus")?.let { tag ->
                    root.findViewWithTag<AppCompatEditText>(tag)?.takeIf(View::isShown)?.requestFocus()
                }
            }
        }
        updatePanes()
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        installWorkspaceActions()
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { model.run.collect(::renderResults) }
                launch {
                    model.run.map { it?.takeIf { run -> run.status == DnsRunStatus.RUNNING }?.timestamp }
                        .distinctUntilChanged().collectLatest { running ->
                            if (running == null) return@collectLatest
                            while (true) {
                                delay(1_000L)
                                if (workspace.isShown) renderHeartbeat(model.run.value)
                            }
                        }
                }
                launch {
                    model.failure.collect {
                        failure.isVisible = it != null
                        failure.setText(when (it) {
                            DnsBenchmarkViewModel.StartProblem.API -> R.string.lab_dns_api
                            DnsBenchmarkViewModel.StartProblem.NO_NETWORK -> R.string.lab_transport_none
                            DnsBenchmarkViewModel.StartProblem.CONFIGURATION -> R.string.r2_dns_invalid_settings
                            DnsBenchmarkViewModel.StartProblem.HISTORY_WRITE -> R.string.r2_dns_history_failed
                            null -> R.string.r2_dns_empty
                        })
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("parametersExpanded", narrowParameters)
        outState.putBoolean("wideParameters", wideParameters)
        outState.putInt("selectedPreset", selectedPreset)
        outState.putInt("sortBy", sortBy)
        outState.putString("search", search)
        outState.putStringArrayList("families", ArrayList(families.map { it.name }))
        outState.putStringArrayList("transports", ArrayList(transports.map { it.name }))
        outState.putStringArrayList("categories", ArrayList(categories.map { it.name }))
        outState.putBoolean("onlyMajor", onlyMajor)
        outState.putBoolean("firstAddress", firstAddress)
        outState.putStringArrayList("openProviders", ArrayList(openProviders))
        outState.putStringArrayList("openEndpoints", ArrayList(openEndpoints))
        outState.putStringArrayList("openDetails", ArrayList(openDetails.flatMap { (endpoint, domain, type) ->
            listOf(endpoint, domain, type.name)
        }))
        outState.putStringArrayList("domains", ArrayList(domains))
        outState.putStringArrayList("selectedEndpoints", ArrayList(selected))
        if (::warmups.isInitialized) {
            outState.putStringArrayList("fields", ArrayList(listOf(repeats, timeout, parallel, warmups).map { it.text.toString() }))
            outState.putStringArrayList("queryTypes", ArrayList(config().types.map { it.name }))
            outState.putInt("parameterScroll", parameterScroll.scrollY)
            outState.putInt("resultScroll", resultScroll.scrollY)
            outState.putInt("providerScroll", providerScroll.scrollY)
            outState.putString("focus", (parameters.findFocus() as? AppCompatEditText)?.tag as? String)
        }
    }

    override fun onDestroyView() {
        appearanceUi = null
        activity?.findViewById<MaterialToolbar>(R.id.toolbar)?.menu?.removeGroup(R.id.dns_workspace_actions)
        super.onDestroyView()
    }

    private fun installWorkspaceActions() {
        val host = requireActivity()
        val toolbar = host.findViewById<MaterialToolbar>(R.id.toolbar)
        fun add(id: Int, label: Int, icon: Int, display: Int, click: () -> Unit): MenuItem =
            toolbar.menu.add(R.id.dns_workspace_actions, id, 0, label).apply {
                setIcon(icon)
                setShowAsAction(display)
                setOnMenuItemClickListener { click(); true }
            }
        parameterAction = add(R.id.dns_workspace_parameters, R.string.r5_dns_configure, R.drawable.ic_tune,
            MenuItem.SHOW_AS_ACTION_ALWAYS) {
            if (wide) wideParameters = !wideParameters else narrowParameters = !narrowParameters
            updatePanes()
        }
        add(R.id.dns_workspace_history, R.string.r2_dns_history, R.drawable.ic_description, MenuItem.SHOW_AS_ACTION_IF_ROOM, ::historyDialog)
        add(R.id.dns_workspace_help, R.string.r4_guide_help, R.drawable.ic_info, MenuItem.SHOW_AS_ACTION_IF_ROOM) {
            showGuideHelp(host, "dns", getText(R.string.r2_dns_intro)) { view?.isShown == true }
        }
        val hostVisible = host.findViewById<View>(R.id.r2_embedded_tab).isVisible
        toolbar.menu.setGroupVisible(R.id.dns_workspace_actions, host !is LabDashboardActivity || hostVisible)
        updatePanes()
    }

    private fun updatePanes() {
        val expanded = if (wide) wideParameters else narrowParameters
        workspace.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        if (::parameterAction.isInitialized) parameterAction.setTitle(if (expanded) R.string.r5_dns_hide_parameters else R.string.r5_dns_configure)
        parameterScroll.isVisible = wide && expanded
        parameters.isVisible = expanded
        useParameters.isVisible = !wide
        val desiredParent = if (wide) parameterScroll else results
        if (parameters.parent !== desiredParent) {
            val focused = parameters.findFocus()
            (parameters.parent as? ViewGroup)?.removeView(parameters)
            desiredParent.addView(parameters, 0)
            if (expanded) focused?.requestFocus()
        }
        parameterScroll.layoutParams = LinearLayout.LayoutParams(0, -1, 31f)
        resultScroll.layoutParams = LinearLayout.LayoutParams(if (wide) 0 else -1, -1, if (wide) 69f else 0f)
        if (wide) resizeProviderList()
    }

    private fun resizeProviderList() {
        val height = if (wide && parameterScroll.height > 0) {
            // Give the list the remaining height after measuring the actual translated controls.
            val remaining = parameterScroll.height - (parameters.height - providerScroll.height)
            remaining.coerceIn(dp(if (compactParameters) 40 else AdaptiveWorkspace.TOUCH_TARGET_DP), dp(if (compactParameters) 260 else 152))
        } else dp(152)
        if (providerScroll.layoutParams.height != height) providerScroll.updateLayoutParams { this.height = height }
    }

    private fun setupParameters(panel: LinearLayout, restored: DnsBenchmarkConfig) {
        val presets = panel.parameterCard().apply { tag = "dns-presets-panel" }
        presets.addView(row().apply {
            presetState = parameterText(getString(R.string.r10_dns_presets), 10, true)
            addView(presetState, LinearLayout.LayoutParams(0, -2, 1f))
            addView(parameterText("", 9).apply { tag = "dns-preset-name" })
        })
        val titles = listOf(R.string.r11_dns_quick_short, R.string.r11_dns_all_providers,
            R.string.r11_dns_encrypted, R.string.r11_dns_without_system, R.string.r5_dns_preset_dot,
            R.string.r11_dns_filtering, R.string.r11_dns_privacy, R.string.r10_dns_research_short)
        val buttons = titles.mapIndexed { index, title ->
            val position = index + 1
            position to parameterButton(getString(title)) { applyPreset(position) }.apply {
                tag = "dns-preset-$position"
                contentDescription = resources.getStringArray(R.array.r2_dns_presets)[position]
            }
        }
        presetButtons = buttons.toMap()
        // The three rows mirror the reference's unequal-width preset groups.
        var next = 0
        for (count in listOf(3, 2, 3)) {
            presets.parameterRow(buttons.drop(next).take(count).map { it.second })
            next += count
        }
        markPreset()

        val servers = panel.parameterCard()
        servers.addView(row().apply {
            addView(parameterText(getString(R.string.r11_dns_resolvers), 10, true),
                LinearLayout.LayoutParams(0, -2, 1f))
            resolverCount = parameterText("", 10).apply { tag = "dns-resolver-count" }
            addView(resolverCount)
        })
        filterPanel = column().apply { tag = "dns-filter-panel" }
        servers.addView(filterPanel)
        familyButtons = DnsAddressFamily.entries.associateWith { family ->
            parameterButton(family(family)) { families = families.toggled(family); renderEndpoints() }.apply {
                isCheckable = true
                contentDescription = "${getString(R.string.r2_dns_family)}: ${family(family)}"
            }
        }
        filterPanel.parameterGroup(R.string.r11_dns_address, listOf(familyButtons.values.toList()))

        transportButtons = DnsTransport.entries.associateWith(::transportButton)
        filterPanel.parameterGroup(R.string.r11_dns_transport, listOf(
            listOf(DnsTransport.UDP, DnsTransport.TCP, DnsTransport.DOT).map { transportButtons.getValue(it) },
            listOf(DnsTransport.DOH, DnsTransport.DOQ, DnsTransport.SYSTEM).map { transportButtons.getValue(it) }
        ))

        val shortLabels = resources.getStringArray(R.array.r10_dns_categories_short)
        categoryButtons = DnsProviderCategory.entries.associateWith { category ->
            parameterButton(shortLabels[category.ordinal]) { categories = categories.toggled(category); renderEndpoints() }.apply {
                isCheckable = true
                contentDescription = category(category)
            }
        }
        filterPanel.parameterGroup(R.string.r11_dns_kind, categoryButtons.values.toList().chunked(3))
        majorFilter = filterPanel.check(getString(R.string.r2_dns_major), onlyMajor) { onlyMajor = it; renderEndpoints() }
        firstFilter = filterPanel.check(getString(R.string.r2_dns_first), firstAddress) { firstAddress = it; renderEndpoints() }
        servers.addView(row().apply {
            addView(AppCompatEditText(requireContext()).apply {
                tag = "dns-provider-search"
                hint = getString(R.string.r11_dns_search_short)
                contentDescription = getText(R.string.r2_dns_search)
                textSize = if (compactParameters) 11f else 14f
                setSingleLine()
                setText(search)
                if (compactParameters) parameterInput()
                minimumHeight = dp(if (compactParameters) 24 else 48)
                doAfterTextChanged { search = it.toString().trim(); renderEndpoints() }
            }, LinearLayout.LayoutParams(0, if (compactParameters) dp(24) else -2, 1f))
            for ((label, action) in listOf<Pair<Int, () -> Unit>>(
                R.string.r2_dns_all to { selected.addAll(visibleEndpoints().map { it.id }); renderEndpoints() },
                R.string.r2_dns_none to { selected.clear(); renderEndpoints() })) {
                addView(parameterButton(getString(label), action), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(3) })
            }
        })
        selectors = column()
        providerScroll = NestedScrollView(requireContext()).apply {
            tag = "dns-provider-list"
            isVerticalScrollBarEnabled = true
            addView(selectors)
        }
        servers.addView(providerScroll, LinearLayout.LayoutParams(-1, dp(if (compactParameters) 130 else 152)).apply {
            topMargin = dp(3)
        })
        servers.addView(parameterButton(getString(R.string.r2_dns_custom), ::customDialog).apply {
            tag = "dns-custom-resolvers"
        }, LinearLayout.LayoutParams(-1, -2))
        val queries = panel.parameterCard().apply {
            tag = "dns-query-settings"
            contentDescription = getString(R.string.r11_dns_domain_catalog)
        }
        queries.addView(parameterText(getString(R.string.r11_dns_domain_catalog), 10, true))
        queries.addView(row().apply {
            domainButton = parameterButton("", ::domainsDialog)
            addView(domainButton, LinearLayout.LayoutParams(0, -2, 1f))
            a = check("A", DnsQueryType.A in restored.types) { updatePlan() }
            aaaa = check("AAAA", DnsQueryType.AAAA in restored.types) { updatePlan() }
        })
        queries.grid(if (compactParameters) 48 else 52, 4) {
            addView(number(R.string.r2_dns_repeats, restored.repeats) { repeats = it })
            addView(number(R.string.r2_dns_timeout, restored.timeoutMs, R.string.r10_dns_timeout_short) { timeout = it })
            addView(number(R.string.r2_dns_parallel, restored.parallelism, R.string.r10_dns_parallel_short) { parallel = it })
            addView(number(R.string.r2_dns_warmups, restored.warmups) { warmups = it })
        }
        plan = parameterText("", 10).apply { tag = "dns-query-volume" }
        panel.addView(plan, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(if (compactParameters) 1 else 3) })
        useParameters = panel.action(getString(R.string.r2_dns_use_parameters), false) {
            narrowParameters = false
            updatePanes()
            startRun()
        }
        renderEndpoints()
    }

    private fun parameterText(value: String, size: Int, bold: Boolean = false) = TextView(requireContext()).apply {
        text = value
        textSize = (if (compactParameters) size else size + 2).toFloat()
        includeFontPadding = !compactParameters
        setTextColor(color(if (bold) R.color.lab_text else R.color.lab_muted))
        if (bold) setTypeface(null, android.graphics.Typeface.BOLD)
    }

    private fun LinearLayout.parameterCard(): LinearLayout {
        val content = card(null, compactPadding = if (compactParameters) 3 else 6)
        return content
    }

    private fun LinearLayout.parameterRow(controls: List<View>) {
        addView(row().apply {
            controls.forEachIndexed { index, control ->
                // Give longer preset names more width instead of wrapping a row
                // and consuming the resolver viewport's vertical budget.
                val weight = if (compactParameters && control is MaterialButton)
                    control.paint.measureText(control.text.toString()) + dp(18) else 1f
                addView(control, LinearLayout.LayoutParams(0, -2, weight).apply {
                    if (index > 0) marginStart = dp(if (compactParameters) 2 else 3)
                })
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(if (compactParameters) 1 else 2) })
    }

    private fun LinearLayout.parameterGroup(title: Int, groups: List<List<View>>) {
        addView(row().apply {
            addView(parameterText(getString(title), 10), LinearLayout.LayoutParams(dp(if (compactParameters) 52 else 80), -2))
            addView(column().apply {
                groups.forEach { parameterRow(it) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(if (compactParameters) 1 else 2) })
    }

    private fun AppCompatEditText.parameterInput() {
        background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(4).toFloat()
            setColor(color(R.color.lab_surface))
            setStroke(dp(1), color(R.color.lab_border))
        }
        setPadding(dp(5), 0, dp(5), 0)
        includeFontPadding = false
    }

    private fun transportButton(transport: DnsTransport) = parameterButton(transport.label) {
        if (transport == DnsTransport.DOQ) {
            AlertDialog.Builder(requireContext()).setMessage(R.string.r2_dns_doq)
                .setPositiveButton(android.R.string.ok, null).show()
        } else {
            transports = transports.toggled(transport)
            renderEndpoints()
        }
    }.apply {
        isCheckable = transport != DnsTransport.DOQ
        if (transport == DnsTransport.DOQ) {
            contentDescription = getText(R.string.r2_dns_doq)
            TooltipCompat.setTooltipText(this, contentDescription)
        }
    }

    private fun setupResults(panel: LinearLayout) {
        panel.addView(row().apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            reset = action(getString(R.string.r2_dns_reset), true) {
                AlertDialog.Builder(requireContext()).setMessage(R.string.r2_dns_reset_message)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok) { _, _ -> model.openHistory(null) }.show()
            }
            stop = action(getString(R.string.r2_dns_stop), true) { model.stop() }
            start = action(getString(R.string.r5_dns_start), true) { startRun() }.apply {
                backgroundTintList = android.content.res.ColorStateList.valueOf(color(R.color.lab_accent))
                setTextColor(color(R.color.lab_background))
            }
        })
        status = panel.label("", 14).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        activityTime = panel.label("", 12, R.color.lab_muted).apply { isVisible = false }
        progress = LinearProgressIndicator(requireContext()).apply {
            trackColor = color(R.color.lab_border)
            setIndicatorColor(color(R.color.lab_accent))
            isVisible = false
        }
        panel.addView(progress, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        failure = panel.label("", 14, R.color.lab_muted).apply { isVisible = false }
        graphSummary = column().also { panel.addView(it) }
        val chart = panel.card(getString(R.string.r5_dns_latency_title), 16)
        chart.addView(row().apply {
            csv = action("CSV", true) { export(false) }
            json = action("JSON", true) { export(true) }
            spinner(resources.getStringArray(R.array.r2_dns_sorts).toList()).apply {
                setSelection(sortBy)
                onItemSelectedListener = selection { sortBy = it; renderResults(model.run.value) }
            }
        })
        resultList = column()
        chart.addView(resultList)
        graphLegend = chart.label(getString(R.string.r5_dns_latency_legend), 11, R.color.lab_muted)
    }

    private fun markPreset() {
        presetButtons.forEach { (id, button) ->
            button.isSelected = id == selectedPreset
            button.setTypeface(button.typeface, if (button.isSelected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            button.strokeWidth = dp(if (button.isSelected) 2 else 1)
        }
        val selectedName = resources.getStringArray(R.array.r2_dns_presets).getOrNull(selectedPreset).orEmpty()
        presetState.contentDescription = getString(R.string.r10_dns_presets) + ": " + selectedName
        (presetState.parent as? View)?.findViewWithTag<TextView>("dns-preset-name")?.text =
            presetButtons[selectedPreset]?.text ?: selectedName
    }

    private fun applyPreset(position: Int) {
        val catalog = DnsBenchmarkCatalog.endpoints
        val endpoints = when (position) {
            1 -> DnsBenchmarkCatalog.quick
            2 -> catalog.filter { it.firstAddress }.map { it.id }
            3 -> catalog.filter { it.firstAddress && it.transport in setOf(DnsTransport.DOT, DnsTransport.DOH) }.map { it.id }
            4 -> catalog.filter { it.firstAddress && it.transport != DnsTransport.SYSTEM }.map { it.id }
            5 -> catalog.filter { it.firstAddress && it.transport == DnsTransport.DOT }.map { it.id }
            6 -> catalog.filter { it.firstAddress && DnsProviderCategory.FILTERING in it.categories }.map { it.id }
            7 -> catalog.filter { it.firstAddress && DnsProviderCategory.PRIVATE in it.categories }.map { it.id }
            8 -> {
                val research = researchConfiguration()
                configureResearchFilters()
                domains = research.domains
                a.isChecked = true
                aaaa.isChecked = false
                repeats.setText(research.repeats.toString())
                timeout.setText(research.timeoutMs.toString())
                parallel.setText(research.parallelism.toString())
                warmups.setText(research.warmups.toString())
                research.endpoints.map { it.id }
            }
            else -> return
        }
        if (position != 8) {
            val matching = catalog.filter { it.id in endpoints }
            transports = matching.map { it.transport }.toSet()
            families = matching.map { it.family }.toSet()
            categories = DnsProviderCategory.entries.toSet()
            onlyMajor = false
            firstAddress = false
        }
        selectedPreset = position
        markPreset()
        selected.clear()
        selected.addAll(endpoints)
        majorFilter.isChecked = onlyMajor
        firstFilter.isChecked = firstAddress
        renderEndpoints()
    }

    private fun researchConfiguration(): DnsBenchmarkConfig {
        val source = resources.assets.open("dns/research.txt").bufferedReader().use { it.readText() }
        return DnsBenchmarkCatalog.research(ResourceList.parse(source, ResourceKind.HOST).entries)
    }

    private fun configureResearchFilters() {
        transports = setOf(DnsTransport.DOT)
        families = setOf(DnsAddressFamily.IPV4)
        categories = DnsBenchmarkCatalog.researchCategories
        onlyMajor = false
        firstAddress = true
    }

    private fun config(): DnsBenchmarkConfig = DnsBenchmarkConfig(
        (DnsBenchmarkCatalog.endpoints + custom).filter { it.id in selected },
        domains,
        listOfNotNull(DnsQueryType.A.takeIf { a.isChecked }, DnsQueryType.AAAA.takeIf { aaaa.isChecked }),
        repeats.text.toString().toIntOrNull() ?: 0,
        timeout.text.toString().toIntOrNull() ?: 0,
        parallel.text.toString().toIntOrNull() ?: 0,
        warmups.text.toString().toIntOrNull() ?: -1,
    )

    private fun startRun() {
        val config = config()
        if (!config.valid) {
            Toast.makeText(requireContext(), R.string.r2_dns_invalid_settings, Toast.LENGTH_LONG).show()
            return
        }
        model.start(config)
    }

    private fun updatePlan() {
        if (!::plan.isInitialized || !::domainButton.isInitialized || !::warmups.isInitialized) return
        domainButton.text = getString(R.string.r2_dns_domain_count, domains.size)
        val config = config()
        plan.text = getString(R.string.r10_dns_query_volume, config.endpoints.size, config.plannedMain.coerceAtLeast(0),
            config.plannedWarmup.coerceAtLeast(0))
    }

    private fun visibleEndpoints(): List<DnsEndpoint> = (DnsBenchmarkCatalog.endpoints + custom).filter { endpoint ->
        endpoint.transport in transports && endpoint.family in families && endpoint.categories.any(categories::contains) &&
            (!onlyMajor || endpoint.major) && (!firstAddress || endpoint.firstAddress) &&
            (endpoint.provider.contains(search, true) || endpoint.endpoint.contains(search, true))
    }

    private fun renderEndpoints() {
        if (!::selectors.isInitialized) return
        familyButtons.forEach { (type, button) -> button.isChecked = type in families }
        transportButtons.forEach { (type, button) -> button.isChecked = type in transports }
        categoryButtons.forEach { (type, button) -> button.isChecked = type in categories }
        selectors.removeAllViews()
        val visible = visibleEndpoints()
        resolverCount.text = getString(R.string.r11_dns_resolver_count, visible.count { it.id in selected }, visible.size)
        val groups = visible.groupBy { it.provider }.toList().partition { (_, endpoints) -> endpoints.any { it.major } }
        renderProviderGroup(R.string.r2_dns_major, groups.first)
        renderProviderGroup(R.string.r10_dns_other_providers, groups.second)
        updatePlan()
    }

    private fun renderProviderGroup(title: Int, groups: List<Pair<String, List<DnsEndpoint>>>) {
        if (groups.isEmpty()) return
        selectors.addView(parameterText(getString(title), 10, true).apply {
            setBackgroundColor(color(R.color.lab_background))
            setPadding(dp(4), dp(3), dp(4), dp(3))
        })
        for ((provider, group) in groups) {
            val name = if (group.singleOrNull()?.transport == DnsTransport.SYSTEM) getString(R.string.dns_system) else provider
            val expanded = provider in openProviders
            val count = group.count { it.id in selected }
            selectors.addView(row().apply {
                check("", count == group.size) { enabled ->
                    if (enabled) selected.addAll(group.map { it.id }) else selected.removeAll(group.map { it.id }.toSet())
                    renderEndpoints()
                }.apply { contentDescription = "$name · $count/${group.size}" }
                addView(TextView(context).apply {
                    text = "${if (expanded) "▾" else "▸"}  $name"
                    textSize = if (compactParameters) 11f else 12f
                    gravity = Gravity.CENTER_VERTICAL
                    includeFontPadding = !compactParameters
                    minimumHeight = dp(if (compactParameters) 24 else AdaptiveWorkspace.TOUCH_TARGET_DP)
                    setTextColor(color(R.color.lab_text))
                    contentDescription = getString(if (expanded) R.string.r10_dns_collapse_provider else R.string.r10_dns_expand_provider, name)
                    setOnClickListener {
                        if (!openProviders.add(provider)) openProviders.remove(provider)
                        renderEndpoints()
                    }
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(TextView(context).apply {
                    text = group.map { it.transport.label }.distinct().joinToString("/")
                    textSize = 10f
                    setTextColor(color(R.color.lab_accent))
                    background = tokens().surface()
                    setPadding(dp(4), dp(2), dp(4), dp(2))
                }, LinearLayout.LayoutParams(-2, -2))
                addView(parameterText("$count/${group.size}", 10).apply {
                    gravity = Gravity.END
                    setPadding(dp(4), 0, dp(3), 0)
                }, LinearLayout.LayoutParams(-2, -2))
            }.apply { tag = "dns-provider-$provider" })
            if (compactParameters) selectors.addView(View(requireContext()).apply {
                setBackgroundColor(color(R.color.lab_border))
            }, LinearLayout.LayoutParams(-1, dp(1)))
            if (provider in openProviders) for (endpoint in group) {
                selectors.check(endpointLabel(endpoint), endpoint.id in selected) {
                    if (it) selected.add(endpoint.id) else selected.remove(endpoint.id)
                    renderEndpoints()
                }
            }
        }
    }

    private fun endpointLabel(endpoint: DnsEndpoint): String =
        if (endpoint.transport == DnsTransport.SYSTEM) getString(R.string.dns_system)
        else "${endpoint.transport.label} · ${endpoint.endpoint} · ${family(endpoint.family)}"

    private fun family(family: DnsAddressFamily): String = when (family) {
        DnsAddressFamily.IPV4 -> "IPv4"
        DnsAddressFamily.IPV6 -> "IPv6"
        DnsAddressFamily.AUTOMATIC -> getString(R.string.r2_dns_address_auto)
    }

    private fun category(value: DnsProviderCategory): String =
        resources.getStringArray(R.array.r2_dns_categories)[value.ordinal]

    private fun <T> Set<T>.toggled(value: T): Set<T> = if (value in this) this - value else this + value

    private fun domainsDialog() {
        val field = resourceListEditor(requireContext(), domains.joinToString("\n")).apply {
            hint = getString(R.string.r2_dns_domain_hint)
        }
        val popup = AlertDialog.Builder(requireContext()).setTitle(R.string.r2_dns_domains)
            .setView(column(16).apply { addView(field) })
            .setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok, null).create()
        popup.setOnShowListener {
            popup.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val parsed = ResourceList.parse(field.text.toString(), ResourceKind.HOST)
                when {
                    parsed.invalidLines.isNotEmpty() -> field.error =
                        getString(R.string.r2_dns_invalid_lines, parsed.invalidLines.joinToString(", "))
                    parsed.entries.isEmpty() -> field.error = getString(R.string.r2_dns_domain_hint)
                    else -> { domains = parsed.entries; updatePlan(); popup.dismiss() }
                }
            }
        }
        popup.show()
    }

    private fun customDialog() {
        val body = column(16)
        val transportOptions = listOf(DnsTransport.UDP, DnsTransport.TCP, DnsTransport.DOT, DnsTransport.DOH)
        val transport = body.spinner(transportOptions.map { it.label })
        val address = AppCompatEditText(requireContext()).apply { setSingleLine(); setHint(R.string.r2_dns_custom_endpoint) }
        val tlsName = AppCompatEditText(requireContext()).apply { setSingleLine(); setHint(R.string.r2_dns_tls_hostname) }
        body.addView(address)
        body.addView(tlsName)
        if (custom.isNotEmpty()) body.action(getString(R.string.r2_dns_remove_custom), false) {
            AlertDialog.Builder(requireContext()).setTitle(R.string.r2_dns_remove_custom)
                .setItems(custom.map(::endpointLabel).toTypedArray()) { _, index ->
                    selected.remove(custom[index].id)
                    custom = custom.filterIndexed { i, _ -> i != index }
                    model.saveCustomEndpoints(custom)
                    renderEndpoints()
                }.show()
        }
        val popup = AlertDialog.Builder(requireContext()).setTitle(R.string.r2_dns_custom)
            .setView(body).setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null).create()
        popup.setOnShowListener {
            popup.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val server = DnsEndpoint.custom(transportOptions[transport.selectedItemPosition],
                    address.text.toString(), tlsName.text.toString())
                if (server == null) address.error = getString(R.string.r2_dns_bad_endpoint)
                else {
                    custom = custom + server
                    model.saveCustomEndpoints(custom)
                    selected.add(server.id)
                    openProviders.add(server.provider)
                    renderEndpoints()
                    popup.dismiss()
                }
            }
        }
        popup.show()
    }

    private fun renderResults(run: DnsBenchmarkRun?) {
        if (!::resultList.isInitialized) return
        val running = run?.status == DnsRunStatus.RUNNING
        start.isEnabled = !running
        stop.isEnabled = running
        reset.isEnabled = run != null && !running
        csv.isEnabled = run != null && !running
        json.isEnabled = csv.isEnabled
        resultList.removeAllViews()
        graphLegend.isVisible = run != null
        graphSummary.removeAllViews()
        renderHeartbeat(run)
        if (run == null) {
            progress.renderOperationProgress(false, 0, null)
            status.setTextColor(color(R.color.lab_muted))
            status.setText(R.string.r2_dns_empty)
            renderOverview(emptyList(), 0, null)
            return
        }
        val state = when (run.status) {
            DnsRunStatus.RUNNING -> R.string.r2_diag_in_progress
            DnsRunStatus.COMPLETED -> R.string.r2_diag_complete
            DnsRunStatus.STOPPED -> R.string.r2_diag_stopped
            DnsRunStatus.NETWORK_CHANGED -> R.string.lab_dns_network_change
            DnsRunStatus.FAILED -> R.string.r2_diag_failed
        }
        status.setTextColor(color(when (run.status) {
            DnsRunStatus.RUNNING -> R.color.lab_accent
            DnsRunStatus.COMPLETED -> R.color.lab_success
            DnsRunStatus.FAILED -> R.color.r2_danger
            DnsRunStatus.STOPPED, DnsRunStatus.NETWORK_CHANGED -> R.color.lab_muted
        }))
        val statusText = listOf(getString(state), routeLabel(run.route.transport), run.route.carrier,
            run.route.appMode).filterNotNull().joinToString(" · ")
        if (status.text.toString() != statusText) status.text = statusText
        val measured = run.observations.filterNot { it.warmup }
        progress.renderOperationProgress(running, measured.size.toLong(), run.config.plannedMain)
        val perResolver = measured.groupBy { it.endpointId }
        val rows = run.config.endpoints.map { it to DnsSummary.measured(perResolver[it.id].orEmpty()) }
        val ranked = when (sortBy) {
            1 -> rows.sortedBy { it.second.latency?.p95Ms ?: Long.MAX_VALUE }
            2 -> rows.sortedByDescending { it.second.reliability ?: -1.0 }
            else -> rows.sortedBy { it.second.latency?.p50Ms ?: Long.MAX_VALUE }
        }
        renderOverview(rows, measured.size, run.config.plannedMain)

        val scaleEnd = rows.maxOfOrNull { (_, summary) -> summary.addresses.maxOfOrNull { it.elapsedMs } ?: 0L } ?: 0L
        if (scaleEnd > 0) resultList.addView(row().apply {
            addView(View(context), LinearLayout.LayoutParams(0, 0, 38f))
            addView(DnsDistributionView(context, null, scaleEnd), LinearLayout.LayoutParams(0, dp(22), 43f))
            addView(percentileColumns("P50", "P95"), LinearLayout.LayoutParams(0, -2, 19f))
        })
        for ((endpoint, summary) in ranked) {
            val card = column()
            val stats = summary.latency
            val header = row().apply {
                minimumHeight = dp(50)
                addView(column().apply {
                    label(endpoint.provider, 13).setTypeface(null, android.graphics.Typeface.BOLD)
                    label(endpointLabel(endpoint), 11, R.color.lab_muted)
                }, LinearLayout.LayoutParams(0, -2, 38f))
                addView(DnsDistributionView(context, summary, scaleEnd), LinearLayout.LayoutParams(0, dp(44), 43f))
                addView(percentileColumns(stats?.p50Ms?.toString() ?: "—", stats?.p95Ms?.toString() ?: "—"),
                    LinearLayout.LayoutParams(0, -2, 19f))
                if (summary.measurements.isNotEmpty()) {
                    contentDescription = getString(R.string.r5_dns_latency_row, endpoint.provider,
                        endpointLabel(endpoint), stats?.p50Ms?.toString() ?: "—", stats?.p95Ms?.toString() ?: "—")
                    setOnClickListener {
                        if (!openEndpoints.add(endpoint.id)) openEndpoints.remove(endpoint.id)
                        renderResults(run)
                    }
                }
            }
            card.addView(header)
            if (summary.measurements.isNotEmpty() && summary.addresses.size != summary.measurements.size) {
                card.label(getString(R.string.r5_dns_latency_failed, summary.measurements.size - summary.addresses.size),
                    11, R.color.lab_muted)
            }
            card.addView(View(requireContext()).apply { setBackgroundColor(color(R.color.lab_border)) },
                LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(5) })
            resultList.addView(card)
            if (endpoint.id in openEndpoints) {
                for ((key, samples) in summary.measurements.groupBy { it.domain to it.type }) {
                    val expanded = Triple(endpoint.id, key.first, key.second)
                    val details = DnsSummary.measured(samples)
                    card.action("${key.first} · ${key.second} · ${details.addresses.size}/${samples.size}", false) {
                        if (!openDetails.add(expanded)) openDetails.remove(expanded)
                        renderResults(run)
                    }
                    if (expanded in openDetails) {
                        details.latency?.let { card.label(getString(R.string.lab_dns_percentiles, it.p50Ms, it.p95Ms), 13) }
                        samples.forEach { card.label("#${it.attempt} · ${outcomeLabel(it)} · " +
                            getString(R.string.r2_diag_ms, it.elapsedMs), 12, R.color.lab_muted) }
                    }
                }
            }
        }
    }

    private fun renderHeartbeat(run: DnsBenchmarkRun?) {
        val latest = DnsRunEvidence.current?.takeIf {
            run?.status == DnsRunStatus.RUNNING && it.startedAtMs == run.timestamp && it.execution == DnsRunStatus.RUNNING
        }
        activityTime.isVisible = latest != null
        if (latest == null || run == null) return
        // Allow two per-query deadlines and more than the controller's 450 ms publishing window.
        val stale = System.currentTimeMillis() - latest.capturedAtMs > 2L * run.config.timeoutMs + 1_000L
        val message = getString(if (stale) R.string.r10_dns_no_recent_events else R.string.r10_dns_latest_event,
            DateFormat.getTimeInstance().format(Date(latest.capturedAtMs)))
        if (activityTime.text.toString() != message) activityTime.text = message
    }

    private fun percentileColumns(p50: String, p95: String): LinearLayout = row().apply {
        listOf(p50, p95).forEach { value ->
            addView(TextView(context).apply {
                text = value
                textSize = 11f
                setTextColor(color(R.color.lab_text))
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun renderOverview(rows: List<Pair<DnsEndpoint, DnsSummary>>, measured: Int, planned: Long?) {
        val tested = rows.filter { it.second.measurements.isNotEmpty() }
        val fastest = tested.filter { it.second.latency != null }.minByOrNull { it.second.latency!!.p50Ms }
        val reliable = tested.filter { it.second.reliability != null }.maxByOrNull { it.second.reliability!! }
        val cards = listOf(
            Triple(R.string.r5_dns_kpi_median, fastest?.second?.latency?.p50Ms?.let { getString(R.string.r2_diag_ms, it) }, fastest?.first?.provider),
            Triple(R.string.r5_dns_kpi_reliability, reliable?.let { percent(it.second.reliability) },
                reliable?.let { "${it.first.provider} · ${it.second.addresses.size}/${it.second.measurements.size}" }),
            Triple(R.string.r5_dns_kpi_done, planned?.let { getString(R.string.r2_diag_count, measured, it) }, null),
            Triple(R.string.r5_dns_kpi_silent, tested.takeIf { it.isNotEmpty() }?.let {
                getString(R.string.r2_diag_count, it.count { (_, summary) -> summary.protocolResponses == 0 }, it.size)
            }, null),
        )
        val columns = kpiColumns
        cards.chunked(columns).forEach { entries ->
            graphSummary.addView(row().apply {
                gravity = Gravity.TOP
                entries.forEach { (title, value, caption) ->
                    val tile = column()
                    addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(4) })
                    tile.card(getString(title), 14).apply {
                        label(value ?: "—", 22, R.color.lab_accent).setTypeface(null, android.graphics.Typeface.BOLD)
                        caption?.let { label(it, 12, R.color.lab_muted) }
                    }
                }
                repeat(columns - entries.size) { addView(View(context), LinearLayout.LayoutParams(0, 0, 1f)) }
            })
        }
    }

    private fun outcomeLabel(sample: DnsObservation): String = when (sample.outcome) {
        DnsOutcome.ADDRESS -> getString(R.string.r2_dns_address_answer)
        DnsOutcome.NODATA -> getString(R.string.lab_dns_response_empty)
        DnsOutcome.NXDOMAIN -> "NXDOMAIN"
        DnsOutcome.RCODE -> getString(R.string.lab_dns_response_code, sample.rcode ?: 0)
        DnsOutcome.TIMEOUT -> getString(R.string.lab_dns_response_timeout)
        DnsOutcome.CERTIFICATE -> getString(R.string.ne_certificate)
        DnsOutcome.TRANSPORT -> getString(R.string.ne_io)
        DnsOutcome.MALFORMED -> getString(R.string.ne_bad_response)
    }

    private fun routeLabel(type: DnsRouteType) = getString(when (type) {
        DnsRouteType.WIFI -> R.string.r2_diag_wifi
        DnsRouteType.CELLULAR -> R.string.r2_diag_cellular
        DnsRouteType.ETHERNET -> R.string.r2_diag_ethernet
        DnsRouteType.VPN -> R.string.r2_diag_vpn
        DnsRouteType.OTHER -> R.string.r2_diag_other
    })

    private fun percent(value: Double?): String = value?.let { NumberFormat.getPercentInstance().format(it) } ?: "—"

    private fun historyDialog() {
        val history = model.history.value
        if (history.isEmpty()) {
            Toast.makeText(requireContext(), R.string.r2_dns_empty, Toast.LENGTH_SHORT).show()
            return
        }
        val formatter = DateFormat.getDateTimeInstance()
        AlertDialog.Builder(requireContext()).setTitle(R.string.r2_dns_history).setItems(
            history.map { "${formatter.format(Date(it.timestamp))} · ${routeLabel(it.route.transport)}" }.toTypedArray()
        ) { _, index -> model.openHistory(history[index]) }.show()
    }

    private fun export(formatJson: Boolean) {
        val run = model.run.value ?: return
        if (model.pendingExport != null) return
        model.pendingExport = run to formatJson
        try {
            if (formatJson) createJson.launch("netevolve-dns.json") else createCsv.launch("netevolve-dns.csv")
        } catch (_: android.content.ActivityNotFoundException) {
            model.pendingExport = null
            Toast.makeText(requireContext(), R.string.r2_diag_save_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun writeExport(uri: Uri?) {
        val request = model.pendingExport
        model.pendingExport = null
        if (uri == null || request == null) return
        val context = requireContext().applicationContext
        lifecycleScope.launch {
            val written = withContext(Dispatchers.IO) {
                runCatching {
                    val (run, json) = request
                    val report = if (json) Gson().toJson(run) else run.toCsv()
                    checkNotNull(context.contentResolver.openOutputStream(uri)).bufferedWriter().use { it.write(report) }
                }.isSuccess
            }
            Toast.makeText(context, if (written) R.string.r2_diag_saved else R.string.r2_diag_save_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun column(padding: Int = 0) = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.VERTICAL
        val inset = dp((activity as? BaseActivity)?.activeAppearance?.spacing(padding) ?: padding)
        setPadding(inset, inset, inset, inset)
    }

    private fun row() = LinearLayout(requireContext()).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun scroll(child: View) = NestedScrollView(requireContext()).apply { addView(child); isFillViewport = true }
    private fun dp(value: Int) = (resources.displayMetrics.density * value + .5f).toInt()
    private fun color(id: Int) = tokens().color(id)

    private fun LinearLayout.label(value: String, size: Int, tint: Int = R.color.lab_text): TextView =
        TextView(context).also {
            it.text = value
            it.textSize = size.toFloat()
            it.setTextColor(color(tint))
            addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        }

    private fun LinearLayout.card(title: String?, titleSize: Int = 18, compactPadding: Int = 6): LinearLayout {
        val compact = title == null
        val body = column(if (compact) compactPadding else 10)
        if (title != null) body.label(title, titleSize).setTypeface(null, android.graphics.Typeface.BOLD)
        val card = MaterialCardView(context).apply {
            val radiusDp = (activity as? BaseActivity)?.activeAppearance?.cornerDp ?: 13
            radius = dp(if (radiusDp == 13) 12 else radiusDp).toFloat()
            cardElevation = 0f
            strokeColor = color(R.color.lab_border)
            strokeWidth = dp(1)
            setCardBackgroundColor(tokens().panelColor(R.color.lab_surface))
            addView(body)
        }
        addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(if (compact) 4 else 7) })
        return body
    }

    private fun LinearLayout.grid(cellDp: Int, columns: Int, build: AdaptiveControlGrid.() -> Unit) {
        addView(AdaptiveControlGrid(context, cellDp, columns).apply(build), LinearLayout.LayoutParams(-1, -2))
    }

    private fun button(value: String, click: () -> Unit): MaterialButton =
        MaterialButton(requireContext(), null, com.google.android.material.R.attr.materialButtonOutlinedStyle).also {
            it.text = value
            it.isAllCaps = false
            it.minHeight = dp(AdaptiveWorkspace.TOUCH_TARGET_DP)
            it.minimumHeight = it.minHeight
            it.minWidth = dp(AdaptiveWorkspace.TOUCH_TARGET_DP)
            it.setPaddingRelative(dp(4), it.paddingTop, dp(4), it.paddingBottom)
            it.setOnClickListener { click() }
        }

    private fun parameterButton(value: String, click: () -> Unit): MaterialButton =
        button(value, click).apply {
            cornerRadius = dp(4)
            insetTop = 0
            insetBottom = 0
            setPaddingRelative(dp(4), dp(2), dp(4), dp(2))
            if (compactParameters) {
                minHeight = dp(20)
                minimumHeight = dp(20)
                minWidth = 0
                minimumWidth = 0
                textSize = 10f
                letterSpacing = 0f
                includeFontPadding = false
                setPaddingRelative(dp(3), 0, dp(3), 0)
                setSingleLine()
                strokeColor = android.content.res.ColorStateList.valueOf(color(R.color.lab_border))
                backgroundTintList = android.content.res.ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf(android.R.attr.state_selected), intArrayOf()),
                    intArrayOf(color(R.color.r2_highlight_surface), color(R.color.r2_highlight_surface), color(R.color.lab_surface)))
            }
        }

    private fun LinearLayout.action(value: String, perRow: Boolean, click: () -> Unit): MaterialButton =
        button(value, click).also {
            addView(it, LinearLayout.LayoutParams(if (perRow) 0 else -1, -2, if (perRow) 1f else 0f))
        }

    private fun LinearLayout.check(value: String, checked: Boolean, weighted: Boolean = false, change: (Boolean) -> Unit): CheckBox =
        CheckBox(context).also {
            it.text = value
            it.minimumHeight = dp(if (compactParameters) 22 else AdaptiveWorkspace.TOUCH_TARGET_DP)
            it.minimumWidth = dp(if (compactParameters) 24 else AdaptiveWorkspace.TOUCH_TARGET_DP)
            if (compactParameters) {
                it.textSize = 11f
                it.includeFontPadding = false
                it.gravity = Gravity.CENTER_VERTICAL
                it.setPadding(0, 0, dp(3), 0)
            }
            it.isChecked = checked
            it.setOnCheckedChangeListener { _, selected -> change(selected) }
            // The platform checkbox drawable normally imposes a 32dp row
            // even after minimumHeight is lowered. Use the actual compact row.
            addView(it, LinearLayout.LayoutParams(if (weighted) 0 else -2,
                if (compactParameters) dp(22) else -2, if (weighted) 1f else 0f))
        }

    private fun number(label: Int, value: Int, captionLabel: Int = label, bind: (AppCompatEditText) -> Unit): LinearLayout {
        val field = column().apply { setPadding(dp(3), 0, dp(3), 0) }
        val caption = if (compactParameters) parameterText(getString(captionLabel), 10).also { field.addView(it) }
            else field.label(getString(captionLabel), 12)
        val input = AppCompatEditText(field.context).apply {
            id = View.generateViewId()
            tag = "dns-field-$label"
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine()
            setText(value.toString())
            if (compactParameters) {
                textSize = 12f
                parameterInput()
            }
            doAfterTextChanged { updatePlan() }
        }
        caption.labelFor = input.id
        if (label != captionLabel) caption.contentDescription = getText(label)
        field.addView(input, LinearLayout.LayoutParams(-1, dp(if (compactParameters) 24 else 48)))
        bind(input)
        return field
    }

    private fun LinearLayout.spinner(options: List<String>): Spinner = Spinner(context).also {
        it.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, options)
        addView(it, LinearLayout.LayoutParams(if (orientation == LinearLayout.HORIZONTAL) 0 else -1, dp(48),
            if (orientation == LinearLayout.HORIZONTAL) 1f else 0f))
    }

    private fun selection(change: (Int) -> Unit) = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = change(position)
        override fun onNothingSelected(parent: AdapterView<*>?) = Unit
    }
}
