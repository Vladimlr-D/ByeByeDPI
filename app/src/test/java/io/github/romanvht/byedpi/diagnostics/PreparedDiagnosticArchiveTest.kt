package io.github.romanvht.byedpi.diagnostics

import com.google.gson.JsonParser
import io.github.romanvht.byedpi.lab.ResearchStatus
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class PreparedDiagnosticArchiveTest {
    @Test fun previewMatchesActualArchiveAndNeverRecapturesChangedSource() {
        val records = mutableListOf("first")
        val prepared = FullDiagnostics.prepare(
            DiagnosticBuild("test", 1909, "source", "core", 2, 1),
            DiagnosticSnapshot("wifi", "VPN", false, false), ResearchStatus(),
            emptyList(), 2, 1000, 100, 2048, 4096,
            capturedSources = mapOf("memory" to FullDiagnostics.Source("PARTIAL",
                "BOUNDED_AGGREGATE_WITHOUT_PRIVATE_INPUT", "memory/summary.json", mapOf("records" to records))))
        records.clear()
        records.add("changed")
        assertEquals(2, prepared.omittedSessions)
        assertEquals(0, prepared.sessionCount)
        assertEquals(0, prepared.eventCount)
        assertEquals("PARTIAL", prepared.sources.single { it.name == "memory" }.status)
        assertEquals("UNAVAILABLE", prepared.sources.single { it.name == "network" }.status)

        val output = ByteArrayOutputStream()
        prepared.writeTo(output)
        val entries = linkedMapOf<String, ByteArray>()
        ZipInputStream(output.toByteArray().inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                assertNull(entries.put(entry.name, zip.readBytes()))
            }
        }
        assertEquals(entries.map { (name, data) -> DiagnosticPreviewFile(name, data.size) }, prepared.files)
        assertEquals(entries.values.sumOf { it.size.toLong() }, prepared.uncompressedBytes)
        assertTrue(entries.getValue("memory/summary.json").decodeToString().contains("first"))
        assertFalse(entries.getValue("memory/summary.json").decodeToString().contains("changed"))

        val manifest = JsonParser.parseString(entries.getValue("manifest.json").decodeToString()).asJsonObject
        assertEquals(prepared.capturedAtUtc, manifest.get("capturedAtUtc").asString)
        val sources = manifest.getAsJsonObject("sources")
        assertEquals(sources.keySet(), prepared.sources.map { it.name }.toSet())
        for (source in prepared.sources) {
            val value = sources.getAsJsonObject(source.name)
            assertEquals(source.status, value.get("status").asString)
            assertEquals(source.reason, value.get("reason").asString)
            assertEquals(source.path, value.get("path")?.takeUnless { it.isJsonNull }?.asString)
        }
        // Verify the exact archive is still a valid differential-export baseline.
        assertTrue(DiagnosticArchiveBaseline.read(output.toByteArray().inputStream()).reportId.isNotBlank())
    }
}
