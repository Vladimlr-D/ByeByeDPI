package io.github.romanvht.byedpi.benchmark

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import io.github.romanvht.byedpi.lab.ResearchDirectHttpSample
import io.github.romanvht.byedpi.lab.ResourceContentContract
import io.github.romanvht.byedpi.lab.ResourceContentLevel
import java.io.StringReader
import java.nio.ByteBuffer

/** RYD public documented example, not a production-search target.
 * Source: https://www.returnyoutubedislike.com/docs/fetching
 * Only an enum-like verdict is retained; no counters or body are exported. */
internal const val CATALOG_RYD_VIDEO_ID = "kxOuG8jMIgI"

internal fun catalogVotesContent(sample: ResearchDirectHttpSample?): String {
    if (sample == null || !sample.complete || sample.body.size !in 1..2048) return "BODY_UNVERIFIED"
    if (sample.status != 200) return "STATUS_UNVERIFIED"
    if (sample.contentType?.substringBefore(';')?.trim() != "application/json") return "CONTENT_TYPE_MISMATCH"
    val required = setOf("id", "likes", "dislikes", "viewCount", "deleted")
    return try {
        val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(sample.body)).toString()
        JsonReader(StringReader(text)).use { reader ->
            reader.strictness = Strictness.STRICT
            if (reader.peek() != JsonToken.BEGIN_OBJECT) return "INVALID_JSON"
            reader.beginObject()
            val seen = mutableSetOf<String>()
            var idMatches = false
            var fieldsValid = true
            while (reader.hasNext()) {
                val name = reader.nextName()
                if (!seen.add(name)) return "INVALID_JSON"
                when (name) {
                    "id" -> {
                        if (reader.peek() != JsonToken.STRING) return "INVALID_FIELDS"
                        idMatches = reader.nextString() == CATALOG_RYD_VIDEO_ID
                    }
                    "likes", "dislikes", "viewCount" -> {
                        if (reader.peek() != JsonToken.NUMBER) return "INVALID_FIELDS"
                        val number = reader.nextString()
                        fieldsValid = fieldsValid && number.matches(Regex("0|[1-9][0-9]{0,18}")) && number.toLongOrNull() != null
                    }
                    "deleted" -> {
                        if (reader.peek() != JsonToken.BOOLEAN) return "INVALID_FIELDS"
                        if (reader.nextBoolean()) fieldsValid = false
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            if (reader.peek() != JsonToken.END_DOCUMENT) return "INVALID_JSON"
            when {
                !seen.containsAll(required) || !fieldsValid -> "INVALID_FIELDS"
                !idMatches -> "VIDEO_ID_MISMATCH"
                else -> "RYD_RESPONSE_SCHEMA_VERIFIED"
            }
        }
    } catch (_: Exception) {
        "INVALID_JSON"
    }
}

internal fun catalogThumbnailContent(sample: ResearchDirectHttpSample?): String {
    val body = sample?.body ?: return "BODY_UNVERIFIED"
    // The sample is deliberately only a prefix, never proof of a decodable full image.
    fun prefix(vararg bytes: Int) = body.size >= bytes.size &&
        bytes.indices.all { (body[it].toInt() and 255) == bytes[it] }
    val media = sample.contentType?.substringBefore(';')?.trim()
    return if (media == "image/jpeg" && prefix(0xff, 0xd8, 0xff)) "JPEG_PREFIX_VERIFIED"
        else "IMAGE_PREFIX_UNVERIFIED"
}

/** Exact binding to a trusted service profile and an unchanged target.
 * The generic JPEG validator is reusable; this particular binding is YouTube-only. */
internal fun catalogResourceContentContract(target: CatalogAuditTarget): ResourceContentContract? {
    if (target.profile != CatalogServiceProfile.YOUTUBE_MORPHE || target.kind != "PUBLIC_PATH_SAMPLE") return null
    return when {
        target.id == "candidate-votes" && target.category == "morphe-extra" &&
            target.url == "https://returnyoutubedislikeapi.com/votes?videoId=$CATALOG_RYD_VIDEO_ID" ->
            ResourceContentContract("youtube-morphe.ryd.v1", ResourceContentLevel.SCHEMA,
                "RYD_RESPONSE_SCHEMA_VERIFIED", ::catalogVotesContent)
        target.id == "candidate-thumbnail" && target.category == "images" &&
            target.url == "https://i.ytimg.com/vi/M7lc1UVf-VE/hqdefault.jpg" ->
            ResourceContentContract("youtube.thumbnail.jpeg-prefix.v1", ResourceContentLevel.PREFIX,
                "JPEG_PREFIX_VERIFIED", ::catalogThumbnailContent)
        else -> null
    }
}
