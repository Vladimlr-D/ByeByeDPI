package io.github.romanvht.byedpi.lab

import android.net.Network
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

internal enum class DnsTransport { UDP, TCP, DOT }

@RequiresApi(Build.VERSION_CODES.M)
internal fun exchangeDns(
    network: Network,
    transport: DnsTransport,
    address: String,
    tlsHostname: String?,
    query: ByteArray,
): ByteArray {
    val endpoint = InetSocketAddress(InetAddress.getByName(address), if (transport == DnsTransport.DOT) 853 else 53)
    if (transport == DnsTransport.UDP) {
        DatagramSocket().use { socket ->
            network.bindSocket(socket)
            socket.soTimeout = DNS_TIMEOUT_MS
            socket.connect(endpoint)
            socket.send(DatagramPacket(query, query.size))
            val buffer = ByteArray(DnsWire.maxMessageSize + 1)
            val packet = DatagramPacket(buffer, buffer.size)
            socket.receive(packet)
            return buffer.copyOf(packet.length)
        }
    }
    network.socketFactory.createSocket().use { socket ->
        socket.connect(endpoint, DNS_TIMEOUT_MS)
        socket.soTimeout = DNS_TIMEOUT_MS
        if (transport == DnsTransport.TCP) return exchangeDnsStream(socket, query)
        val hostname = checkNotNull(tlsHostname)
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        (factory.createSocket(socket, hostname, 853, true) as SSLSocket).use { tls ->
            tls.soTimeout = DNS_TIMEOUT_MS
            tls.startHandshake()
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(hostname, tls.session)) {
                throw SSLPeerUnverifiedException("Resolver certificate does not match hostname")
            }
            return exchangeDnsStream(tls, query)
        }
    }
}

private fun exchangeDnsStream(socket: Socket, query: ByteArray): ByteArray {
    val writer = DataOutputStream(socket.getOutputStream())
    writer.writeShort(query.size)
    writer.write(query)
    writer.flush()
    val reader = DataInputStream(socket.getInputStream())
    val size = reader.readUnsignedShort()
    if (size !in 12..DnsWire.maxMessageSize) throw IOException("Invalid DNS message size")
    return ByteArray(size).also(reader::readFully)
}

private const val DNS_TIMEOUT_MS = 3000
