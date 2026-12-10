package io.github.romanvht.byedpi.lab

import androidx.annotation.Keep
import com.google.gson.Gson
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest

@Keep
internal data class StrategyKnowledge(
    val id: String,
    val source: String,
    val strategy: String,
    val core: String,
    val scoring: Int,
    val phase: String,
    val transport: String,
    val catalog: String,
    val repeats: Int,
    val resources: Int,
    val reachable: Int,
    val stable: Int,
    val successes: Int,
    val trials: Int,
    val p50Ms: Long?,
    val p95Ms: Long?,
    val capturedAt: Long,
) {
    fun isValid(): Boolean {
        return id.matches(DIGEST) && source.matches(SOURCE) && strategy.matches(DIGEST) &&
            core.matches(Regex("[a-f0-9]{7,40}")) && scoring in 1..100 &&
            phase in ResearchPhase.entries.map { it.name } &&
            transport in setOf("wifi", "cellular", "ethernet", "other") &&
            catalog in setOf("youtube", "telegram", "discord", "instagram", "speedtest", "cloudflare", "mixed") &&
            repeats in 1..20 && resources in 1..200 && reachable in 0..resources &&
            stable in 0..reachable && trials == repeats * resources &&
            successes in reachable..trials && successes >= stable * repeats &&
            successes <= stable * repeats + (reachable - stable) * (repeats - 1) && capturedAt >= 0L &&
            if (successes == 0) p50Ms == null && p95Ms == null
            else p50Ms != null && p95Ms != null && p50Ms >= 0 && p95Ms >= p50Ms && p95Ms <= 120_000L
    }

    private companion object {
        val DIGEST = Regex("[a-f0-9]{64}")
        val SOURCE = Regex("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")
    }
}

internal data class KnowledgePackage(val id: String, val observations: List<StrategyKnowledge>)

internal object KnowledgePackageCodec {
    const val SCHEMA = 1
    const val MAX_BYTES = 8 * 1024 * 1024
    const val MAX_RECORDS = 12_000
    private val gson = Gson().newBuilder().serializeNulls().create()
    private val fields = setOf("id", "source", "strategy", "core", "scoring", "phase", "transport", "catalog",
        "repeats", "resources", "reachable", "stable", "successes", "trials", "p50Ms", "p95Ms", "capturedAt")
    private val strings = setOf("id", "source", "strategy", "core", "phase", "transport", "catalog")
    private val envelopeFields = setOf("format", "schema", "sha256", "payload")
    private val integer = Regex("[0-9]+")

    fun encode(observations: List<StrategyKnowledge>): ByteArray {
        require(observations.size <= MAX_RECORDS)
        require(observations.all(StrategyKnowledge::isValid))
        val payload = gson.toJson(observations)
        val envelope = JsonObject().apply {
            addProperty("format", "netevolve-knowledge")
            addProperty("schema", SCHEMA)
            addProperty("sha256", knowledgeDigest(payload))
            addProperty("payload", payload)
        }
        return gson.toJson(envelope).toByteArray(Charsets.UTF_8).also { require(it.size <= MAX_BYTES) }
    }

    fun decode(input: InputStream): KnowledgePackage {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(count > 0 && bytes.size() + count <= MAX_BYTES) { "Knowledge package exceeds size limit" }
            bytes.write(buffer, 0, count)
        }
        val envelope = readStrict(bytes.toByteArray().decodeToString(throwOnInvalidSequence = true)) {
            scalarObject(it, envelopeFields)
        }
        require(envelope.getAsJsonPrimitive("format").let { it.isString && it.asString == "netevolve-knowledge" })
        require(envelope.getAsJsonPrimitive("schema").let { it.isNumber && it.asString == SCHEMA.toString() })
        val payload = envelope.getAsJsonPrimitive("payload").also { require(it.isString) }.asString
        val digest = knowledgeDigest(payload)
        require(envelope.getAsJsonPrimitive("sha256").let { it.isString && it.asString == digest })
        val observations = readStrict(payload) { reader ->
            reader.beginArray()
            val rows = mutableListOf<StrategyKnowledge>()
            while (reader.hasNext()) {
                require(rows.size < MAX_RECORDS)
                val json = scalarObject(reader, fields)
                for ((key, value) in json.entrySet()) {
                    when {
                        key in strings -> require(value.isJsonPrimitive && value.asJsonPrimitive.isString)
                        value.isJsonNull -> require(key == "p50Ms" || key == "p95Ms")
                        else -> require(value.isJsonPrimitive && value.asJsonPrimitive.isNumber)
                    }
                    if (key in setOf("scoring", "repeats", "resources", "reachable", "stable", "successes", "trials")) {
                        require(value.asString.toIntOrNull() != null)
                    }
                }
                rows.add(gson.fromJson(json, StrategyKnowledge::class.java).also { require(it.isValid()) })
            }
            reader.endArray()
            rows
        }
        require(observations.map { it.source to it.id }.toSet().size == observations.size)
        return KnowledgePackage(digest, observations)
    }

    private fun <T> readStrict(text: String, read: (JsonReader) -> T): T = JsonReader(text.reader()).use {
        it.strictness = Strictness.STRICT
        val value = read(it)
        require(it.peek() == JsonToken.END_DOCUMENT)
        value
    }

    private fun scalarObject(reader: JsonReader, fields: Set<String>): JsonObject {
        val result = JsonObject()
        reader.beginObject()
        while (reader.hasNext()) {
            val key = reader.nextName()
            require(key in fields && !result.has(key))
            val value = when (reader.peek()) {
                JsonToken.STRING -> JsonPrimitive(reader.nextString())
                JsonToken.NUMBER -> {
                    val token = reader.nextString()
                    require(token.matches(integer))
                    JsonPrimitive(requireNotNull(token.toLongOrNull()))
                }
                JsonToken.NULL -> { reader.nextNull(); JsonNull.INSTANCE }
                else -> throw IllegalArgumentException("Invalid knowledge field type")
            }
            result.add(key, value)
        }
        reader.endObject()
        require(result.keySet() == fields)
        return result
    }
}

internal fun knowledgeDigest(value: String): String = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

internal fun strategyKnowledge(
    measurement: ResearchMeasurement,
    report: ResearchReport,
    source: String,
    sequence: Int,
    timestamp: Long,
): StrategyKnowledge? {
    val scoring = measurement.scoringVersion ?: return null
    if (!scoring.isSupportedAdaptiveScoring() || measurement.expectedResources == null) return null
    if (measurement.command.isBlank()) return null
    val score = report.assessment(measurement)
    if (score.validity != MeasurementValidity.VALID) return null
    val transport = when {
        report.plan.networkLabel.startsWith("Wi-Fi") -> "wifi"
        report.plan.networkLabel.startsWith("LTE/5G") -> "cellular"
        report.plan.networkLabel.startsWith("Ethernet") -> "ethernet"
        else -> "other"
    }
    val factory = setOf("youtube", "telegram", "discord", "instagram", "speedtest", "cloudflare")
    val catalog = report.plan.context?.selectedListIds?.singleOrNull()?.removeSuffix("_universal")
        ?.takeIf { it in factory } ?: "mixed"
    return StrategyKnowledge(
        knowledgeDigest("${report.id}:$sequence"), source, knowledgeDigest(measurement.command),
        report.engineVersion, scoring, measurement.phase.name, transport, catalog,
        measurement.profile.repeats, score.resourceCount, score.reachedResources, score.consistentlyReached,
        score.successfulProbes, score.totalProbes, score.latencyP50Ms, score.latencyP95Ms, timestamp,
    ).takeIf(StrategyKnowledge::isValid)
}
