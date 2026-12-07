package io.github.romanvht.byedpi.lab

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.annotation.Keep
import com.google.gson.Gson
import io.github.romanvht.byedpi.core.ByeDpiProxy
import io.github.romanvht.byedpi.data.Configuration
import io.github.romanvht.byedpi.data.DomainList
import io.github.romanvht.byedpi.utility.DomainListUtils
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File

@Keep
internal data class MonitorSettings(
    val enabled: Boolean = true,
    val background: Boolean = true,
    val refreshAt: Long = 0,
    val targetListIds: Set<String>? = null,
    val intervalMinutes: Int? = null,
)

@Keep
internal data class MonitorCycle(
    val capturedAt: Long,
    val workerPid: Int,
    val network: String,
    val measured: ResearchMeasurement,
    val networkHandle: Long? = null,
    val strategyFingerprint: String? = null,
    val catalogIds: List<String>? = null,
)

internal class ConnectionMonitorStore(private val context: Context) {
    private val directory = File(context.filesDir, "r3-monitor")
    private val gson = Gson()

    fun settings(): MonitorSettings = read("settings.json", MonitorSettings::class.java) ?: MonitorSettings()
    fun history(): List<MonitorCycle> = read("cycles.json", Array<MonitorCycle>::class.java)?.toList().orEmpty()

    fun editSettings(transform: (MonitorSettings) -> MonitorSettings) = synchronized(settingsLock) {
        write("settings.json", transform(settings()))
    }

    fun record(cycle: MonitorCycle) {
        val supportedHistory = history().filter { it.capturedAt >= cycle.capturedAt - 7 * 86_400_000L }
        write("cycles.json", (listOf(cycle) + supportedHistory).take(2_050))
    }

    private companion object {
        val settingsLock = Any()
    }

    private fun <T> read(name: String, type: Class<T>): T? = runCatching {
        gson.fromJson(File(directory, name).readText(), type)
    }.getOrNull()

    private fun write(name: String, value: Any) {
        check(directory.isDirectory || directory.mkdirs())
        val temporary = File.createTempFile("monitor-", ".tmp", directory)
        try {
            temporary.writeText(gson.toJson(value))
            check(temporary.renameTo(File(directory, name)))
        } finally {
            temporary.delete()
        }
    }
}

internal suspend fun monitorLiveConnection(
    context: Context,
    engine: ByeDpiProxy,
    configuration: Configuration,
) = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return@withContext
    val store = ConnectionMonitorStore(context)
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val listener = configuration.host.removeSurrounding("[", "]")
    val host = when (listener) {
        "0.0.0.0" -> "127.0.0.1"
        "::" -> "::1"
        else -> listener
    }
    val strategy = MessageDigest.getInstance("SHA-256")
        .digest(configuration.args.joinToString("\u0000").toByteArray())
        .joinToString("") { "%02x".format(it) }
    val profile = ResearchProfile("monitor-v1", 1, 3, 2, 5)
    var nextCheck = 0L
    var lastRequest = 0L
    var lastNetwork: Long? = null
    var lastSelection: Set<String>? = null
    while (currentCoroutineContext().isActive) {
        val settings = store.settings()
        val network = connectivity.activeNetwork
        val capabilities = network?.let(connectivity::getNetworkCapabilities)
        val timestamp = android.os.SystemClock.elapsedRealtime()
        val handle = network?.networkHandle
        val refresh = settings.refreshAt > lastRequest
        val available = network != null && capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        val due = refresh || settings.background &&
            (timestamp >= nextCheck || handle != lastNetwork || settings.targetListIds != lastSelection)
        if (settings.enabled && capabilities != null && available && due && engine.ownsListener(listener, configuration.port)) {
            nextCheck = timestamp + (settings.intervalMinutes ?: 5).coerceIn(1, 180) * 60_000L
            lastRequest = settings.refreshAt
            lastNetwork = handle
            lastSelection = settings.targetListIds
            try {
                val targets = monitorResources(settings.targetListIds, DomainListUtils.getLists(context))
                if (targets.isEmpty() || targets.size > 200) {
                    delay(5_000L)
                    continue
                }
                val probes = ResearchProbeClient(configuration.port, host).measure(targets, profile)
                val stillValidated = connectivity.getNetworkCapabilities(network)
                    ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
                if (connectivity.activeNetwork == network && engine.ownsListener(listener, configuration.port) &&
                    usableMonitorBatch(probes, targets.size * profile.repeats, stillValidated)) {
                    val type = when {
                        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "LTE/5G"
                        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                        else -> "IP"
                    }
                    val pid = android.os.Process.myPid()
                    val measured = ResearchMeasurement("", null, 0, ResearchPhase.CONTROL, profile, probes, "ByeDPI", pid,
                        expectedResources = targets, scoringVersion = ADAPTIVE_SCORING_VERSION)
                    store.record(MonitorCycle(System.currentTimeMillis(), pid, type, measured, handle,
                        strategy, settings.targetListIds?.sorted()))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                android.util.Log.w("ConnectionMonitor", "Control measurements unavailable", failure)
            }
        }
        delay(5_000L)
    }
}

internal fun monitorResources(ids: Set<String>?, available: List<DomainList>): List<ResearchResource> {
    if (ids.isNullOrEmpty()) return listOf(
        ResearchResource("https://example.org/", "web"), ResearchResource("https://www.iana.org/", "web"),
    )
    return available.filter { it.id in ids }.flatMap { list ->
        val unsupported = unsupportedHttpControls(list)
        list.domains.filterNot(unsupported::contains).mapNotNull { value ->
            ResourceList.parse(value, ResourceKind.HTTP).entries.singleOrNull()?.let { entry ->
                val url = if (entry.startsWith("http://") || entry.startsWith("https://")) entry else "https://$entry"
                ResearchResource(url, list.id)
            }
        }
    }.uniqueGetTargets()
}

internal fun usableMonitorBatch(probes: List<ResearchProbe>, expected: Int, validated: Boolean): Boolean =
    expected > 0 && probes.size == expected && probes.none { it.failure == ProbeFailure.SOCKS } &&
        (validated || probes.any(ResearchProbe::success))
