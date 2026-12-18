package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.UUID
import java.security.MessageDigest

private const val LOOPBACK = "127.0.0.1"
internal const val LOCAL_CONTROL_WITNESS_HEADER = "X-NetEvolve-Local-Control"
private val localReply = ("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\n" +
    "Content-Length: 4\r\nConnection: close\r\n\r\nbody").toByteArray(Charsets.US_ASCII)

internal enum class LocalControlEndpointState {
    UNKNOWN, NOT_ACCEPTED, ACCEPTED, INCOMPLETE_REQUEST, REQUEST_MISMATCH,
    NONCE_MATCHED, RESPONSE_SENT, UNSETTLED,
}

internal enum class LocalControlEndpointError { SOCKET_CANCELLED, TIMEOUT, IO_ERROR, AWAIT_TIMEOUT }

/** Only a fixed classification leaves the endpoint. Never export request bytes
 * or the actual nonce. The exact existing GET request is still required. */
internal enum class LocalControlRequestShape {
    EXACT, METHOD_CASE, HTTP_VERSION, METHOD_CASE_AND_VERSION, TARGET_MISMATCH, OTHER,
    OTHER_TARGET_SEPARATOR, OTHER_TARGET_TOKEN_COUNT, OTHER_TARGET_POSITION,
    OTHER_TARGET_METHOD_VERSION, OTHER_TARGET_REPEATED,
    CORRELATED_OTHER, CONTROL_WITNESS_MISMATCH, CORRELATED_TARGET_DAMAGE,
    EXACT_NONCE_CHALLENGE, NONCE_CHALLENGE_MISMATCH,
}

internal fun classifyLocalControlRequest(line: String, expectedPath: String): LocalControlRequestShape {
    // Diagnostic-only: an exact standalone path token is not proof of a valid request.
    // Never emit its value, partial matches, or the request line.
    fun malformedShape(): LocalControlRequestShape {
        val tokens = line.split(' ', '\t').filter { it.isNotEmpty() }
        val exactCount = tokens.count { it == expectedPath }
        return when {
            exactCount > 1 -> LocalControlRequestShape.OTHER_TARGET_REPEATED
            exactCount == 0 -> LocalControlRequestShape.OTHER
            tokens.size != 3 -> LocalControlRequestShape.OTHER_TARGET_TOKEN_COUNT
            tokens[1] != expectedPath -> LocalControlRequestShape.OTHER_TARGET_POSITION
            line != tokens.joinToString(" ") -> LocalControlRequestShape.OTHER_TARGET_SEPARATOR
            else -> LocalControlRequestShape.OTHER_TARGET_METHOD_VERSION
        }
    }
    val parts = line.split(' ')
    if (parts.size != 3 || parts.any { it.isEmpty() }) return malformedShape()
    if (parts[1] != expectedPath) return malformedShape().let {
        if (it == LocalControlRequestShape.OTHER) LocalControlRequestShape.TARGET_MISMATCH else it
    }
    val method = parts[0]
    val version = parts[2]
    if (!method.equals("GET", ignoreCase = true) || method.any { it !in "GETget" } ||
        version !in setOf("HTTP/1.0", "HTTP/1.1")) return malformedShape()
    return when {
        method != "GET" && version != "HTTP/1.1" -> LocalControlRequestShape.METHOD_CASE_AND_VERSION
        method != "GET" -> LocalControlRequestShape.METHOD_CASE
        version != "HTTP/1.1" -> LocalControlRequestShape.HTTP_VERSION
        else -> LocalControlRequestShape.EXACT
    }
}

private val canonicalControlPath = Regex("/control-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}",
    RegexOption.IGNORE_CASE)

/** One bounded insertion/deletion/substitution, not fuzzy acceptance of a
 * different well-formed nonce. The latter is a potential isolation violation. */
private fun singleMalformedTargetEdit(expected: String, actual: String): Boolean {
    if (!canonicalControlPath.matches(expected) || canonicalControlPath.matches(actual)) return false
    if (expected.length == actual.length) return expected.indices.count { expected[it] != actual[it] } == 1
    val shorter = if (expected.length < actual.length) expected else actual
    val longer = if (expected.length < actual.length) actual else expected
    if (longer.length - shorter.length != 1) return false
    val index = shorter.indices.firstOrNull { shorter[it] != longer[it] } ?: shorter.length
    return longer.removeRange(index, index + 1) == shorter
}

/** The independent one-time witness correlates an otherwise unclassifiable
 * request. Exact GET/path and exactly one witness are required for success.
 * No raw header, request line or nonce leaves this function. */
internal fun classifyLocalControlEnvelope(request: String, expectedPath: String,
                                          witness: String): LocalControlRequestShape? {
    if (request.length !in 1..2048 || !request.endsWith("\r\n\r\n")) return null
    val lines = request.removeSuffix("\r\n\r\n").split("\r\n")
    val line = lines.first()
    val shape = classifyLocalControlRequest(line, expectedPath)
    // Even ambiguous separators must not hide a different well-formed nonce.
    if (canonicalControlPath.findAll(line).any { it.value != expectedPath }) return LocalControlRequestShape.TARGET_MISMATCH
    val headerName = Regex("[0-9A-Za-z-]+")
    val safeText = lines.all { line -> line.all { it == '\t' || it in ' '..'~' } }
    val headers = lines.drop(1)
    val wellFormed = safeText && headers.all { header ->
        val colon = header.indexOf(':')
        colon > 0 && headerName.matches(header.substring(0, colon))
    }
    val witnesses = headers.filter { it.substringBefore(':').equals(LOCAL_CONTROL_WITNESS_HEADER, ignoreCase = true) }
    val verified = wellFormed && witnesses.size == 1 &&
        witnesses.single() == "$LOCAL_CONTROL_WITNESS_HEADER: $witness"
    if (shape == LocalControlRequestShape.TARGET_MISMATCH) {
        val parts = line.split(' ')
        if (verified && parts.size == 3 && parts[0] == "GET" && parts[2] == "HTTP/1.1" &&
            singleMalformedTargetEdit(expectedPath, parts[1])) return LocalControlRequestShape.CORRELATED_TARGET_DAMAGE
        return shape
    }
    if (!verified) return LocalControlRequestShape.CONTROL_WITNESS_MISMATCH
    return if (shape == LocalControlRequestShape.OTHER) LocalControlRequestShape.CORRELATED_OTHER else shape
}

internal enum class LocalControlWitnessEvidence { EXACT, ABSENT, DIFFERENT_OR_MALFORMED, DUPLICATE }
internal enum class LocalControlTargetEvidence { DIFFERENT_CANONICAL_TOKEN, NO_DIFFERENT_CANONICAL_TOKEN }

internal enum class LocalControlTemplateEvidence { BUILTIN_HTTP_MATCH, OTHER_SAME_LENGTH }

internal data class LocalControlMismatchEvidence(val witness: LocalControlWitnessEvidence,
                                                 val target: LocalControlTargetEvidence,
                                                 val builtinTemplate: LocalControlTemplateEvidence? = null)

/** Fingerprint of the 43-byte built-in HTTP sample of native revision ba53229.
 * An exact byte match labels local diagnostic evidence only; it is not attribution.
 * Never save, export, or compare anything outside an already-rejected local check. */
private val builtinLocalSampleFingerprint =
    "6fba0c20ac50779cdb6127f397839aab48a2402b4e30043c9625a6a7a84dc16f"
        .chunked(2).map { it.toInt(16).toByte() }.toByteArray()

private fun observeBuiltinLocalSample(envelope: String, witness: LocalControlWitnessEvidence,
                                      target: LocalControlTargetEvidence): LocalControlTemplateEvidence? {
    if (envelope.length != 43 || witness != LocalControlWitnessEvidence.ABSENT ||
        target != LocalControlTargetEvidence.NO_DIFFERENT_CANONICAL_TOKEN) return null
    val digest = MessageDigest.getInstance("SHA-256").digest(envelope.toByteArray(Charsets.ISO_8859_1))
    return if (MessageDigest.isEqual(digest, builtinLocalSampleFingerprint))
        LocalControlTemplateEvidence.BUILTIN_HTTP_MATCH else LocalControlTemplateEvidence.OTHER_SAME_LENGTH
}

/** Called only for a complete loopback envelope already rejected as TARGET_MISMATCH.
 * The two observations are independent, and cannot change the gate decision. */
internal fun observeLocalControlMismatch(request: String, expectedPath: String,
                                         witness: String): LocalControlMismatchEvidence? {
    if (request.length !in 1..2048 || !request.endsWith("\r\n\r\n")) return null
    val lines = request.removeSuffix("\r\n\r\n").split("\r\n")
    val headers = lines.drop(1)
    val syntaxValid = headers.all { header ->
        val colon = header.indexOf(':')
        colon > 0 && header.substring(0, colon).matches(Regex("[0-9A-Za-z-]+")) &&
            header.all { it == '\t' || it in ' '..'~' }
    }
    val witnesses = headers.filter {
        it.substringBefore(':').trim().equals(LOCAL_CONTROL_WITNESS_HEADER, ignoreCase = true)
    }
    val witnessEvidence = when {
        witnesses.size > 1 -> LocalControlWitnessEvidence.DUPLICATE
        !syntaxValid -> LocalControlWitnessEvidence.DIFFERENT_OR_MALFORMED
        witnesses.isEmpty() -> LocalControlWitnessEvidence.ABSENT
        witnesses.single() == "$LOCAL_CONTROL_WITNESS_HEADER: $witness" -> LocalControlWitnessEvidence.EXACT
        else -> LocalControlWitnessEvidence.DIFFERENT_OR_MALFORMED
    }
    val target = if (canonicalControlPath.findAll(lines.first()).any { it.value != expectedPath })
        LocalControlTargetEvidence.DIFFERENT_CANONICAL_TOKEN else LocalControlTargetEvidence.NO_DIFFERENT_CANONICAL_TOKEN
    return LocalControlMismatchEvidence(witnessEvidence, target,
        observeBuiltinLocalSample(request, witnessEvidence, target))
}

/** Fixed categories only; neither literal field nor the request is retained. */
internal enum class LocalControlStartLine { EXACT, METHOD_ONLY, HTTP_VERSION_ONLY, BOTH }

internal fun localControlStartLine(line: String, expectedPath: String): LocalControlStartLine? {
    if (line.length !in 1..2048 || line.any { it !in ' '..'~' }) return null
    val fields = line.split(' ')
    if (fields.size != 3 || fields.any(String::isEmpty) || fields[1] != expectedPath) return null
    val methodChanged = fields[0] != "GET"
    val versionChanged = fields[2] != "HTTP/1.1"
    return when {
        methodChanged && versionChanged -> LocalControlStartLine.BOTH
        methodChanged -> LocalControlStartLine.METHOD_ONLY
        versionChanged -> LocalControlStartLine.HTTP_VERSION_ONLY
        else -> LocalControlStartLine.EXACT
    }
}

internal fun observeRejectedLocalControlStartLine(shape: LocalControlRequestShape?, envelope: String,
                                                   expectedPath: String): LocalControlStartLine? {
    if (shape != LocalControlRequestShape.OTHER_TARGET_METHOD_VERSION ||
        envelope.length !in 1..2048 || !envelope.endsWith("\r\n\r\n")) return null
    return localControlStartLine(envelope.substringBefore("\r\n"), expectedPath)
        ?.takeUnless { it == LocalControlStartLine.EXACT }
}

/** Monotonic observation marks, not socket identity or packet arrival. */
internal enum class LocalControlReadOrder {
    BEFORE_WRITE_START_MARK, AFTER_WRITE_RETURN_MARK, ORDER_UNRESOLVED, WRITE_START_NOT_OBSERVED,
}

internal fun localControlReadOrder(read: Long, writeStarted: Long?, writeReturned: Long?): LocalControlReadOrder {
    if (writeStarted == null) return LocalControlReadOrder.WRITE_START_NOT_OBSERVED
    if (writeReturned != null && writeReturned - writeStarted < 0) return LocalControlReadOrder.ORDER_UNRESOLVED
    return when {
        read - writeStarted < 0 -> LocalControlReadOrder.BEFORE_WRITE_START_MARK
        writeReturned != null && read - writeReturned > 0 -> LocalControlReadOrder.AFTER_WRITE_RETURN_MARK
        else -> LocalControlReadOrder.ORDER_UNRESOLVED
    }
}

/** Per exchange. Raw monotonic marks stay in memory and never enter a report. */
internal class LocalControlWriteObservation {
    @Volatile var writeStartedNs: Long? = null
    @Volatile var writeReturnedNs: Long? = null
    @Volatile var writtenStartLine: LocalControlStartLine? = null
}

internal data class LocalSocksResult(
    val probe: ResearchProbe,
    val matched: Boolean,
    val endpointRxBytes: Int?,
    val endpointTxBytes: Int?,
    val endpointState: LocalControlEndpointState = LocalControlEndpointState.UNKNOWN,
    val endpointError: LocalControlEndpointError? = null,
    val requestShape: LocalControlRequestShape? = null,
    val mismatchEvidence: LocalControlMismatchEvidence? = null,
    val writtenStartLine: LocalControlStartLine? = null,
    val receivedStartLine: LocalControlStartLine? = null,
    val readOrder: LocalControlReadOrder? = null,
)

private data class LocalEndpointObservation(
    val matched: Boolean,
    val received: Int?,
    val sent: Int?,
    val state: LocalControlEndpointState,
    val error: LocalControlEndpointError? = null,
    val requestShape: LocalControlRequestShape? = null,
    val mismatchEvidence: LocalControlMismatchEvidence? = null,
    val receivedStartLine: LocalControlStartLine? = null,
    val completeReadNs: Long? = null,
)

/**
 * Retry only a missing or interrupted empty-response exchange on an already
 * isolated adaptive worker. A wrong nonce, partial unverified request, malformed
 * response, explicit HTTP/body mismatch, unknown cleanup or shared execution
 * fault remains fatal. The retry must establish a new complete control; the
 * rejected attempt never contributes evidence, score or learning.
 */
internal fun LocalSocksResult.preflightIssue(adaptiveIsolated: Boolean): ResearchTransportIssue? {
    probe.executionFault?.let {
        return ResearchTransportIssue(ResearchPathStage.CONTEXT, it, 1, 1, 1, retryable = false)
    }
    if (matched && probe.success) return null
    val stage = probe.pathStage ?: ResearchPathStage.LISTENER_TCP
    val absent = !matched && !probe.success && endpointState != LocalControlEndpointState.UNSETTLED &&
        endpointRxBytes == null && endpointTxBytes == null &&
        probe.failure == ProbeFailure.SOCKS && probe.socksReplyCode == null &&
        stage in setOf(ResearchPathStage.LISTENER_TCP, ResearchPathStage.SOCKS_GREETING, ResearchPathStage.SOCKS_CONNECT) &&
        probe.transportDetail in setOf("PROBE_DEADLINE", "SOCKET_TIMEOUT", "IO_ERROR")
    // REP=0 establishes that the local SOCKS listener acknowledged CONNECT.
    // Retry an empty response only if the independent endpoint finished with
    // either no request bytes or a complete matching nonce. Do not retry
    // contradictions or a response that has already supplied unverified bytes.
    val emptyEndpoint = !matched && endpointTxBytes == null && when (endpointState) {
        LocalControlEndpointState.NOT_ACCEPTED -> endpointRxBytes == null
        LocalControlEndpointState.ACCEPTED, LocalControlEndpointState.INCOMPLETE_REQUEST -> endpointRxBytes == 0
        else -> false
    }
    val matchingEndpoint = matched && endpointRxBytes?.let { it in 1..2048 } == true &&
        when (endpointState) {
            LocalControlEndpointState.NONCE_MATCHED -> endpointTxBytes == null
            LocalControlEndpointState.RESPONSE_SENT -> endpointTxBytes == localReply.size
            else -> false
        }
    val interruptedHttp = !probe.success && stage == ResearchPathStage.DESTINATION_HTTP &&
        probe.socksReplyCode == 0 && probe.statusCode == null && probe.bytes == 0 &&
        probe.failure in setOf(ProbeFailure.RESPONSE, ProbeFailure.TIMEOUT) &&
        probe.transportDetail in setOf("IO_ERROR", "UNEXPECTED_EOF", "PROBE_DEADLINE", "SOCKET_TIMEOUT") &&
        (emptyEndpoint || matchingEndpoint)
    val isolated = adaptiveIsolated && (absent || interruptedHttp)
    return ResearchTransportIssue(stage,
        if (isolated && interruptedHttp) "LOCAL_CONTROL_HTTP_INTERRUPTED" else "LOCAL_CONTROL_FAILED",
        1, 1, 1, retryable = isolated, isolatedLocalPreflight = isolated)
}

/** A known malformed shape or a separately correlated complete request may
 * request the existing independent neutral reference, never pass by itself.
 * A one-edit malformed target requires the exact independent witness; another
 * well-formed nonce, missing/duplicate witness and contradictions stay fatal. */
internal fun LocalSocksResult.mayVerifyShapeRejection(): Boolean =
    !matched && !probe.success && probe.executionFault == null &&
        endpointState == LocalControlEndpointState.REQUEST_MISMATCH &&
        endpointError == null && endpointRxBytes?.let { it in 1..2048 } == true && endpointTxBytes == null &&
        requestShape in setOf(LocalControlRequestShape.METHOD_CASE, LocalControlRequestShape.HTTP_VERSION,
            LocalControlRequestShape.METHOD_CASE_AND_VERSION,
            LocalControlRequestShape.OTHER_TARGET_METHOD_VERSION, LocalControlRequestShape.CORRELATED_OTHER,
            LocalControlRequestShape.CORRELATED_TARGET_DAMAGE) &&
        probe.pathStage == ResearchPathStage.DESTINATION_HTTP && probe.socksReplyCode == 0 &&
        probe.statusCode == null && probe.bytes == 0 &&
        probe.failure in setOf(ProbeFailure.RESPONSE, ProbeFailure.TIMEOUT) &&
        probe.transportDetail in setOf("IO_ERROR", "UNEXPECTED_EOF", "PROBE_DEADLINE", "SOCKET_TIMEOUT")

internal suspend fun localSocksProbe(port: Int, numericLoopback: Boolean = false,
                                     beforeResponse: suspend () -> Unit = {}): LocalSocksResult =
    localSocksProbeWithClock(port, numericLoopback, { android.os.SystemClock.elapsedRealtime() }, beforeResponse)

internal suspend fun localSocksProbeWithClock(port: Int, numericLoopback: Boolean,
                                              now: () -> Long,
                                              beforeResponse: suspend () -> Unit = {}): LocalSocksResult =
    localSocksExchange(port, numericLoopback, now, null, beforeResponse)

/** Experimental non-HTTP control: exact independent request/reply frames.
 * A distinct result type cannot enter the existing HTTP Evidence Gate.
 * Random values are never stored, exported, or returned to the owner. */
internal class LocalNonceChallenge private constructor(val request: String, val reply: String) {
    companion object {
        fun create() = LocalNonceChallenge("NE2Q:${UUID.randomUUID()}\n", "NE2R:${UUID.randomUUID()}\n")
    }
}

internal data class LocalNonceSocksResult(val verified: Boolean, val probe: ResearchProbe,
    val endpointState: LocalControlEndpointState, val endpointRxBytes: Int?, val endpointTxBytes: Int?,
    val endpointError: LocalControlEndpointError?, val requestShape: LocalControlRequestShape?)

internal suspend fun localNonceSocksProbeWithClock(port: Int, now: () -> Long): LocalNonceSocksResult {
    val challenge = LocalNonceChallenge.create()
    val result = localSocksExchange(port, true, now, challenge) {}
    val probe = result.probe
    val verified = result.matched && result.endpointState == LocalControlEndpointState.RESPONSE_SENT &&
        result.endpointError == null && result.requestShape == LocalControlRequestShape.EXACT_NONCE_CHALLENGE &&
        result.endpointRxBytes == challenge.request.length && result.endpointTxBytes == challenge.reply.length &&
        probe.success && probe.failure == null && probe.executionFault == null && probe.statusCode == null &&
        probe.pathStage == ResearchPathStage.CONTEXT && probe.socksReplyCode == 0 &&
        probe.bytes == challenge.reply.length && probe.elapsedMs in 0..3000L &&
        probe.transportDetail == "LOCAL_NONCE_EXCHANGE_VERIFIED"
    return LocalNonceSocksResult(verified, probe, result.endpointState,
        result.endpointRxBytes, result.endpointTxBytes, result.endpointError, result.requestShape)
}

private suspend fun localSocksExchange(port: Int, numericLoopback: Boolean, now: () -> Long,
                                       nonce: LocalNonceChallenge?,
                                       beforeResponse: suspend () -> Unit): LocalSocksResult {
    val endpoint = withContext(Dispatchers.IO + NonCancellable) {
        ServerSocket().apply { bind(InetSocketAddress(LOOPBACK, 0), 1); soTimeout = 5_000 }
    }
    val accepted = ProbeSocket()
    try {
        return supervisorScope {
            val path = "/control-${UUID.randomUUID()}"
            val witness = UUID.randomUUID().toString()
            val writerEvidence = if (nonce == null) LocalControlWriteObservation() else null
            val response = async(Dispatchers.IO) {
                var state = LocalControlEndpointState.NOT_ACCEPTED
                var matched = false
                var sent: Int? = null
                var shape: LocalControlRequestShape? = null
                var mismatchEvidence: LocalControlMismatchEvidence? = null
                var receivedStartLine: LocalControlStartLine? = null
                var completeReadNs: Long? = null
                val request = StringBuilder()
                fun observation(error: LocalControlEndpointError? = null) = LocalEndpointObservation(
                    matched, if (state == LocalControlEndpointState.NOT_ACCEPTED) null else request.length,
                    sent, state, error, shape, mismatchEvidence, receivedStartLine, completeReadNs)
                try {
                    endpoint.accept().use { socket ->
                        state = LocalControlEndpointState.ACCEPTED
                        if (!accepted.acquire(socket)) return@async observation(LocalControlEndpointError.SOCKET_CANCELLED)
                        socket.soTimeout = 2_500
                        val input = socket.getInputStream()
                        fun complete() = if (nonce == null) request.endsWith("\r\n\r\n") else request.endsWith("\n")
                        while (request.length < (nonce?.request?.length ?: 2048) && !complete()) {
                            val byte = input.read()
                            if (byte == -1) break
                            request.append(byte.toChar())
                            state = LocalControlEndpointState.INCOMPLETE_REQUEST
                        }
                        val complete = complete()
                        if (nonce == null) {
                            if (complete) {
                                completeReadNs = System.nanoTime()
                                val envelope = request.toString()
                                shape = classifyLocalControlEnvelope(envelope, path, witness)
                                receivedStartLine = observeRejectedLocalControlStartLine(shape, envelope, path)
                                if (shape == LocalControlRequestShape.TARGET_MISMATCH) {
                                    mismatchEvidence = observeLocalControlMismatch(envelope, path, witness)
                                }
                            }
                            matched = complete && shape == LocalControlRequestShape.EXACT
                        } else {
                            matched = complete && request.toString() == nonce.request
                            if (complete || request.length == nonce.request.length)
                                shape = if (matched) LocalControlRequestShape.EXACT_NONCE_CHALLENGE
                                    else LocalControlRequestShape.NONCE_CHALLENGE_MISMATCH
                        }
                        state = when {
                            matched -> LocalControlEndpointState.NONCE_MATCHED
                            complete || request.length == (nonce?.request?.length ?: 2048) -> LocalControlEndpointState.REQUEST_MISMATCH
                            else -> LocalControlEndpointState.INCOMPLETE_REQUEST
                        }
                        if (matched) {
                            beforeResponse()
                            val payload = nonce?.reply?.toByteArray(Charsets.US_ASCII) ?: localReply
                            socket.getOutputStream().write(payload)
                            sent = payload.size
                            state = LocalControlEndpointState.RESPONSE_SENT
                        }
                        observation()
                    }
                } catch (_: java.net.SocketTimeoutException) {
                    observation(LocalControlEndpointError.TIMEOUT)
                } catch (_: java.io.IOException) {
                    // Preserve the facts already observed even if read/write
                    // or close throws. Never turn partial/mismatched bytes into
                    // an apparently absent request.
                    observation(LocalControlEndpointError.IO_ERROR)
                }
            }
            val sampled = try {
                val client = ResearchProbeClient(port, now = now)
                if (nonce != null) client.measureLocalNonce(endpoint.localPort, nonce, 3000)
                else client.measureControl("http://$LOOPBACK:${endpoint.localPort}$path",
                    // SHA-256 of the fixed four-byte body in the endpoint contract.
                    ResearchControlResponse(4, "230d8358dc8e8890b4c58deeb62912ee2f20357ae92a5cc861b98e68fe31acb5"), 3000,
                    numericLoopback, localControlWitness = witness, localControlWrite = writerEvidence)
            } finally {
                accepted.cancel()
                withContext(Dispatchers.IO + NonCancellable) { endpoint.close() }
            }
            val observed = withTimeoutOrNull(3_000) { response.await() } ?: run {
                response.cancel()
                LocalEndpointObservation(false, null, null, LocalControlEndpointState.UNSETTLED,
                    LocalControlEndpointError.AWAIT_TIMEOUT)
            }
            val readOrder = observed.completeReadNs?.takeIf {
                observed.state == LocalControlEndpointState.REQUEST_MISMATCH
            }?.let { read ->
                // Read the return mark first: observing it guarantees the earlier start is visible.
                val writeReturned = writerEvidence?.writeReturnedNs
                localControlReadOrder(read, writerEvidence?.writeStartedNs, writeReturned)
            }
            LocalSocksResult(sampled, observed.matched, observed.received, observed.sent, observed.state, observed.error, observed.requestShape,
                observed.mismatchEvidence,
                writerEvidence?.writtenStartLine?.takeIf {
                    observed.receivedStartLine != null || observed.mismatchEvidence?.builtinTemplate != null
                }, observed.receivedStartLine, readOrder)
        }
    } finally {
        accepted.cancel()
        withContext(Dispatchers.IO + NonCancellable) { endpoint.close() }
    }
}
