package io.github.romanvht.byedpi.lab

import android.net.Network
import android.os.SystemClock
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

internal enum class ProbeStage { DNS, TCP, TLS, HTTP }
internal enum class ProbeError { TIMEOUT, CERTIFICATE, IO, RESPONSE }
internal data class ProbeResult(
    val times: Map<ProbeStage, Long>,
    val status: Int? = null,
    val failedStage: ProbeStage? = null,
    val error: ProbeError? = null,
) {
    val accessible: Boolean get() = status in 200..399
}

internal fun probeHttps(network: Network, host: String, timeout: Int = 2500): ProbeResult {
    val times = mutableMapOf<ProbeStage, Long>()
    var stage = ProbeStage.DNS
    fun <T> measure(next: ProbeStage, block: () -> T): T {
        stage = next
        val start = SystemClock.elapsedRealtime()
        val result = block()
        times[next] = SystemClock.elapsedRealtime() - start
        return result
    }
    return try {
        val ip = measure(ProbeStage.DNS) { network.getAllByName(host).first() }
        network.socketFactory.createSocket().use { socket ->
            measure(ProbeStage.TCP) { socket.connect(InetSocketAddress(ip, 443), timeout) }
            socket.soTimeout = timeout
            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            (factory.createSocket(socket, host, 443, true) as SSLSocket).use { tls ->
                measure(ProbeStage.TLS) {
                    tls.soTimeout = timeout
                    tls.startHandshake()
                    if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, tls.session)) {
                        throw javax.net.ssl.SSLPeerUnverifiedException("Hostname verification failed")
                    }
                }
                val status = measure(ProbeStage.HTTP) {
                    val request = "GET / HTTP/1.1\r\nHost: $host\r\nConnection: close\r\n\r\n"
                    tls.getOutputStream().write(request.toByteArray(Charsets.US_ASCII))
                    val input = tls.getInputStream()
                    val line = StringBuilder()
                    val deadline = SystemClock.elapsedRealtime() + timeout
                    // A fixed limit bounds reads even if a server sends a malformed status line.
                    while (line.length < 512) {
                        val remaining = deadline - SystemClock.elapsedRealtime()
                        if (remaining <= 0) throw SocketTimeoutException()
                        tls.soTimeout = remaining.toInt()
                        val value = input.read()
                        if (value == -1 || value == '\n'.code) break
                        line.append(value.toChar())
                    }
                    parseHttpStatus(line.toString())
                }
                if (status == null) ProbeResult(times, failedStage = stage, error = ProbeError.RESPONSE)
                else ProbeResult(times, status)
            }
        }
    } catch (e: java.io.IOException) {
        val reason = when {
            e is SocketTimeoutException -> ProbeError.TIMEOUT
            e is javax.net.ssl.SSLPeerUnverifiedException ||
                generateSequence<Throwable>(e) { it.cause }.take(8).any { it is java.security.cert.CertificateException } ->
                ProbeError.CERTIFICATE
            e is SSLException -> ProbeError.RESPONSE
            else -> ProbeError.IO
        }
        ProbeResult(times, failedStage = stage, error = reason)
    }
}

internal fun parseHttpStatus(line: String): Int? {
    val match = Regex("^HTTP/1\\.[01] ([1-5][0-9]{2})(?: |\\r?$)").find(line) ?: return null
    return match.groupValues[1].toInt()
}

internal enum class AllowlistFinding { INSUFFICIENT, OFFLINE, SELECTIVE, REACHABLE }

internal fun classifyAllowlist(isMobileWithoutVpn: Boolean, groups: List<List<Boolean>>): AllowlistFinding {
    if (!isMobileWithoutVpn || groups.size < 3 || groups.take(3).any { it.size < 2 }) {
        return AllowlistFinding.INSUFFICIENT
    }
    val (control, regional, external) = groups
    return when {
        groups.take(3).all { group -> group.none { it } } -> AllowlistFinding.OFFLINE
        control.all { it } && regional.none { it } && external.none { it } -> AllowlistFinding.SELECTIVE
        groups.take(3).all { group -> group.count { it } * 2 > group.size } -> AllowlistFinding.REACHABLE
        else -> AllowlistFinding.INSUFFICIENT
    }
}
