package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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

internal fun interface ResearchDirectConnection {
    fun connect(socket: Socket, host: String, port: Int, remainingMs: () -> Int)
}

internal class ResearchProbeClient(
    private val port: Int,
    private val listenerHost: String = "127.0.0.1",
    private val tlsFactory: SSLSocketFactory = SSLSocketFactory.getDefault() as SSLSocketFactory,
    private val now: () -> Long = { android.os.SystemClock.elapsedRealtime() },
) {
    private companion object {
        // Blocking Android DNS/TLS can ignore coroutine cancellation. Keep such calls
        // bounded even after their caller has received a deadline. Reserve capacity
        // for boundary controls independently of target-resource traffic.
        fun executor(threads: Int, name: String) = ThreadPoolExecutor(
            threads, threads, 30L, TimeUnit.SECONDS, ArrayBlockingQueue<Runnable>(threads),
            { runnable -> Thread(runnable, name).apply { isDaemon = true } },
        ).apply { allowCoreThreadTimeOut(true) }
        val targetExecutor = executor(16, "netevolve-target-probe")
        val controlExecutor = executor(8, "netevolve-control-probe")
    }

    private val byteRange = Regex("bytes 0-([0-9]{1,4})/([0-9]{1,19}|\\*)")

    suspend fun measure(
        resources: List<ResearchResource>,
        profile: ResearchProfile,
        sharedPermits: Semaphore? = null,
        exactObjects: Map<ResearchResource, ExactHttpObjectContract> = emptyMap(),
        onProbe: suspend (ResearchProbe) -> Unit = {},
    ): List<ResearchProbe> =
        coroutineScope {
            // Only a trusted, explicit study supplies exact contracts. A generic
            // resource list cannot silently turn into a functional test.
            require(exactObjects.isEmpty() || profile.repeats == 1 &&
                exactObjects.keys == resources.toSet() &&
                exactObjects.all { (resource, contract) -> resource == contract.resource })
            val permits = Semaphore(profile.parallelism)
            resources.mapIndexed { index, resource ->
                async {
                    List(profile.repeats) { repeat ->
                        if (repeat > 0) delay(profile.delaySeconds * 1000L)
                        val deadlineMs = profile.timeoutSeconds * 1000
                        suspend fun sample() = exactObjects[resource]?.let {
                            measureExactObject(it, deadlineMs)
                        } ?: probe(resource, deadlineMs)
                        permits.withPermit {
                            if (sharedPermits == null) sample()
                            else sharedPermits.withPermit { sample() }
                        }.copy(
                            plannedOrdinal = index * profile.repeats + repeat + 1,
                            repeatOrdinal = repeat + 1,
                            deadlineMs = deadlineMs,
                        ).also { onProbe(it) }
                    }
                }
            }.awaitAll().flatten()
        }

    suspend fun measureControl(url: String, expected: ResearchControlResponse, deadlineMs: Int, numericLoopback: Boolean = false): ResearchProbe {
        val target = URI(url)
        require(target.userInfo == null && target.fragment == null && target.host != null && deadlineMs in 1..60_000)
        require(target.scheme == "https" || (target.scheme == "http" && target.host == "127.0.0.1"))
        require(!numericLoopback || target.scheme == "http" && target.host == "127.0.0.1")
        return probe(ResearchResource(url, "core"), deadlineMs, expected, numericLoopback).copy(deadlineMs = deadlineMs)
    }

    suspend fun measureExternalControl(url: String, expected: ResearchControlResponse, deadlineMs: Int,
                                       checkAttestation: (String) -> Boolean): ResearchProbe {
        require(URI(url).scheme == "https" && deadlineMs in 1..60_000)
        return probe(ResearchResource(url, "core"), deadlineMs, expected, checkAttestation = checkAttestation)
            .copy(deadlineMs = deadlineMs)
    }

    suspend fun measureConnectivityControl(url: String, deadlineMs: Int,
                                           direct: ResearchDirectConnection? = null): ResearchProbe {
        val target = URI(url)
        require(target.scheme == "https" && target.userInfo == null && target.fragment == null &&
            target.host != null && deadlineMs in 1..60_000)
        return probe(ResearchResource(url, "core"), deadlineMs, ResearchControlResponse.connectivity, direct = direct)
            .copy(deadlineMs = deadlineMs)
    }

    /**
     * Target lane, not route-control lane. A successful transfer proves this
     * exact object only, not playback, app startup or a confirmed functional score.
     * Scheduling and qualification against a fresh independent reference are separate.
     */
    suspend fun measureExactObject(contract: ExactHttpObjectContract, timeoutMs: Int,
                                   wallMs: Long = System.currentTimeMillis()): ResearchProbe {
        require(contract.isValidAt(wallMs) && timeoutMs in 1..60_000)
        return probe(contract.resource, timeoutMs, contract.response, exactTarget = true)
            .copy(deadlineMs = timeoutMs, objectContractFingerprint = contract.fingerprint())
    }

    private suspend fun probe(resource: ResearchResource, timeoutMs: Int, expected: ResearchControlResponse? = null,
                              numericLoopback: Boolean = false,
                              checkAttestation: ((String) -> Boolean)? = null,
                              direct: ResearchDirectConnection? = null,
                              exactTarget: Boolean = false): ResearchProbe = withContext(Dispatchers.IO) {
        val started = now()
        val progress = ProbeProgress()
        val sampled = withTimeoutOrNull(timeoutMs.toLong()) {
            probe(resource, timeoutMs, expected, started, progress, numericLoopback, checkAttestation, direct, exactTarget)
        }
        if (sampled?.success == true && sampled.elapsedMs > timeoutMs)
            return@withContext sampled.copy(success = false, failure = ProbeFailure.TIMEOUT, transportDetail = "PROBE_DEADLINE")
        sampled ?: ResearchProbe(resource.url, resource.category, now() - started, false,
            failure = when (progress.stage) {
                ResearchPathStage.DESTINATION_TLS, ResearchPathStage.DESTINATION_HTTP, ResearchPathStage.CONTEXT -> ProbeFailure.TIMEOUT
                else -> ProbeFailure.SOCKS
            }, bytes = progress.bytes, pathStage = progress.stage, socksReplyCode = progress.reply, transportDetail = "PROBE_DEADLINE")
    }

    private class ProbeProgress {
        @Volatile var stage = ResearchPathStage.LISTENER_TCP
        @Volatile var reply: Int? = null
        @Volatile var bytes = 0
    }

    private suspend fun probe(resource: ResearchResource, timeoutMs: Int, expected: ResearchControlResponse?, started: Long,
                              progress: ProbeProgress, numericLoopback: Boolean,
                              checkAttestation: ((String) -> Boolean)?,
                              direct: ResearchDirectConnection?, exactTarget: Boolean): ResearchProbe = suspendCancellableCoroutine { continuation ->
            val owner = ProbeSocket()
            val executor = if (expected == null || exactTarget) targetExecutor else controlExecutor
            val task = FutureTask<Unit> {
                if (!continuation.isActive) return@FutureTask
                try {
                    val socket = Socket()
                    if (!owner.acquire(socket)) return@FutureTask
                    val result = try {
                        probe(socket, resource, timeoutMs, expected, started, progress, numericLoopback, checkAttestation, direct)
                    } finally {
                        owner.release(socket)
                    }
                    if (continuation.isActive) continuation.resume(result)
                } catch (exception: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(exception)
                }
            }
            continuation.invokeOnCancellation {
                owner.cancel()
                task.cancel(true)
                executor.remove(task)
            }
            try {
                if (continuation.isActive) executor.execute(task)
                if (task.isCancelled) executor.remove(task)
            } catch (_: RejectedExecutionException) {
                if (continuation.isActive) continuation.resume(ResearchProbe(resource.url, resource.category,
                    now() - started, false, failure = ProbeFailure.SOCKS,
                    pathStage = ResearchPathStage.CONTEXT, transportDetail = "PROBE_EXECUTOR_BUSY"))
            }
        }

    private fun probe(socket: Socket, resource: ResearchResource, timeoutMs: Int, expected: ResearchControlResponse?,
                      started: Long, progress: ProbeProgress, numericLoopback: Boolean,
                      checkAttestation: ((String) -> Boolean)?, direct: ResearchDirectConnection?): ResearchProbe {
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
            val request = "GET $path$query HTTP/1.1\r\nHost: $hostHeader\r\nConnection: close\r\nAccept-Encoding: identity\r\n$policy\r\n\r\n"
            tunnel.getOutputStream().write(request.toByteArray(Charsets.US_ASCII))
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
                    "content-type" -> contentType = value.lowercase()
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
                    transportDetail = if (checkAttestation == null) "CONTROL_BODY_VERIFIED" else "CONTROL_WITNESS_VERIFIED",
                    verifiedBodySha256 = hash, verifiedBodyBytes = expected.bytes)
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
            fun readSample(count: Int): Int {
                var received = 0
                while (received < count) {
                    val remainingBudget = ResearchExpert.MAX_HTTP_BYTES_PER_PROBE - progress.bytes
                    if (remainingBudget <= 0) break
                    timeout(tunnel)
                    val read = replyStream.read(buffer, 0, minOf(count - received, remainingBudget))
                    if (read < 0) break
                    received += read
                    progress.bytes += read
                }
                return received
            }
            var sampled = 0
            if (transferEncoding != null) {
                while (sampled < sampleSize) {
                    val chunk = line().substringBefore(';').takeIf { it.matches(Regex("[0-9a-fA-F]{1,15}")) }
                        ?.toLongOrNull(16) ?: return fail(ProbeFailure.RESPONSE, status, "HTTP_CHUNK_INVALID")
                    if (chunk == 0L) break
                    if (rangeLength != null && chunk > rangeLength - sampled)
                        return fail(ProbeFailure.RESPONSE, status, "HTTP_RANGE_LENGTH")
                    val count = minOf(chunk, (sampleSize - sampled).toLong()).toInt()
                    if (readSample(count) != count) return fail(ProbeFailure.RESPONSE, status, "HTTP_BODY_TRUNCATED")
                    sampled += count
                    if (count.toLong() == chunk && line().isNotEmpty())
                        return fail(ProbeFailure.RESPONSE, status, "HTTP_CHUNK_INVALID")
                }
            } else sampled = readSample(sampleSize)
            if (sampled == 0 || declared != null && sampled != sampleSize) {
                return fail(ProbeFailure.RESPONSE, status, "HTTP_BODY_TRUNCATED")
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
