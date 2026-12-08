package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class ResearchProbeClient(
    private val port: Int,
    private val listenerHost: String = "127.0.0.1",
    private val now: () -> Long = { android.os.SystemClock.elapsedRealtime() },
) {
    suspend fun measure(
        resources: List<ResearchResource>,
        profile: ResearchProfile,
        onProbe: suspend (ResearchProbe) -> Unit = {},
    ): List<ResearchProbe> =
        coroutineScope {
            val permits = Semaphore(profile.parallelism)
            resources.mapIndexed { index, resource ->
                async {
                    List(profile.repeats) { repeat ->
                        if (repeat > 0) delay(profile.delaySeconds * 1000L)
                        val deadlineMs = profile.timeoutSeconds * 1000
                        permits.withPermit { probe(resource, deadlineMs) }.copy(
                            plannedOrdinal = index * profile.repeats + repeat + 1,
                            repeatOrdinal = repeat + 1,
                            deadlineMs = deadlineMs,
                        ).also { onProbe(it) }
                    }
                }
            }.awaitAll().flatten()
        }

    private suspend fun probe(resource: ResearchResource, timeoutMs: Int): ResearchProbe =
        suspendCancellableCoroutine { continuation ->
            val owner = ProbeSocket()
            continuation.invokeOnCancellation { owner.cancel() }
            CoroutineScope(continuation.context).launch(Dispatchers.IO) {
                val socket = Socket()
                if (!owner.acquire(socket)) return@launch
                try {
                    continuation.resume(probe(socket, resource, timeoutMs))
                } catch (exception: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(exception)
                } finally {
                    owner.release(socket)
                }
            }
        }

    private fun probe(socket: Socket, resource: ResearchResource, timeoutMs: Int): ResearchProbe {
        val started = now()
        var bytes = 0
        var stage = ProbeFailure.SOCKS
        var pathStage = ResearchPathStage.LISTENER_TCP
        var socksReply: Int? = null
        var tls: SSLSocket? = null
        fun elapsed() = now() - started
        fun fail(reason: ProbeFailure, code: Int? = null, detail: String? = null) =
            ResearchProbe(resource.url, resource.category, elapsed(), false, code, reason, bytes, pathStage, socksReply,
                transportDetail = detail)
        fun timeout(target: Socket) {
            val remaining = timeoutMs - elapsed()
            if (remaining <= 0) throw SocketTimeoutException()
            target.soTimeout = remaining.toInt()
        }
        try {
            val url = URI(resource.url)
            val host = checkNotNull(url.host)
            val https = url.scheme.equals("https", true)
            val targetPort = if (url.port >= 0) url.port else if (https) 443 else 80
            socket.connect(InetSocketAddress(listenerHost, port), timeoutMs)
            pathStage = ResearchPathStage.SOCKS_GREETING
            timeout(socket)
            val output = socket.getOutputStream()
            val input = DataInputStream(socket.getInputStream())
            output.write(byteArrayOf(5, 1, 0))
            if (input.readUnsignedByte() != 5 || input.readUnsignedByte() != 0) {
                return fail(ProbeFailure.SOCKS, detail = "INVALID_GREETING")
            }
            pathStage = ResearchPathStage.SOCKS_CONNECT
            val hostBytes = host.removeSurrounding("[", "]").toByteArray(Charsets.US_ASCII)
            require(hostBytes.size in 1..255)
            // The pinned core expects the full CONNECT frame in its first read.
            output.write(byteArrayOf(5, 1, 0, 3, hostBytes.size.toByte()) + hostBytes +
                byteArrayOf((targetPort ushr 8).toByte(), targetPort.toByte()))
            timeout(socket)
            if (input.readUnsignedByte() != 5) return fail(ProbeFailure.SOCKS, detail = "INVALID_CONNECT_REPLY")
            val reply = input.readUnsignedByte()
            socksReply = reply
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
            val tunnel = if (https) {
                stage = ProbeFailure.TLS
                pathStage = ResearchPathStage.DESTINATION_TLS
                val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                (factory.createSocket(socket, host, targetPort, false) as SSLSocket).apply {
                    tls = this
                    timeout(this)
                    startHandshake()
                    if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, session)) {
                        throw SSLPeerUnverifiedException("Hostname verification failed")
                    }
                }
            } else socket
            stage = ProbeFailure.RESPONSE
            pathStage = ResearchPathStage.DESTINATION_HTTP
            timeout(tunnel)
            val path = url.rawPath?.ifEmpty { "/" } ?: "/"
            val query = url.rawQuery?.let { "?$it" }.orEmpty()
            val hostHeader = if (url.port < 0) host else "$host:${url.port}"
            val request = "GET $path$query HTTP/1.1\r\nHost: $hostHeader\r\nConnection: close\r\nAccept-Encoding: identity\r\nRange: bytes=0-2047\r\n\r\n"
            tunnel.getOutputStream().write(request.toByteArray(Charsets.US_ASCII))
            val replyStream = tunnel.getInputStream()
            fun line(): String {
                val result = StringBuilder()
                while (bytes < ResearchExpert.MAX_HTTP_BYTES_PER_PROBE) {
                    timeout(tunnel)
                    val char = replyStream.read()
                    if (char == -1) throw IOException("Incomplete HTTP header")
                    bytes++
                    if (char == 10) return result.toString().trimEnd('\r')
                    result.append(char.toChar())
                }
                throw IOException("HTTP header too large")
            }
            val status = parseHttpStatus(line()) ?: return fail(ProbeFailure.RESPONSE)
            if (status !in 200..299) return fail(ProbeFailure.HTTP_STATUS, status)
            var contentType: String? = null
            while (true) {
                val header = line()
                if (header.isEmpty()) break
                if (header.startsWith("Content-Type:", ignoreCase = true)) {
                    contentType = header.substringAfter(':').trim().lowercase()
                }
            }
            if (resource.category == "images" && contentType?.startsWith("image/") != true) {
                return fail(ProbeFailure.RESPONSE, status)
            }
            timeout(tunnel)
            if (bytes >= ResearchExpert.MAX_HTTP_BYTES_PER_PROBE || replyStream.read() == -1) {
                return fail(ProbeFailure.RESPONSE, status)
            }
            bytes++
            return ResearchProbe(resource.url, resource.category, elapsed(), true, status, bytes = bytes, pathStage = pathStage, socksReplyCode = socksReply)
        } catch (_: SSLPeerUnverifiedException) {
            return fail(ProbeFailure.CERTIFICATE)
        } catch (_: SSLException) {
            return fail(ProbeFailure.TLS)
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
