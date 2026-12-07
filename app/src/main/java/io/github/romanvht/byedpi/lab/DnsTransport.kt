package io.github.romanvht.byedpi.lab

import android.net.DnsResolver
import android.net.Network
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.security.cert.CertificateException
import java.security.SecureRandom
import java.util.concurrent.Executor
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume

internal enum class DnsTransport(val label: String) {
    SYSTEM("Android"), UDP("UDP"), TCP("TCP"), DOT("DoT"), DOH("DoH"), DOQ("DoQ")
}

@RequiresApi(Build.VERSION_CODES.Q)
internal suspend fun dnsProbe(network: Network, task: DnsProbeTask, timeoutMs: Int): DnsObservation {
    val started = SystemClock.elapsedRealtime()
    fun observation(outcome: DnsOutcome, rcode: Int? = null, detail: String? = null): DnsObservation = DnsObservation(
        task.endpoint.id, task.domain, task.type, task.attempt, task.warmup, outcome,
        SystemClock.elapsedRealtime() - started, rcode, detail,
    )
    fun answer(rcode: Int, address: Boolean): DnsObservation = observation(
        when {
            rcode == 3 -> DnsOutcome.NXDOMAIN
            rcode != 0 -> DnsOutcome.RCODE
            address -> DnsOutcome.ADDRESS
            else -> DnsOutcome.NODATA
        },
        rcode,
    )
    return withTimeoutOrNull(timeoutMs.toLong()) {
        suspendCancellableCoroutine { continuation ->
            if (task.endpoint.transport == DnsTransport.SYSTEM) {
                val cancel = CancellationSignal()
                continuation.invokeOnCancellation { cancel.cancel() }
                try {
                    DnsResolver.getInstance().query(
                        network, task.domain, task.type.code,
                        DnsResolver.FLAG_NO_CACHE_LOOKUP or DnsResolver.FLAG_NO_CACHE_STORE,
                        Executor { it.run() }, cancel,
                        object : DnsResolver.Callback<List<InetAddress>> {
                            override fun onAnswer(addresses: List<InetAddress>, rcode: Int) {
                                continuation.resume(answer(rcode, addresses.isNotEmpty()))
                            }
                            override fun onError(error: DnsResolver.DnsException) {
                                continuation.resume(observation(DnsOutcome.TRANSPORT, detail = "Android resolver ${error.code}"))
                            }
                        },
                    )
                } catch (error: RuntimeException) {
                    if (continuation.isActive) continuation.resume(observation(DnsOutcome.TRANSPORT, detail = error.javaClass.simpleName))
                }
            } else {
                val lifetime = DnsQueryLifetime()
                continuation.invokeOnCancellation { lifetime.cancel() }
                Dispatchers.IO.dispatch(continuation.context, Runnable {
                    if (!continuation.isActive) return@Runnable
                    val result = try {
                        val query = DnsWire.question(task.domain, task.type.code, transactions.nextInt(65_536))
                        val response = exchangeDns(network, task.endpoint, query, timeoutMs, lifetime)
                        val (rcode, address) = DnsWire.answer(response, query, task.type.code)
                        answer(rcode, address)
                    } catch (_: SocketTimeoutException) {
                        observation(DnsOutcome.TIMEOUT)
                    } catch (error: IOException) {
                        val certificate = generateSequence<Throwable>(error) { it.cause }.take(8).any {
                            it is SSLPeerUnverifiedException || it is CertificateException
                        }
                        observation(if (certificate) DnsOutcome.CERTIFICATE else DnsOutcome.TRANSPORT,
                            detail = error.javaClass.simpleName)
                    } catch (error: IllegalArgumentException) {
                        observation(DnsOutcome.MALFORMED, detail = error.javaClass.simpleName)
                    } catch (error: IndexOutOfBoundsException) {
                        observation(DnsOutcome.MALFORMED, detail = error.javaClass.simpleName)
                    } catch (error: SecurityException) {
                        observation(DnsOutcome.TRANSPORT, detail = error.javaClass.simpleName)
                    }
                    if (continuation.isActive) continuation.resume(result)
                })
            }
        }
    } ?: observation(DnsOutcome.TIMEOUT)
}

@RequiresApi(Build.VERSION_CODES.M)
private fun exchangeDns(
    network: Network,
    endpoint: DnsEndpoint,
    query: ByteArray,
    timeoutMs: Int,
    lifetime: DnsQueryLifetime,
): ByteArray {
    if (endpoint.transport == DnsTransport.DOH) {
        return exchangeDoh(network, endpoint.endpoint, query, timeoutMs, lifetime)
    }
    val address = InetSocketAddress(InetAddress.getByName(endpoint.endpoint),
        if (endpoint.transport == DnsTransport.DOT) 853 else 53)
    if (endpoint.transport == DnsTransport.UDP) {
        DatagramSocket().use { socket ->
            lifetime.track(socket::close)
            network.bindSocket(socket)
            socket.soTimeout = timeoutMs
            socket.connect(address)
            socket.send(DatagramPacket(query, query.size))
            val storage = ByteArray(DnsWire.maxMessageSize + 1)
            val packet = DatagramPacket(storage, storage.size)
            socket.receive(packet)
            return storage.copyOf(packet.length)
        }
    }
    network.socketFactory.createSocket().use { socket ->
        lifetime.track(socket::close)
        socket.connect(address, timeoutMs)
        socket.soTimeout = timeoutMs
        if (endpoint.transport == DnsTransport.TCP) return exchangeDnsStream(socket, query)
        require(endpoint.transport == DnsTransport.DOT)
        val hostname = checkNotNull(endpoint.tlsHostname)
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        (factory.createSocket(socket, hostname, 853, true) as SSLSocket).use { tls ->
            tls.soTimeout = timeoutMs
            tls.startHandshake()
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(hostname, tls.session)) {
                throw SSLPeerUnverifiedException("Resolver certificate does not match hostname")
            }
            return exchangeDnsStream(tls, query)
        }
    }
}

private fun exchangeDoh(
    network: Network, url: String, query: ByteArray, timeoutMs: Int, lifetime: DnsQueryLifetime,
): ByteArray {
    val connection = network.openConnection(URL(url), Proxy.NO_PROXY) as HttpsURLConnection
    try {
        lifetime.track(connection::disconnect)
        connection.connectTimeout = timeoutMs
        connection.readTimeout = timeoutMs
        connection.instanceFollowRedirects = false
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.useCaches = false
        connection.setRequestProperty("Content-Type", "application/dns-message")
        connection.setRequestProperty("Accept", "application/dns-message")
        connection.setFixedLengthStreamingMode(query.size)
        connection.outputStream.use { it.write(query) }
        val httpCode = connection.responseCode
        if (httpCode != 200) throw IOException("DoH HTTP $httpCode")
        require(connection.contentType?.substringBefore(';')?.trim()?.equals("application/dns-message", true) == true)
        return connection.inputStream.use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(512)
            while (output.size() <= DnsWire.maxMessageSize) {
                val count = stream.read(buffer)
                if (count < 0) break
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
    } finally {
        connection.disconnect()
    }
}

internal fun exchangeDnsStream(socket: Socket, query: ByteArray): ByteArray {
    val writer = DataOutputStream(socket.getOutputStream())
    writer.writeShort(query.size)
    writer.write(query)
    writer.flush()
    val reader = DataInputStream(socket.getInputStream())
    val size = reader.readUnsignedShort()
    if (size !in 12..DnsWire.maxMessageSize) throw IOException("Invalid DNS message size")
    return ByteArray(size).also(reader::readFully)
}

private val transactions = SecureRandom()

/** Cancels blocked socket I/O off the calling thread, including when cancellation races with socket creation. */
private class DnsQueryLifetime {
    private var stopped = false
    private var close: (() -> Unit)? = null

    @Synchronized
    fun track(close: () -> Unit) {
        if (stopped) {
            runCatching(close)
            throw InterruptedIOException()
        }
        this.close = close
    }

    fun cancel() {
        val action = synchronized(this) {
            stopped = true
            close.also { close = null }
        }
        if (action != null) {
            Dispatchers.IO.dispatch(EmptyCoroutineContext, Runnable { runCatching(action) })
        }
    }
}
