package io.github.romanvht.byedpi.activities

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.lab.AllowlistFinding
import io.github.romanvht.byedpi.lab.DnsStatistics
import io.github.romanvht.byedpi.lab.ProbeError
import io.github.romanvht.byedpi.lab.ProbeStage
import io.github.romanvht.byedpi.lab.classifyAllowlist
import io.github.romanvht.byedpi.lab.dnsBenchmarkDomain
import io.github.romanvht.byedpi.lab.probeHttps
import io.github.romanvht.byedpi.utility.getPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class NetworkDiagnosticsActivity : BaseActivity() {
    private val allowlist by lazy { intent.getBooleanExtra("allowlist", false) }
    private var running: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lab)
        findViewById<android.view.View>(R.id.lab_navigation).isVisible = false
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            setTitle(if (allowlist) R.string.ne_allowlist else R.string.ne_latency)
            setNavigationIcon(R.drawable.ic_close)
            setNavigationContentDescription(android.R.string.cancel)
            setNavigationOnClickListener { finish() }
        }
        val panel = findViewById<LinearLayout>(R.id.lab_content)
        panel.label(getString(if (allowlist) R.string.ne_allowlist_help else R.string.ne_latency_help))
        val input = EditText(this).apply {
            hint = getString(if (allowlist) R.string.ne_custom_hosts else R.string.lab_dns_hint)
            if (allowlist) setText(getPreferences().getString("netevolve_allowlist_hosts", ""))
            else setText("example.org")
        }
        panel.addView(input)
        val button = MaterialButton(this).apply { setText(R.string.ne_begin) }
        panel.addView(button)
        val summary = panel.label("")
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(results)

        button.setOnClickListener {
            if (running?.isActive == true) {
                running?.cancel()
                summary.setText(R.string.lab_dns_cancelled)
                return@setOnClickListener
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
                summary.setText(R.string.ne_api)
                return@setOnClickListener
            }
            val raw = input.text.toString().trim()
            val hosts = raw.split(Regex("[,;\\s]+")).filter(String::isNotBlank).map(::dnsBenchmarkDomain)
            if ((!allowlist && hosts.size != 1) || hosts.any { it == null } || hosts.size > 12) {
                input.error = getString(R.string.ne_invalid_hosts)
                return@setOnClickListener
            }
            val manager = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = manager.activeNetwork
            if (network == null) {
                summary.setText(R.string.lab_transport_none)
                return@setOnClickListener
            }
            val caps = manager.getNetworkCapabilities(network)
            val mobile = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            if (allowlist) getPreferences().edit().putString("netevolve_allowlist_hosts", raw).apply()
            val groups = if (allowlist) {
                listOf(listOf("gosuslugi.ru", "vk.com"), listOf("kremlin.ru", "rbc.ru"),
                    listOf("example.org", "www.iana.org"), hosts.filterNotNull())
            } else listOf(List(5) { hosts.single()!! })
            val outcomes = mutableListOf<List<Boolean>>()
            val tcp = mutableListOf<Long>()
            results.removeAllViews()
            button.setText(R.string.lab_dns_stop)
            summary.setText(if (mobile) R.string.ne_mobile_route else R.string.ne_default_route)
            running = lifecycleScope.launch {
                try {
                    for ((groupIndex, group) in groups.withIndex()) {
                        val completed = mutableListOf<Boolean>()
                        if (allowlist) results.label(getString(groupTitles[groupIndex]))
                        for (host in group) {
                            if (manager.activeNetwork != network) {
                                summary.setText(R.string.lab_dns_network_change)
                                return@launch
                            }
                            val probe = withContext(Dispatchers.IO) { probeHttps(network, host) }
                            if (manager.activeNetwork != network) {
                                summary.setText(R.string.lab_dns_network_change)
                                return@launch
                            }
                            completed += probe.accessible
                            probe.times[ProbeStage.TCP]?.let(tcp::add)
                            val timings = probe.times.entries.joinToString(" · ") { (stage, duration) ->
                                getString(R.string.ne_stage_time, stage.name, duration)
                            }
                            val state = probe.status?.let { "HTTP $it" } ?: getString(
                                R.string.ne_probe_error, probe.failedStage?.name.orEmpty(),
                                getString(errorLabel(probe.error)),
                            )
                            results.label("$host · $state\n$timings")
                        }
                        outcomes += completed
                    }
                    if (allowlist) {
                        val finding = classifyAllowlist(mobile, outcomes)
                        results.label(getString(when (finding) {
                            AllowlistFinding.INSUFFICIENT -> R.string.ne_inconclusive
                            AllowlistFinding.OFFLINE -> R.string.ne_unreachable
                            AllowlistFinding.SELECTIVE -> R.string.ne_selective
                            AllowlistFinding.REACHABLE -> R.string.ne_reachable
                        }))
                    } else {
                        DnsStatistics.from(tcp)?.let {
                            results.label("TCP · " + getString(R.string.lab_dns_percentiles, it.p50Ms, it.p95Ms))
                        }
                    }
                } finally {
                    button.setText(R.string.ne_begin)
                }
            }
        }
    }

    private fun errorLabel(error: ProbeError?): Int = when (error) {
        ProbeError.TIMEOUT -> R.string.lab_dns_response_timeout
        ProbeError.CERTIFICATE -> R.string.ne_certificate
        ProbeError.RESPONSE -> R.string.ne_bad_response
        else -> R.string.ne_io
    }

    private fun LinearLayout.label(text: String): TextView = TextView(context).also {
        it.text = text
        it.textSize = 16f
        it.setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.lab_text))
        addView(it, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (8 * resources.displayMetrics.density).toInt() })
    }

    private companion object {
        val groupTitles = listOf(R.string.ne_controls, R.string.ne_regional, R.string.ne_external, R.string.ne_custom_hosts)
    }
}
