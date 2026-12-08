package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test
import com.google.gson.JsonParser

class AdaptiveKnowledgeTest {
    @Test fun rejectsDuplicateFieldsEvenWhenTheEnvelopeChecksumMatches() {
        val encoded = KnowledgePackageCodec.encode(listOf(observation())).decodeToString()
        val envelope = JsonParser.parseString(encoded).asJsonObject
        val payload = envelope.get("payload").asString.replaceFirst("\"stable\":0", "\"stable\":1,\"stable\":0")
        envelope.addProperty("sha256", knowledgeDigest(payload))
        envelope.addProperty("payload", payload)
        assertThrows(IllegalArgumentException::class.java) {
            KnowledgePackageCodec.decode(envelope.toString().byteInputStream())
        }
        assertThrows(IllegalArgumentException::class.java) {
            KnowledgePackageCodec.decode(encoded.replaceFirst("\"schema\":1", "\"schema\":0,\"schema\":1").byteInputStream())
        }
    }

    @Test fun rejectsOversizeUnsupportedAndExecutableFieldsBeforeImport() {
        val source = KnowledgePackageCodec.encode(listOf(observation())).decodeToString()
        val unknownVersion = source.replaceFirst("\"schema\":1", "\"schema\":2")
        assertThrows(IllegalArgumentException::class.java) { KnowledgePackageCodec.decode(unknownVersion.byteInputStream()) }
        val blockedField = source.replaceFirst("{", "{\"path\":\"../../adaptive-memory-v1.db\",")
        assertThrows(IllegalArgumentException::class.java) { KnowledgePackageCodec.decode(blockedField.byteInputStream()) }
        val envelope = JsonParser.parseString(source).asJsonObject
        val executable = envelope.get("payload").asString.replaceFirst("{", "{\"command\":\"ignored\",")
        envelope.addProperty("sha256", knowledgeDigest(executable))
        envelope.addProperty("payload", executable)
        assertThrows(IllegalArgumentException::class.java) { KnowledgePackageCodec.decode(envelope.toString().byteInputStream()) }
        assertThrows(IllegalArgumentException::class.java) {
            KnowledgePackageCodec.decode(ByteArray(KnowledgePackageCodec.MAX_BYTES + 1).inputStream())
        }
    }

    @Test fun packageRoundTripsOnlyStructuredEvidence() {
        val observation = observation()
        val exported = KnowledgePackageCodec.encode(listOf(observation))
        assertEquals(listOf(observation), KnowledgePackageCodec.decode(exported.inputStream()).observations)
        assertFalse(exported.decodeToString().contains("https://"))
        assertFalse(exported.decodeToString().contains(" token="))
    }

    @Test fun rejectsCorruptDigestsArchiveHeadersAndForeignFields() {
        val original = KnowledgePackageCodec.encode(listOf(observation())).decodeToString()
        assertTrue(runCatching { KnowledgePackageCodec.decode(original.replace("wifi", "other").byteInputStream()) }.isFailure)
        assertTrue(runCatching { KnowledgePackageCodec.decode("PK\u0003\u0004".byteInputStream()) }.isFailure)
        val unsupported = observation().copy(transport = "SSID-example")
        assertThrows(IllegalArgumentException::class.java) { KnowledgePackageCodec.encode(listOf(unsupported)) }
    }

    @Test fun invalidBatchAndRawSensitiveInputAreNeverTransferred() {
        val report = report()
        val sample = report.plan.resources.single()
        val row = ResearchMeasurement("-s6+s token=secret", null, 1, ResearchPhase.COMPARISON,
            ResearchProfile.quick, listOf(ResearchProbe(sample.url, sample.category, 9L, false, failure = ProbeFailure.SOCKS)),
            "listener", 123, report.plan.resources, ADAPTIVE_SCORING_VERSION)
        assertNull(strategyKnowledge(row, report, SOURCE, 0, 100L))
        val candidate = row.copy(probes = row.probes.map { it.copy(success = true, failure = null) })
        val record = checkNotNull(strategyKnowledge(candidate, report, SOURCE, 0, 100L))
        val bytes = KnowledgePackageCodec.encode(listOf(record)).decodeToString()
        assertFalse(bytes.contains("token"))
        assertFalse(bytes.contains("secret"))
        assertFalse(bytes.contains("private.example"))
        assertEquals(1, record.successes)
    }

    @Test fun duplicateTrialCannotFillMissingRepeatOrEnterAdaptiveMemory() {
        val report = report()
        val sample = report.plan.resources.single()
        val first = ResearchProbe(sample.url, sample.category, 9L, true,
            plannedOrdinal = 1, repeatOrdinal = 1, deadlineMs = 3000)
        val restored = ResearchMeasurement("-s6", null, 1, ResearchPhase.COMPARISON,
            ResearchProfile.quick.copy(repeats = 2), listOf(first, first), "listener", 123,
            report.plan.resources, ADAPTIVE_SCORING_VERSION)
        assertEquals(MeasurementValidity.INCOMPLETE, report.assessment(restored).validity)
        assertNull(strategyKnowledge(restored, report, SOURCE, 0, 100L))
        val complete = restored.copy(probes = listOf(first, first.copy(plannedOrdinal = 2, repeatOrdinal = 2)))
        assertNotNull(strategyKnowledge(complete, report, SOURCE, 0, 100L))
        val wrongDeadline = complete.copy(probes = listOf(first, complete.probes.last().copy(deadlineMs = 15000)))
        assertEquals(MeasurementValidity.INCOMPLETE, report.assessment(wrongDeadline).validity)
    }

    companion object {
        const val SOURCE = "d17be202-65cb-4672-91ad-55971fc136fd"
        internal fun observation() = StrategyKnowledge("a".repeat(64), SOURCE, "b".repeat(64), "ba53229", 2,
            "COMPARISON", "wifi", "youtube", 2, 1, 1, 0, 1, 2, 20, 20, 100)
        internal fun report() = ResearchReport("d17be202-65cb-4672-91ad-55971fc136fe", 0,
            ResearchPlan(false, "", 1, listOf(ResearchResource("https://private.example", "core")),
                emptyList(), null, 90, 60, 12, "Wi-Fi", 14, emptyList(), emptyMap(), "private.example"))
    }
}
