package io.github.romanvht.byedpi.diagnostics

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.github.romanvht.byedpi.benchmark.benchmarkHash
import io.github.romanvht.byedpi.benchmark.benchmarkJson
import io.github.romanvht.byedpi.benchmark.requireCompleteZip
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

internal class DiagnosticArchiveBaseline private constructor(
    val reportId: String, private val events: Map<String, String>, private val crashes: Map<String, String>,
) {
    fun containsEvent(sessionId: String, event: DiagnosticEvent): Boolean =
        events[event.eventId] == fingerprint(benchmarkJson.toJsonTree(mapOf("sessionId" to sessionId, "event" to event)).asJsonObject)

    fun containsCrash(capsule: CrashCapsule): Boolean =
        crashes[capsule.eventId] == fingerprint(benchmarkJson.toJsonTree(capsule).asJsonObject)

    companion object {
        private const val MAX_BYTES = 16 * 1024 * 1024
        private val pathPattern = Regex("[A-Za-z0-9._/-]{1,120}")
        private val eventPattern = Regex("[A-Za-z0-9_-]{1,130}")
        private fun fingerprint(row: JsonObject): String = row.toString().toByteArray(Charsets.UTF_8).benchmarkHash()

        /** Reads an explicitly selected full report. Never extracts paths or treats imported data as local evidence. */
        fun read(input: InputStream): DiagnosticArchiveBaseline {
            val compressed = input.use { readLimited(it) }
            requireCompleteZip(compressed, MAX_BYTES)
            val entries = readEntries(compressed.inputStream())
            val manifestBytes = requireNotNull(entries["manifest.json"])
            val manifest = JsonParser.parseString(manifestBytes.decodeToString()).asJsonObject
            require(manifest.get("schemaVersion")?.asInt?.let { it in 1..3 } == true &&
                (!manifest.has("mode") || manifest.get("mode").asString == "FULL"))
            val report = requireNotNull(manifest.get("reportId")).asString
            require(isCrashId(report))
            val payload = entries.filterKeys { it != "manifest.json" && it != "SHA256SUMS.txt" }
            val files = manifest.getAsJsonArray("files").map { it.asJsonObject }.associateBy { it.get("path").asString }
            require(files.keys == payload.keys && files.size == manifest.getAsJsonArray("files").size())
            val sums = requireNotNull(entries["SHA256SUMS.txt"]).decodeToString().lineSequence().filter(String::isNotBlank).toList()
            require(sums.size == payload.size + 1)
            require(sums.toSet() == (payload + ("manifest.json" to manifestBytes)).map { (name, data) ->
                "${data.benchmarkHash()}  $name"
            }.toSet())
            require(payload.all { (name, data) -> files.getValue(name).let { row ->
                row.get("sizeBytes").asInt == data.size && row.get("sha256").asString == data.benchmarkHash()
            } })
            val eventRows = requireNotNull(payload["timeline.jsonl"]).decodeToString().lineSequence().filter(String::isNotBlank)
                .map { JsonParser.parseString(it).asJsonObject }
            val eventIds = index(eventRows, { it.getAsJsonObject("event").get("eventId").asString })
            val crashRows = payload["reliability/crash-capsules.json"]?.let { data ->
                JsonParser.parseString(data.decodeToString()).asJsonArray.asSequence().map { it.asJsonObject }
            } ?: emptySequence()
            return DiagnosticArchiveBaseline(report, eventIds, index(crashRows, { it.get("eventId").asString }))
        }

        private fun readLimited(input: InputStream): ByteArray {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) return output.toByteArray()
                require(output.size() + count <= MAX_BYTES)
                output.write(buffer, 0, count)
            }
        }

        private fun index(rows: Sequence<JsonObject>, id: (JsonObject) -> String): Map<String, String> = buildMap {
            for (row in rows) {
                val key = id(row)
                require(eventPattern.matches(key) && size < 12_000 && put(key, fingerprint(row)) == null)
            }
        }

        private fun readEntries(input: InputStream): Map<String, ByteArray> {
            val entries = linkedMapOf<String, ByteArray>()
            var total = 0
            ZipInputStream(input).use { zip ->
                val buffer = ByteArray(8192)
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    require(!entry.isDirectory && pathPattern.matches(name) &&
                        name.split('/').none { it.isEmpty() || it == "." || it == ".." } &&
                        name !in entries && entries.size < 48)
                    val data = ByteArrayOutputStream()
                    while (true) {
                        val read = zip.read(buffer)
                        if (read < 0) break
                        total += read
                        require(total <= MAX_BYTES)
                        data.write(buffer, 0, read)
                    }
                    entries[name] = data.toByteArray()
                    zip.closeEntry()
                }
            }
            return entries
        }
    }
}
