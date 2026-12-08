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
    val captivePortal: Boolean? = null,
) {
    val verifiedCellular: Boolean get() = transport == DiagnosticTransport.CELLULAR && !localProxy
    val directAllowlistRoute: Boolean get() = !localProxy &&
        (transport == DiagnosticTransport.CELLULAR || transport == DiagnosticTransport.WIFI)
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
    val classifierVersion: String? = null,
) {
    val expectedCount: Int get() = groups.sumOf { it.resources.size } * attempts
}

internal enum class AllowlistFinding { INSUFFICIENT, OFFLINE, SELECTIVE, REACHABLE }

internal const val ALLOWLIST_PRESET_VERSION = "2026-12-07-r3"
internal const val ALLOWLIST_CLASSIFIER_VERSION = "r4-1"
internal const val LAST_ALLOWLIST_FILE = "r2-allowlist.json"

/** Requires two observations per built-in resource on the same eligible route. */
internal fun classifyAllowlist(run: DiagnosticRun): AllowlistFinding {
    if (run.classifierVersion == ALLOWLIST_CLASSIFIER_V2) return allowlistV2(run)
    val adaptive = run.classifierVersion == ALLOWLIST_CLASSIFIER_VERSION
    val eligible = if (adaptive) run.route.directAllowlistRoute else run.route.verifiedCellular
    if (run.exit != DiagnosticExit.DONE || !eligible || run.attempts < 2 ||
        run.groups.size < 3 || run.groups.take(3).any { it.resources.size < 2 }) return AllowlistFinding.INSUFFICIENT
    if (adaptive && (run.method != ProbeStage.HTTP || run.groups.take(3).map { it.resources.size } != listOf(32, 33, 55))) {
        return AllowlistFinding.INSUFFICIENT
    }

    val samples = run.samples.groupBy(DiagnosticSample::attempt)
    val findings = (1..run.attempts).map { attempt ->
        val rows = samples[attempt].orEmpty().groupBy(DiagnosticSample::group)
        val results = run.groups.take(3).mapIndexed { index, group ->
            val selected = rows[index].orEmpty()
            if (selected.size != group.resources.size ||
                selected.map(DiagnosticSample::resource).toSet() != group.resources.toSet()) {
                return AllowlistFinding.INSUFFICIENT
            }
            selected.map(DiagnosticSample::result)
        }
        val reachable = results.map { group ->
            group.count {
                if (adaptive) it.failedStage == null && it.status in 200..299 && ProbeStage.TLS in it.times
                else it.accessible
            }.toDouble() / group.size
        }
        val transportFailures = results.map { group -> group.count {
            it.failedStage in setOf(ProbeStage.TCP, ProbeStage.TLS) && it.error in setOf(ProbeError.TIMEOUT, ProbeError.IO)
        }.toDouble() / group.size }
        val unavailable = results.map { group -> group.count {
            it.failedStage != null && it.status == null && it.error in setOf(ProbeError.TIMEOUT, ProbeError.IO, ProbeError.NAME)
        }.toDouble() / group.size }
        when {
            reachable.all { it == 0.0 } && unavailable.all { it >= .75 } -> AllowlistFinding.OFFLINE
            reachable[0] >= .85 && reachable[1] <= .40 && reachable[2] <= .20 &&
                transportFailures[1] >= .50 && transportFailures[2] >= .50 -> AllowlistFinding.SELECTIVE
            reachable[0] >= .80 && reachable[1] >= .70 && reachable[2] >= .80 -> AllowlistFinding.REACHABLE
            else -> AllowlistFinding.INSUFFICIENT
        }
    }
    if (!adaptive) return findings.distinct().singleOrNull() ?: AllowlistFinding.INSUFFICIENT
    // Allow a third full round to corroborate a borderline series. Conflicting
    // verdicts, mixed technical outages and a single decisive round stay unresolved.
    val conclusive = findings.filterNot { it == AllowlistFinding.INSUFFICIENT }
    return conclusive.firstOrNull()?.takeIf { conclusive.size >= 2 && conclusive.all { result -> result == it } }
        ?: AllowlistFinding.INSUFFICIENT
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
