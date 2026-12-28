package io.github.romanvht.byedpi.benchmark

import androidx.annotation.Keep
import com.google.gson.JsonElement
import com.google.gson.JsonObject

/** Presentation only: a fixture assertion is separate from the observed local operation. */
@Keep
internal enum class LocalFactStatus { MEASURED_SUCCESS, MEASURED_FAILURE, NOT_MEASURED, INVALID, BLOCKED }

@Keep
internal data class LocalBenchmarkFact(
    val stepId: String,
    val action: String,
    val control: String?,
    val expectedBytes: Int?,
    val receivedBytes: Int?,
    val controlVerdict: Verdict?,
    val status: LocalFactStatus,
    val observedOutcome: String?,
    val reasonCode: String?,
)

@Keep
internal data class LocalBenchmarkFacts(val rows: List<LocalBenchmarkFact>) {
    val planned get() = rows.size
    val succeeded get() = rows.count { it.status == LocalFactStatus.MEASURED_SUCCESS }
    val failed get() = rows.count { it.status == LocalFactStatus.MEASURED_FAILURE }
    val observed get() = succeeded + failed
    val missing get() = rows.count { it.status == LocalFactStatus.NOT_MEASURED }
    val invalid get() = rows.count { it.status == LocalFactStatus.INVALID }
    val blocked get() = rows.count { it.status == LocalFactStatus.BLOCKED }

    fun exported(): Map<String, Any> = mapOf(
        "scope" to "LOCAL_FIXTURES_ONLY", "externalServiceVerified" to false,
        "planned" to planned, "observed" to observed, "measuredSuccess" to succeeded,
        "measuredFailure" to failed, "notMeasured" to missing, "invalid" to invalid,
        "blocked" to blocked, "rows" to rows,
    )
}

private val localFactActions = setOf(BenchmarkCapability.TEXT_READBACK.id,
    BenchmarkCapability.IMAGE_READBACK.id, BenchmarkCapability.TRANSFER_INTEGRITY.id)
private val digestPattern = Regex("[0-9a-f]{64}")
private fun JsonElement?.strictString(): String? =
    this?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
private fun JsonElement?.strictInt(): Int? =
    this?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.let {
        runCatching { it.asBigDecimal.intValueExact() }.getOrNull()
    }
private fun JsonElement?.strictObject(): JsonObject? = this?.takeIf { it.isJsonObject }?.asJsonObject
private fun JsonElement?.digest(): String? = strictString()?.takeIf(digestPattern::matches)

/** Plan denominator is never reduced by skipped, unmeasured, blocked or invalid controls. */
internal fun BenchmarkSnapshot.localFacts(): LocalBenchmarkFacts {
    val byStep = results.groupBy(BenchmarkResult::stepId)
    val byRecord = raw.groupBy(BenchmarkEvidence::recordId)
    return LocalBenchmarkFacts(plan.steps.filter { it.action in localFactActions }.map { step ->
        val control = step.params["control"].strictString()
        val wantedSize = when (step.params["size"].strictString()) {
            "KIB16" -> 16384
            "KIB24" -> 24576
            else -> null
        }
        val candidates = byStep[step.id].orEmpty()
        val result = candidates.singleOrNull()
        val initial = LocalBenchmarkFact(step.id, step.action, control, wantedSize, null,
            result?.status, LocalFactStatus.NOT_MEASURED, null, result?.reasonCode)
        fun invalid() = initial.copy(status = LocalFactStatus.INVALID, reasonCode = "LOCAL_EVIDENCE_INCONSISTENT")
        if (candidates.isEmpty()) return@map initial
        if (result == null || result.action != step.action || result.actionVersion != step.actionVersion ||
            step.actionVersion != 1) return@map invalid()
        when (result.status) {
            Verdict.BLOCKED -> return@map initial.copy(status = LocalFactStatus.BLOCKED)
            Verdict.SKIPPED, Verdict.ABORTED -> return@map initial
            Verdict.PASS, Verdict.FAIL -> Unit
        }
        // Only a bound assertion and record from the same attempt permit a factual observation.
        runCatching {
            val attempt = result.attempts.single()
            val assertion = result.assertions.single()
            require(attempt.status == result.status && assertion.status == result.status &&
                attempt.assertions == result.assertions && assertion.testVersion == 1 &&
                assertion.level == EvidenceLevel.FIXTURE && assertion.required)
            val ref = EvidenceRef("evidence.json", attempt.attemptId)
            require(assertion.evidence == listOf(ref) && attempt.evidence == listOf(ref))
            val record = byRecord.getValue(attempt.attemptId).single()
            val fixture = checkNotNull(record.fixture.strictObject())
            val testId: String
            val scope: String
            val expected: String
            when (step.action) {
                BenchmarkCapability.TRANSFER_INTEGRITY.id -> {
                    testId = "functional.transfer-integrity.v1"
                    scope = "LOCAL_TRANSFER_FIXTURE"
                    require(wantedSize != null)
                    expected = checkNotNull(TransferIntegrityControl.entries.singleOrNull { it.name == control }).expected.name
                }
                BenchmarkCapability.TEXT_READBACK.id -> {
                    testId = "functional.text-readback.v1"
                    scope = "LOCAL_OFFSCREEN_FIXTURE"
                    expected = when (control) {
                        "MATCH" -> "MATCHED_PIXELS"
                        "DIFFERENT" -> "DIFFERENT_PIXELS"
                        else -> error("Unknown text control")
                    }
                }
                else -> {
                    testId = "functional.image-readback.v1"
                    scope = "LOCAL_IMAGE_DECODE_FIXTURE"
                    expected = when (control) {
                        "MATCH" -> "MATCHED_PIXELS"
                        "DIFFERENT" -> "DIFFERENT_PIXELS"
                        "TRUNCATED" -> "DECODE_FAILED"
                        else -> error("Unknown image control")
                    }
                }
            }
            require(record.testId == testId && assertion.testId == testId &&
                record.metadata["scope"] == scope && record.metadata["qualifiedApplicationSession"] == false)
            require(fixture["runId"].strictString() == runId && fixture["attemptId"].strictString() == attempt.attemptId &&
                fixture["scenarioHash"].strictString() == scenarioHash && fixture["stepId"].strictString() == step.id &&
                fixture["control"].strictString() == control && assertion.expected.strictString() == expected)
            val actual = checkNotNull(assertion.actual.strictString())
            require((actual == expected) == (result.status == Verdict.PASS))
            val withOutcome = initial.copy(observedOutcome = actual)
            if (actual == "MISSING" || actual == "UNKNOWN")
                return@runCatching withOutcome.copy(status = LocalFactStatus.NOT_MEASURED)
            if (actual == "INVALID" || actual == "REPLAY") return@runCatching invalid()
            if (step.action == BenchmarkCapability.TRANSFER_INTEGRITY.id) {
                val expectedBytes = checkNotNull(wantedSize)
                val received = checkNotNull(fixture["receivedBytes"].strictInt())
                require(fixture["expectedBytes"].strictInt() == expectedBytes && received in 0..(expectedBytes + 1))
                val expectedHash = checkNotNull(fixture["expectedSha256"].digest())
                val receivedHash = checkNotNull(fixture["receivedSha256"].digest())
                val classified = when {
                    received < expectedBytes -> "TRUNCATED"
                    received == expectedBytes && expectedHash == receivedHash -> "COMPLETE"
                    else -> "CORRUPTED"
                }
                require(actual == classified && fixture["outcome"].strictString() == actual)
                withOutcome.copy(receivedBytes = received, status = if (actual == "COMPLETE")
                    LocalFactStatus.MEASURED_SUCCESS else LocalFactStatus.MEASURED_FAILURE)
            } else {
                val isText = step.action == BenchmarkCapability.TEXT_READBACK.id
                val witness = checkNotNull(fixture["serverWitness"].strictObject())
                val sessionId = checkNotNull(fixture["sessionId"].strictString()).also { require(it.isNotBlank()) }
                val profile = if (isText) "local-readonly-text" else "local-readonly-image"
                require(fixture["profile"].strictString() == profile && fixture["revision"].strictInt() == 1)
                val binding = localReadbackBinding(
                    BenchmarkAttemptIdentity(runId, attempt.attemptId, scenarioHash, step.id),
                    profile, 1, sessionId, checkNotNull(control))
                require(witness == fixture["readerEvidence"].strictObject() &&
                    witness["binding"].digest() == binding && witness["payloadHash"].digest() != null)
                if (isText) require(fixture["challengeVisible"]?.let {
                    it.isJsonPrimitive && it.asJsonPrimitive.isBoolean && it.asBoolean
                } == true)
                val reference = checkNotNull(fixture["referencePixels"].digest())
                val different = checkNotNull(fixture["negativePixels"].digest())
                require(reference != different)
                val pixels = fixture["observedPixels"].digest()
                when (actual) {
                    "MATCHED_PIXELS" -> require(pixels == reference)
                    "DIFFERENT_PIXELS" -> require(pixels == different)
                    "DECODE_FAILED" -> require(!isText && fixture["observedPixels"]?.isJsonNull == true &&
                        (fixture["payloadBytes"].strictInt() ?: 0) > 0)
                    else -> error("Unknown readback outcome")
                }
                withOutcome.copy(status = if (actual == "MATCHED_PIXELS")
                    LocalFactStatus.MEASURED_SUCCESS else LocalFactStatus.MEASURED_FAILURE)
            }
        }.getOrElse { invalid() }
    })
}
