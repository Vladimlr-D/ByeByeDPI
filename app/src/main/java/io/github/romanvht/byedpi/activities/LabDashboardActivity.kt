package io.github.romanvht.byedpi.activities

import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.progressindicator.LinearProgressIndicator
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.data.AppStatus
import io.github.romanvht.byedpi.data.Mode
import io.github.romanvht.byedpi.data.TestState
import io.github.romanvht.byedpi.services.ServiceManager
import io.github.romanvht.byedpi.services.TestService
import io.github.romanvht.byedpi.services.appStatus
import io.github.romanvht.byedpi.services.appStatusState
import io.github.romanvht.byedpi.utility.getPreferences
import io.github.romanvht.byedpi.utility.getSelectedApps
import io.github.romanvht.byedpi.utility.mode
import io.github.romanvht.byedpi.utility.getCmdEnable
import io.github.romanvht.byedpi.utility.getCmdArgs
import io.github.romanvht.byedpi.lab.StrategyTrial
import io.github.romanvht.byedpi.lab.dnsBenchmarkDomain
import io.github.romanvht.byedpi.services.NativeEngine
import android.widget.EditText
import kotlin.random.Random
import kotlinx.coroutines.launch

class LabDashboardActivity : BaseActivity() {
    private lateinit var content: LinearLayout
    private lateinit var navigation: BottomNavigationView
    private val diagnosticExport = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { file ->
        if (file != null) {
            val (status, mode) = appStatus
            val report = "product=NetEvolve\nversion=${io.github.romanvht.byedpi.BuildConfig.VERSION_NAME}\n" +
                "android_api=${Build.VERSION.SDK_INT}\nconnection=$status\nmode=$mode\n" +
                "test_running=${TestService.isRunning}\ntest_stopping=${TestService.state.value.isStopping}\n"
            lifecycleScope.launch {
                val saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        checkNotNull(contentResolver.openOutputStream(file)).bufferedWriter().use { it.write(report) }
                    }.isSuccess
                }
                Toast.makeText(this@LabDashboardActivity,
                    if (saved) R.string.lab_dns_exported else R.string.ne_export_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }
    private var connection: TextView? = null
    private var power: MaterialButton? = null
    private val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) ServiceManager.start(this, Mode.VPN)
    }
    private var transport: TextView? = null
    private var metrics: LinearLayout? = null
    private val networkManager by lazy { getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager }
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = refreshNetwork()
        override fun onLost(network: Network) = refreshNetwork()
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = refreshNetwork()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lab)
        content = findViewById(R.id.lab_content)
        navigation = findViewById(R.id.lab_navigation)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.menu.add(R.string.title_settings).apply {
            setIcon(R.drawable.baseline_settings_24)
            setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS)
        }
        toolbar.setOnMenuItemClickListener { openSettings(); true }
        navigation.setOnItemSelectedListener { item ->
            renderPage(item.itemId)
            findViewById<NestedScrollView>(R.id.lab_scroll).scrollTo(0, 0)
            true
        }
        navigation.selectedItemId = savedInstanceState?.getInt("section", R.id.lab_home) ?: R.id.lab_home
        if (savedInstanceState == null && getPreferences().getBoolean("auto_connect", false) &&
            NativeEngine.running(this) == null && appStatus.first == AppStatus.Halted && !TestService.isRunning) {
            toggleConnection()
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    TestService.state.collect { snapshot ->
                        renderMetrics(snapshot)
                        if (!snapshot.isLoaded && !snapshot.isRunning) TestService.loadResults(this@LabDashboardActivity)
                    }
                }
                launch { appStatusState.collect { renderConnection() } }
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
        renderPage(navigation.selectedItemId)
    }

    override fun onStop() {
        networkManager.unregisterNetworkCallback(networkCallback)
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("section", navigation.selectedItemId)
        super.onSaveInstanceState(outState)
    }

    private fun renderPage(section: Int) {
        content.removeAllViews()
        connection = null
        power = null
        transport = null
        metrics = null

        when (section) {
            R.id.ne_dns_tab -> addPanel(dnsCard())
            R.id.ne_allowlist_tab -> addPanel(card(R.string.ne_allowlist) {
                text(getString(R.string.ne_allowlist_help), 16, R.color.lab_muted)
                action(R.string.ne_begin) { openDiagnostics(true) }
            })
            R.id.lab_tools -> showTools()
            R.id.lab_data -> showData()
            else -> showHome()
        }
        renderConnection()
        renderMetrics(TestService.state.value)
    }

    private fun showHome() {
        val link = card(R.string.lab_connection) {
            connection = text("", 24, bold = true)
            transport = text("", 15, R.color.lab_muted)
            power = MaterialButton(context).apply {
                setText(R.string.service_start_btn)
                isAllCaps = false
                cornerRadius = dp(54)
                setIconResource(R.drawable.ic_power)
                iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                setTextColor(color(R.color.lab_background))
                backgroundTintList = ColorStateList.valueOf(color(R.color.lab_accent))
                iconTint = ColorStateList.valueOf(color(R.color.lab_background))
                setOnClickListener { toggleConnection() }
            }
            addView(power, LinearLayout.LayoutParams(dp(184), dp(92)).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                topMargin = dp(8)
            })
            if (getPreferences().getCmdEnable()) {
                text(getPreferences().getCmdArgs(), 15, R.color.lab_muted)
            }
        }
        val test = testCard()
        if (resources.configuration.screenWidthDp >= 720) {
            content.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(link, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(12) })
                addView(test, LinearLayout.LayoutParams(0, -2, 1.25f))
            })
        } else {
            addPanel(link)
            addPanel(test)
        }
        showApps()
        addPanel(card(R.string.ne_strategies) {
            action(R.string.ne_folders) {
                startActivity(Intent(this@LabDashboardActivity, StrategyLibraryActivity::class.java))
            }
            action(R.string.command_line_editor) { openSettings(fragment = "strategies") }
        })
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

    private fun showTools() {
        addPanel(card(R.string.ne_create) {
            text(getString(R.string.ne_trial_help), 15, R.color.lab_muted)
            action(R.string.ne_create) { openTrial(false) }
        })
        addPanel(card(R.string.ne_improve) {
            text(getString(R.string.ne_trial_baseline_help), 15, R.color.lab_muted)
            action(R.string.ne_improve) { openTrial(true) }
        })
        addPanel(testCard())
        addPanel(card(R.string.domain_lists) {
            text(getString(R.string.domain_lists_summary), 15, R.color.lab_muted)
            action(R.string.domain_lists) {
                startActivity(Intent(this@LabDashboardActivity, TestSettingsActivity::class.java)
                    .putExtra("open_fragment", "domain_lists"))
            }
        })
    }

    private fun openTrial(improvement: Boolean) {
        val caps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            networkManager.getNetworkCapabilities(networkManager.activeNetwork)
        } else null
        if (caps == null || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
            TestService.isRunning || NativeEngine.running(this) != null) {
            Toast.makeText(this, R.string.ne_trial_busy, Toast.LENGTH_LONG).show()
            return
        }
        val fields = column().apply { setPadding(dp(20), 0, dp(20), 0) }
        val domains = EditText(this).apply {
            setHint(R.string.ne_trial_domains)
            setText(getPreferences().getString("netevolve_trial_domains", ""))
        }
        val seedInput = EditText(this).apply {
            setHint(R.string.ne_seed)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
        }
        val baselineInput = EditText(this).apply {
            setHint(R.string.ne_baseline)
            if (improvement) setText(getPreferences().getCmdArgs())
        }
        fields.addView(domains)
        fields.addView(seedInput)
        if (improvement) fields.addView(baselineInput)
        val dialog = AlertDialog.Builder(this).setTitle(if (improvement) R.string.ne_improve else R.string.ne_create)
            .setView(fields).setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.ne_begin, null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val hosts = domains.text.toString().trim().split(Regex("[,;\\s]+")).map(::dnsBenchmarkDomain)
                if (hosts.size !in 1..5 || hosts.any { it == null }) {
                    domains.error = getString(R.string.ne_trial_domains)
                    return@setOnClickListener
                }
                val seedText = seedInput.text.toString().trim()
                val seed = if (seedText.isBlank()) Random.nextLong() else seedText.toLongOrNull()
                if (seed == null) {
                    seedInput.error = getString(R.string.ne_seed)
                    return@setOnClickListener
                }
                val baseline = baselineInput.text.toString().trim().replace(Regex("\\s+"), " ")
                if (improvement && (baseline.isBlank() || runCatching { StrategyTrial(seed, baseline) }.isFailure)) {
                    baselineInput.error = getString(R.string.ne_trial_baseline_help)
                    return@setOnClickListener
                }
                getPreferences().edit().putString("netevolve_trial_domains", domains.text.toString()).apply()
                TestService.startTrial(this, seed, baseline, hosts.filterNotNull().distinct(), improvement)
                dialog.dismiss()
                startActivity(Intent(this, TestActivity::class.java))
            }
        }
        dialog.show()
    }

    private fun showApps() {
        val preferences = getPreferences()
        val packages = preferences.getSelectedApps().sorted()
        addPanel(card(R.string.lab_apps) {
            val filter = when (preferences.getString("applist_type", "disable")) {
                "whitelist" -> R.string.lab_apps_allow
                "blacklist" -> R.string.lab_apps_deny
                else -> R.string.lab_apps_disabled
            }
            text(getString(filter), 21, bold = true)
            text(getString(R.string.lab_apps_help), 15, R.color.lab_muted)
            action(R.string.lab_select_apps) { openSettings(fragment = "routing") }
            if (packages.isEmpty()) text(getString(R.string.lab_apps_none), 15, R.color.lab_muted)
            for (name in packages) addView(packageRow(name))
        })
    }

    private fun showData() {
        addPanel(card(R.string.lab_backup_title) {
            text(getString(R.string.lab_backup_intro), 15, R.color.lab_muted)
            action(R.string.import_settings) { openSettings(backup = "import") }
            action(R.string.export_settings) { openSettings(backup = "export") }
            action(R.string.ne_reset) {
                AlertDialog.Builder(this@LabDashboardActivity).setMessage(R.string.ne_reset_confirm)
                    .setNeutralButton(R.string.export_settings) { _, _ -> openSettings(backup = "export") }
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok) { _, _ -> openSettings(backup = "reset") }
                    .show()
            }
        })
        addPanel(card(R.string.diagnostics) {
            action(R.string.ne_latency) { openDiagnostics(false) }
            action(R.string.ne_export_diagnostics) { diagnosticExport.launch("netevolve-diagnostics.txt") }
            action(R.string.lab_vpn) { startActivity(Intent(this@LabDashboardActivity, MainActivity::class.java)) }
            action(R.string.ne_source) {
                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/romanvht/ByeByeDPI")))
            }
        })
        addPanel(card(R.string.close_app) {
            action(R.string.close_app) {
                AlertDialog.Builder(this@LabDashboardActivity)
                    .setMessage(R.string.ne_stop_confirmation)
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
        })
    }

    private fun openDiagnostics(allowlist: Boolean) {
        startActivity(Intent(this, NetworkDiagnosticsActivity::class.java).putExtra("allowlist", allowlist))
    }

    private fun testCard(@StringRes button: Int = R.string.lab_test_open) = card(R.string.lab_test_title) {
        text(getString(R.string.lab_test_intro), 15, R.color.lab_muted)
        metrics = column().also { addView(it) }
        action(button) { startActivity(Intent(this@LabDashboardActivity, TestActivity::class.java)) }
    }

    private fun dnsCard() = card(R.string.lab_dns) {
        text(getString(R.string.lab_dns_intro), 15, R.color.lab_muted)
        action(R.string.lab_dns_start) {
            startActivity(Intent(this@LabDashboardActivity, DnsBenchmarkActivity::class.java))
        }
    }

    private fun renderMetrics(snapshot: TestState) {
        val panel = metrics ?: return
        panel.removeAllViews()
        val completed = snapshot.strategies.count { it.isCompleted }
        if (snapshot.isRunning && snapshot.currentStrategy > 0) {
            panel.text(getString(R.string.lab_done, completed, snapshot.strategies.size), 15, R.color.lab_muted)
            panel.bar(completed, snapshot.strategies.size)
        }
        val measured = snapshot.strategies.withIndex().filter { (_, result) ->
            result.isCompleted && result.totalRequests > 0 && result.currentProgress == result.totalRequests
        }.sortedByDescending { (_, result) -> result.successCount.toDouble() / result.totalRequests }
        val best = measured.firstOrNull()?.value
        if (best == null) {
            panel.text(getString(R.string.lab_no_results), 18, R.color.lab_muted)
            return
        }
        panel.text(getString(R.string.lab_good), 15, R.color.lab_muted)
        panel.text(getString(R.string.lab_top_result, best.successPercentage), 38, R.color.lab_success, true)
        panel.text(getString(R.string.lab_best_counts, best.successCount, best.totalRequests), 14, R.color.lab_muted)
        for ((index, strategy) in measured.take(3)) {
            panel.text(getString(R.string.lab_strategy_result, index + 1, strategy.successCount, strategy.totalRequests), 14)
            panel.bar(strategy.successCount, strategy.totalRequests)
        }
    }

    private fun refreshNetwork() = runOnUiThread { renderConnection() }

    @Suppress("DEPRECATION")
    private fun renderConnection() {
        val (status, mode) = appStatus
        power?.setText(if (status == AppStatus.Running) R.string.vpn_disconnect else R.string.service_start_btn)
        connection?.setText(when {
            status != AppStatus.Running -> R.string.lab_disconnected
            mode == Mode.VPN -> R.string.lab_vpn_active
            else -> R.string.lab_proxy_active
        })
        connection?.setTextColor(color(if (status == AppStatus.Running) R.color.lab_success else R.color.lab_text))
        val label = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val caps = networkManager.getNetworkCapabilities(networkManager.activeNetwork)
            when {
                caps == null -> R.string.lab_transport_none
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> R.string.lab_transport_vpn
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> R.string.lab_transport_wifi
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> R.string.lab_transport_cellular
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> R.string.lab_transport_ethernet
                else -> R.string.lab_transport_other
            }
        } else when (networkManager.activeNetworkInfo?.takeIf { it.isConnected }?.type) {
            ConnectivityManager.TYPE_WIFI -> R.string.lab_transport_wifi
            ConnectivityManager.TYPE_MOBILE -> R.string.lab_transport_cellular
            ConnectivityManager.TYPE_ETHERNET -> R.string.lab_transport_ethernet
            null -> R.string.lab_transport_none
            else -> R.string.lab_transport_other
        }
        transport?.setText(label)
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

    private fun packageRow(name: String): View {
        @Suppress("DEPRECATION")
        val info = try {
            packageManager.getApplicationInfo(name, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
        return LinearLayout(this).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
            if (info != null) {
                val icon = ImageView(this@LabDashboardActivity).apply { setImageDrawable(info.loadIcon(packageManager)) }
                addView(icon, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(12) })
            }
            addView(column().apply {
                text(info?.loadLabel(packageManager)?.toString() ?: name, 16, bold = true)
                if (info != null) text(name, 12, R.color.lab_muted)
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun addPanel(panel: View) {
        content.addView(panel, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
    }

    private fun card(@StringRes title: Int, fill: LinearLayout.() -> Unit): MaterialCardView =
        MaterialCardView(this).apply {
            radius = dp(22).toFloat()
            cardElevation = 0f
            strokeColor = color(R.color.lab_border)
            strokeWidth = dp(1)
            setCardBackgroundColor(color(R.color.lab_surface))
            addView(column().apply {
                setPadding(dp(20), dp(16), dp(20), dp(16))
                text(getString(title), 20, bold = true)
                fill()
            }, android.widget.FrameLayout.LayoutParams(-1, -2))
        }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun LinearLayout.text(label: String, size: Int, tint: Int = R.color.lab_text, bold: Boolean = false): TextView =
        TextView(context).apply {
            text = label
            textSize = size.toFloat()
            setTextColor(color(tint))
            if (bold) setTypeface(typeface, Typeface.BOLD)
            this@text.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
        }

    private fun LinearLayout.action(@StringRes label: Int, activate: () -> Unit) {
        addView(MaterialButton(context).apply {
            setText(label)
            isAllCaps = false
            setTextColor(color(R.color.lab_background))
            backgroundTintList = ColorStateList.valueOf(color(R.color.lab_accent))
            cornerRadius = dp(14)
            setOnClickListener { activate() }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
    }

    private fun LinearLayout.bar(value: Int, maximum: Int) {
        addView(LinearProgressIndicator(context).apply {
            trackThickness = dp(7)
            trackCornerRadius = dp(3)
            trackColor = color(R.color.lab_border)
            setIndicatorColor(color(R.color.lab_success))
            max = maximum.coerceAtLeast(1)
            progress = value
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(5) })
    }

    private fun color(id: Int) = ContextCompat.getColor(this, id)
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
}
