package io.github.romanvht.byedpi.benchmark

import java.io.DataInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class ReaderProfile(val name: String, val delayMs: Long,
    val unavailable: Set<Int> = emptySet(), val corrupted: Set<Int> = emptySet())

internal val readerProfiles = listOf(
    ReaderProfile("A", 0), ReaderProfile("B", 300), ReaderProfile("C", 500),
    ReaderProfile("D", 800), ReaderProfile("E", 1050),
    ReaderProfile("F", 0, corrupted = setOf(2)),
    ReaderProfile("G", 0, setOf(2), setOf(4)),
    ReaderProfile("H", 0, setOf(2), setOf(2)),
    ReaderProfile("I", 400, corrupted = setOf(1, 3, 5)),
    ReaderProfile("J", 0, (1..5).toSet(), (1..5).toSet())
)

internal data class ReaderSession(val index: Int, val nonce: String, val opened: Boolean,
    val read: Boolean, val elapsedMs: Long)
internal data class ReaderResult(val profile: String, val sessions: List<ReaderSession>) {
    val complete = sessions.map { it.index }.sorted() == (1..5).toList() &&
        sessions.distinctBy { it.nonce }.size == 5 && sessions.all { it.elapsedMs >= 0 && it.nonce.isNotBlank() }
    private val passes = sessions.map { listOf(it.opened, it.read).count { passed -> passed } }
    val functions = passes.sum() * 10
    val stability = (passes.minOrNull() ?: 0) * 50
    val speed = sessions.sumOf { if (it.opened) 1000L - it.elapsedMs.coerceIn(200L, 1000L) else 0L } / 40.0
    val score = if (complete) (60 * functions + 25 * stability + 15 * speed) / 100 else null
    // Comparison only: derive both scores from the same five sessions, never remeasure.
    val bottomTwoStability: Int? = if (complete) passes.sorted().take(2).sum() * 25 else null
    val comparisonScore: Double? = bottomTwoStability?.let { (60 * functions + 25 * it + 15 * speed) / 100 }
    val fullFailureSessions = sessions.filter { !it.opened && !it.read }.map { it.index }.sorted()
    val failures = sessions.flatMap { row ->
        listOfNotNull("открытие №${row.index}".takeUnless { row.opened },
            "чтение №${row.index}".takeUnless { row.read })
    }
}

private fun expectedText(nonce: String) = "Локальное чтение · $nonce".toByteArray()

/** Two independent operations over a fresh, private IPv4 loopback connection.
 * A negative control sends a complete but incorrect response. IO faults leave the session unknown.
 */
private suspend fun measure(profile: ReaderProfile, index: Int): ReaderSession {
    val address = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
    val nonce = UUID.randomUUID().toString()
    return ServerSocket(0, 1, address).use { listener ->
        listener.soTimeout = 1500
        Socket(Proxy.NO_PROXY).use { client ->
            client.soTimeout = 1500
            client.connect(InetSocketAddress(address, listener.localPort), 1500)
            listener.accept().use { server ->
                server.soTimeout = 1500
                check(server.port == client.localPort && server.inetAddress == address)
                val request = nonce.toByteArray()
                val start = System.nanoTime()
                client.getOutputStream().write(request)
                val received = ByteArray(request.size)
                DataInputStream(server.getInputStream()).readFully(received)
                val token = received.toString(Charsets.UTF_8)
                check(token == nonce)
                delay(profile.delayMs)
                val output = server.getOutputStream()
                output.write((if (index in profile.unavailable) "NO" else "OK").toByteArray() + received)
                val input = DataInputStream(client.getInputStream())
                val header = ByteArray(request.size + 2)
                input.readFully(header)
                val elapsed = (System.nanoTime() - start + 999999) / 1000000
                val opened = header.contentEquals("OK$nonce".toByteArray())
                val payload = expectedText(token)
                if (index in profile.corrupted) payload[0] = 0
                output.write(payload)
                server.shutdownOutput()
                val expected = expectedText(nonce)
                val body = ByteArray(expected.size)
                input.readFully(body)
                val read = input.read() == -1 && expected.contentEquals(body)
                ReaderSession(index, nonce, opened, read, elapsed)
            }
        }
    }
}

internal suspend fun runReaderBench(progress: suspend (Int) -> Unit): List<ReaderResult> = withContext(Dispatchers.IO) {
    var completed = 0
    readerProfiles.map { profile ->
        val sessions = mutableListOf<ReaderSession>()
        for (index in 1..5) {
            currentCoroutineContext().ensureActive()
            try {
                sessions.add(measure(profile, index))
            } catch (_: java.io.IOException) {
                // Keep the missing slot in the denominator.
            } catch (_: SecurityException) {
                // Local sockets unavailable.
            }
            progress(++completed)
        }
        ReaderResult(profile.name, sessions.toList())
    }.sortedByDescending { it.score }
}
