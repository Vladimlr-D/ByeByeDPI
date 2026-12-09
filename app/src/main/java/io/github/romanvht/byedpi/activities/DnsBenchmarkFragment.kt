package io.github.romanvht.byedpi.activities

import io.github.romanvht.byedpi.ui.guideHelp
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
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
import io.github.romanvht.byedpi.lab.DnsRunStatus
import io.github.romanvht.byedpi.lab.DnsSummary
import io.github.romanvht.byedpi.lab.DnsTransport
import io.github.romanvht.byedpi.lab.ResourceKind
import io.github.romanvht.byedpi.lab.ResourceList
import io.github.romanvht.byedpi.lab.resourceListEditor
import io.github.romanvht.byedpi.lab.toCsv
import io.github.romanvht.byedpi.utility.getPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

class DnsBenchmarkFragment : Fragment() {
    private lateinit var model: DnsBenchmarkViewModel
    private lateinit var workspace: LinearLayout
    private lateinit var parameterScroll: ScrollView
    private lateinit var parameters: LinearLayout
    private lateinit var results: LinearLayout
    private lateinit var resultScroll: ScrollView
    private lateinit var selectors: LinearLayout
    private lateinit var resultList: LinearLayout
    private lateinit var graphSummary: LinearLayout
    private lateinit var graphLegend: TextView
    private lateinit var presetButtons: Map<Int, MaterialButton>
    private lateinit var reset: MaterialButton
    private lateinit var plan: TextView
    private lateinit var status: TextView
    private lateinit var failure: TextView
    private lateinit var domainButton: MaterialButton
    private lateinit var parameterButton: MaterialButton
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
    private var wide = false
    private var selectedPreset = 0
    private var sortBy = 0
    private var search = ""
    private var pendingExport: String? = null
    private val createCsv = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv"), ::writeExport)
    private val createJson = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json"), ::writeExport)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        model = ViewModelProvider(requireActivity())[DnsBenchmarkViewModel::class.java]
        val root = column().apply { setBackgroundColor(color(R.color.lab_background)) }
        narrowParameters = state?.getBoolean("parametersExpanded") ?: narrowParameters
        selectedPreset = state?.getInt("selectedPreset") ?: selectedPreset
        root.addView(row().apply {
            setPadding(dp(12), 0, dp(12), 0)
            val subheading = TextView(context).apply {
                setText(R.string.r2_dns_intro)
                setTextColor(color(R.color.lab_muted))
                textSize = 13f
            }
            addView(subheading, LinearLayout.LayoutParams(0, -2, 1f))
            val history = androidx.appcompat.widget.AppCompatButton(context, null, android.R.attr.borderlessButtonStyle).apply {
                setText(R.string.r2_dns_history)
                isAllCaps = false
                setTextColor(color(R.color.lab_accent))
                setOnClickListener { historyDialog() }
            }
            addView(history, LinearLayout.LayoutParams(-2, -2))
        }, LinearLayout.LayoutParams(-1, -2))
        root.addView(column().apply {
            setPadding(dp(12), 0, dp(12), 0)
            parameterButton = action(getString(R.string.r5_dns_configure), false) {
                narrowParameters = !narrowParameters
                updatePanes()
            }.apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL }
        })

        workspace = LinearLayout(requireContext())
        root.addView(workspace, LinearLayout.LayoutParams(-1, 0, 1f))
        parameters = column(12)
        results = column(12)
        parameterScroll = ScrollView(requireContext()).apply {
            tag = "dns-parameters"
            isFillViewport = true
        }
        resultScroll = scroll(results)
        workspace.addView(parameterScroll)
        workspace.addView(resultScroll)
        val saved = model.savedConfiguration()
        custom = model.customEndpoints()
        val restored = saved ?: researchConfiguration().also {
            configureResearchFilters()
            selectedPreset = 8
        }
        domains = restored.domains
        selected.clear()
        selected.addAll(restored.endpoints.map { it.id })
        setupParameters(parameters, restored)
        setupResults(results)
        root.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) {
                val newWide = right - left >= dp(720)
                if (wide != newWide) {
                    wide = newWide
                    updatePanes()
                    renderResults(model.run.value)
                }
            }
        }
        updatePanes()
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { model.run.collect(::renderResults) }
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
        outState.putInt("selectedPreset", selectedPreset)
    }

    private fun updatePanes() {
        workspace.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        parameterButton.isVisible = !wide
        parameterButton.setText(if (narrowParameters) R.string.r5_dns_hide_parameters else R.string.r5_dns_configure)
        parameterScroll.isVisible = wide
        parameters.isVisible = wide || narrowParameters
        val desiredParent = if (wide) parameterScroll else results
        if (parameters.parent !== desiredParent) {
            (parameters.parent as? ViewGroup)?.removeView(parameters)
            desiredParent.addView(parameters, 0)
        }
        parameterScroll.layoutParams = LinearLayout.LayoutParams(0, -1, 31f)
        resultScroll.layoutParams = LinearLayout.LayoutParams(if (wide) 0 else -1, -1, if (wide) 69f else 0f)
    }

    private fun setupParameters(panel: LinearLayout, restored: DnsBenchmarkConfig?) {
        panel.heading(getString(R.string.r2_dns_parameters))
        panel.addView(guideHelp(requireActivity(), "dns"))
        val labels = mapOf(
            8 to R.string.r5_dns_preset_research, 1 to R.string.r5_dns_preset_quick,
            4 to R.string.r5_dns_preset_all, 5 to R.string.r5_dns_preset_dot,
        )
        val presets = panel.card(getString(R.string.r10_dns_presets), 15)
        val buttons = mutableMapOf<Int, MaterialButton>()
        labels.entries.chunked(2).forEach { entries ->
            presets.addView(row().apply {
                entries.forEach { (id, label) ->
                    buttons[id] = action(getString(label), true) { applyPreset(id) }
                }
            })
        }
        presetButtons = buttons
        markPreset()
        val preset = presets.spinner(resources.getStringArray(R.array.r2_dns_presets).toList())
        val servers = panel.card(getString(R.string.r2_dns_resolvers), 15)
        servers.addView(row().apply {
            action(getString(R.string.r2_dns_family), true) {
                choices(R.string.r2_dns_family, DnsAddressFamily.entries, families, ::family) { families = it; renderEndpoints() }
            }
            action(getString(R.string.r2_dns_transport), true) {
                choices(R.string.r2_dns_transport, DnsTransport.entries.filterNot { it == DnsTransport.DOQ },
                    transports, { it.label }) { transports = it; renderEndpoints() }
            }
        })
        servers.action(getString(R.string.r2_dns_category), false) {
            choices(R.string.r2_dns_category, DnsProviderCategory.entries, categories, ::category) { categories = it; renderEndpoints() }
        }
        servers.label(getString(R.string.r2_dns_doq), 12, R.color.lab_muted)
        majorFilter = servers.check(getString(R.string.r2_dns_major), onlyMajor) { onlyMajor = it; renderEndpoints() }
        firstFilter = servers.check(getString(R.string.r2_dns_first), firstAddress) { firstAddress = it; renderEndpoints() }
        servers.addView(AppCompatEditText(requireContext()).apply {
            hint = getString(R.string.r2_dns_search)
            setSingleLine()
            doAfterTextChanged { search = it.toString().trim(); renderEndpoints() }
        }, LinearLayout.LayoutParams(-1, -2))
        servers.addView(row().apply {
            action(getString(R.string.r2_dns_all), true) { selected.addAll(visibleEndpoints().map { it.id }); renderEndpoints() }
            action(getString(R.string.r2_dns_none), true) { selected.clear(); renderEndpoints() }
        })
        selectors = column()
        servers.addView(selectors)
        servers.action(getString(R.string.r2_dns_custom), false) { customDialog() }
        val queries = panel.card(getString(R.string.r10_dns_queries), 15)
        queries.addView(row().apply {
            domainButton = action("", perRow = true) { domainsDialog() }
            action(getString(R.string.r2_dns_research_domains), true) { applyPreset(8) }
        })
        queries.addView(row().apply {
            a = check("A", restored?.types?.contains(DnsQueryType.A) ?: true) { updatePlan() }
            aaaa = check("AAAA", restored?.types?.contains(DnsQueryType.AAAA) ?: true) { updatePlan() }
        })
        queries.addView(row().apply {
            repeats = number(R.string.r2_dns_repeats, restored?.repeats ?: 5)
            timeout = number(R.string.r2_dns_timeout, restored?.timeoutMs ?: 3000)
        })
        queries.addView(row().apply {
            parallel = number(R.string.r2_dns_parallel, restored?.parallelism ?: 4)
            warmups = number(R.string.r2_dns_warmups, restored?.warmups ?: 1)
        })
        plan = panel.label("", 13, R.color.lab_muted)
        panel.action(getString(R.string.r2_dns_use_parameters), false) {
            if (!wide) { narrowParameters = false; updatePanes() }
            startRun()
        }
        preset.onItemSelectedListener = selection { if (it != 0) applyPreset(it) }
        renderEndpoints()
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
        status = panel.label("", 14)
        failure = panel.label("", 14, R.color.lab_muted).apply { isVisible = false }
        graphSummary = column().also { panel.addView(it) }
        val chart = panel.card(getString(R.string.r5_dns_latency_title), 16)
        chart.addView(row().apply {
            csv = action("CSV", true) { export(false) }
            json = action("JSON", true) { export(true) }
            spinner(resources.getStringArray(R.array.r2_dns_sorts).toList())
                .onItemSelectedListener = selection { sortBy = it; renderResults(model.run.value) }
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
        plan.text = getString(R.string.r2_dns_plan, config.endpoints.size, config.plannedMain.coerceAtLeast(0),
            config.plannedWarmup.coerceAtLeast(0))
    }

    private fun visibleEndpoints(): List<DnsEndpoint> = (DnsBenchmarkCatalog.endpoints + custom).filter { endpoint ->
        endpoint.transport in transports && endpoint.family in families && endpoint.categories.any(categories::contains) &&
            (!onlyMajor || endpoint.major) && (!firstAddress || endpoint.firstAddress) &&
            (endpoint.provider.contains(search, true) || endpoint.endpoint.contains(search, true))
    }

    private fun renderEndpoints() {
        if (!::selectors.isInitialized) return
        selectors.removeAllViews()
        for ((provider, group) in visibleEndpoints().groupBy { it.provider }) {
            val name = if (group.singleOrNull()?.transport == DnsTransport.SYSTEM) getString(R.string.dns_system) else provider
            selectors.action(getString(
                R.string.r2_dns_group_toggle, if (provider in openProviders) "▾" else "▸",
                name, group.count { it.id in selected }, group.size,
            ), false) {
                if (!openProviders.add(provider)) openProviders.remove(provider)
                renderEndpoints()
            }
            if (provider in openProviders) for (endpoint in group) {
                selectors.check(endpointLabel(endpoint), endpoint.id in selected) {
                    if (it) selected.add(endpoint.id) else selected.remove(endpoint.id)
                    updatePlan()
                }
            }
        }
        updatePlan()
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

    private fun <T> choices(title: Int, options: List<T>, before: Set<T>, label: (T) -> String, set: (Set<T>) -> Unit) {
        val selection = options.map { it in before }.toBooleanArray()
        AlertDialog.Builder(requireContext()).setTitle(title)
            .setMultiChoiceItems(options.map(label).toTypedArray(), selection) { _, index, checked -> selection[index] = checked }
            .setPositiveButton(android.R.string.ok) { _, _ -> set(options.filterIndexed { index, _ -> selection[index] }.toSet()) }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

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
        val running = model.run.value?.status == DnsRunStatus.RUNNING
        start.isEnabled = !running
        stop.isEnabled = running
        reset.isEnabled = run != null && !running
        csv.isEnabled = run != null && !running
        json.isEnabled = csv.isEnabled
        resultList.removeAllViews()
        graphLegend.isVisible = run != null
        graphSummary.removeAllViews()
        if (run == null) {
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
        status.text = listOf(getString(state), routeLabel(run.route.transport), run.route.carrier,
            run.route.appMode).filterNotNull().joinToString(" · ")
        val measured = run.observations.filterNot { it.warmup }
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
        val columns = if (wide) 2 else 3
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
        pendingExport = if (formatJson) Gson().toJson(run) else run.toCsv()
        if (formatJson) createJson.launch("netevolve-dns.json") else createCsv.launch("netevolve-dns.csv")
    }

    private fun writeExport(uri: Uri?) {
        val report = pendingExport
        pendingExport = null
        if (uri == null || report == null) return
        val context = requireContext().applicationContext
        lifecycleScope.launch {
            val written = withContext(Dispatchers.IO) {
                runCatching {
                    checkNotNull(context.contentResolver.openOutputStream(uri)).bufferedWriter().use { it.write(report) }
                }.isSuccess
            }
            Toast.makeText(context, if (written) R.string.r2_diag_saved else R.string.r2_diag_save_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun column(padding: Int = 0) = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(padding), dp(padding), dp(padding), dp(padding))
    }

    private fun row() = LinearLayout(requireContext()).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun scroll(child: View) = ScrollView(requireContext()).apply { addView(child); isFillViewport = true }
    private fun dp(value: Int) = (resources.displayMetrics.density * value + .5f).toInt()
    private fun color(id: Int) = ContextCompat.getColor(requireContext(), id)

    private fun LinearLayout.label(value: String, size: Int, tint: Int = R.color.lab_text): TextView =
        TextView(context).also {
            it.text = value
            it.textSize = size.toFloat()
            it.setTextColor(color(tint))
            addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        }

    private fun LinearLayout.heading(value: String) = label(value, 18).apply {
        setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun LinearLayout.card(title: String, titleSize: Int = 18): LinearLayout {
        val body = column(10)
        body.label(title, titleSize).setTypeface(null, android.graphics.Typeface.BOLD)
        val card = MaterialCardView(context).apply {
            radius = dp(12).toFloat()
            cardElevation = 0f
            strokeColor = color(R.color.lab_border)
            strokeWidth = dp(1)
            setCardBackgroundColor(color(R.color.lab_surface))
            addView(body)
        }
        addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(7) })
        return body
    }

    private fun LinearLayout.action(value: String, perRow: Boolean, click: () -> Unit): MaterialButton =
        MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).also {
            it.text = value
            it.isAllCaps = false
            it.minimumHeight = dp(48)
            if (perRow) {
                it.minWidth = 0
                it.setPaddingRelative(dp(6), it.paddingTop, dp(6), it.paddingBottom)
            }
            it.setOnClickListener { click() }
            addView(it, LinearLayout.LayoutParams(if (perRow) 0 else -1, -2, if (perRow) 1f else 0f))
        }

    private fun LinearLayout.check(value: String, checked: Boolean, change: (Boolean) -> Unit): CheckBox =
        CheckBox(context).also {
            it.text = value
            it.isChecked = checked
            it.setOnCheckedChangeListener { _, selected -> change(selected) }
            addView(it)
        }

    private fun LinearLayout.number(label: Int, value: Int): AppCompatEditText {
        val field = column(3)
        val caption = field.label(getString(label), 12)
        val input = AppCompatEditText(context).apply {
            id = View.generateViewId()
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine()
            setText(value.toString())
            doAfterTextChanged { updatePlan() }
        }
        caption.labelFor = input.id
        field.addView(input, LinearLayout.LayoutParams(-1, dp(48)))
        addView(field, LinearLayout.LayoutParams(0, -2, 1f))
        return input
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
