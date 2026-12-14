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

/** One joint evaluation per live fixture session. No API accepts imported benchmark records. */
internal class TextReadbackSession(identity: BenchmarkAttemptIdentity, control: TextControl) {
    val sessionId = UUID.randomUUID().toString()
    val binding = listOf(PROFILE, REVISION.toString(), identity.scenarioHash, identity.stepId, identity.runId,
        identity.attemptId, sessionId, control.name).joinToString("/").toByteArray().benchmarkHash()
    private var consumed = false

    fun finish(witness: TextFixtureEvidence?, frame: TextFixtureFrame?, reference: String, negative: String, blank: String): TextReadbackStatus {
        if (consumed) return TextReadbackStatus.REPLAY
        consumed = true
        if (witness == null || frame == null) return TextReadbackStatus.MISSING
        if (witness.binding != binding || frame.input != witness || setOf(reference, negative, blank).size != 3)
            return TextReadbackStatus.INVALID
        return when (frame.pixels) {
            reference -> TextReadbackStatus.MATCHED_PIXELS
            negative -> TextReadbackStatus.DIFFERENT_PIXELS
            else -> TextReadbackStatus.INVALID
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

/** Exclusively in-process loopback. Both socket endpoints observe their own kernel-assigned ports.
 * The server issues the challenge after reading the session binding. It never supplies a verdict. */
internal fun verifyTextReadback(identity: BenchmarkAttemptIdentity, control: TextControl): Observation {
    val session = TextReadbackSession(identity, control)
    val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
    return ServerSocket(0, 1, loopback).use { listener ->
        listener.soTimeout = 2000
        Socket(Proxy.NO_PROXY).use { reader ->
            reader.connect(InetSocketAddress(loopback, listener.localPort), 2000)
            reader.soTimeout = 2000
            listener.accept().use { server ->
                server.soTimeout = 2000
                check(server.inetAddress == loopback && reader.inetAddress == loopback && server.port == reader.localPort)
                val request = session.binding.toByteArray(Charsets.US_ASCII)
                reader.getOutputStream().write(request)
                val received = ByteArray(request.size)
                DataInputStream(server.getInputStream()).readFully(received)
                check(received.contentEquals(request))
                val challenge = UUID.randomUUID().toString()
                val referenceText = "READ · $challenge"
                val servedText = if (control == TextControl.MATCH) referenceText else "MISS · $challenge"
                val payload = servedText.toByteArray(Charsets.UTF_8)
                val witness = TextFixtureEvidence(received.toString(Charsets.US_ASCII),
                    TextFixtureRoute(server.port, server.localPort), payload.benchmarkHash())
                server.getOutputStream().write(payload)
                server.shutdownOutput()
                val response = ByteArray(payload.size)
                val input = DataInputStream(reader.getInputStream())
                input.readFully(response)
                check(input.read() == -1)
                val decoded = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(response)).toString()
                val frame = TextFixtureFrame(TextFixtureEvidence(session.binding,
                    TextFixtureRoute(reader.localPort, reader.port), response.benchmarkHash()), renderText(decoded))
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
    }
}
