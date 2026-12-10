package io.github.romanvht.byedpi.lab

import android.net.Network
import androidx.annotation.Keep
import java.net.InetSocketAddress
import java.util.UUID

@Keep
internal enum class ResearchControlMode { STANDARD, STRICT }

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

internal fun Network.researchDirectConnection() = ResearchDirectConnection { socket, host, port, remainingMs ->
    bindSocket(socket)
    val address = getByName(host)
    socket.connect(InetSocketAddress(address, port), remainingMs())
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

/** A worker fault is local only after the direct control at the same boundary has passed. */
internal suspend fun readStandardBoundary(
    endpoint: ResearchControlEndpoint,
    boundary: String,
    completed: Int,
    planned: Int,
    now: () -> Long,
    measure: suspend (direct: Boolean) -> ResearchProbe,
    diagnostic: suspend (label: String, probe: ResearchProbe, valid: Boolean) -> Unit,
): Pair<ResearchStandardObservation, ResearchStandardObservation> {
    suspend fun observe(direct: Boolean): ResearchStandardObservation {
        val probe = measure(direct)
        val proof = ResearchStandardObservation.from(probe, now(), !direct)
        val path = if (direct) "DIRECT" else "WORKER"
        val label = "STANDARD_CONTROL_${boundary}_${path}_${endpoint.name}"
        diagnostic(label, probe, proof != null)
        if (proof != null) return proof
        val stage = probe.pathStage ?: ResearchPathStage.CONTEXT
        val reason = probe.transportDetail ?: probe.failure?.name ?: "CONTROL_UNKNOWN"
        val local = !direct && when (stage) {
            ResearchPathStage.SOCKS_CONNECT -> probe.failure == ProbeFailure.SOCKS && probe.socksReplyCode == null &&
                reason in setOf("PROBE_DEADLINE", "SOCKET_TIMEOUT")
            ResearchPathStage.DESTINATION_TLS -> probe.socksReplyCode == 0 && (probe.failure == ProbeFailure.TLS ||
                probe.failure == ProbeFailure.TIMEOUT && reason in setOf("PROBE_DEADLINE", "SOCKET_TIMEOUT"))
            else -> false
        }
        // A transient failure of the direct reference is not attributable to the
        // strategy. Retry the whole attempt once, but stop if the reference still fails.
        val transientDirect = direct && (probe.failure in setOf(ProbeFailure.TIMEOUT, ProbeFailure.CONNECT, ProbeFailure.DNS) &&
            reason in setOf("PROBE_DEADLINE", "SOCKET_TIMEOUT") || reason == "PROBE_EXECUTOR_BUSY")
        throw ResearchBatchFault(ResearchTransportIssue(stage, "${label}_$reason", completed, completed, planned,
            retryable = local || transientDirect, isolatedStandardControl = local))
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

    fun boundaryTimingValid(): Boolean {
        val before = listOf<ResearchStandardObservation?>(directBefore, workerBefore)
        val after = listOf<ResearchStandardObservation?>(directAfter, workerAfter)
        if (batchStartedMs < 0 || batchFinishedMs < batchStartedMs) return false
        return before.all { it != null && it.elapsedMs in (batchStartedMs - MAX_CONTROL_AGE_MS).coerceAtLeast(0)..batchStartedMs } &&
            after.all { it != null && it.elapsedMs >= batchFinishedMs && it.elapsedMs - batchFinishedMs <= MAX_CONTROL_AGE_MS }
    }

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
        if (!boundaryTimingValid()) return null
        val ids = (before + after).map { it.id }
        if (ids.distinct().size != ids.size || !ids.all(::isResearchUuid)) return null
        return ResearchControlScope(knowledgeDigest("android-network:$networkHandle:$contextId"),
            endpoint.contractSha256, ResearchControlMode.STANDARD)
    }

    private companion object {
        // Each opening/closing boundary can contain two sequential probes with separate deadlines.
        const val MAX_CONTROL_AGE_MS = 5_000L
    }
}
