package io.github.romanvht.byedpi.ui

import com.google.gson.Gson
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.StringReader
import java.util.Locale

internal data class NamedAppearance(val name: String, val profile: AppearanceProfile) {
    fun isValid(): Boolean = name.isNotBlank() && name == name.trim() && name.length <= 48 &&
        name.none { it.isISOControl() || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' } &&
        profile.isValid()
    val key: String get() = name.lowercase(Locale.ROOT)
}

/** A bounded, presentation-only format. Strict streaming parsing rejects
 * duplicate fields, non-string data, unknown keys and trailing content. */
internal object AppearanceTransfer {
    const val MAX_BYTES = 16 * 1024
    const val MAX_PROFILES = 12
    private const val FORMAT = "netevolve-appearance"
    private const val REVISION = "1"

    fun encode(value: NamedAppearance): String {
        require(value.isValid())
        return Gson().toJson(mapOf("format" to FORMAT, "revision" to REVISION,
            "name" to value.name, "profile" to AppearanceProfileCodec.encode(value.profile)))
    }

    private fun JsonReader.stringOnly(): String {
        require(peek() == JsonToken.STRING)
        return nextString()
    }

    fun decode(raw: String): NamedAppearance? {
        if (raw.toByteArray(Charsets.UTF_8).size > MAX_BYTES) return null
        return runCatching {
            JsonReader(StringReader(raw)).use { reader ->
                reader.isLenient = false
                val seen = mutableSetOf<String>()
                var format: String? = null
                var revision: String? = null
                var name: String? = null
                var profile: AppearanceProfile? = null
                reader.beginObject()
                while (reader.hasNext()) {
                    val key = reader.nextName()
                    require(seen.add(key))
                    when (key) {
                        "format" -> format = reader.stringOnly()
                        "revision" -> revision = reader.stringOnly()
                        "name" -> name = reader.stringOnly()
                        "profile" -> {
                            val fields = linkedMapOf<String, String>()
                            reader.beginObject()
                            while (reader.hasNext()) {
                                require(fields.size < 32)
                                val field = reader.nextName()
                                require(field.length <= 64 && field !in fields)
                                fields[field] = reader.stringOnly()
                            }
                            reader.endObject()
                            profile = AppearanceProfileCodec.decode(fields)
                        }
                        else -> error("Unknown field")
                    }
                }
                reader.endObject()
                require(reader.peek() == JsonToken.END_DOCUMENT && format == FORMAT && revision == REVISION)
                NamedAppearance(requireNotNull(name), requireNotNull(profile)).takeIf { it.isValid() }
            }
        }.getOrNull()
    }

    fun encodeLibrary(values: List<NamedAppearance>): String {
        require(values.size <= MAX_PROFILES && values.all { it.isValid() } &&
            values.map { it.key }.distinct().size == values.size)
        return Gson().toJson(values.map(::encode))
    }

    fun decodeLibrary(raw: String?): List<NamedAppearance>? {
        if (raw == null) return emptyList()
        if (raw.toByteArray(Charsets.UTF_8).size > MAX_BYTES * MAX_PROFILES * 2) return null
        return runCatching {
            JsonReader(StringReader(raw)).use { reader ->
                reader.isLenient = false
                val result = mutableListOf<NamedAppearance>()
                reader.beginArray()
                while (reader.hasNext()) {
                    require(result.size < MAX_PROFILES)
                    val value = requireNotNull(decode(reader.stringOnly()))
                    require(result.none { it.key == value.key })
                    result.add(value)
                }
                reader.endArray()
                require(reader.peek() == JsonToken.END_DOCUMENT)
                result.toList()
            }
        }.getOrNull()
    }
}
