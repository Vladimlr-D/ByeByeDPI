package io.github.romanvht.byedpi.lab

import android.net.DnsResolver
import android.net.Network
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.annotation.Keep
import androidx.annotation.RequiresApi
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.EOFException
import java.io.IOException
import java.net.IDN
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.security.cert.CertificateException
import java.util.concurrent.ArrayBlockingQueue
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

@Keep
internal enum class ProbeStage { DNS, TCP, TLS, HTTP }

@Keep
internal enum class ProbeError { TIMEOUT, CERTIFICATE, IO, RESPONSE, NAME }

@Keep
internal data class ProbeResult(
    val times: Map<ProbeStage, Long>,
    val status: Int? = null,
    val failedStage: ProbeStage? = null,
    val error: ProbeError? = null,
    val method: HttpProbeMethod? = null,
    val redirectScope: RedirectScope? = null,
    val addressPrefix: String? = null,
    val preliminary: HttpProbeAttempt? = null,
) {
    val accessible: Boolean get() = status in 200..399
    val successful: Boolean get() = failedStage == null && (status == null || accessible)
}

internal data class ProbeTarget(
    val host: String,
    val secure: Boolean,
    val port: Int,
    val requestTarget: String,
) {
    companion object {
        fun parse(input: String): ProbeTarget? = runCatching {
            val text = input.trim()
            require(text.isNotEmpty())
            require(text.length <= 2048)
            val source = if ("://" in text) text else "https://$text"
            val uri = URI(source)
            val scheme = uri.scheme.lowercase()
            require(scheme == "https" || scheme == "http")
            require(uri.rawAuthority != null && '@' !in uri.rawAuthority && uri.rawFragment == null)
            val authority = uri.rawAuthority
            val asciiAuthority = IDN.toASCII(authority.substringBeforeLast(':', authority), IDN.USE_STD3_ASCII_RULES)
            val portString = if (':' in authority) authority.substringAfterLast(':') else null
            require(portString == null || portString.all(Char::isDigit))
            val secure = scheme == "https"
            val port = portString?.toInt() ?: if (secure) 443 else 80
            require(port in 1..65535 && asciiAuthority.length in 1..253)
            require(asciiAuthority.split('.').all { it.isNotBlank() && it.length <= 63 })
            val asciiUri = URI(uri.toASCIIString())
            val path = asciiUri.rawPath.orEmpty().ifEmpty { "/" } +
                asciiUri.rawQuery?.let { "?$it" }.orEmpty()
            ProbeTarget(asciiAuthority.lowercase(), secure, port, path)
        }.getOrNull()
    }
}

/**
 * Probe the chosen Android Network without changing process routing or VPN settings.
 * The budget covers resolution, all address attempts, handshake and the HTTP status line.
 */
@RequiresApi(Build.VERSION_CODES.M)
internal suspend fun probeNetwork(
    network: Network,
    target: ProbeTarget,
    timeoutMs: Int,
    lastStage: ProbeStage = ProbeStage.HTTP,
    method: HttpProbeMethod = HttpProbeMethod.GET,
    trackHttpEvidence: Boolean = false,
): ProbeResult {
    val budget = timeoutMs.coerceIn(250, 30_000)
    val context = ProbeProgress(SystemClock.elapsedRealtime() + budget)
    return try {
        withTimeoutOrNull(budget.toLong()) {
            val addresses = context.measure(ProbeStage.DNS) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) queryAddresses(network, target.host)
                else runDiagnosticIo { network.getAllByName(target.host).toList() }
            }
            if (addresses.isEmpty()) throw UnknownHostException(target.host)
            if (lastStage == ProbeStage.DNS) ProbeResult(context.snapshot())
            else exchange(network, target, addresses, lastStage, context, method, trackHttpEvidence)
        } ?: context.failure(ProbeError.TIMEOUT)
    } catch (e: IOException) {
        context.failure(e.asProbeError())
    }
}

@RequiresApi(Build.VERSION_CODES.M)
internal suspend fun probeAllowlistNetwork(network: Network, target: ProbeTarget, timeoutMs: Int): ProbeResult {
    val first = probeNetwork(network, target, timeoutMs, method = HttpProbeMethod.HEAD, trackHttpEvidence = true)
        .copy(method = HttpProbeMethod.HEAD)
    if (!first.shouldRetryAllowlistGet()) return first
    return probeNetwork(network, target, timeoutMs, method = HttpProbeMethod.GET, trackHttpEvidence = true)
        .copy(method = HttpProbeMethod.GET, preliminary = HttpProbeAttempt(
            HttpProbeMethod.HEAD, first.status, first.failedStage, first.error,
        ))
}

private class ProbeProgress(val deadline: Long) {
    private val times = LinkedHashMap<ProbeStage, Long>()
    @Volatile var stage = ProbeStage.DNS

    fun remaining(): Int {
        val remaining = deadline - SystemClock.elapsedRealtime()
        if (remaining <= 0) throw SocketTimeoutException()
        return remaining.toInt()
    }

    suspend inline fun <T> measure(next: ProbeStage, block: () -> T): T {
        stage = next
        val before = SystemClock.elapsedRealtime()
        return block().also { record(next, SystemClock.elapsedRealtime() - before) }
    }

    @Synchronized fun record(stage: ProbeStage, duration: Long) { times[stage] = duration }
    @Synchronized fun snapshot(): Map<ProbeStage, Long> = times.toMap()
    fun failure(error: ProbeError) = ProbeResult(snapshot(), failedStage = stage, error = error)
}

private suspend fun exchange(
    network: Network,
    target: ProbeTarget,
    addresses: List<InetAddress>,
    lastStage: ProbeStage,
    progress: ProbeProgress,
    method: HttpProbeMethod,
    trackHttpEvidence: Boolean,
): ProbeResult = suspendCancellableCoroutine { continuation ->
    val owner = ProbeSocket()
    continuation.invokeOnCancellation { owner.cancel() }
    try {
        probeExecutor.execute {
            var raw: Socket? = null
            var tls: SSLSocket? = null
            try {
                progress.stage = ProbeStage.TCP
                val tcpStart = SystemClock.elapsedRealtime()
                var connected: Socket? = null
                var lastError: IOException = SocketTimeoutException()
                for ((index, address) in addresses.withIndex()) {
                    val candidate = network.socketFactory.createSocket()
                    if (!owner.acquire(candidate)) return@execute
                    raw = candidate
                    try {
                        val remaining = progress.remaining()
                        // Leave time for an IPv4 fallback if the first address times out.
                        val share = if (index < addresses.lastIndex) maxOf(1, remaining / 2) else remaining
                        candidate.connect(InetSocketAddress(address, target.port), share)
                        connected = candidate
                        break
                    } catch (failure: IOException) {
                        lastError = failure
                        owner.release(candidate)
                        raw = null
                    }
                }
                val socket = connected ?: throw lastError
                progress.record(ProbeStage.TCP, SystemClock.elapsedRealtime() - tcpStart)
                val result = if (lastStage == ProbeStage.TCP) ProbeResult(progress.snapshot()) else {
                    val transport = if (target.secure) {
                        progress.stage = ProbeStage.TLS
                        val tlsStart = SystemClock.elapsedRealtime()
                        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                        val ssl = factory.createSocket(socket, target.host, target.port, false) as SSLSocket
                        tls = ssl
                        ssl.soTimeout = progress.remaining()
                        ssl.startHandshake()
                        if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(target.host, ssl.session)) {
                            throw SSLPeerUnverifiedException("Hostname verification failed")
                        }
                        progress.record(ProbeStage.TLS, SystemClock.elapsedRealtime() - tlsStart)
                        ssl
                    } else socket
                    if (lastStage == ProbeStage.TLS) ProbeResult(progress.snapshot()) else {
                        progress.stage = ProbeStage.HTTP
                        val httpStart = SystemClock.elapsedRealtime()
                        val reply = readHttpReply(transport, target, progress, method, trackHttpEvidence)
                        progress.record(ProbeStage.HTTP, SystemClock.elapsedRealtime() - httpStart)
                        if (reply == null) progress.failure(ProbeError.RESPONSE) else {
                            val prefix = if (trackHttpEvidence) {
                                val address = socket.inetAddress.address
                                address.take(if (address.size == 4) 3 else 6).joinToString(",")
                                    .let(::knowledgeDigest)
                            } else null
                            ProbeResult(progress.snapshot(), reply.first, method = method, redirectScope = reply.second,
                                addressPrefix = prefix)
                        }
                    }
                }
                continuation.resume(result)
            } catch (failure: IOException) {
                continuation.resume(progress.failure(failure.asProbeError()))
            } catch (failure: SecurityException) {
                continuation.resume(progress.failure(ProbeError.IO))
            } finally {
                try { tls?.close() } catch (_: IOException) { } catch (_: RuntimeException) { }
                raw?.let(owner::release)
            }
        }
    } catch (_: RejectedExecutionException) {
        continuation.resume(progress.failure(ProbeError.IO))
    }
}

private fun readHttpReply(
    socket: Socket,
    target: ProbeTarget,
    progress: ProbeProgress,
    method: HttpProbeMethod,
    trackHttpEvidence: Boolean,
): Pair<Int, RedirectScope?>? {
    val host = if (target.port == if (target.secure) 443 else 80) target.host else "${target.host}:${target.port}"
    val request = "$method ${target.requestTarget} HTTP/1.1\r\nHost: $host\r\nConnection: close\r\n\r\n"
    socket.soTimeout = progress.remaining()
    socket.getOutputStream().write(request.toByteArray(Charsets.US_ASCII))
    val input = socket.getInputStream()
    var bytes = 0

    fun line(limit: Int): String? {
        val content = StringBuilder()
        while (content.length < limit && bytes < 8192) {
            socket.soTimeout = progress.remaining()
            val value = input.read()
            if (value == -1) throw EOFException()
            bytes++
            if (value == '\n'.code) return content.toString().trimEnd('\r')
            content.append(value.toChar())
        }
        return null
    }

    val status = line(512)?.let(::parseHttpStatus) ?: return null
    if (!trackHttpEvidence || status !in 300..399) return status to null
    while (true) {
        val header = line(4096)?.takeIf(String::isNotEmpty) ?: break
        if (header.substringBefore(':').equals("Location", ignoreCase = true)) {
            return status to redirectScope(target, header.substringAfter(':').trim())
        }
    }
    return status to RedirectScope.OTHER_OR_MISSING
}

internal fun redirectScope(target: ProbeTarget, location: String): RedirectScope {
    if (location.isBlank()) return RedirectScope.OTHER_OR_MISSING
    val scheme = if (target.secure) "https" else "http"
    val redirect = runCatching { URI("$scheme://${target.host}:${target.port}${target.requestTarget}").resolve(location) }
        .getOrNull()
    val port = redirect?.port?.takeIf { it >= 0 } ?: if (scheme == "https") 443 else 80
    return if (redirect?.host.equals(target.host, true) && redirect?.scheme == scheme && port == target.port &&
        redirect?.rawUserInfo == null) RedirectScope.SAME_ORIGIN else RedirectScope.OTHER_OR_MISSING
}

private fun IOException.asProbeError(): ProbeError = when {
    this is SocketTimeoutException -> ProbeError.TIMEOUT
    this is UnknownHostException -> ProbeError.NAME
    this is SSLPeerUnverifiedException ||
        generateSequence<Throwable>(this) { it.cause }.take(8).any { it is CertificateException } -> ProbeError.CERTIFICATE
    this is SSLException || this is EOFException -> ProbeError.RESPONSE
    else -> ProbeError.IO
}

@RequiresApi(Build.VERSION_CODES.Q)
private suspend fun queryAddresses(network: Network, host: String): List<InetAddress> =
    suspendCancellableCoroutine { continuation ->
        val signal = CancellationSignal()
        continuation.invokeOnCancellation { signal.cancel() }
        DnsResolver.getInstance().query(
            network, host, DnsResolver.FLAG_EMPTY, { command -> command.run() }, signal,
            object : DnsResolver.Callback<List<InetAddress>> {
                override fun onAnswer(answer: List<InetAddress>, rcode: Int) {
                    if (rcode == 0) continuation.resume(answer)
                    else continuation.resumeWithException(UnknownHostException(host))
                }

                override fun onError(error: DnsResolver.DnsException) {
                    continuation.resumeWithException(UnknownHostException(host).apply { initCause(error) })
                }
            },
        )
    }

private val probeExecutor = ThreadPoolExecutor(
    4, 4, 30, TimeUnit.SECONDS, ArrayBlockingQueue(16),
    { runnable -> Thread(runnable, "netevolve-probe").apply { isDaemon = true } },
).apply { allowCoreThreadTimeOut(true) }

private suspend fun <T> runDiagnosticIo(action: () -> T): T =
    suspendCancellableCoroutine { continuation ->
        try {
            probeExecutor.execute {
                if (!continuation.isActive) return@execute
                try { continuation.resume(action()) }
                catch (failure: IOException) { continuation.resumeWithException(failure) }
                catch (failure: SecurityException) { continuation.resumeWithException(IOException(failure)) }
            }
        } catch (_: RejectedExecutionException) {
            continuation.resumeWithException(IOException("Diagnostic thread pool is busy"))
        }
    }

internal fun parseHttpStatus(line: String): Int? {
    val match = Regex("^HTTP/1\\.[01] ([1-5][0-9]{2})(?: |\\r?$)").find(line) ?: return null
    return match.groupValues[1].toInt()
}
