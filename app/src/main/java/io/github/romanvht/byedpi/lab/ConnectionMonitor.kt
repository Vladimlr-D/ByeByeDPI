package io.github.romanvht.byedpi.lab

import android.content.Context
import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.SystemClock
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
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

    fun trace(): List<MonitorTraceRow> = read("diagnostic-trace.json", Array<MonitorTraceRow>::class.java)?.toList().orEmpty()
    fun writeTrace(rows: List<MonitorTraceRow>) = write("diagnostic-trace.json", rows)

    fun live(): LiveMonitorReading? = read("live.json", LiveMonitorReading::class.java)
    fun writeLive(value: LiveMonitorReading?) {
        if (value == null) File(directory, "live.json").delete() else write("live.json", value)
    }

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

/** UI visibility is shared with the separate native service process, not inferred
 * from foreground-service importance. A missed stop/process death expires the heartbeat. */
internal object MonitorVisibility {
    private const val FILE = "monitor-visible-v2"
    private const val MAX_AGE = 3_500L
    fun visible(context: Context, now: Long = SystemClock.elapsedRealtime()): Boolean =
        runCatching { now - File(context.noBackupFilesDir, FILE).readText().trim().toLong() in 0..MAX_AGE }
            .getOrDefault(false)

    fun install(app: Application) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val lock = Any()
        val count = java.util.concurrent.atomic.AtomicInteger()
        var ticker: Job? = null
        suspend fun publish() = withContext(Dispatchers.IO) {
            synchronized(lock) {
                val file = File(app.noBackupFilesDir, FILE)
                val temporary = File(app.noBackupFilesDir, "$FILE.pending")
                runCatching {
                    temporary.writeText(if (count.get() > 0) SystemClock.elapsedRealtime().toString() else "-100000")
                    check(temporary.renameTo(file))
                }
            }
        }
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (count.incrementAndGet() == 1) ticker = scope.launch {
                    while (isActive) { publish(); delay(1_000L) }
                }
            }
            override fun onActivityStopped(activity: Activity) {
                if (count.updateAndGet { (it - 1).coerceAtLeast(0) } == 0) {
                    ticker?.cancel()
                    scope.launch { publish() }
                }
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}

/** V3 means observed HTTP status, not V4 contract success or app functionality. */
internal const val HTTP_OBSERVATION_MONITOR_VERSION = 3

@Keep
internal data class LiveMonitorReading(
    val capturedAt: Long, val capturedElapsed: Long, val workerPid: Int,
    val networkHandle: Long, val foreground: Boolean, val validSamples: Int, val samples: Int,
    val targetCount: Int, val totalTargets: Int,
    val stability: Double?, val availability: Double?, val latencyMs: Long?,
    val metricVersion: Int = HTTP_OBSERVATION_MONITOR_VERSION,
) {
    fun isFresh(now: Long): Boolean =
        metricVersion == HTTP_OBSERVATION_MONITOR_VERSION &&
            now - capturedElapsed in 0..(if (foreground) 3_500L else 15_000L)
    fun notificationText(context: Context): String {
        fun percent(value: Double?) = value?.let(::localizedResearchPercent) ?: "—"
        return context.getString(R.string.r10_monitor_notification, percent(stability), percent(availability),
            latencyMs?.let { context.getString(R.string.r2_milliseconds, it) } ?: "—", validSamples, samples)
    }
}

/** Privacy-safe diagnostic observations, not URL history or an attestation of the route. */
@Keep
internal data class MonitorTraceRow(
    val build: Int, val capturedAt: Long, val startElapsedMs: Long,
    val durationMs: Long, val foreground: Boolean, val outcome: String,
    val targetCount: Int, val windowSamples: Int?, val validWindowSamples: Int?,
    val stability: Double?, val availability: Double?, val latencyMs: Long?,
)

internal class MonitorTrace {
    private val foreground = ArrayDeque<MonitorTraceRow>()
    private val background = ArrayDeque<MonitorTraceRow>()
    fun add(row: MonitorTraceRow) {
        val rows = if (row.foreground) foreground else background
        rows.addLast(row)
        while (rows.size > 60) rows.removeFirst()
    }
    fun snapshot() = (foreground + background).sortedBy { it.startElapsedMs }
}

/** Excludes pre-clear observations without deleting the user's analytics history. */
internal fun monitorTraceAfterClear(rows: List<MonitorTraceRow>, clearedAt: Long?): List<MonitorTraceRow> =
    rows.filter { clearedAt == null || it.capturedAt >= clearedAt }.takeLast(120)

internal data class LiveMonitorSample(val stability: Double, val availability: Double, val latencyMs: Double?)

internal fun liveMonitorSample(probes: List<ResearchProbe>, targets: List<ResearchResource>, validated: Boolean): LiveMonitorSample? {
    if (!usableMonitorBatch(probes, targets.size * 2, validated)) return null
    val groups = probes.groupBy { ResearchResource(it.url, it.category) }
    if (groups.keys != targets.toSet() || groups.values.any { it.size != 2 }) return null
    val observed = endpointObservations(probes) ?: return null
    val delays = probes.filter { it.endpointObservationKind() == EndpointObservationKind.HTTP_STATUS }.map { it.elapsedMs }
    return LiveMonitorSample(observed.resourceRepeatability, observed.resourceAvailability,
        delays.takeIf { it.isNotEmpty() }?.average())
}

/** Invalid samples occupy a time/count slot but do not become zero or extend old evidence. */
internal class LiveMonitorWindow {
    private data class Entry(val elapsed: Long, val value: LiveMonitorSample?)
    private val entries = ArrayDeque<Entry>()
    private var mode: Boolean? = null
    fun clear() { entries.clear(); mode = null }
    fun add(elapsed: Long, foreground: Boolean, sample: LiveMonitorSample?) {
        if (mode != foreground) clear()
        mode = foreground
        entries.addLast(Entry(elapsed, sample))
        if (foreground) while (entries.isNotEmpty() && elapsed - entries.first().elapsed >= 10_000L) entries.removeFirst()
        while (entries.size > 10) entries.removeFirst()
    }
    fun reading(wall: Long, elapsed: Long, pid: Int, network: Long, foreground: Boolean,
                targets: Int, totalTargets: Int): LiveMonitorReading {
        val valid = entries.mapNotNull { it.value }
        fun mean(values: List<Double>) = values.takeIf { it.isNotEmpty() }?.average()
        return LiveMonitorReading(wall, elapsed, pid, network, foreground, valid.size, entries.size, targets, totalTargets,
            mean(valid.map { it.stability }), mean(valid.map { it.availability }),
            mean(valid.mapNotNull { it.latencyMs })?.let { kotlin.math.round(it).toLong() })
    }
}

internal fun liveMonitorTargets(resources: List<ResearchResource>): List<ResearchResource> =
    (resources.distinctBy { it.category } + resources).distinct().take(4)

internal suspend fun monitorLiveConnection(
    context: Context,
    engine: ByeDpiProxy,
    configuration: Configuration,
    onReading: (LiveMonitorReading?) -> Unit = {},
) = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return@withContext
    val store = ConnectionMonitorStore(context)
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val listener = configuration.host.removeSurrounding("[", "]")
    val host = when (listener) { "0.0.0.0" -> "127.0.0.1"; "::" -> "::1"; else -> listener }
    val strategy = MessageDigest.getInstance("SHA-256")
        .digest(configuration.args.joinToString("\u0000").toByteArray())
        .joinToString("") { "%02x".format(it) }
    val profile = ResearchProfile("monitor-live-v3", 0, 1, 4, 1)
    val client = ResearchProbeClient(configuration.port, host)
    val window = LiveMonitorWindow()
    var lastNetwork: Long? = null
    var lastSelection: List<ResearchResource>? = null
    var lastRequest = 0L
    var nextArchive = 0L
    var catalogReadAt = Long.MIN_VALUE
    var catalogSelection: Set<String>? = null
    var cachedResources = emptyList<ResearchResource>()
    var published = false
    val trace = MonitorTrace()
    var traceMode: Boolean? = null
    var lastTraceWrite = Long.MIN_VALUE
    fun persistTrace() {
        runCatching { store.writeTrace(trace.snapshot()) }
            .onFailure { android.util.Log.w("ConnectionMonitor", "Diagnostic trace write failed") }
    }
    try {
        store.writeLive(null)
        while (currentCoroutineContext().isActive) {
            val started = SystemClock.elapsedRealtime()
            val foreground = MonitorVisibility.visible(context, started)
            val interval = if (foreground) 1_000L else 6_000L
            val settings = store.settings()
            val network = connectivity.activeNetwork
            val capabilities = network?.let(connectivity::getNetworkCapabilities)
            val handle = network?.networkHandle
            val active = settings.enabled && (foreground || settings.background) && handle != null &&
                capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                engine.ownsListener(listener, configuration.port)
            var outcome = when {
                !settings.enabled -> "DISABLED"
                !foreground && !settings.background -> "BACKGROUND_DISABLED"
                handle == null || capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) != true -> "NO_NETWORK"
                !active -> "LISTENER_UNVERIFIED"
                else -> "INVALID"
            }
            var traceReading: LiveMonitorReading? = null
            var targetCount = 0
            try {
                if (active && network != null && capabilities != null && handle != null) {
                    if (catalogReadAt == Long.MIN_VALUE || started - catalogReadAt >= 10_000L ||
                        catalogSelection != settings.targetListIds || lastRequest != settings.refreshAt) {
                        cachedResources = monitorResources(settings.targetListIds, DomainListUtils.getLists(context))
                        catalogReadAt = started
                        catalogSelection = settings.targetListIds
                    }
                    val resources = cachedResources
                    val targets = liveMonitorTargets(resources)
                    targetCount = targets.size
                    if (lastNetwork != handle || lastSelection != targets || lastRequest != settings.refreshAt) {
                        window.clear()
                        lastNetwork = handle
                        lastSelection = targets
                        lastRequest = settings.refreshAt
                        nextArchive = 0L
                    }
                    val probes = if (targets.isEmpty()) emptyList() else coroutineScope {
                        // Two concurrent observations per target; these are not independent functional blocks.
                        // No overlapping rounds and at most eight requests per round.
                        val first = async { client.measure(targets, profile) }
                        val second = async { client.measure(targets, profile) }
                        listOf(first.await(), second.await()).flatMapIndexed { repeat, rows ->
                            rows.mapIndexed { index, probe ->
                                probe.copy(plannedOrdinal = index * 2 + repeat + 1, repeatOrdinal = repeat + 1)
                            }
                        }
                    }
                    currentCoroutineContext().ensureActive()
                    val same = connectivity.activeNetwork == network && engine.ownsListener(listener, configuration.port)
                    val validated = connectivity.getNetworkCapabilities(network)
                        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
                    if (!same) {
                        outcome = "ROUTE_CHANGED"
                        window.clear()
                        store.writeLive(null)
                        onReading(null)
                        published = false
                    } else {
                        val sample = liveMonitorSample(probes, targets, validated)
                        val elapsed = SystemClock.elapsedRealtime()
                        val wall = System.currentTimeMillis()
                        val pid = android.os.Process.myPid()
                        window.add(elapsed, foreground, sample)
                        val reading = window.reading(wall, elapsed, pid, handle, foreground, targets.size, resources.size)
                        store.writeLive(reading)
                        traceReading = reading
                        outcome = when {
                            targets.isEmpty() -> "NO_TARGETS"
                            sample != null -> "VALID"
                            else -> "INVALID"
                        }
                        published = true
                        // Reuse the existing foreground notification; never start a second native engine.
                        if (!foreground) onReading(reading)
                        if (sample != null && elapsed >= nextArchive) {
                            nextArchive = elapsed + (settings.intervalMinutes ?: 5).coerceIn(1, 180) * 60_000L
                            val type = when {
                                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "LTE/5G"
                                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                                else -> "IP"
                            }
                            val measured = ResearchMeasurement("", null, 0, ResearchPhase.CONTROL,
                                profile.copy(repeats = 2), probes.sortedBy { it.plannedOrdinal }, "ByeDPI", pid,
                                expectedResources = targets, scoringVersion = ADAPTIVE_SCORING_VERSION)
                            store.record(MonitorCycle(wall, pid, type, measured, handle, strategy, settings.targetListIds?.sorted()))
                        }
                    }
                } else if (published) {
                    window.clear()
                    store.writeLive(null)
                    onReading(null)
                    published = false
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                outcome = "ERROR"
                window.clear()
                runCatching { store.writeLive(null); onReading(null) }
                published = false
                android.util.Log.w("ConnectionMonitor", "Live measurements unavailable", failure)
            }
            val finished = SystemClock.elapsedRealtime()
            trace.add(MonitorTraceRow(BuildConfig.VERSION_CODE, System.currentTimeMillis(), started,
                (finished - started).coerceAtLeast(0L), foreground, outcome, targetCount,
                traceReading?.samples, traceReading?.validSamples, traceReading?.stability,
                traceReading?.availability, traceReading?.latencyMs))
            if (traceMode != foreground || lastTraceWrite == Long.MIN_VALUE || finished - lastTraceWrite >= 6_000L) {
                persistTrace()
                traceMode = foreground
                lastTraceWrite = finished
            }
            // Anchor cadence to start time, and react promptly when the user returns.
            while (currentCoroutineContext().isActive) {
                val remaining = started + interval - SystemClock.elapsedRealtime()
                if (remaining <= 0L || MonitorVisibility.visible(context) != foreground) break
                delay(minOf(remaining, 250L))
            }
        }
    } finally {
        if (trace.snapshot().isNotEmpty()) persistTrace()
        runCatching { store.writeLive(null) }
    }
}

internal fun monitorResources(ids: Set<String>?, available: List<DomainList>): List<ResearchResource> {
    if (ids.isNullOrEmpty()) return listOf(
        ResearchResource("https://example.org/", "web"), ResearchResource("https://www.iana.org/", "web"),
    )
    return available.filter { it.id in ids }.flatMap(DomainList::researchResources).uniqueGetTargets()
}

internal fun usableMonitorBatch(probes: List<ResearchProbe>, expected: Int, validated: Boolean): Boolean =
    expected > 0 && probes.size == expected &&
        probes.none { it.endpointObservationKind() == EndpointObservationKind.INVALID } &&
        (validated || probes.any { it.endpointObservationKind() == EndpointObservationKind.HTTP_STATUS })
