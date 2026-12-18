package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Definition from a trusted control catalog, separate from ordinary user-entered probe targets. */
internal data class ResearchControlResponse(val bytes: Int, val sha256: String, val status: Int = 200) {
    init {
        require(sha256.matches(Regex("[a-f0-9]{64}")))
        require(status == 200 && bytes in 1..64 * 1024 ||
            status == 204 && bytes == 0 && sha256 == EMPTY_BODY_SHA256)
    }

    companion object {
        const val EMPTY_BODY_SHA256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        val connectivity = ResearchControlResponse(0, EMPTY_BODY_SHA256, 204)
    }
}

/** Ephemeral bounded sample used by direct and candidate content diagnostics;
 * never placed in a ResearchProbe or serialized. Full body means framing ended
 * within the sample budget. */
internal data class ResearchDirectHttpSample(val status: Int, val contentType: String?,
                                             val body: ByteArray, val complete: Boolean)

internal fun interface ResearchDirectConnection {
    fun connect(socket: Socket, host: String, port: Int, remainingMs: () -> Int)
}

// A small allowance for dispatch and socket cleanup is not an extension of
// the network deadline. Gross execution overruns are invalid infrastructure,
// never negative observations about the candidate or the destination.
internal const val PROBE_EXECUTION_DEADLINE_OVERRUN = "PROBE_EXECUTION_DEADLINE_OVERRUN"
internal const val PROBE_IO_CLEANUP_UNVERIFIED = "PROBE_IO_CLEANUP_UNVERIFIED"
internal const val PROBE_IO_CLEANUP_PENDING = "PROBE_IO_CLEANUP_PENDING"
internal const val PROBE_EXECUTION_CAPACITY_UNAVAILABLE = "PROBE_EXECUTION_CAPACITY_UNAVAILABLE"
private const val PROBE_EXECUTION_GRACE_MS = 1_000L
private const val PROBE_MAX_VERIFIED_CALLER_LAG_MS = 2_000L

internal fun isProbeExecutionFault(reason: String?): Boolean = when (reason) {
    PROBE_EXECUTION_DEADLINE_OVERRUN, PROBE_IO_CLEANUP_UNVERIFIED, PROBE_IO_CLEANUP_PENDING,
    PROBE_EXECUTION_CAPACITY_UNAVAILABLE -> true
    else -> false
}

internal val ResearchProbe.executionFault: String? get() = transportDetail?.takeIf(::isProbeExecutionFault)

internal fun ResearchProbe.enforceExecutionDeadline(deadlineMs: Int, completionElapsedMs: Long): ResearchProbe {
    val totalElapsed = maxOf(elapsedMs, completionElapsedMs)
    if (executionFault != null) return copy(elapsedMs = totalElapsed, success = false, failure = ProbeFailure.IO)
    if (totalElapsed > deadlineMs.toLong() + PROBE_EXECUTION_GRACE_MS) {
        return copy(elapsedMs = totalElapsed, success = false, failure = ProbeFailure.IO,
            transportDetail = PROBE_EXECUTION_DEADLINE_OVERRUN)
    }
    if (success && elapsedMs > deadlineMs) {
        return copy(success = false, failure = ProbeFailure.TIMEOUT, transportDetail = "PROBE_DEADLINE")
    }
    return this
}

// Only this clock is known to be in the Android elapsed-realtime domain.
private val androidProbeClock: () -> Long = android.os.SystemClock::elapsedRealtime
private val androidProbeTid: () -> Int = android.os.Process::myTid

internal class ResearchProbeClient(
    private val port: Int,
    private val listenerHost: String = "127.0.0.1",
    private val tlsFactory: SSLSocketFactory = SSLSocketFactory.getDefault() as SSLSocketFactory,
    private val now: () -> Long = androidProbeClock,
) {
    private val schedulerProcessId = if (now === androidProbeClock)
        android.os.Process.myPid().takeIf { it > 0 } else null
    private val byteRange = Regex("bytes 0-([0-9]{1,4})/([0-9]{1,19}|\\*)")

    suspend fun measure(
        resources: List<ResearchResource>,
        profile: ResearchProfile,
        sharedPermits: Semaphore? = null,
        onProbe: suspend (ResearchProbe) -> Unit = {},
    ): List<ResearchProbe> = measureWithContent(resources, profile, sharedPermits, emptyMap(), onProbe)

    suspend fun measureWithContent(
        resources: List<ResearchResource>, profile: ResearchProfile, sharedPermits: Semaphore?,
        contentContracts: Map<ResearchResource, ResourceContentContract>,
        onProbe: suspend (ResearchProbe) -> Unit = {},
    ): List<ResearchProbe> =
        coroutineScope {
            require(contentContracts.keys.all { it in resources })
            suspend fun measureResource(resource: ResearchResource, deadlineMs: Int): ResearchProbe {
                val contract = contentContracts[resource] ?: return probe(resource, deadlineMs)
                val sample = AtomicReference<ResearchDirectHttpSample?>(null)
                val result = probe(resource, deadlineMs, observeSample = { sample.set(it) })
                return result.copy(contentObservation = assessCandidateHttpContent(
                    resource, result, deadlineMs, sample.getAndSet(null), contract))
            }
            val permits = Semaphore(profile.parallelism)
            resources.mapIndexed { index, resource ->
                async {
                    List(profile.repeats) { repeat ->
                        if (repeat > 0) delay(profile.delaySeconds * 1000L)
                        val deadlineMs = profile.timeoutSeconds * 1000
                        permits.withPermit {
                            if (sharedPermits == null) measureResource(resource, deadlineMs)
                            else sharedPermits.withPermit { measureResource(resource, deadlineMs) }
                        }.copy(
                            plannedOrdinal = index * profile.repeats + repeat + 1,
                            repeatOrdinal = repeat + 1,
                            deadlineMs = deadlineMs,
                        ).also { onProbe(it) }
                    }
                }
            }.awaitAll().flatten()
        }

    suspend fun measureControl(url: String, expected: ResearchControlResponse, deadlineMs: Int,
                               numericLoopback: Boolean = false, localControlWitness: String? = null,
                               localControlWrite: LocalControlWriteObservation? = null): ResearchProbe {
        val target = URI(url)
        require(target.userInfo == null && target.fragment == null && target.host != null && deadlineMs in 1..60_000)
        require(target.scheme == "https" || (target.scheme == "http" && target.host == "127.0.0.1"))
        require(!numericLoopback || target.scheme == "http" && target.host == "127.0.0.1")
        require(localControlWitness == null || target.scheme == "http" && target.host == "127.0.0.1" &&
            target.port in 1..65535 && localControlWitness.matches(Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")))
        require(localControlWrite == null || localControlWitness != null)
        return probe(ResearchResource(url, "core"), deadlineMs, expected, numericLoopback,
            localControlWitness = localControlWitness, localControlWrite = localControlWrite).copy(deadlineMs = deadlineMs)
    }

    /** Loopback-only nonce exchange. No HTTP status or external route claim. */
    suspend fun measureLocalNonce(endpointPort: Int, challenge: LocalNonceChallenge, deadlineMs: Int): ResearchProbe {
        require(listenerHost == "127.0.0.1" && endpointPort in 1..65535 && deadlineMs in 1..60_000)
        return probe(ResearchResource("http://127.0.0.1:$endpointPort/", "core"), deadlineMs,
            numericLoopback = true, localNonce = challenge).copy(deadlineMs = deadlineMs)
    }

    suspend fun measureExternalControl(url: String, expected: ResearchControlResponse, deadlineMs: Int,
                                       checkAttestation: (String) -> Boolean): ResearchProbe {
        require(URI(url).scheme == "https" && deadlineMs in 1..60_000)
        return probe(ResearchResource(url, "core"), deadlineMs, expected, checkAttestation = checkAttestation)
            .copy(deadlineMs = deadlineMs)
    }

    /** Diagnostic-only: same production HTTP contract over an explicit direct connector. */
    suspend fun measureDirectResource(resource: ResearchResource, deadlineMs: Int,
                                      direct: ResearchDirectConnection,
                                      observeSample: ((ResearchDirectHttpSample) -> Unit)? = null): ResearchProbe {
        val target = URI(resource.url)
        require(target.scheme == "https" && target.userInfo == null && target.fragment == null &&
            target.host != null && target.port in setOf(-1, 443) && deadlineMs in 1..60_000)
        return probe(resource, deadlineMs, direct = direct, observeSample = observeSample).copy(deadlineMs = deadlineMs)
    }

    suspend fun measureConnectivityControl(url: String, deadlineMs: Int,
                                           direct: ResearchDirectConnection? = null): ResearchProbe {
        val target = URI(url)
        require(target.scheme == "https" && target.userInfo == null && target.fragment == null &&
            target.host != null && deadlineMs in 1..60_000)
        return probe(ResearchResource(url, "core"), deadlineMs, ResearchControlResponse.connectivity, direct = direct)
            .copy(deadlineMs = deadlineMs)
    }

    private suspend fun probe(resource: ResearchResource, timeoutMs: Int, expected: ResearchControlResponse? = null,
                              numericLoopback: Boolean = false,
                              checkAttestation: ((String) -> Boolean)? = null,
                              direct: ResearchDirectConnection? = null,
                              localControlWitness: String? = null,
                              observeSample: ((ResearchDirectHttpSample) -> Unit)? = null,
                              localNonce: LocalNonceChallenge? = null,
                              localControlWrite: LocalControlWriteObservation? = null): ResearchProbe {
        require(observeSample == null || expected == null)
        require(localNonce == null || numericLoopback && expected == null && direct == null &&
            localControlWitness == null && observeSample == null && checkAttestation == null)
        val started = now()
        val progress = ProbeProgress()
        val trace = ResearchSocketTrace(now, started,
            schedulerProcessId = schedulerProcessId,
            schedulerThreadId = if (schedulerProcessId != null) androidProbeTid else null)
        val execution = researchSocketExecutor.execute(timeoutMs.toLong(), trace) { socket ->
            probe(socket, resource, timeoutMs, expected, started, progress, numericLoopback, checkAttestation, direct, localControlWitness, observeSample, localNonce, localControlWrite)
        }
        val timing = trace.resumed()
        val completionElapsed = timing?.callerResumedMs ?: (now() - started)
        // A settled Deadline with complete bounded timing may have waited
        // for its caller. Do not equate that wait with late network IO.
        // Never reinterpret Completed/success, missing trace or cleanup faults.
        val executionElapsed = if (execution == ResearchSocketResult.Deadline &&
            completionElapsed > timeoutMs.toLong() + PROBE_EXECUTION_GRACE_MS) {
            timing?.verifiedDeadlinePublication(timeoutMs.toLong(), PROBE_EXECUTION_GRACE_MS,
                PROBE_MAX_VERIFIED_CALLER_LAG_MS) ?: completionElapsed
        } else completionElapsed
        fun rejected(detail: String, failure: ProbeFailure) = ResearchProbe(resource.url, resource.category,
            executionElapsed, false, failure = failure, bytes = progress.bytes,
            pathStage = progress.stage, socksReplyCode = progress.reply, transportDetail = detail)
        val result = when (execution) {
            is ResearchSocketResult.Completed -> execution.result.getOrThrow()
            ResearchSocketResult.Deadline -> rejected("PROBE_DEADLINE", when (progress.stage) {
                ResearchPathStage.DESTINATION_TLS, ResearchPathStage.DESTINATION_HTTP, ResearchPathStage.CONTEXT -> ProbeFailure.TIMEOUT
                else -> ProbeFailure.SOCKS
            })
            ResearchSocketResult.CleanupUnverified -> rejected(PROBE_IO_CLEANUP_UNVERIFIED, ProbeFailure.IO)
            ResearchSocketResult.CleanupPending -> rejected(PROBE_IO_CLEANUP_PENDING, ProbeFailure.IO)
            ResearchSocketResult.Unavailable -> rejected(PROBE_EXECUTION_CAPACITY_UNAVAILABLE, ProbeFailure.IO)
        }
        val checked = result.enforceExecutionDeadline(timeoutMs, executionElapsed)
        // Store only anomalous/deadline observations; normal durable reports
        // stay compact. Existing evidence classification is deliberately unchanged.
        return if (checked.executionFault != null || execution == ResearchSocketResult.Deadline ||
            checked.failure == ProbeFailure.TIMEOUT || checked.transportDetail == "SOCKET_TIMEOUT" ||
            (expected != null || localNonce != null) && !checked.success) {
            checked.copy(executionTiming = timing)
        } else checked
    }

    private class ProbeProgress {
        @Volatile var stage = ResearchPathStage.LISTENER_TCP
        @Volatile var reply: Int? = null
        @Volatile var bytes = 0
    }

    private fun probe(socket: Socket, resource: ResearchResource, timeoutMs: Int, expected: ResearchControlResponse?,
                      started: Long, progress: ProbeProgress, numericLoopback: Boolean,
                      checkAttestation: ((String) -> Boolean)?, direct: ResearchDirectConnection?,
                      localControlWitness: String?,
                      observeSample: ((ResearchDirectHttpSample) -> Unit)?,
                      localNonce: LocalNonceChallenge?,
                      localControlWrite: LocalControlWriteObservation?): ResearchProbe {
        var stage = ProbeFailure.SOCKS
        var tls: SSLSocket? = null
        fun elapsed() = now() - started
        fun fail(reason: ProbeFailure, code: Int? = null, detail: String? = null) =
            ResearchProbe(resource.url, resource.category, elapsed(), false, code, reason, progress.bytes, progress.stage, progress.reply,
                transportDetail = detail)
        fun remainingMs(): Int {
            val remaining = timeoutMs - elapsed()
            if (remaining <= 0) throw SocketTimeoutException()
            return remaining.toInt()
        }
        fun timeout(target: Socket) {
            target.soTimeout = remainingMs()
        }
        try {
            val url = URI(resource.url)
            val host = checkNotNull(url.host)
            val https = url.scheme.equals("https", true)
            val targetPort = if (url.port >= 0) url.port else if (https) 443 else 80
            if (direct != null) {
                stage = ProbeFailure.CONNECT
                progress.stage = ResearchPathStage.CONTEXT
                direct.connect(socket, host, targetPort, ::remainingMs)
            } else {
                socket.connect(InetSocketAddress(listenerHost, port), remainingMs())
                progress.stage = ResearchPathStage.SOCKS_GREETING
                timeout(socket)
                val output = socket.getOutputStream()
                val input = DataInputStream(socket.getInputStream())
                output.write(byteArrayOf(5, 1, 0))
                if (input.readUnsignedByte() != 5 || input.readUnsignedByte() != 0) {
                    return fail(ProbeFailure.SOCKS, detail = "INVALID_GREETING")
                }
                progress.stage = ResearchPathStage.SOCKS_CONNECT
                val hostBytes = host.removeSurrounding("[", "]").toByteArray(Charsets.US_ASCII)
                require(hostBytes.size in 1..255)
                // The pinned core expects the full CONNECT frame in its first read.
                val address = if (numericLoopback) byteArrayOf(1, 127, 0, 0, 1)
                    else byteArrayOf(3, hostBytes.size.toByte()) + hostBytes
                output.write(byteArrayOf(5, 1, 0) + address + byteArrayOf((targetPort ushr 8).toByte(), targetPort.toByte()))
                timeout(socket)
                if (input.readUnsignedByte() != 5) return fail(ProbeFailure.SOCKS, detail = "INVALID_CONNECT_REPLY")
                val reply = input.readUnsignedByte()
                progress.reply = reply
                if (reply !in 0..8 || input.readUnsignedByte() != 0) return fail(ProbeFailure.SOCKS, detail = "INVALID_CONNECT_REPLY")
                val size = when (input.readUnsignedByte()) {
                    1 -> 4
                    3 -> input.readUnsignedByte().takeIf { it > 0 }
                    4 -> 16
                    else -> null
                } ?: return fail(ProbeFailure.SOCKS, detail = "INVALID_CONNECT_ADDRESS_TYPE")
                input.readFully(ByteArray(size + 2))
                if (reply != 0) return fail(ProbeFailure.CONNECT, detail = when (reply) {
                    1 -> "PROXY_GENERAL_FAILURE"
                    2 -> "PROXY_RULE_DENIED"
                    3 -> "DESTINATION_NETWORK_UNREACHABLE"
                    // The pinned core uses REP=4 for resolution failures, timeouts and EHOSTUNREACH.
                    4 -> "DESTINATION_HOST_UNREACHABLE"
                    5 -> "DESTINATION_REFUSED"
                    6 -> "DESTINATION_TTL_EXPIRED"
                    7 -> "PROXY_COMMAND_UNSUPPORTED"
                    else -> "PROXY_ADDRESS_TYPE_UNSUPPORTED"
                })
            }
            if (localNonce != null) {
                stage = ProbeFailure.RESPONSE
                progress.stage = ResearchPathStage.CONTEXT
                timeout(socket)
                socket.getOutputStream().write(localNonce.request.toByteArray(Charsets.US_ASCII))
                val input = socket.getInputStream()
                val expectedReply = localNonce.reply.toByteArray(Charsets.US_ASCII)
                for (byte in expectedReply) {
                    timeout(socket)
                    val received = input.read()
                    if (received == -1) return fail(ProbeFailure.RESPONSE, detail = "LOCAL_NONCE_REPLY_TRUNCATED")
                    progress.bytes++
                    if (received != (byte.toInt() and 255)) return fail(ProbeFailure.RESPONSE, detail = "LOCAL_NONCE_REPLY_MISMATCH")
                }
                // Independent response nonce is known only to the client and
                // the one-shot endpoint, not derivable from the request.
                return ResearchProbe(resource.url, resource.category, elapsed(), true,
                    bytes = progress.bytes, pathStage = progress.stage, socksReplyCode = progress.reply,
                    transportDetail = "LOCAL_NONCE_EXCHANGE_VERIFIED")
            }
            val tunnel = if (https) {
                stage = ProbeFailure.TLS
                progress.stage = ResearchPathStage.DESTINATION_TLS
                (tlsFactory.createSocket(socket, host, targetPort, false) as SSLSocket).apply {
                    tls = this
                    timeout(this)
                    val legacyAndroid = android.os.Build.VERSION.SDK_INT in 1..23
                    if (!legacyAndroid) {
                        sslParameters = sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
                    }
                    startHandshake()
                    if (legacyAndroid && !HttpsURLConnection.getDefaultHostnameVerifier().verify(host, session)) {
                        throw SSLPeerUnverifiedException("Hostname verification failed")
                    }
                }
            } else socket
            stage = ProbeFailure.RESPONSE
            progress.stage = ResearchPathStage.DESTINATION_HTTP
            timeout(tunnel)
            val path = url.rawPath?.ifEmpty { "/" } ?: "/"
            val query = url.rawQuery?.let { "?$it" }.orEmpty()
            val hostHeader = if (url.port < 0) host else "$host:${url.port}"
            val cacheControl = "Cache-Control: no-cache, no-store"
            val policy = if (expected == null) "$cacheControl\r\nRange: bytes=0-2047" else cacheControl
            val witnessHeader = localControlWitness?.let { "$LOCAL_CONTROL_WITNESS_HEADER: $it\r\n" }.orEmpty()
            val request = "GET $path$query HTTP/1.1\r\nHost: $hostHeader\r\nConnection: close\r\nAccept-Encoding: identity\r\n$policy\r\n$witnessHeader\r\n"
            val requestStream = tunnel.getOutputStream()
            val requestBytes = request.toByteArray(Charsets.US_ASCII)
            if (localControlWrite != null) localControlWrite.writeStartedNs = System.nanoTime()
            requestStream.write(requestBytes)
            if (localControlWrite != null) {
                localControlWrite.writeReturnedNs = System.nanoTime()
                localControlWrite.writtenStartLine = localControlStartLine(request.substringBefore("\r\n"), path)
            }
            val replyStream = tunnel.getInputStream()
            fun line(): String {
                val result = StringBuilder()
                while (progress.bytes < ResearchExpert.MAX_HTTP_BYTES_PER_PROBE) {
                    timeout(tunnel)
                    val char = replyStream.read()
                    if (char == -1) throw IOException("Incomplete HTTP header")
                    progress.bytes++
                    if (char == 10) return result.toString().trimEnd('\r')
                    result.append(char.toChar())
                }
                throw IOException("HTTP header too large")
            }
            val status = parseHttpStatus(line()) ?: return fail(ProbeFailure.RESPONSE, detail = "HTTP_STATUS_LINE_INVALID")
            if (if (expected != null) status != expected.status else status != 200 && status != 206) {
                return fail(ProbeFailure.HTTP_STATUS, status, "HTTP_STATUS_OUTSIDE_CONTRACT")
            }
            var contentType: String? = null
            var contentTypeCount = 0
            var contentLength: Long? = null
            var contentRange: String? = null
            var transferEncoding: String? = null
            var attestation: String? = null
            while (true) {
                val header = line()
                if (header.isEmpty()) break
                val value = header.substringAfter(':', "").trim()
                when (header.substringBefore(':').lowercase()) {
                    "x-netevolve-witness" -> if (checkAttestation != null) {
                        if (attestation != null)
                            return fail(ProbeFailure.RESPONSE, status, "CONTROL_WITNESS_DUPLICATE")
                        attestation = value
                    }
                    "content-type" -> { contentTypeCount++; contentType = value.lowercase() }
                    "content-length" -> {
                        val length = value.toLongOrNull()?.takeIf { it >= 0 && value.all(Char::isDigit) }
                        if (contentLength != null || length == null || expected != null && length != expected.bytes.toLong())
                            return fail(ProbeFailure.RESPONSE, status, if (expected == null) "HTTP_CONTENT_LENGTH" else "CONTROL_CONTENT_LENGTH")
                        contentLength = length
                    }
                    "transfer-encoding" -> {
                        if (expected != null || transferEncoding != null)
                            return fail(ProbeFailure.RESPONSE, status, if (expected == null) "HTTP_BODY_FRAMING" else "CONTROL_BODY_FRAMING")
                        transferEncoding = value
                    }
                    "content-range" -> {
                        if (expected != null || contentRange != null)
                            return fail(ProbeFailure.RESPONSE, status, if (expected == null) "HTTP_RANGE_INVALID" else "CONTROL_BODY_FRAMING")
                        contentRange = value
                    }
                    "content-encoding" -> if (!value.equals("identity", true)) {
                        return fail(ProbeFailure.RESPONSE, status, if (expected == null) "HTTP_CONTENT_ENCODING" else "CONTROL_CONTENT_ENCODING")
                    }
                }
            }
            if (expected != null) {
                if (expected.status == 200 && contentLength == null)
                    return fail(ProbeFailure.RESPONSE, status, "CONTROL_CONTENT_LENGTH")
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(minOf(4096, expected.bytes))
                var remaining = expected.bytes
                while (remaining > 0) {
                    timeout(tunnel)
                    val budget = ResearchExpert.MAX_HTTP_BYTES_PER_PROBE - progress.bytes
                    if (budget <= 0) return fail(ProbeFailure.RESPONSE, status, "CONTROL_BYTE_BUDGET")
                    val read = replyStream.read(buffer, 0, minOf(buffer.size, remaining, budget))
                    if (read < 0) return fail(ProbeFailure.RESPONSE, status, "CONTROL_BODY_TRUNCATED")
                    digest.update(buffer, 0, read)
                    remaining -= read
                    progress.bytes += read
                }
                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                if (hash != expected.sha256) return fail(ProbeFailure.RESPONSE, status, "CONTROL_BODY_HASH")
                if (progress.bytes >= ResearchExpert.MAX_HTTP_BYTES_PER_PROBE)
                    return fail(ProbeFailure.RESPONSE, status, "CONTROL_BYTE_BUDGET")
                timeout(tunnel)
                if (replyStream.read() != -1) {
                    progress.bytes++
                    return fail(ProbeFailure.RESPONSE, status, "CONTROL_TRAILING_BYTES")
                }
                if (checkAttestation != null && attestation?.let(checkAttestation) != true) {
                    return fail(ProbeFailure.RESPONSE, status,
                        if (attestation == null) "CONTROL_WITNESS_MISSING" else "CONTROL_WITNESS_REJECTED")
                }
                return ResearchProbe(resource.url, resource.category, elapsed(), true, status, bytes = progress.bytes,
                    pathStage = progress.stage, socksReplyCode = progress.reply,
                    transportDetail = if (checkAttestation == null) "CONTROL_BODY_VERIFIED" else "CONTROL_WITNESS_VERIFIED")
            }
            if (resource.category == "images" && contentType?.startsWith("image/") != true) {
                return fail(ProbeFailure.RESPONSE, status, "HTTP_CONTENT_TYPE")
            }
            val rangeLength = if (status == 206) {
                val range = contentRange?.let(byteRange::matchEntire)
                    ?: return fail(ProbeFailure.RESPONSE, status, "HTTP_RANGE_INVALID")
                val last = range.groupValues[1].toInt()
                val complete = range.groupValues[2]
                if (last >= 2048 || complete != "*" && (complete.toLongOrNull() ?: 0) <= last) {
                    return fail(ProbeFailure.RESPONSE, status, "HTTP_RANGE_INVALID")
                }
                (last + 1).toLong().also {
                    if (contentLength != null && contentLength != it)
                        return fail(ProbeFailure.RESPONSE, status, "HTTP_RANGE_LENGTH")
                }
            } else {
                if (contentRange != null) return fail(ProbeFailure.RESPONSE, status, "HTTP_RANGE_INVALID")
                null
            }
            if (transferEncoding != null && (contentLength != null || !transferEncoding.equals("chunked", true))) {
                return fail(ProbeFailure.RESPONSE, status, "HTTP_BODY_FRAMING")
            }
            val sampleBudget = minOf(2048, ResearchExpert.MAX_HTTP_BYTES_PER_PROBE - progress.bytes)
            val declared = rangeLength ?: contentLength
            val sampleSize = minOf(declared ?: sampleBudget.toLong(), sampleBudget.toLong()).toInt()
            if (sampleSize <= 0 || rangeLength != null && rangeLength > sampleBudget) {
                return fail(ProbeFailure.RESPONSE, status, "HTTP_NO_SAMPLE")
            }
            val buffer = ByteArray(sampleSize)
            var bodyEof = false
            fun readSample(count: Int, offset: Int = 0): Int {
                var received = 0
                while (received < count) {
                    val remainingBudget = ResearchExpert.MAX_HTTP_BYTES_PER_PROBE - progress.bytes
                    if (remainingBudget <= 0) break
                    timeout(tunnel)
                    val read = replyStream.read(buffer, offset + received, minOf(count - received, remainingBudget))
                    if (read < 0) { bodyEof = true; break }
                    received += read
                    progress.bytes += read
                }
                return received
            }
            var sampled = 0
            var chunkBodyComplete = false
            if (transferEncoding != null) {
                while (sampled < sampleSize) {
                    val chunk = line().substringBefore(';').takeIf { it.matches(Regex("[0-9a-fA-F]{1,15}")) }
                        ?.toLongOrNull(16) ?: return fail(ProbeFailure.RESPONSE, status, "HTTP_CHUNK_INVALID")
                    if (chunk == 0L) {
                        // Only the diagnostic observer needs proof of a whole
                        // body. Do not extend the ordinary probe's read path.
                        if (observeSample != null && status == 200) {
                            chunkBodyComplete = runCatching { line().isEmpty() }.getOrDefault(false)
                        }
                        break
                    }
                    if (rangeLength != null && chunk > rangeLength - sampled)
                        return fail(ProbeFailure.RESPONSE, status, "HTTP_RANGE_LENGTH")
                    val count = minOf(chunk, (sampleSize - sampled).toLong()).toInt()
                    if (readSample(count, sampled) != count) return fail(ProbeFailure.RESPONSE, status, "HTTP_BODY_TRUNCATED")
                    sampled += count
                    if (count.toLong() == chunk && line().isNotEmpty())
                        return fail(ProbeFailure.RESPONSE, status, "HTTP_CHUNK_INVALID")
                }
            } else sampled = readSample(sampleSize)
            if (sampled == 0 || declared != null && sampled != sampleSize) {
                return fail(ProbeFailure.RESPONSE, status, "HTTP_BODY_TRUNCATED")
            }
            if (observeSample != null) {
                val complete = status == 200 && when {
                    contentLength != null -> contentLength == sampled.toLong()
                    transferEncoding != null -> chunkBodyComplete
                    else -> bodyEof
                }
                // No raw header, body or content value becomes durable evidence.
                observeSample(ResearchDirectHttpSample(status, contentType.takeIf { contentTypeCount == 1 },
                    buffer.copyOf(sampled), complete))
            }
            return ResearchProbe(resource.url, resource.category, elapsed(), true, status, bytes = progress.bytes,
                pathStage = progress.stage, socksReplyCode = progress.reply, transportDetail = "HTTP_SAMPLE_VERIFIED")
        } catch (_: SSLPeerUnverifiedException) {
            return fail(ProbeFailure.CERTIFICATE)
        } catch (error: SSLException) {
            val certificate = generateSequence<Throwable>(error) { it.cause }
                .any { it is java.security.cert.CertificateException }
            return fail(if (certificate) ProbeFailure.CERTIFICATE else ProbeFailure.TLS)
        } catch (_: SocketTimeoutException) {
            return fail(if (stage == ProbeFailure.SOCKS) ProbeFailure.SOCKS else ProbeFailure.TIMEOUT,
                detail = "SOCKET_TIMEOUT")
        } catch (_: EOFException) {
            return fail(stage, detail = "UNEXPECTED_EOF")
        } catch (_: IOException) {
            return fail(stage, detail = "IO_ERROR")
        } finally {
            try { tls?.close() } catch (_: IOException) { } catch (_: RuntimeException) { }
        }
    }
}
