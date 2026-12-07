package io.github.romanvht.byedpi.lab

import androidx.annotation.Keep
import kotlin.math.abs
import kotlin.math.ceil

@Keep
internal enum class DiagnosticTransport { CELLULAR, WIFI, VPN, ETHERNET, OTHER, OFFLINE }

@Keep
internal data class DiagnosticRoute(
    val transport: DiagnosticTransport,
    val operator: String?,
    val validated: Boolean,
    val dns: List<String>,
    val localProxy: Boolean,
) {
    val verifiedCellular: Boolean get() = transport == DiagnosticTransport.CELLULAR && !localProxy
}

@Keep
internal enum class DiagnosticExit { DONE, STOPPED, NETWORK_CHANGED, FAILED }

@Keep
internal data class DiagnosticGroup(val resources: List<String>)

@Keep
internal data class DiagnosticSample(
    val group: Int,
    val resource: String,
    val attempt: Int,
    val result: ProbeResult,
)

@Keep
internal data class DiagnosticRun(
    val startedAt: Long,
    val route: DiagnosticRoute,
    val groups: List<DiagnosticGroup>,
    val attempts: Int,
    val timeoutMs: Int,
    val intervalMs: Int,
    val method: ProbeStage,
    val presetVersion: String?,
    val samples: List<DiagnosticSample> = emptyList(),
    val exit: DiagnosticExit? = null,
) {
    val expectedCount: Int get() = groups.sumOf { it.resources.size } * attempts
}

internal enum class AllowlistFinding { INSUFFICIENT, OFFLINE, SELECTIVE, REACHABLE }

internal const val ALLOWLIST_PRESET_VERSION = "2026-12-07-r2"

/** Requires two observations per built-in resource on the same eligible route. */
internal fun classifyAllowlist(run: DiagnosticRun): AllowlistFinding {
    if (run.exit != DiagnosticExit.DONE || !run.route.verifiedCellular || run.attempts < 2 ||
        run.groups.size < 3 || run.groups.take(3).any { it.resources.size < 2 }) return AllowlistFinding.INSUFFICIENT

    val measurements = run.samples.groupBy { it.group to it.resource }
    val groups = run.groups.take(3).mapIndexed { index, group ->
        group.resources.map { resource ->
            val samples = measurements[index to resource].orEmpty()
            if (samples.size != run.attempts || samples.map { it.attempt }.toSet() != (1..run.attempts).toSet()) {
                return AllowlistFinding.INSUFFICIENT
            }
            samples.map { it.result }
        }
    }
    val reachable = groups.map { group -> group.count { it.all(ProbeResult::accessible) }.toDouble() / group.size }
    val transportFailures = groups.map { group ->
        group.count { repeats ->
            repeats.all {
                it.failedStage in setOf(ProbeStage.TCP, ProbeStage.TLS) &&
                    it.error in setOf(ProbeError.TIMEOUT, ProbeError.IO)
            }
        }.toDouble() / group.size
    }
    val unavailable = groups.map { group ->
        group.count { repeated -> repeated.all { it.failedStage != null && it.status == null &&
            it.error in setOf(ProbeError.TIMEOUT, ProbeError.IO, ProbeError.NAME) } }.toDouble() / group.size
    }
    return when {
        reachable.all { it <= .15 } && unavailable.all { it >= .75 } -> AllowlistFinding.OFFLINE
        reachable[0] >= .75 && transportFailures[1] >= .70 && transportFailures[2] >= .70 -> AllowlistFinding.SELECTIVE
        reachable.all { it >= .60 } -> AllowlistFinding.REACHABLE
        else -> AllowlistFinding.INSUFFICIENT
    }
}

internal data class DiagnosticStats(
    val p50: Long,
    val p95: Long,
    val minimum: Long,
    val maximum: Long,
    val meanSuccessiveDifference: Double?,
)

internal fun diagnosticStats(samples: List<DiagnosticSample>, stage: ProbeStage): DiagnosticStats? {
    val completed = samples.mapNotNull { it.result.times[stage] }.sorted()
    if (completed.isEmpty()) return null
    val differences = samples.groupBy { it.resource }.values.flatMap { group ->
        group.sortedBy { it.attempt }.zipWithNext().mapNotNull { (first, next) ->
            val a = first.result.times[stage]
            val b = next.result.times[stage]
            if (a == null || b == null || next.attempt != first.attempt + 1) null else abs(b - a)
        }
    }
    fun nearestRank(quantile: Double) = completed[ceil(quantile * completed.size).toInt() - 1]
    return DiagnosticStats(nearestRank(.50), nearestRank(.95), completed.first(), completed.last(), differences.takeIf { it.isNotEmpty() }?.average())
}
