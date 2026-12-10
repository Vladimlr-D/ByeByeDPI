package io.github.romanvht.byedpi.lab

import java.util.UUID

private val sha256 = Regex("[a-f0-9]{64}")

internal data class ResearchControlWitness(
    val id: String,
    val observerId: String,
    val elapsedMs: Long,
    val routeFingerprint: String,
    val statusCode: Int,
    val payloadLength: Int,
    val payloadSha256: String,
)

internal data class ResearchControlScope(
    val route: String,
    val contract: String,
    val mode: ResearchControlMode = ResearchControlMode.STRICT,
)

internal fun ResearchRouteReceipt.controlScope(): ResearchControlScope? {
    val signed = control
    val local = standard
    val preliminary = screening
    // Never combine different proof types or interpret a local check as an external witness.
    if (listOf(signed, local, preliminary).count { it != null } != 1) return null
    return when {
        signed != null -> signed.verifiedRoute(task.workerInstanceId)
            ?.let { ResearchControlScope(it, signed.contractSha256) }
        local != null -> local.verifiedScope(networkHandle, origin.contextId)
        else -> preliminary?.verifiedScope(task, origin, networkHandle)
    }
}

internal fun ResearchRouteReceipt.controlIds(): List<String> = listOf(evidenceId) + when {
    control != null -> listOf(control.before.id, control.after.id)
    standard != null -> standard.controlIds()
    screening != null -> listOf(screening.checkId)
    else -> emptyList()
}

/** Actual nonce-matched loopback exchange, plus the observed batch boundaries.
 * This establishes technical eligibility for screening only, never an external route.
 */
internal data class ResearchScreeningControlTrail(
    val checkId: String,
    val workerId: String,
    val workerPid: Int,
    val checkedAtMs: Long,
    val batchStartedMs: Long,
    val batchFinishedMs: Long,
    val closingNetworkHandle: Long,
    val matched: Boolean,
    val statusCode: Int?,
    val socksReplyCode: Int?,
    val detail: String?,
) {
    fun verifiedScope(task: ResearchWorkerTask, origin: ResearchMeasurementOrigin, networkHandle: Long): ResearchControlScope? {
        if (!isResearchUuid(checkId) || !isResearchUuid(workerId) || workerId != task.workerInstanceId ||
            workerPid <= 0 || !isResearchUuid(origin.contextId) || networkHandle == 0L ||
            closingNetworkHandle != networkHandle || checkedAtMs < 0 ||
            batchStartedMs < checkedAtMs || batchStartedMs - checkedAtMs > 5_000L ||
            batchFinishedMs < batchStartedMs || !matched || statusCode != 200 || socksReplyCode != 0 ||
            detail != "CONTROL_BODY_VERIFIED") return null
        return ResearchControlScope(knowledgeDigest("android-screening:$networkHandle:${origin.contextId}"),
            knowledgeDigest("netevolve-local-screening-v1"), ResearchControlMode.ADAPTIVE)
    }
}

internal fun ResearchReport.acceptsControlScope(scope: ResearchControlScope, phase: ResearchPhase): Boolean =
    if (scope.mode == ResearchControlMode.ADAPTIVE) controlMode == ResearchControlMode.ADAPTIVE && phase == ResearchPhase.SCREENING
    else controlMode == ResearchControlMode.ADAPTIVE || controlMode == null || controlMode == scope.mode

/** Before and after observations collected by an independent route verifier. */
internal data class ResearchControlTrail(
    val contractSha256: String,
    val expectedLength: Int,
    val expectedSha256: String,
    val batchStartedMs: Long,
    val batchFinishedMs: Long,
    val before: ResearchControlWitness,
    val after: ResearchControlWitness,
) {
    fun verifiedRoute(workerId: String): String? {
        val opening: ResearchControlWitness? = before
        val closing: ResearchControlWitness? = after
        val contract: String? = contractSha256
        val expected: String? = expectedSha256
        if (opening == null || closing == null || contract?.matches(sha256) != true ||
            expected?.matches(sha256) != true || expectedLength !in 1..65_536 ||
            opening.elapsedMs < 0 || opening.elapsedMs > batchStartedMs ||
            batchStartedMs > batchFinishedMs || batchFinishedMs > closing.elapsedMs ||
            batchStartedMs - opening.elapsedMs > MAX_BOUNDARY_AGE_MS ||
            closing.elapsedMs - batchFinishedMs > MAX_BOUNDARY_AGE_MS) return null
        val route: String? = opening.routeFingerprint
        if (route?.matches(sha256) != true || route != closing.routeFingerprint ||
            opening.id == closing.id || opening.observerId != closing.observerId ||
            opening.observerId == workerId ||
            !listOf(opening.id, closing.id, opening.observerId).all(::isResearchUuid)) return null
        if (listOf(opening, closing).any { it.statusCode != 200 ||
                    it.payloadLength != expectedLength || it.payloadSha256 != expected }) return null
        return route
    }

    companion object {
        private const val MAX_BOUNDARY_AGE_MS = 5_000L
    }
}

internal fun isResearchUuid(id: String?): Boolean =
    id != null && runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)
