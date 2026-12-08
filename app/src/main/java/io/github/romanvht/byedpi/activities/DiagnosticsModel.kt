package io.github.romanvht.byedpi.activities

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.telephony.TelephonyManager
import android.util.AtomicFile
import androidx.annotation.RequiresApi
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import io.github.romanvht.byedpi.data.AppStatus
import io.github.romanvht.byedpi.lab.ALLOWLIST_PRESET_VERSION
import io.github.romanvht.byedpi.lab.ALLOWLIST_CLASSIFIER_V2
import io.github.romanvht.byedpi.lab.AllowlistFinding
import io.github.romanvht.byedpi.lab.classifyAllowlist
import io.github.romanvht.byedpi.lab.DiagnosticExit
import io.github.romanvht.byedpi.lab.DiagnosticGroup
import io.github.romanvht.byedpi.lab.DiagnosticRoute
import io.github.romanvht.byedpi.lab.DiagnosticRun
import io.github.romanvht.byedpi.lab.DiagnosticSample
import io.github.romanvht.byedpi.lab.DiagnosticTransport
import io.github.romanvht.byedpi.lab.ProbeStage
import io.github.romanvht.byedpi.lab.ProbeTarget
import io.github.romanvht.byedpi.lab.probeNetwork
import io.github.romanvht.byedpi.lab.probeAllowlistNetwork
import io.github.romanvht.byedpi.services.appStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal class DiagnosticsModel(private val app: Application) : AndroidViewModel(app) {
    private val gson = Gson()
    private val manager = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val allowlistHistoryFile = AtomicFile(File(app.filesDir, "r3-allowlist-history.json"))
    private val allowlistFile = AtomicFile(File(app.filesDir, io.github.romanvht.byedpi.lab.LAST_ALLOWLIST_FILE))
    private val latencyFile = AtomicFile(File(app.filesDir, "r2-latency-history.json"))
    private val live = MutableStateFlow<DiagnosticRun?>(null)
    val state = live.asStateFlow()
    private val savedAllowlist = MutableStateFlow<DiagnosticRun?>(null)
    val lastAllowlist = savedAllowlist.asStateFlow()
    private val savedAllowlistHistory = MutableStateFlow<List<DiagnosticRun>>(emptyList())
    val allowlistHistory = savedAllowlistHistory.asStateFlow()
    private val savedLatency = MutableStateFlow<List<DiagnosticRun>>(emptyList())
    val latencyHistory = savedLatency.asStateFlow()
    private var running: Job? = null

    val builtIn by lazy(LazyThreadSafetyMode.NONE) {
        listOf("allowlist_ru", "other_ru", "foreign_neutral").map { file ->
            val lines = app.assets.open("round2_allowlist/$file.txt").bufferedReader().useLines {
                it.map(String::trim).filter(String::isNotEmpty).toList()
            }
            DiagnosticGroup(lines)
        }
    }

    init {
        viewModelScope.launch {
            val (allowlist, latency, allowlistHistory) = withContext(Dispatchers.IO) {
                val allowlist = runCatching { gson.fromJson(allowlistFile.readFully().decodeToString(), DiagnosticRun::class.java) }.getOrNull()
                val latency = runCatching {
                    gson.fromJson(latencyFile.readFully().decodeToString(), Array<DiagnosticRun>::class.java).toList()
                }.getOrDefault(emptyList())
                val history = runCatching {
                    gson.fromJson(allowlistHistoryFile.readFully().decodeToString(), Array<DiagnosticRun>::class.java).toList()
                }.getOrDefault(emptyList())
                Triple(allowlist, latency, (history + listOfNotNull(allowlist)).distinctBy { it.startedAt }.sortedByDescending { it.startedAt })
            }
            if (savedAllowlist.value == null) savedAllowlist.value = allowlist
            if (savedLatency.value.isEmpty()) savedLatency.value = latency
            if (savedAllowlistHistory.value.isEmpty()) savedAllowlistHistory.value = allowlistHistory
        }
    }

    @RequiresApi(Build.VERSION_CODES.M)
    fun startAllowlist(userResources: List<String>): Boolean = start(
        builtIn + DiagnosticGroup(userResources), 1, 5000, 0, ProbeStage.HTTP, ALLOWLIST_PRESET_VERSION, parallelism = 4,
    )

    @RequiresApi(Build.VERSION_CODES.M)
    fun startLatency(
        resources: List<String>, attempts: Int, timeoutMs: Int, intervalMs: Int, method: ProbeStage,
    ): Boolean = start(
        listOf(DiagnosticGroup(resources)), attempts, timeoutMs, intervalMs, method, null, parallelism = 1,
    )

    @RequiresApi(Build.VERSION_CODES.M)
    private fun start(
        groups: List<DiagnosticGroup>, attempts: Int, timeoutMs: Int, intervalMs: Int,
        method: ProbeStage, presetVersion: String?, parallelism: Int,
    ): Boolean {
        if (running?.isCompleted == false) return false
        val network = manager.activeNetwork ?: return false
        val route = route(network)
        val requests = groups.flatMapIndexed { index, group ->
            group.resources.map { resource ->
                val target = ProbeTarget.parse(resource) ?: return false
                if (method == ProbeStage.TLS && !target.secure) return false
                Triple(index, resource, target)
            }
        }
        if (requests.isEmpty()) return false
        var initial = DiagnosticRun(System.currentTimeMillis(), route, groups, attempts, timeoutMs, intervalMs, method,
            presetVersion, classifierVersion = ALLOWLIST_CLASSIFIER_V2.takeIf { presetVersion != null })
        live.value = initial
        running = viewModelScope.launch {
            val samples = mutableListOf<DiagnosticSample>()
            var exit = DiagnosticExit.DONE
            try {
                val batches = requests.chunked(parallelism)
                var attempt = 1
                while (attempt <= initial.attempts) {
                    for ((batchIndex, batch) in batches.withIndex()) {
                        assertRoute(network, route)
                        coroutineScope {
                            batch.map { (group, resource, target) ->
                                async {
                                    val result = if (presetVersion != null) {
                                        probeAllowlistNetwork(network, target, timeoutMs)
                                    } else probeNetwork(network, target, timeoutMs, method)
                                    assertRoute(network, route)
                                    samples += DiagnosticSample(group, resource, attempt, result)
                                    live.value = initial.copy(samples = samples.toList())
                                }
                            }.forEach { it.await() }
                        }
                        if (intervalMs > 0 && (attempt < initial.attempts || batchIndex < batches.lastIndex)) {
                            delay(intervalMs.toLong())
                        }
                    }
                    assertRoute(network, route)
                    if (presetVersion != null && route.directAllowlistRoute && route.captivePortal != true &&
                        attempt == initial.attempts && attempt < 3 &&
                        classifyAllowlist(initial.copy(samples = samples.toList(), exit = DiagnosticExit.DONE)) ==
                        AllowlistFinding.INSUFFICIENT) {
                        initial = initial.copy(attempts = attempt + 1)
                        live.value = initial.copy(samples = samples.toList())
                    }
                    attempt++
                }
            } catch (_: RouteChanged) {
                exit = DiagnosticExit.NETWORK_CHANGED
            } catch (_: CancellationException) {
                exit = DiagnosticExit.STOPPED
            } catch (_: Exception) {
                exit = DiagnosticExit.FAILED
            } finally {
                val complete = initial.copy(samples = samples.toList(), exit = exit)
                withContext(NonCancellable) {
                    live.value = complete
                    if (presetVersion != null) {
                        savedAllowlist.value = complete
                        val now = System.currentTimeMillis()
                        val history = (listOf(complete) + savedAllowlistHistory.value).distinctBy { it.startedAt }
                            .filter { now - it.startedAt <= 90 * 86_400_000L }.take(100)
                        savedAllowlistHistory.value = history
                        withContext(Dispatchers.IO) {
                            save(allowlistFile, complete)
                            save(allowlistHistoryFile, history)
                        }
                    } else {
                        val history = (listOf(complete) + savedLatency.value).take(16)
                        savedLatency.value = history
                        withContext(Dispatchers.IO) { save(latencyFile, history) }
                    }
                }
            }
        }
        return true
    }

    fun stop() { running?.cancel() }

    @RequiresApi(Build.VERSION_CODES.M)
    fun currentRoute(): DiagnosticRoute = route(manager.activeNetwork)

    @RequiresApi(Build.VERSION_CODES.M)
    private fun assertRoute(network: Network, before: DiagnosticRoute) {
        val after = route(network)
        if (manager.activeNetwork != network || before.transport != after.transport ||
            before.operator != after.operator || before.dns != after.dns || before.localProxy != after.localProxy ||
            before.captivePortal != after.captivePortal) throw RouteChanged()
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private fun route(network: Network?): DiagnosticRoute {
        val capabilities = network?.let(manager::getNetworkCapabilities)
        val properties = network?.let(manager::getLinkProperties)
        val transport = when {
            capabilities == null -> DiagnosticTransport.OFFLINE
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> DiagnosticTransport.VPN
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> DiagnosticTransport.WIFI
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> DiagnosticTransport.CELLULAR
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> DiagnosticTransport.ETHERNET
            else -> DiagnosticTransport.OTHER
        }
        val operator = if (transport == DiagnosticTransport.CELLULAR) {
            runCatching {
                (app.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager).networkOperatorName
            }.getOrNull()?.takeIf(String::isNotBlank)
        } else null
        return DiagnosticRoute(
            transport, operator, capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
            properties?.dnsServers.orEmpty().mapNotNull { it.hostAddress },
            appStatus.first == AppStatus.Running || manager.defaultProxy != null,
            capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL),
        )
    }

    fun json(run: DiagnosticRun): String = gson.toJson(run)

    private fun save(file: AtomicFile, value: Any) {
        runCatching {
            val output = file.startWrite()
            try {
                output.write(gson.toJson(value).encodeToByteArray())
                file.finishWrite(output)
            } catch (failure: Exception) {
                file.failWrite(output)
                throw failure
            }
        }.onFailure { android.util.Log.w("NetEvolve", "Could not save diagnostic run", it) }
    }

    private class RouteChanged : Exception()
}
