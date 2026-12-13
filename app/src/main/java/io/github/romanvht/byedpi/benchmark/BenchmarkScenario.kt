package io.github.romanvht.byedpi.benchmark

import androidx.annotation.Keep
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest

internal val benchmarkJson = GsonBuilder().serializeNulls().create()
internal fun ByteArray.benchmarkHash(): String =
    MessageDigest.getInstance("SHA-256").digest(this).joinToString("") { "%02x".format(it) }

@Keep
internal data class BenchmarkBudgets(
    val maxDurationSeconds: Int,
    val maxProbes: Int,
    val maxTrafficBytes: Int,
    val maxReportBytes: Int,
)

@Keep
internal data class BenchmarkOptions(
    val rawMeasurements: Boolean,
    val metrics: Boolean,
    val logs: Boolean,
    val exceptions: Boolean,
    val screenshots: Boolean,
)

@Keep
internal data class BenchmarkStep(
    val id: String,
    val action: String,
    val actionVersion: Int,
    val params: JsonObject,
    val timeoutSeconds: Int,
    val dependsOn: List<String>,
)

@Keep
internal data class BenchmarkScenario(
    val schemaVersion: Int,
    val scenarioId: String,
    val revision: Int,
    val name: String,
    val profile: String,
    val isolation: Boolean,
    val writeToAdaptiveMemory: Boolean,
    val budgets: BenchmarkBudgets,
    val steps: List<BenchmarkStep>,
    val report: BenchmarkOptions,
)

internal data class ImportedBenchmark(val scenario: BenchmarkScenario, val original: ByteArray, val locallyBuilt: Boolean = false) {
    val hash = original.benchmarkHash()

    val verifiedPublicContract get() = locallyBuilt || hash in publicContracts

    fun effectiveInput(includeOriginal: Boolean): BenchmarkScenario =
        if (includeOriginal || verifiedPublicContract) scenario else sanitized()

    private companion object {
        val publicContracts = setOf(
            "2efac40cbc4f3a08374e82d751aad432877c86b44111ae37d35bcead601f9528",
            "b3a44cf6083de93f2283842910dc9e46122df7b19c21220abd4e3bbb5cfb4c1b",
        )
    }

    // Unknown external names remain local unless the operator explicitly reviews and approves them.
    fun sanitized(): BenchmarkScenario {
        val aliases = scenario.steps.mapIndexed { index, step -> step.id to "step-${index + 1}" }.toMap()
        return scenario.copy(
            scenarioId = "scenario-${hash.take(16)}", name = "Benchmark scenario",
            steps = scenario.steps.map { step ->
                step.copy(id = aliases.getValue(step.id), dependsOn = step.dependsOn.map(aliases::getValue))
            },
        )
    }
}

internal class ScenarioRejected(val code: String) : IllegalArgumentException(code)

internal object BenchmarkScenarioCodec {
    const val MAX_BYTES = 512 * 1024
    val profiles = setOf("quick", "standard", "full", "load", "regression", "custom")
    private val idFormat = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,127}")

    fun decode(input: InputStream): ImportedBenchmark {
        try {
            val bytes = input.use { readBounded(it) }
            val decoded = bytes.decodeToString(throwOnInvalidSequence = true)
            val root = JsonReader(decoded.reader()).use {
                it.strictness = Strictness.STRICT
                val tree = read(it, 0)
                guard(it.peek() == JsonToken.END_DOCUMENT, "TRAILING_DATA")
                tree
            }.obj()
            root.keys("schemaVersion", "scenarioId", "revision", "name", "profile", "isolation",
                "writeToAdaptiveMemory", "budgets", "steps", "report")
            guard(root.int("schemaVersion", 1..65535) == 1, "SCHEMA_VERSION")
            guard(root.flag("isolation") && !root.flag("writeToAdaptiveMemory"), "ISOLATION_REQUIRED")
            val profile = root.string("profile")
            guard(profile in profiles, "PROFILE")
            val budgets = root.get("budgets").obj()
            budgets.keys("maxDurationSeconds", "maxProbes", "maxTrafficBytes", "maxReportBytes")
            val budget = BenchmarkBudgets(
                budgets.int("maxDurationSeconds", 1..28_800), budgets.int("maxProbes", 0..100_000),
                budgets.int("maxTrafficBytes", 0..268_435_456), budgets.int("maxReportBytes", 4096..268_435_456),
            )
            val report = root.get("report").obj()
            report.keys("rawMeasurements", "metrics", "logs", "exceptions", "screenshots")
            val rawSteps = root.get("steps").array()
            guard(rawSteps.size() in 1..500, "STEP_COUNT")
            val seen = mutableSetOf<String>()
            val steps = rawSteps.map { raw ->
                val row = raw.obj()
                row.keys("id", "action", "actionVersion", "params", "timeoutSeconds", optional = "dependsOn")
                val id = row.id("id")
                val action = row.id("action")
                val version = row.int("actionVersion", 1..65535)
                val params = row.get("params").obj()
                val timeout = row.int("timeoutSeconds", 1..3600)
                val dependencies = row.get("dependsOn")?.array()?.map {
                    it.scalarString().also { dependency -> guard(idFormat.matches(dependency), "IDENTIFIER") }
                }.orEmpty()
                guard(dependencies.size <= 500 && dependencies.toSet().size == dependencies.size &&
                    dependencies.all { it in seen }, "DEPENDENCY_ORDER")
                guard(seen.add(id), "DUPLICATE_STEP")
                val registered = BenchmarkRegistry.find(action) ?: throw ScenarioRejected("UNKNOWN_ACTION")
                guard(version == registered.actionVersion, "ACTION_VERSION")
                registered.validate(params, timeout)
                BenchmarkStep(id, action, version, params, timeout, dependencies)
            }
            guard(steps.none { BenchmarkRegistry.find(it.action)?.catalogProfile != null } || steps.size == 1,
                "CATALOG_AUDIT_STANDALONE_REQUIRED")
            return ImportedBenchmark(BenchmarkScenario(1, root.id("scenarioId"), root.int("revision", 1..65535),
                root.string("name").also { guard(it.isNotBlank(), "NAME") }, profile, true, false, budget, steps,
                BenchmarkOptions(report.flag("rawMeasurements"), report.flag("metrics"), report.flag("logs"),
                    report.flag("exceptions"), report.flag("screenshots"))), bytes)
        } catch (error: ScenarioRejected) {
            throw error
        } catch (_: Exception) {
            throw ScenarioRejected("INVALID_JSON_OR_UNREADABLE_FILE")
        }
    }

    private fun readBounded(input: InputStream): ByteArray = ByteArrayOutputStream().use { out ->
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            guard(count > 0 && out.size() <= MAX_BYTES - count, "FILE_SIZE")
            out.write(buffer, 0, count)
        }
        out.toByteArray()
    }

    private fun read(reader: JsonReader, depth: Int): JsonElement {
        guard(depth <= 16, "JSON_DEPTH")
        return when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> JsonObject().apply {
                reader.beginObject()
                while (reader.hasNext()) {
                    val key = reader.nextName().checkedString()
                    guard(!has(key), "DUPLICATE_KEY")
                    guard(size() < 64, "OBJECT_SIZE")
                    add(key, read(reader, depth + 1))
                }
                reader.endObject()
            }
            JsonToken.BEGIN_ARRAY -> JsonArray().apply {
                reader.beginArray()
                while (reader.hasNext()) {
                    guard(size() < 500, "ARRAY_SIZE")
                    add(read(reader, depth + 1))
                }
                reader.endArray()
            }
            JsonToken.NUMBER -> {
                val value = reader.nextString()
                guard(value.length <= 32, "NUMBER_RANGE")
                val number = value.toBigDecimal()
                guard(number.scale() in -32..32, "NUMBER_RANGE")
                JsonPrimitive(number)
            }
            JsonToken.STRING -> JsonPrimitive(reader.nextString().checkedString())
            JsonToken.BOOLEAN -> JsonPrimitive(reader.nextBoolean())
            JsonToken.NULL -> { reader.nextNull(); JsonNull.INSTANCE }
            else -> throw ScenarioRejected("INVALID_JSON_OR_UNREADABLE_FILE")
        }
    }

    private fun String.checkedString(): String {
        guard(length <= 4096 && none { it == '\u0000' }, "STRING_LIMIT")
        guard(Charsets.UTF_8.newEncoder().canEncode(this), "INVALID_UNICODE")
        return this
    }

    private fun JsonObject.id(key: String) = string(key).also { guard(idFormat.matches(it), "IDENTIFIER") }
    private fun JsonElement?.obj(): JsonObject = this?.takeIf(JsonElement::isJsonObject)?.asJsonObject
        ?: throw ScenarioRejected("OBJECT_REQUIRED")
    private fun JsonElement?.array(): JsonArray = this?.takeIf(JsonElement::isJsonArray)?.asJsonArray
        ?: throw ScenarioRejected("ARRAY_REQUIRED")
}

internal fun guard(condition: Boolean, reason: String) {
    if (!condition) throw ScenarioRejected(reason)
}
internal fun JsonObject.keys(vararg required: String, optional: String? = null) {
    val keys = required.toSet()
    guard(keySet().containsAll(keys) && keySet().all { it in keys || it == optional }, "UNEXPECTED_OR_MISSING_FIELD")
}
internal fun JsonElement?.scalarString(): String {
    guard(this is JsonPrimitive && isString, "STRING_REQUIRED")
    return checkNotNull(this).asString
}
internal fun JsonObject.string(key: String) = get(key).scalarString()
internal fun JsonObject.flag(key: String): Boolean {
    val value = get(key)
    guard(value is JsonPrimitive && value.isBoolean, "BOOLEAN_REQUIRED")
    return value.asBoolean
}
internal fun JsonObject.int(key: String, range: IntRange): Int {
    val value = get(key)
    guard(value is JsonPrimitive && value.isNumber, "INTEGER_REQUIRED")
    val integer = try { value.asBigDecimal.intValueExact() } catch (_: ArithmeticException) {
        throw ScenarioRejected("INTEGER_REQUIRED")
    }
    guard(integer in range, "INTEGER_RANGE")
    return integer
}
