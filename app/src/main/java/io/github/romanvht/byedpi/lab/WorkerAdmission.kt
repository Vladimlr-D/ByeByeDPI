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

internal data class WorkerLimits(
    val capability: Int, val certified: Int, val runtime: Int, val route: Int,
    val hardLimit: Int = capability, val hardReason: String? = null,
)

internal data class WorkerAdmission(val count: Int, val blocker: String?, val notice: String? = null) {
    val allowed get() = blocker == null
}

internal fun ResearchWorkerPolicy.admission(limits: WorkerLimits): WorkerAdmission {
    if (!validRequest) return WorkerAdmission(0, "INVALID_WORKER_REQUEST")
    if (limits.hardLimit == 0 || fixed && limits.hardLimit < requested)
        return WorkerAdmission(0, limits.hardReason ?: "WORKER_HARD_LIMIT")
    if (fixed) {
        if (limits.capability < requested) return WorkerAdmission(0, "WORKER_CAPABILITY_LIMIT")
        val notice = when {
            limits.certified < requested || limits.route < requested -> "WORKER_MANUAL_UNCERTIFIED"
            limits.runtime < requested -> "WORKER_MANUAL_ABOVE_RECOMMENDATION"
            else -> null
        }
        return WorkerAdmission(requested, null, notice)
    }
    val cap = minOf(requested, limits.capability, limits.certified.coerceAtLeast(1), limits.runtime, limits.route, limits.hardLimit)
    val count = ResearchWorkerPolicy.certificationLevels.lastOrNull { it <= cap } ?: 0
    val reason = when {
        count == 0 -> "WORKER_HARD_LIMIT"
        count == requested -> null
        limits.capability < requested -> "WORKER_CAPABILITY_LIMIT"
        limits.route < requested -> "WORKER_ROUTE_PROOF_REQUIRED"
        limits.runtime < requested -> "WORKER_RESOURCE_LIMIT"
        else -> "WORKER_CERTIFICATION_REQUIRED"
    }
    return if (count == 0) WorkerAdmission(0, reason) else WorkerAdmission(count, null, reason)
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
        ResearchWorkerPolicy.certificationLevels.takeWhile { level ->
            entries[level]?.let { it.passed && now - it.timestampMs in 0..MAX_AGE_MS } == true
        }
    }

    fun record(certificate: WorkerIsolationCertificate) = synchronized(lock) {
        require(certificate.level in ResearchWorkerPolicy.certificationLevels && validEvidenceId(certificate.evidenceId))
        val previous = read().orEmpty()
        val lower = ResearchWorkerPolicy.certificationLevels.takeWhile { it < certificate.level }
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
            require(rows.all { it.level in ResearchWorkerPolicy.certificationLevels && it.timestampMs > 0 && validEvidenceId(it.evidenceId) &&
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

internal data class WorkerResources(val recommended: Int, val hardLimit: Int, val reason: String? = null)

internal fun workerResources(context: Context): WorkerResources {
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        ?: return WorkerResources(1, 0, "WORKER_RESOURCE_STATE_UNAVAILABLE")
    val info = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
    val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        context.getSystemService(PowerManager::class.java)?.currentThermalStatus
    } else null
    if (info.lowMemory) return WorkerResources(1, 0, "WORKER_SYSTEM_MEMORY_LOW")
    if (thermal != null && thermal >= PowerManager.THERMAL_STATUS_CRITICAL)
        return WorkerResources(1, 0, "WORKER_THERMAL_CRITICAL")
    val memorySlots = ((info.availMem - info.threshold) / (64L * 1024 * 1024)).coerceIn(1, 8).toInt()
    val recommended = if (manager.isLowRamDevice || Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && thermal == null ||
        (thermal ?: 0) >= PowerManager.THERMAL_STATUS_SEVERE) 1
        else minOf(memorySlots, Runtime.getRuntime().availableProcessors().coerceAtLeast(1))
    return WorkerResources(recommended, 8)
}

internal fun workerRuntimeLimit(context: Context): Int = workerResources(context).let { minOf(it.recommended, it.hardLimit) }

/** A loopback certificate alone cannot grant an external route level. */
internal fun productionWorkerLimits(context: Context, certified: Int = 0): WorkerLimits {
    val resources = workerResources(context)
    return WorkerLimits(io.github.romanvht.byedpi.services.NativeWorkerPool.capacity, certified,
        resources.recommended, 1, resources.hardLimit, resources.reason)
}
