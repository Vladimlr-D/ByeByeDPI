package io.github.romanvht.byedpi.lab

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.annotation.Keep
import io.github.romanvht.byedpi.BuildConfig
import io.github.romanvht.byedpi.benchmark.benchmarkHash
import io.github.romanvht.byedpi.benchmark.benchmarkJson
import io.github.romanvht.byedpi.benchmark.writeAtomic
import java.io.File

internal data class WorkerLimits(val capability: Int, val certified: Int, val runtime: Int, val route: Int)

internal data class WorkerAdmission(val count: Int, val blocker: String?) {
    val allowed get() = blocker == null
}

internal fun ResearchWorkerPolicy.admission(limits: WorkerLimits): WorkerAdmission {
    if (!validRequest) return WorkerAdmission(0, "INVALID_WORKER_REQUEST")
    val cap = minOf(requested, limits.capability, limits.certified, limits.runtime, limits.route)
    val count = ResearchWorkerPolicy.levels.lastOrNull { it <= cap } ?: 0
    val reason = when {
        count == 0 -> "WORKER_RESOURCE_LIMIT"
        !fixed || count == requested -> null
        limits.capability < requested -> "WORKER_CAPABILITY_LIMIT"
        limits.runtime < requested -> "WORKER_RESOURCE_LIMIT"
        limits.certified < requested -> "WORKER_CERTIFICATION_REQUIRED"
        else -> "WORKER_ROUTE_PROOF_REQUIRED"
    }
    return WorkerAdmission(if (reason == null) count else 0, reason)
}

@Keep
internal data class WorkerIsolationCertificate(
    val level: Int, val evidenceId: String, val timestampMs: Long, val passed: Boolean, val reason: String?,
)

/** BT14 stores local process evidence. External route qualification is a separate release gate. */
internal class WorkerIsolationStore(context: Context) {
    private val file = File(context.noBackupFilesDir, "bt14-isolation-v1.json")
    private val scope = listOf(BuildConfig.VERSION_CODE, BuildConfig.BENCHMARK_SOURCE_COMMIT, RESEARCH_CORE_VERSION,
        Build.FINGERPRINT, Build.SUPPORTED_ABIS?.firstOrNull(), POLICY_VERSION).joinToString("|").toByteArray().benchmarkHash()

    @Keep
    private data class State(val schemaVersion: Int, val scope: String, val certificates: List<WorkerIsolationCertificate>)

    fun availableLevels(now: Long = System.currentTimeMillis()): List<Int> = synchronized(lock) {
        val entries = read().orEmpty().associateBy(WorkerIsolationCertificate::level)
        ResearchWorkerPolicy.levels.takeWhile { level ->
            entries[level]?.let { it.passed && now - it.timestampMs in 0..MAX_AGE_MS } == true
        }
    }

    fun record(certificate: WorkerIsolationCertificate) = synchronized(lock) {
        require(certificate.level in ResearchWorkerPolicy.levels && validEvidenceId(certificate.evidenceId))
        val previous = read().orEmpty()
        val lower = ResearchWorkerPolicy.levels.takeWhile { it < certificate.level }
        require(lower.all { it in availableLevels(certificate.timestampMs) }) { "BT14 lower levels are missing" }
        val retained = previous.filter { it.level < certificate.level }
        writeAtomic(file, benchmarkJson.toJson(State(1, scope, retained + certificate)).toByteArray())
    }

    private fun read(): List<WorkerIsolationCertificate>? {
        if (file.length() !in 1..8192) return null
        return runCatching {
            val state = benchmarkJson.fromJson(file.readText(), State::class.java)
            require(state.schemaVersion == 1 && state.scope == scope)
            val rows = state.certificates
            require(rows.size <= 4 && rows.map { it.level }.toSet().size == rows.size)
            require(rows.all { it.level in ResearchWorkerPolicy.levels && it.timestampMs > 0 && validEvidenceId(it.evidenceId) &&
                ((it.reason == null) == it.passed) })
            rows
        }.getOrNull()
    }

    private fun validEvidenceId(value: String?) =
        value != null && runCatching { java.util.UUID.fromString(value).toString() == value }.getOrDefault(false)

    private companion object {
        val lock = Any()
        const val POLICY_VERSION = 1
        const val MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
    }
}

internal fun workerRuntimeLimit(context: Context): Int {
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 1
    val info = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
    if (info.lowMemory || manager.isLowRamDevice) return 1
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val power = context.getSystemService(PowerManager::class.java)
        if (power == null || power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) return 1
    }
    val memorySlots = ((info.availMem - info.threshold) / (64L * 1024 * 1024)).coerceIn(1, 8).toInt()
    return minOf(memorySlots, Runtime.getRuntime().availableProcessors().coerceAtLeast(1))
}

/** The baseline stays available. A loopback certificate alone cannot grant an external route level. */
internal fun productionWorkerLimits(context: Context, certified: Int = ResearchWorkerPolicy.levels.first()): WorkerLimits = WorkerLimits(
    capability = io.github.romanvht.byedpi.services.NativeWorkerPool.capacity,
    certified = certified,
    runtime = workerRuntimeLimit(context),
    route = ResearchWorkerPolicy.levels.first(),
)
