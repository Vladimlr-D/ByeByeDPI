package io.github.romanvht.byedpi.lab

import android.net.Network
import io.github.romanvht.byedpi.diagnostics.DiagnosticControlAttempt
import io.github.romanvht.byedpi.diagnostics.DiagnosticStandardControl
import androidx.annotation.Keep
import java.net.InetSocketAddress
import java.util.UUID

@Keep
// ADAPTIVE is the unified laboratory policy; STANDARD and STRICT also identify historical proof types.
internal enum class ResearchControlMode { STANDARD, STRICT, ADAPTIVE }

internal fun ResearchControlMode.usesLocalScreening(phase: ResearchPhase): Boolean =
    this == ResearchControlMode.ADAPTIVE && phase == ResearchPhase.SCREENING

internal fun ResearchControlMode.controlProbeReserve(phase: ResearchPhase): Int = when {
    usesLocalScreening(phase) -> 0
    this == ResearchControlMode.STRICT -> 2
    this == ResearchControlMode.ADAPTIVE -> ResearchControlEndpoint.MAX_PROBES_PER_BATCH + 1
    else -> ResearchControlEndpoint.MAX_PROBES_PER_BATCH
}

internal enum class ResearchControlEndpoint(val url: String) {
    ANDROID("https://connectivitycheck.gstatic.com/generate_204"),
    CLOUDFLARE("https://cp.cloudflare.com/generate_204");

    val contractSha256 get() = knowledgeDigest("netevolve-standard-tls-v1:$url")

    suspend fun measure(client: ResearchProbeClient, deadlineMs: Int, direct: ResearchDirectConnection? = null): ResearchProbe {
        // The public service receives a cache-buster with no device, research, strategy or target identifiers.
        return client.measureConnectivityControl("$url?probe=${UUID.randomUUID()}", deadlineMs, direct)
    }

    companion object {
        // Both paths for up to two opening endpoints, then both paths for the matching closing endpoint.
        const val MAX_PROBES_PER_BATCH = 6
        fun fromFingerprint(fingerprint: String?) = entries.firstOrNull { it.contractSha256 == fingerprint }
    }
}

/** Diagnostic phase markers only. They never participate in admissibility. */
internal enum class DirectControlStep { NETWORK_BIND, DNS_LOOKUP, DNS_RESOLVED, TCP_CONNECT, TCP_CONNECTED }

internal class DirectControlProgress {
    @Volatile var lastObserved: DirectControlStep? = null
}

internal fun Network.researchDirectConnection(progress: DirectControlProgress? = null) =
    ResearchDirectConnection { socket, host, port, remainingMs ->
        progress?.lastObserved = DirectControlStep.NETWORK_BIND
        bindSocket(socket)
        progress?.lastObserved = DirectControlStep.DNS_LOOKUP
        val address = getByName(host)
        progress?.lastObserved = DirectControlStep.DNS_RESOLVED
        val target = InetSocketAddress(address, port)
        val timeout = remainingMs()
        progress?.lastObserved = DirectControlStep.TCP_CONNECT
        socket.connect(target, timeout)
        progress?.lastObserved = DirectControlStep.TCP_CONNECTED
    }

internal data class ResearchStandardObservation(
    val id: String,
    val elapsedMs: Long,
    val socksReplyCode: Int?,
) {
    companion object {
        fun from(probe: ResearchProbe, now: Long, throughWorker: Boolean): ResearchStandardObservation? {
            val reply = if (throughWorker) 0 else null
            return if (probe.success && probe.failure == null && probe.statusCode == 204 &&
                probe.socksReplyCode == reply && probe.transportDetail == "CONTROL_BODY_VERIFIED") {
                ResearchStandardObservation(UUID.randomUUID().toString(), now, reply)
            } else null
        }
    }
}

internal const val STANDARD_CONTROL_MAX_AGE_MS = 5_000L

/** Only a transport interruption, never a TLS/certificate or response-contract failure. */
internal fun ResearchProbe.canRetryClosingDirect(): Boolean =
    !success && failure in setOf(ProbeFailure.CONNECT, ProbeFailure.IO, ProbeFailure.TIMEOUT) &&
        socksReplyCode == null && statusCode == null &&
        transportDetail in setOf("IO_ERROR", "SOCKET_TIMEOUT", "PROBE_DEADLINE", "UNEXPECTED_EOF")

/** A worker fault is local only after the direct control at the same boundary has passed. */
internal suspend fun readStandardBoundary(
    endpoint: ResearchControlEndpoint,
    boundary: String,
    completed: Int,
    planned: Int,
    now: () -> Long,
    measure: suspend (direct: Boolean) -> ResearchProbe,
    diagnostic: suspend (label: String, probe: ResearchProbe, valid: Boolean) -> Unit,
    retryClosingDirect: Boolean = false,
    directStep: () -> DirectControlStep? = { null },
    diagnosticPhase: String? = null,
): Pair<ResearchStandardObservation, ResearchStandardObservation> {
    suspend fun observe(direct: Boolean): ResearchStandardObservation {
        var probe = measure(direct)
        var proof = ResearchStandardObservation.from(probe, now(), !direct)
        val path = if (direct) "DIRECT" else "WORKER"
        val label = "STANDARD_CONTROL_${boundary}_${path}_${endpoint.name}"
        fun sample() = DiagnosticControlAttempt(probe.pathStage?.name, if (direct) directStep() else null,
            probe.elapsedMs, probe.deadlineMs, probe.failure?.name, probe.transportDetail,
            probe.statusCode, probe.bytes, probe.executionTiming)
        val initial = if (proof == null) sample() else null
        var retry: DiagnosticControlAttempt? = null
        fun evidence(retryWithoutProbe: String? = null) = DiagnosticStandardControl(
            boundary, path, endpoint.name, diagnosticPhase, checkNotNull(initial), retry, retryWithoutProbe)
        diagnostic(label, probe, proof != null)
        if (proof == null && direct && boundary == "AFTER" && retryClosingDirect && probe.canRetryClosingDirect()) {
            // The caller caps each request to the original boundary window and
            // checks the same Android network. Never switch endpoints here.
            probe = try {
                measure(true)
            } catch (fault: ResearchBatchFault) {
                throw fault.withStandardControl(evidence(fault.issue.reason))
            }
            proof = ResearchStandardObservation.from(probe, now(), false)
            if (proof == null) retry = sample()
            diagnostic("${label}_RETRY", probe, proof != null)
        }
        if (proof != null) return proof
        probe.executionFault?.let {
            throw ResearchBatchFault(ResearchTransportIssue(ResearchPathStage.CONTEXT, it,
                completed, completed, planned, retryable = false), diagnosticStandardControl = evidence())
        }
        val stage = probe.pathStage ?: ResearchPathStage.CONTEXT
        val reason = probe.transportDetail ?: probe.failure?.name ?: "CONTROL_UNKNOWN"
        val local = !direct && when (stage) {
            ResearchPathStage.SOCKS_CONNECT -> probe.failure == ProbeFailure.SOCKS && probe.socksReplyCode == null &&
                reason in setOf("PROBE_DEADLINE", "SOCKET_TIMEOUT")
            ResearchPathStage.DESTINATION_TLS -> probe.socksReplyCode == 0 && (probe.failure == ProbeFailure.TLS ||
                probe.failure == ProbeFailure.TIMEOUT && reason in setOf("PROBE_DEADLINE", "SOCKET_TIMEOUT"))
            else -> false
        }
        throw ResearchBatchFault(ResearchTransportIssue(stage, "${label}_$reason", completed, completed, planned,
            retryable = local, isolatedStandardControl = local), diagnosticStandardControl = evidence())
    }
    return observe(true) to observe(false)
}

internal data class ResearchStandardOpening(
    val endpoint: ResearchControlEndpoint,
    val direct: ResearchStandardObservation,
    val worker: ResearchStandardObservation,
)

internal suspend fun readStandardOpening(
    preferred: ResearchControlEndpoint?,
    boundary: suspend (ResearchControlEndpoint) -> Pair<ResearchStandardObservation, ResearchStandardObservation>,
): ResearchStandardOpening {
    val endpoints = if (preferred == null) ResearchControlEndpoint.entries
        else listOf(preferred) + ResearchControlEndpoint.entries.filterNot { it == preferred }
    var fault: ResearchBatchFault? = null
    var localFault: ResearchBatchFault? = null
    for (endpoint in endpoints) {
        try {
            val (direct, worker) = boundary(endpoint)
            return ResearchStandardOpening(endpoint, direct, worker)
        } catch (error: ResearchBatchFault) {
            if (isProbeExecutionFault(error.issue.reason)) throw error
            if (error.issue.isolatedStandardControl) localFault = error else fault = error
        }
    }
    throw checkNotNull(fault ?: localFault)
}

/** Standard proof is bounded to one Android network and one batch, with direct and worker TLS controls. */
internal data class ResearchStandardControlTrail(
    val endpointFingerprint: String,
    val batchStartedMs: Long,
    val batchFinishedMs: Long,
    val directBefore: ResearchStandardObservation,
    val workerBefore: ResearchStandardObservation,
    val directAfter: ResearchStandardObservation,
    val workerAfter: ResearchStandardObservation,
) {
    fun controlIds(): List<String> = listOf(directBefore.id, workerBefore.id, directAfter.id, workerAfter.id)

    fun verifiedScope(networkHandle: Long, contextId: String): ResearchControlScope? {
        val endpoint = ResearchControlEndpoint.fromFingerprint(endpointFingerprint) ?: return null
        val openingDirect: ResearchStandardObservation? = directBefore
        val openingWorker: ResearchStandardObservation? = workerBefore
        val closingDirect: ResearchStandardObservation? = directAfter
        val closingWorker: ResearchStandardObservation? = workerAfter
        if (openingDirect == null || openingWorker == null || closingDirect == null || closingWorker == null ||
            networkHandle == 0L || !isResearchUuid(contextId) || batchStartedMs < 0 || batchFinishedMs < batchStartedMs) return null
        if (listOf(openingDirect, closingDirect).any { it.socksReplyCode != null } ||
            listOf(openingWorker, closingWorker).any { it.socksReplyCode != 0 }) return null
        val before = listOf(openingDirect, openingWorker)
        val after = listOf(closingDirect, closingWorker)
        if (before.any { it.elapsedMs !in (batchStartedMs - STANDARD_CONTROL_MAX_AGE_MS).coerceAtLeast(0)..batchStartedMs } ||
            after.any { it.elapsedMs < batchFinishedMs || it.elapsedMs - batchFinishedMs > STANDARD_CONTROL_MAX_AGE_MS }) return null
        val ids = (before + after).map { it.id }
        if (ids.distinct().size != ids.size || !ids.all(::isResearchUuid)) return null
        return ResearchControlScope(knowledgeDigest("android-network:$networkHandle:$contextId"),
            endpoint.contractSha256, ResearchControlMode.STANDARD)
    }

}
