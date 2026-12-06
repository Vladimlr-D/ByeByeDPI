package io.github.romanvht.byedpi.activities

import android.net.ConnectivityManager
import android.net.DnsResolver
import android.net.Network
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.lab.DnsStatistics
import io.github.romanvht.byedpi.lab.DnsWire
import io.github.romanvht.byedpi.lab.DnsTransport
import io.github.romanvht.byedpi.lab.exchangeDns
import io.github.romanvht.byedpi.lab.dnsBenchmarkDomain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.InetAddress
import java.net.URL
import java.net.SocketTimeoutException
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.resume

class DnsBenchmarkActivity : BaseActivity() {
    private enum class Outcome { ADDRESS, EMPTY, RCODE, ERROR, TIMEOUT }
    private data class Sample(val outcome: Outcome, val millis: Long, val rcode: Int = 0)
    private enum class Resolver(
        val id: String,
        val provider: String = "",
        val url: String? = null,
        val transport: DnsTransport? = null,
        val address: String? = null,
        val tlsHostname: String? = null,
    ) {
        SYSTEM("android_system"),
        CLOUDFLARE("cloudflare_doh", "Cloudflare", url = "https://cloudflare-dns.com/dns-query"),
        GOOGLE("google_doh", "Google", url = "https://dns.google/dns-query"),
        CLOUDFLARE_UDP("cloudflare_udp_v4", "Cloudflare", transport = DnsTransport.UDP, address = "1.1.1.1"),
        CLOUDFLARE_TCP("cloudflare_tcp_v4", "Cloudflare", transport = DnsTransport.TCP, address = "1.1.1.1"),
        CLOUDFLARE_DOT("cloudflare_dot_v4", "Cloudflare", transport = DnsTransport.DOT,
            address = "1.1.1.1", tlsHostname = "one.one.one.one"),
        GOOGLE_DOT("google_dot_v4", "Google", transport = DnsTransport.DOT,
            address = "8.8.8.8", tlsHostname = "dns.google"),
        GOOGLE_DOT_V6("google_dot_v6", "Google", transport = DnsTransport.DOT,
            address = "2001:4860:4860::8888", tlsHostname = "dns.google"),
    }
    private lateinit var resolverInput: Spinner
    private lateinit var input: TextInputLayout
    private lateinit var domain: TextInputEditText
    private lateinit var status: TextView
    private lateinit var chart: LinearLayout
    private lateinit var action: MaterialButton
    private lateinit var export: MaterialButton
    private var measurement: Job? = null
    private var reportCsv: String? = null
    private val createDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val csv = reportCsv ?: return@registerForActivityResult
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                try {
                    val stream = contentResolver.openOutputStream(uri) ?: return@withContext false
                    stream.bufferedWriter(Charsets.UTF_8).use { it.write(csv) }
                    true
                } catch (_: IOException) {
                    false
                } catch (_: SecurityException) {
                    false
                }
            }
            android.widget.Toast.makeText(
                this@DnsBenchmarkActivity,
                if (saved) R.string.lab_dns_exported else R.string.lab_dns_export_failed,
                android.widget.Toast.LENGTH_SHORT,
            ).show()
        }
    }
    private val networkManager by lazy { getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lab)
        findViewById<android.view.View>(R.id.lab_navigation).isVisible = false
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            setTitle(R.string.lab_dns)
            setNavigationIcon(R.drawable.ic_close)
            setNavigationContentDescription(android.R.string.cancel)
            setNavigationOnClickListener { finish() }
        }
        val panel = findViewById<LinearLayout>(R.id.lab_content)
        panel.text(getString(R.string.lab_dns_intro), 20)
        panel.text(getString(R.string.lab_dns_method), 15, R.color.lab_muted)
        resolverInput = Spinner(this).also {
            val choices = Resolver.entries.map { resolver ->
                when {
                    resolver == Resolver.SYSTEM -> getString(R.string.dns_system)
                    resolver.url != null -> "${resolver.provider} · DoH"
                    else -> "${resolver.provider} · ${if (resolver.transport == DnsTransport.DOT) "DoT" else resolver.transport} · ${resolver.address}"
                }
            }
            it.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, choices)
            it.contentDescription = getString(R.string.ne_resolver)
            it.minimumHeight = dp(48)
            it.setSelection(savedInstanceState?.getInt("resolver") ?: 0)
            panel.addView(it, LinearLayout.LayoutParams(-1, -2))
        }
        input = TextInputLayout(this).also {
            it.hint = getString(R.string.lab_dns_hint)
            panel.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(15) })
        }
        domain = TextInputEditText(input.context).also {
            it.isSingleLine = true
            it.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            input.addView(it)
            it.setText(savedInstanceState?.getString("domain"))
        }
        action = MaterialButton(this).also {
            it.setText(R.string.lab_dns_start)
            it.isAllCaps = false
            it.setOnClickListener {
                if (measurement?.isActive == true) {
                    measurement?.cancel()
                    status.setText(R.string.lab_dns_cancelled)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startMeasurement()
                }
            }
            panel.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        reportCsv = savedInstanceState?.getString("report_csv")
        export = MaterialButton(this).also {
            it.setText(R.string.lab_dns_export)
            it.isAllCaps = false
            it.isVisible = reportCsv != null
            it.setOnClickListener { createDocument.launch("bbd-lab-dns.csv") }
            panel.addView(it, LinearLayout.LayoutParams(-1, -2))
        }
        status = panel.text("", 15, R.color.lab_muted)
        panel.text(getString(R.string.lab_dns_explanation), 14, R.color.lab_muted)
        chart = LinearLayout(this).apply {
            orientation = if (resources.configuration.screenWidthDp >= 720) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            panel.addView(this)
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            action.isEnabled = false
            input.isEnabled = false
            status.setText(R.string.lab_dns_api)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("domain", domain.text?.toString())
        outState.putString("report_csv", reportCsv)
        outState.putInt("resolver", resolverInput.selectedItemPosition.coerceAtLeast(0))
        super.onSaveInstanceState(outState)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun startMeasurement() {
        val hostname = dnsBenchmarkDomain(domain.text?.toString().orEmpty())
        input.error = if (hostname == null) getString(R.string.lab_dns_invalid) else null
        if (hostname == null) return
        val network = networkManager.activeNetwork
        if (network == null) {
            status.setText(R.string.lab_transport_none)
            return
        }
        val samples = listOf(mutableListOf<Sample>(), mutableListOf())
        val startedAt = System.currentTimeMillis()
        val resolver = Resolver.entries[resolverInput.selectedItemPosition.coerceAtLeast(0)]
        resolverInput.isEnabled = false
        reportCsv = null
        export.isVisible = false
        action.setText(R.string.lab_dns_stop)
        input.isEnabled = false
        status.text = getString(R.string.lab_dns_progress, hostname, 0, samples.size * REPEATS)
        render(samples)
        measurement = lifecycleScope.launch {
            try {
                for (round in 0 until REPEATS) {
                    for (index in samples.indices) {
                        if (networkManager.activeNetwork != network) {
                            status.setText(R.string.lab_dns_network_change)
                            return@launch
                        }
                        val type = if (index == 0) DnsResolver.TYPE_A else DnsResolver.TYPE_AAAA
                        val sample = when {
                            resolver.url != null -> measureDoh(network, hostname, type, resolver.url)
                            resolver.transport != null -> measureExplicit(network, hostname, type, resolver)
                            else -> measure(network, hostname, type)
                        }
                        if (networkManager.activeNetwork != network) {
                            status.setText(R.string.lab_dns_network_change)
                            return@launch
                        }
                        samples[index].add(sample)
                        status.text = getString(
                            R.string.lab_dns_progress, hostname, samples.sumOf { it.size }, samples.size * REPEATS,
                        )
                        render(samples)
                    }
                }
            } finally {
                action.setText(R.string.lab_dns_start)
                input.isEnabled = true
                resolverInput.isEnabled = true
                if (samples.any { it.isNotEmpty() }) {
                    reportCsv = buildString {
                        appendLine("started_at_ms,domain,resolver,query_type,attempt,outcome,latency_ms,rcode")
                        for ((index, group) in samples.withIndex()) {
                            val type = if (index == 0) "A" else "AAAA"
                            for ((attempt, sample) in group.withIndex()) {
                                val rcode = when (sample.outcome) {
                                    Outcome.ADDRESS, Outcome.EMPTY, Outcome.RCODE -> sample.rcode.toString()
                                    else -> ""
                                }
                                appendLine("$startedAt,$hostname,${resolver.id},$type,${attempt + 1},${sample.outcome},${sample.millis},$rcode")
                            }
                        }
                    }
                    export.isVisible = true
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private suspend fun measureExplicit(network: Network, host: String, type: Int, resolver: Resolver): Sample =
        withContext(Dispatchers.IO) {
            val start = SystemClock.elapsedRealtime()
            fun elapsed() = SystemClock.elapsedRealtime() - start
            val query = DnsWire.question(host, type, kotlin.random.Random.nextInt(65536))
            try {
                val response = exchangeDns(network, checkNotNull(resolver.transport),
                    checkNotNull(resolver.address), resolver.tlsHostname, query)
                val (rcode, address) = DnsWire.answer(response, query, type)
                val outcome = when {
                    rcode != 0 -> Outcome.RCODE
                    address -> Outcome.ADDRESS
                    else -> Outcome.EMPTY
                }
                Sample(outcome, elapsed(), rcode)
            } catch (_: SocketTimeoutException) {
                Sample(Outcome.TIMEOUT, elapsed())
            } catch (_: IOException) {
                Sample(Outcome.ERROR, elapsed())
            } catch (_: IllegalArgumentException) {
                Sample(Outcome.ERROR, elapsed())
            } catch (_: IndexOutOfBoundsException) {
                Sample(Outcome.ERROR, elapsed())
            }
        }

    private suspend fun measureDoh(network: Network, host: String, type: Int, url: String): Sample =
        withContext(Dispatchers.IO) {
            val start = SystemClock.elapsedRealtime()
            fun elapsed() = SystemClock.elapsedRealtime() - start
            val query = DnsWire.question(host, type, kotlin.random.Random.nextInt(65536))
            val connection = try {
                network.openConnection(URL(url)) as HttpsURLConnection
            } catch (_: IOException) {
                return@withContext Sample(Outcome.ERROR, elapsed())
            }
            try {
                connection.connectTimeout = 3_000
                connection.readTimeout = 3_000
                connection.instanceFollowRedirects = false
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.useCaches = false
                connection.setRequestProperty("Content-Type", "application/dns-message")
                connection.setRequestProperty("Accept", "application/dns-message")
                connection.setFixedLengthStreamingMode(query.size)
                connection.outputStream.use { it.write(query) }
                if (connection.responseCode != 200 ||
                    connection.contentType?.substringBefore(';')?.lowercase() != "application/dns-message") {
                    return@withContext Sample(Outcome.ERROR, elapsed())
                }
                val bytes = connection.inputStream.use { stream ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(512)
                    while (output.size() <= DnsWire.maxMessageSize) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                val (rcode, address) = DnsWire.answer(bytes, query, type)
                val outcome = when {
                    rcode != 0 -> Outcome.RCODE
                    address -> Outcome.ADDRESS
                    else -> Outcome.EMPTY
                }
                Sample(outcome, elapsed(), rcode)
            } catch (_: SocketTimeoutException) {
                Sample(Outcome.TIMEOUT, elapsed())
            } catch (_: IOException) {
                Sample(Outcome.ERROR, elapsed())
            } catch (_: IllegalArgumentException) {
                Sample(Outcome.ERROR, elapsed())
            } catch (_: IndexOutOfBoundsException) {
                Sample(Outcome.ERROR, elapsed())
            } finally {
                connection.disconnect()
            }
        }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun measure(network: Network, hostname: String, type: Int): Sample {
        val start = SystemClock.elapsedRealtime()
        fun elapsed() = SystemClock.elapsedRealtime() - start
        return withTimeoutOrNull(3_500) {
            suspendCancellableCoroutine { continuation ->
                val cancellation = CancellationSignal()
                continuation.invokeOnCancellation { cancellation.cancel() }
                try {
                    DnsResolver.getInstance().query(
                        network, hostname, type,
                        DnsResolver.FLAG_NO_CACHE_LOOKUP or DnsResolver.FLAG_NO_CACHE_STORE,
                        ContextCompat.getMainExecutor(this@DnsBenchmarkActivity),
                        cancellation,
                        object : DnsResolver.Callback<List<InetAddress>> {
                            override fun onAnswer(answer: List<InetAddress>, rcode: Int) {
                                val outcome = when {
                                    rcode != 0 -> Outcome.RCODE
                                    answer.isEmpty() -> Outcome.EMPTY
                                    else -> Outcome.ADDRESS
                                }
                                continuation.resume(Sample(outcome, elapsed(), rcode))
                            }

                            override fun onError(error: DnsResolver.DnsException) {
                                continuation.resume(Sample(Outcome.ERROR, elapsed()))
                            }
                        },
                    )
                } catch (_: RuntimeException) {
                    continuation.resume(Sample(Outcome.ERROR, elapsed()))
                }
            }
        } ?: Sample(Outcome.TIMEOUT, elapsed())
    }

    private fun render(samples: List<List<Sample>>) {
        chart.removeAllViews()
        val maximum = samples.flatten().filter { it.outcome == Outcome.ADDRESS }.maxOfOrNull { it.millis }
            ?.coerceAtLeast(1)?.toInt() ?: 1
        for ((index, group) in samples.withIndex()) {
            val label = if (index == 0) "A · IPv4" else "AAAA · IPv6"
            val latencies = group.filter { it.outcome == Outcome.ADDRESS }.map { it.millis }
            val stats = DnsStatistics.from(latencies)
            val column = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(16))
                setBackgroundColor(ContextCompat.getColor(context, R.color.lab_surface))
                text(getString(R.string.lab_dns_results, label, latencies.size, group.size), 17)
                if (stats != null) {
                    text(getString(R.string.lab_dns_percentiles, stats.p50Ms, stats.p95Ms), 20, R.color.lab_success)
                }
                for ((sampleIndex, sample) in group.withIndex()) {
                    if (sample.outcome == Outcome.ADDRESS) {
                        text(getString(R.string.lab_dns_sample, sampleIndex + 1, sample.millis), 14)
                        addView(LinearProgressIndicator(context).apply {
                            trackThickness = dp(6)
                            setIndicatorColor(ContextCompat.getColor(context, R.color.lab_success))
                            max = maximum
                            progress = sample.millis.toInt()
                        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
                    } else {
                        val message = when (sample.outcome) {
                            Outcome.EMPTY -> getString(R.string.lab_dns_response_empty)
                            Outcome.RCODE -> getString(R.string.lab_dns_response_code, sample.rcode)
                            Outcome.TIMEOUT -> getString(R.string.lab_dns_response_timeout)
                            else -> getString(R.string.lab_dns_response_error)
                        }
                        text(message, 14, R.color.lab_muted)
                    }
                }
            }
            val wide = chart.orientation == LinearLayout.HORIZONTAL
            chart.addView(column, LinearLayout.LayoutParams(if (wide) 0 else -1, -2, if (wide) 1f else 0f).apply {
                topMargin = dp(10)
                if (wide && index == 0) marginEnd = dp(10)
            })
        }
    }

    private fun LinearLayout.text(label: String, size: Int, tint: Int = R.color.lab_text): TextView =
        TextView(context).apply {
            text = label
            textSize = size.toFloat()
            setTextColor(ContextCompat.getColor(context, tint))
            this@text.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
        }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    private companion object {
        const val REPEATS = 5
    }
}
