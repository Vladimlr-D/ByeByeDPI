package io.github.romanvht.byedpi.benchmark

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.security.SecureRandom

internal enum class TransferBodySize(val bytes: Int) { KIB16(16 * 1024), KIB24(24 * 1024) }
internal enum class TransferIntegrityOutcome { COMPLETE, TRUNCATED, CORRUPTED, UNKNOWN }
internal enum class TransferIntegrityControl(val expected: TransferIntegrityOutcome) {
    COMPLETE(TransferIntegrityOutcome.COMPLETE),
    TRUNCATED(TransferIntegrityOutcome.TRUNCATED),
    CORRUPTED(TransferIntegrityOutcome.CORRUPTED)
}

/** A clean EOF is evidence of a short body; no completed observation is UNKNOWN. */
internal fun classifyTransferIntegrity(reference: ByteArray, received: ByteArray?): TransferIntegrityOutcome = when {
    received == null -> TransferIntegrityOutcome.UNKNOWN
    received.size < reference.size -> TransferIntegrityOutcome.TRUNCATED
    received.contentEquals(reference) -> TransferIntegrityOutcome.COMPLETE
    else -> TransferIntegrityOutcome.CORRUPTED
}

/** Fixed app-owned local socket pair. No imported destination, data or network configuration. */
internal suspend fun localTransfer(body: ByteArray, expectedBytes: Int, beforeSend: suspend () -> Unit = {}): ByteArray? {
    require(TransferBodySize.entries.any { it.bytes == expectedBytes } && body.size <= expectedBytes + 1)
    val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
    return try {
        withTimeoutOrNull(3000) {
            ServerSocketChannel.open().use { listener ->
                listener.socket().bind(InetSocketAddress(loopback, 0), 1)
                coroutineScope {
                    val writer = async {
                        beforeSend()
                        runInterruptible(Dispatchers.IO) {
                            listener.accept().use { server ->
                                check(server.socket().inetAddress == loopback)
                                val data = ByteBuffer.wrap(body)
                                while (data.hasRemaining()) server.write(data)
                                server.socket().shutdownOutput()
                            }
                        }
                    }
                    val observed = runInterruptible(Dispatchers.IO) {
                        SocketChannel.open().use { reader ->
                            reader.connect(InetSocketAddress(loopback, listener.socket().localPort))
                            check(reader.socket().inetAddress == loopback)
                            // Accept at most one extra byte so oversized bodies cannot look complete.
                            val data = ByteBuffer.allocate(expectedBytes + 1)
                            while (data.hasRemaining() && reader.read(data) != -1) Unit
                            data.array().copyOf(data.position())
                        }
                    }
                    writer.await()
                    observed
                }
            }
        }
    } catch (_: IOException) {
        currentCoroutineContext().ensureActive()
        null
    }
}

internal suspend fun verifyTransferIntegrity(identity: BenchmarkAttemptIdentity, size: TransferBodySize,
    control: TransferIntegrityControl): Observation {
    currentCoroutineContext().ensureActive()
    val reference = ByteArray(size.bytes).also { SecureRandom().nextBytes(it) }
    val served = when (control) {
        TransferIntegrityControl.COMPLETE -> reference
        TransferIntegrityControl.TRUNCATED -> reference.copyOf(reference.size - 1)
        TransferIntegrityControl.CORRUPTED -> reference.clone().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
    }
    val received = localTransfer(served, reference.size)
    currentCoroutineContext().ensureActive()
    val actual = classifyTransferIntegrity(reference, received)
    if (actual == TransferIntegrityOutcome.UNKNOWN) throw BenchmarkBlocked("LOCAL_TRANSFER_UNOBSERVED")
    val bytes = checkNotNull(received)
    return Observation("functional.transfer-integrity.v1", benchmarkJson.toJsonTree(control.expected.name),
        benchmarkJson.toJsonTree(actual.name), benchmarkJson.toJsonTree(mapOf(
            "runId" to identity.runId, "attemptId" to identity.attemptId, "scenarioHash" to identity.scenarioHash,
            "stepId" to identity.stepId, "control" to control.name, "expectedBytes" to reference.size,
            "receivedBytes" to bytes.size, "expectedSha256" to reference.benchmarkHash(),
            "receivedSha256" to bytes.benchmarkHash(), "outcome" to actual.name)),
        mapOf("scope" to "LOCAL_TRANSFER_FIXTURE", "qualifiedApplicationSession" to false,
            "physicalNetwork" to false, "workingMemoryWritten" to false, "productionControlChanged" to false))
}
