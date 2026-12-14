package io.github.romanvht.byedpi.benchmark

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.UUID

private const val IMAGE_PROFILE = "local-readonly-image"
private const val IMAGE_REVISION = 1
private const val SIDE = 8

internal enum class ImageControl { MATCH, DIFFERENT, TRUNCATED }
private enum class ImageOutcome { MATCHED_PIXELS, DIFFERENT_PIXELS, DECODE_FAILED, INVALID }

private fun pixelHash(pixels: IntArray): String = ByteBuffer.allocate(pixels.size * Int.SIZE_BYTES)
    .apply { asIntBuffer().put(pixels) }.array().benchmarkHash()

private fun encodePng(colors: IntArray): ByteArray {
    val bitmap = Bitmap.createBitmap(colors, SIDE, SIDE, Bitmap.Config.ARGB_8888)
    return try {
        ByteArrayOutputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            it.toByteArray()
        }
    } finally { bitmap.recycle() }
}

/** Only accepts bytes generated inside this fixed local fixture. No imported PNG input. */
private fun decodePixels(bytes: ByteArray): IntArray? {
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    return try {
        if (bitmap.width != SIDE || bitmap.height != SIDE) return IntArray(0)
        IntArray(SIDE * SIDE).also { bitmap.getPixels(it, 0, SIDE, 0, 0, SIDE, SIDE) }
    } finally { bitmap.recycle() }
}

internal fun verifyImageReadback(identity: BenchmarkAttemptIdentity, control: ImageControl): Observation {
    val session = LocalReadbackSession(identity, IMAGE_PROFILE, IMAGE_REVISION, control.name)
    val challenge = UUID.randomUUID()
    val seed = (challenge.mostSignificantBits xor challenge.leastSignificantBits).toInt()
    val reference = IntArray(SIDE * SIDE) { i -> 0xff000000.toInt() or ((seed + i * 0x9e3779) and 0xffffff) }
    val different = reference.clone().also { it[it.lastIndex] = it.last() xor 0xffffff }
    val wanted = when (control) {
        ImageControl.MATCH -> ImageOutcome.MATCHED_PIXELS
        ImageControl.DIFFERENT -> ImageOutcome.DIFFERENT_PIXELS
        ImageControl.TRUNCATED -> ImageOutcome.DECODE_FAILED
    }
    return exchangeLocalReadback(session.binding, {
        when (control) {
            ImageControl.MATCH -> encodePng(reference)
            ImageControl.DIFFERENT -> encodePng(different)
            ImageControl.TRUNCATED -> encodePng(reference).copyOf(8) // PNG signature, no image.
        }
    }) { witness, observed, bytes ->
        val admitted = session.admit(witness, observed)
        val decoded = if (admitted == LocalReadbackAdmission.ACCEPTED) decodePixels(bytes) else null
        val actual = when {
            admitted != LocalReadbackAdmission.ACCEPTED -> ImageOutcome.INVALID
            decoded == null -> ImageOutcome.DECODE_FAILED
            decoded.contentEquals(reference) -> ImageOutcome.MATCHED_PIXELS
            decoded.contentEquals(different) -> ImageOutcome.DIFFERENT_PIXELS
            else -> ImageOutcome.INVALID
        }
        Observation("functional.image-readback.v1", benchmarkJson.toJsonTree(wanted.name),
            benchmarkJson.toJsonTree(actual.name), benchmarkJson.toJsonTree(mapOf(
                "profile" to IMAGE_PROFILE, "revision" to IMAGE_REVISION, "control" to control.name,
                "runId" to identity.runId, "attemptId" to identity.attemptId,
                "scenarioHash" to identity.scenarioHash, "stepId" to identity.stepId, "sessionId" to session.sessionId,
                "serverWitness" to witness, "readerEvidence" to observed, "challenge" to challenge.toString(),
                "referencePixels" to pixelHash(reference), "negativePixels" to pixelHash(different),
                "observedPixels" to decoded?.let(::pixelHash), "payloadBytes" to bytes.size)),
            mapOf("scope" to "LOCAL_IMAGE_DECODE_FIXTURE", "qualifiedApplicationSession" to false))
    }
}
