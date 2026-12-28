package io.github.romanvht.byedpi.benchmark

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.annotation.Keep
import java.io.DataInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.UUID

private const val PROFILE = "local-readonly-text"
private const val REVISION = 1
internal enum class TextControl { MATCH, DIFFERENT }
internal enum class TextReadbackStatus { MATCHED_PIXELS, DIFFERENT_PIXELS, MISSING, INVALID, REPLAY }

@Keep
internal data class TextFixtureRoute(val clientPort: Int, val serverPort: Int)
@Keep
internal data class TextFixtureEvidence(val binding: String, val route: TextFixtureRoute, val payloadHash: String)
internal data class TextFixtureFrame(val input: TextFixtureEvidence, val pixels: String)

internal data class BenchmarkAttemptIdentity(val runId: String, val attemptId: String, val scenarioHash: String, val stepId: String)

internal enum class LocalReadbackAdmission { ACCEPTED, MISSING, INVALID, REPLAY }

/** Identical v1 identity binding for the live local receipt and its retrospective projection. */
internal fun localReadbackBinding(identity: BenchmarkAttemptIdentity, profile: String, revision: Int,
                                  sessionId: String, control: String): String =
    listOf(profile, revision.toString(), identity.scenarioHash, identity.stepId, identity.runId,
        identity.attemptId, sessionId, control).joinToString("/").toByteArray().benchmarkHash()

internal class LocalReadbackSession(identity: BenchmarkAttemptIdentity, profile: String, revision: Int, control: String) {
    val sessionId = UUID.randomUUID().toString()
    val binding = localReadbackBinding(identity, profile, revision, sessionId, control)
    private var consumed = false

    @Synchronized
    fun admit(witness: TextFixtureEvidence?, observed: TextFixtureEvidence?): LocalReadbackAdmission {
        if (consumed) return LocalReadbackAdmission.REPLAY
        consumed = true
        if (witness == null || observed == null) return LocalReadbackAdmission.MISSING
        if (witness.binding != binding || witness != observed) return LocalReadbackAdmission.INVALID
        return LocalReadbackAdmission.ACCEPTED
    }
}

/** Preserves the BT19 archive shape and verdicts. */
internal class TextReadbackSession(identity: BenchmarkAttemptIdentity, control: TextControl) {
    private val session = LocalReadbackSession(identity, PROFILE, REVISION, control.name)
    val sessionId get() = session.sessionId
    val binding get() = session.binding

    fun finish(witness: TextFixtureEvidence?, frame: TextFixtureFrame?, reference: String, negative: String, blank: String): TextReadbackStatus {
        return when (session.admit(witness, frame?.input)) {
            LocalReadbackAdmission.REPLAY -> TextReadbackStatus.REPLAY
            LocalReadbackAdmission.MISSING -> TextReadbackStatus.MISSING
            LocalReadbackAdmission.INVALID -> TextReadbackStatus.INVALID
            LocalReadbackAdmission.ACCEPTED -> {
                if (setOf(reference, negative, blank).size != 3) TextReadbackStatus.INVALID else when (frame?.pixels) {
                    reference -> TextReadbackStatus.MATCHED_PIXELS
                    negative -> TextReadbackStatus.DIFFERENT_PIXELS
                    else -> TextReadbackStatus.INVALID
                }
            }
        }
    }
}

/** Fixed-size, software Android render surface. Read pixels back from the drawn frame. */
private fun renderText(text: String): String {
    val width = 640
    val height = 40
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    try {
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            typeface = Typeface.MONOSPACE
            textSize = 18f
        }
        canvas.drawText(text, 4f, 26f, paint)
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val bytes = ByteBuffer.allocate(pixels.size * 4)
        bytes.asIntBuffer().put(pixels)
        return bytes.array().benchmarkHash()
    } finally {
        bitmap.recycle()
    }
}

/** Fixed, local-only exchange shared by both controls. No caller-supplied destination. */
internal fun <R> exchangeLocalReadback(binding: String, produce: () -> ByteArray,
    observe: (TextFixtureEvidence, TextFixtureEvidence, ByteArray) -> R): R {
    val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
    return ServerSocket(0, 1, loopback).use { listener ->
        listener.soTimeout = 2000
        Socket(Proxy.NO_PROXY).use { reader ->
            reader.connect(InetSocketAddress(loopback, listener.localPort), 2000)
            reader.soTimeout = 2000
            listener.accept().use { server ->
                server.soTimeout = 2000
                check(server.inetAddress == loopback && reader.inetAddress == loopback && server.port == reader.localPort)
                val request = binding.toByteArray(Charsets.US_ASCII)
                reader.getOutputStream().write(request)
                val received = ByteArray(request.size)
                DataInputStream(server.getInputStream()).readFully(received)
                check(received.contentEquals(request))
                val payload = produce()
                check(payload.size in 1..8192)
                val witness = TextFixtureEvidence(received.toString(Charsets.US_ASCII),
                    TextFixtureRoute(server.port, server.localPort), payload.benchmarkHash())
                server.getOutputStream().write(payload)
                server.shutdownOutput()
                val response = ByteArray(payload.size)
                val input = DataInputStream(reader.getInputStream())
                input.readFully(response)
                check(input.read() == -1)
                val observed = TextFixtureEvidence(binding,
                    TextFixtureRoute(reader.localPort, reader.port), response.benchmarkHash())
                observe(witness, observed, response)
            }
        }
    }
}

internal fun verifyTextReadback(identity: BenchmarkAttemptIdentity, control: TextControl): Observation {
    val session = TextReadbackSession(identity, control)
    val challenge = UUID.randomUUID().toString()
    val referenceText = "READ · $challenge"
    val servedText = if (control == TextControl.MATCH) referenceText else "MISS · $challenge"
    return exchangeLocalReadback(session.binding, { servedText.toByteArray(Charsets.UTF_8) }) { witness, observed, response ->
        val decoded = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(response)).toString()
        val frame = TextFixtureFrame(observed, renderText(decoded))
        val reference = renderText(referenceText)
        val negative = renderText("MISS · $challenge")
        // A renderer which only draws the fixed READ/MISS prefix must fail the fixture.
        val changed = (if (challenge.first() == '0') "1" else "0") + challenge.drop(1)
        val challengeVisible = reference != renderText("READ · $changed") && negative != renderText("MISS · $changed")
        val actual = if (!challengeVisible) TextReadbackStatus.INVALID else session.finish(witness, frame, reference, negative, renderText(""))
        val expected = if (control == TextControl.MATCH) TextReadbackStatus.MATCHED_PIXELS
            else TextReadbackStatus.DIFFERENT_PIXELS
        Observation("functional.text-readback.v1", benchmarkJson.toJsonTree(expected.name), benchmarkJson.toJsonTree(actual.name),
            benchmarkJson.toJsonTree(mapOf("profile" to PROFILE, "revision" to REVISION, "control" to control.name,
                "runId" to identity.runId, "attemptId" to identity.attemptId,
                "scenarioHash" to identity.scenarioHash, "stepId" to identity.stepId, "sessionId" to session.sessionId,
                "challenge" to challenge, "challengeVisible" to challengeVisible,
                "serverWitness" to witness, "readerEvidence" to frame.input,
                "referencePixels" to reference, "negativePixels" to negative, "observedPixels" to frame.pixels)),
            mapOf("scope" to "LOCAL_OFFSCREEN_FIXTURE", "qualifiedApplicationSession" to false))
    }
}
