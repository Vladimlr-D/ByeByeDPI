package io.github.romanvht.byedpi.diagnostics

import java.security.MessageDigest
import kotlin.math.abs

/** Fixed in-memory test vectors only. No access to the journal, controller or model. */
internal object LocalQualityExperiment {
    const val PATH = "benchmark/experimental-local-quality.json"
    private const val UNKNOWN = "NOT_ASSESSED"
    private const val LIMIT_MS = 5

    private data class Vector(
        val name: String,
        val startMs: Int?,
        val endMs: Int?,
        val markerDelayMs: Int?,
        val referenceMs: Int? = 100,
        val mutate: Boolean = false,
    )

    private val vectors = listOf(
        Vector("CLEAN", 0, 102, 2),
        Vector("AT_LIMIT", 0, 105, 5),
        Vector("LATE_END", 0, 119, 19),
        Vector("LATE_START", 19, 100, 19),
        Vector("COMMON_DELAY", 19, 121, 19),
        Vector("SILENT_DRIFT", 0, 119, 2),
        Vector("SAME_LENGTH_MUTATION", 0, 102, 2, mutate = true),
        Vector("NO_REFERENCE", 0, 102, 2, referenceMs = null),
        Vector("NO_CLOCK", null, null, null),
    )

    private fun checkVector(v: Vector): Map<String, Any> {
        val reference = byteArrayOf(8, 3, 1, 4)
        val digest = MessageDigest.getInstance("SHA-256")
        val expected = digest.digest(reference)
        val observed = reference.copyOf()
        if (v.mutate) observed[1] = 2
        val intact = expected.contentEquals(digest.digest(observed))
        val span = if (v.startMs != null && v.endMs != null) v.endMs - v.startMs else null
        val assessed = span != null && v.referenceMs != null && v.markerDelayMs != null
        // The oracle compares the known duration, independently of the scheduler marker.
        val oracle = when {
            !assessed -> UNKNOWN
            !observed.contentEquals(reference) -> "INVALID_BYTES"
            abs(checkNotNull(span) - checkNotNull(v.referenceMs)) > LIMIT_MS -> "INVALID_TIME"
            else -> "USABLE"
        }
        val rule = when {
            !assessed -> UNKNOWN
            !intact || checkNotNull(v.markerDelayMs) > LIMIT_MS -> "REVIEW"
            else -> "RELIABLE"
        }
        return mapOf("case" to v.name, "integrity" to intact, "oracle" to oracle, "fixedRule" to rule)
    }

    fun run(): Map<String, Any> {
        val rows = vectors.map(::checkVector)
        return mapOf("schema" to 1, "scope" to "EXPERIMENTAL_SYNTHETIC_ONLY",
            "realMeasurements" to UNKNOWN, "timeToleranceMs" to LIMIT_MS,
            "vectors" to rows.size, "abstained" to rows.count { it["oracle"] == UNKNOWN },
            "falseReliable" to rows.count { it["fixedRule"] == "RELIABLE" && it["oracle"] != "USABLE" },
            "falseReview" to rows.count { it["fixedRule"] == "REVIEW" && it["oracle"] == "USABLE" },
            "cases" to rows)
    }

    fun summary(result: Map<String, Any>?): String = buildString {
        appendLine("## Экспериментальный локальный тест качества")
        appendLine("Только синтетические примеры. Реальные замеры — не оценено (NOT_ASSESSED).")
        if (result == null) appendLine("Самотест недоступен.")
        else {
            appendLine("Примеров: ${result["vectors"]}. Без оценки: ${result["abstained"]}. " +
                "Ошибочно признаны надёжными: ${result["falseReliable"]}. " +
                "Лишних направлений на проверку: ${result["falseReview"]}.")
            appendLine("Проверка байтов не подтверждает точность времени. Подробности в $PATH.")
        }
    }
}
