package io.github.romanvht.byedpi.lab

internal const val ALLOWLIST_CLASSIFIER_V2 = "r5-2"

internal enum class HttpProbeMethod { GET, HEAD }
internal enum class RedirectScope { SAME_ORIGIN, OTHER_OR_MISSING }

internal data class HttpProbeAttempt(val method: HttpProbeMethod, val status: Int?, val failedStage: ProbeStage?, val error: ProbeError?)

/** Proven response from the destination. It says nothing about content availability. */
internal fun ProbeResult.authenticatedReachability(): Boolean =
    failedStage == null && ProbeStage.TLS in times &&
        (status in 200..299 || status in setOf(401, 403, 404) ||
            status in 300..399 && redirectScope == RedirectScope.SAME_ORIGIN)

internal fun ProbeResult.shouldRetryAllowlistGet(): Boolean =
    status in setOf(405, 501) || failedStage == ProbeStage.HTTP &&
        error in setOf(ProbeError.IO, ProbeError.RESPONSE, ProbeError.TIMEOUT)

internal fun allowlistV2(run: DiagnosticRun): AllowlistFinding {
    if (run.exit != DiagnosticExit.DONE || run.method != ProbeStage.HTTP || !run.route.directAllowlistRoute ||
        run.route.captivePortal == true || run.attempts !in 1..3 ||
        run.groups.take(3).map { it.resources.size } != listOf(32, 33, 55)) return AllowlistFinding.INSUFFICIENT

    val roundFindings = (1..run.attempts).map { attempt ->
        val samples = run.samples.filter { it.attempt == attempt }.groupBy(DiagnosticSample::group)
        val results = run.groups.take(3).mapIndexed { index, group ->
            val rows = samples[index].orEmpty()
            if (rows.size != group.resources.size || rows.map(DiagnosticSample::resource).toSet() != group.resources.toSet()) {
                return AllowlistFinding.INSUFFICIENT
            }
            rows.map(DiagnosticSample::result)
        }
        classifyRound(results)
    }
    val coherent = roundFindings.filterNot { it == AllowlistFinding.INSUFFICIENT }.distinct()
    return when {
        coherent.size != 1 -> AllowlistFinding.INSUFFICIENT
        coherent.single() == AllowlistFinding.SELECTIVE && roundFindings.count { it == AllowlistFinding.SELECTIVE } < 2 ->
            AllowlistFinding.INSUFFICIENT
        else -> coherent.single()
    }
}

private fun classifyRound(results: List<List<ProbeResult>>): AllowlistFinding {
    val reachable = results.map { group -> group.filter(ProbeResult::authenticatedReachability) }
    val rates = reachable.zip(results).map { (proven, all) -> proven.size.toDouble() / all.size }
    // A conservative proxy for network diversity. Different prefixes alone
    // do not establish different owners, so these initial thresholds need field calibration.
    val independentPrefixes = reachable.map { group -> group.mapNotNull(ProbeResult::addressPrefix).toSet().size }
    val transportFailures = results.map { group -> group.count {
        it.failedStage in setOf(ProbeStage.TCP, ProbeStage.TLS) && it.error in setOf(ProbeError.TIMEOUT, ProbeError.IO)
    }.toDouble() / group.size }

    val offline = rates.all { it == 0.0 } && results.all { group -> group.count {
        it.status == null && it.failedStage != null && it.error in setOf(ProbeError.TIMEOUT, ProbeError.IO, ProbeError.NAME)
    }.toDouble() / group.size >= .75 }
    return when {
        rates[2] >= .80 && independentPrefixes[2] >= 3 -> AllowlistFinding.REACHABLE
        rates[0] >= .85 && rates[1] <= .40 && rates[2] <= .20 && independentPrefixes[0] >= 3 &&
            transportFailures[1] >= .50 && transportFailures[2] >= .50 -> AllowlistFinding.SELECTIVE
        offline -> AllowlistFinding.OFFLINE
        else -> AllowlistFinding.INSUFFICIENT
    }
}
