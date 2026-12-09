package io.github.romanvht.byedpi.lab

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import android.telephony.TelephonyManager
import android.util.AtomicFile
import androidx.annotation.RequiresApi
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import io.github.romanvht.byedpi.data.AppStatus
import io.github.romanvht.byedpi.services.appStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal const val DNS_BENCHMARK_HISTORY_FILE = "dns_benchmark_v2.json"

internal class DnsBenchmarkViewModel(private val app: Application) : AndroidViewModel(app) {
    private val networkManager = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val prefs = app.getSharedPreferences("netevolve.dns.benchmark", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val store = AtomicFile(File(app.filesDir, DNS_BENCHMARK_HISTORY_FILE))
    private val mutableRun = MutableStateFlow<DnsBenchmarkRun?>(null)
    val run = mutableRun.asStateFlow()
    private val mutableHistory = MutableStateFlow<List<DnsBenchmarkRun>>(emptyList())
    val history = mutableHistory.asStateFlow()
    private val mutableFailure = MutableStateFlow<StartProblem?>(null)
    val failure = mutableFailure.asStateFlow()
    private var job: Job? = null
    var pendingExport: Pair<DnsBenchmarkRun, Boolean>? = null

    enum class StartProblem { API, NO_NETWORK, CONFIGURATION, HISTORY_WRITE }

    init {
        viewModelScope.launch {
            val stored = withContext(Dispatchers.IO) {
                try {
                    store.openRead().bufferedReader().use { input ->
                        gson.fromJson(input, Array<DnsBenchmarkRun>::class.java).orEmpty().toList()
                    }.map {
                        if (it.status == DnsRunStatus.RUNNING) it.copy(status = DnsRunStatus.STOPPED) else it
                    }
                } catch (_: Exception) {
                    emptyList()
                }
            }
            if (mutableHistory.value.isEmpty()) mutableHistory.value = stored
        }
    }

    fun savedConfiguration(): DnsBenchmarkConfig? = prefs.getString("configuration", null)?.let {
        runCatching { gson.fromJson(it, DnsBenchmarkConfig::class.java) }.getOrNull()
    }

    fun customEndpoints(): List<DnsEndpoint> = prefs.getString("custom", null)?.let {
        runCatching { gson.fromJson(it, Array<DnsEndpoint>::class.java).toList() }.getOrNull()
    }.orEmpty()

    fun saveCustomEndpoints(endpoints: List<DnsEndpoint>) {
        prefs.edit().putString("custom", gson.toJson(endpoints)).apply()
    }

    fun openHistory(result: DnsBenchmarkRun?) {
        if (job != null) return
        mutableFailure.value = null
        mutableRun.value = result
    }

    fun stop() {
        job?.cancel()
    }

    fun canApply(endpoint: DnsEndpoint): Boolean =
        endpoint.transport == DnsTransport.UDP && endpoint.family == DnsAddressFamily.IPV4 &&
            appStatus.first == AppStatus.Halted

    fun start(config: DnsBenchmarkConfig) {
        if (job != null) return
        mutableFailure.value = null
        if (!config.valid) {
            mutableFailure.value = StartProblem.CONFIGURATION
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            mutableFailure.value = StartProblem.API
            return
        }
        val network = networkManager.activeNetwork
        val capabilities = network?.let(networkManager::getNetworkCapabilities)
        if (network == null || capabilities == null) {
            mutableFailure.value = StartProblem.NO_NETWORK
            return
        }
        prefs.edit().putString("configuration", gson.toJson(config)).apply()
        val starting = DnsBenchmarkRun(System.currentTimeMillis(), route(capabilities), config)
        mutableRun.value = starting
        DnsRunEvidence.capture(starting)
        val historyAtStart = mutableHistory.value
        job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val samples = ArrayList<DnsObservation>()
            var lastUpdate = 0L
            var lastSave = SystemClock.elapsedRealtime()
            var status = DnsRunStatus.COMPLETED
            try {
                for (warm in listOf(true, false)) {
                    measurePhase(network, config, warm) { sample ->
                        samples.add(sample)
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastUpdate > 450L) {
                            val snapshot = starting.copy(observations = samples.toList())
                            mutableRun.value = snapshot
                            DnsRunEvidence.capture(snapshot)
                            lastUpdate = now
                        }
                        if (now - lastSave > 10_000L) {
                            persist(starting.copy(observations = samples.toList()), historyAtStart)
                            lastSave = now
                        }
                    }
                }
            } catch (_: NetworkChanged) {
                status = DnsRunStatus.NETWORK_CHANGED
            } catch (_: CancellationException) {
                status = DnsRunStatus.STOPPED
            } catch (_: Exception) {
                status = DnsRunStatus.FAILED
            } finally {
                val result = starting.copy(observations = samples.toList(), status = status)
                val entries = (listOf(result) + historyAtStart).take(MAX_HISTORY)
                mutableRun.value = result
                mutableHistory.value = entries
                DnsRunEvidence.capture(result)
                withContext(NonCancellable) {
                    val saved = persist(result, historyAtStart)
                    DnsRunEvidence.capture(result, terminalSaved = saved)
                    if (!saved) mutableFailure.value = StartProblem.HISTORY_WRITE
                    job = null
                }
            }
        }
        job?.start()
    }

    private suspend fun persist(result: DnsBenchmarkRun, previous: List<DnsBenchmarkRun>): Boolean =
        withContext(Dispatchers.IO) {
            var stream: java.io.FileOutputStream? = null
            try {
                val file = store.startWrite()
                stream = file
                val writer = file.writer(Charsets.UTF_8)
                gson.toJson((listOf(result) + previous).take(MAX_HISTORY), writer)
                writer.flush()
                store.finishWrite(file)
                true
            } catch (_: Exception) {
                if (stream != null) store.failWrite(stream)
                false
            }
        }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun measurePhase(
        network: Network,
        config: DnsBenchmarkConfig,
        warmup: Boolean,
        onSample: suspend (DnsObservation) -> Unit,
    ) = coroutineScope {
        val tasks = Channel<DnsProbeTask>(config.parallelism)
        val answers = Channel<DnsObservation>(config.parallelism)
        launch {
            try {
                for (task in config.queries(warmup)) tasks.send(task)
            } finally {
                tasks.close()
            }
        }
        val workers = List(config.parallelism) {
            launch {
                for (task in tasks) {
                    ensureActive()
                    if (networkManager.activeNetwork != network) throw NetworkChanged()
                    val sample = dnsProbe(network, task, config.timeoutMs)
                    if (networkManager.activeNetwork != network) throw NetworkChanged()
                    answers.send(sample)
                }
            }
        }
        launch { workers.joinAll(); answers.close() }
        for (sample in answers) onSample(sample)
    }

    private fun route(capabilities: NetworkCapabilities): DnsRoute {
        val transport = when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> DnsRouteType.VPN
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> DnsRouteType.WIFI
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> DnsRouteType.CELLULAR
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> DnsRouteType.ETHERNET
            else -> DnsRouteType.OTHER
        }
        val carrier = if (transport == DnsRouteType.CELLULAR) {
            val telephony = app.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            runCatching { telephony?.networkOperatorName?.takeIf(String::isNotBlank) }.getOrNull()
        } else null
        return DnsRoute(transport, carrier, appStatus.takeIf { it.first != AppStatus.Halted }?.second?.name)
    }

    private class NetworkChanged : IllegalStateException()
    private companion object {
        const val MAX_HISTORY = 8
    }
}
