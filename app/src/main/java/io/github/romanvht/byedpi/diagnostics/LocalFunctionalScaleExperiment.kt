package io.github.romanvht.byedpi.diagnostics

/** Diagnostic-only demonstration. The caller cannot supply real results. */
internal object LocalFunctionalScaleExperiment {
    const val PATH = "benchmark/experimental-local-functional-scale.json"

    private enum class Result { PASS, FAIL, INVALID, NOT_RUN }

    private fun evaluate(operations: List<List<Result>>): Map<String, Any?> {
        require(operations.isNotEmpty() && operations.all { it.isNotEmpty() })
        val rows = operations.flatten()
        val known = rows.count { it == Result.PASS || it == Result.FAIL }
        val complete = known == rows.size
        // Every operation has equal weight regardless of its repeat count.
        val low = 100.0 * operations.map { series ->
            series.count { it == Result.PASS }.toDouble() / series.size
        }.average()
        val high = 100.0 * operations.map { series ->
            series.count { it != Result.FAIL }.toDouble() / series.size
        }.average()
        val display = when {
            !complete -> null
            rows.all { it == Result.PASS } -> "100%"
            rows.all { it == Result.FAIL } -> "0%"
            low < 1 -> "<1%"
            low > 99 -> ">99%"
            else -> "${kotlin.math.round(low).toInt()}%"
        }
        return mapOf(
            "status" to when {
                complete -> "COMPLETE"
                known > 0 -> "INCOMPLETE"
                else -> "NO_EVIDENCE"
            },
            "percent" to low.takeIf { complete },
            "display" to display,
            "coveragePct" to 100.0 * known / rows.size,
            "lowerPct" to low.takeIf { known > 0 },
            "upperPct" to high.takeIf { known > 0 },
            "failedOperations" to operations.count { Result.FAIL in it },
            "pass" to rows.count { it == Result.PASS },
            "fail" to rows.count { it == Result.FAIL },
            "invalid" to rows.count { it == Result.INVALID },
            "notRun" to rows.count { it == Result.NOT_RUN },
        )
    }

    fun run(): Map<String, Any> {
        val pass = Result.PASS
        val fail = Result.FAIL
        val demos = linkedMapOf(
            "PERFECT" to listOf(listOf(pass, pass), listOf(pass)),
            "ZERO" to listOf(listOf(fail, fail), listOf(fail)),
            "INCOMPLETE" to listOf(List(8) { pass } + listOf(fail, Result.NOT_RUN)),
            "INVALID_ONLY" to listOf(List(19) { Result.INVALID }),
            "FIXED_OPERATION_WEIGHTS" to listOf(listOf(pass, pass, pass), listOf(fail)),
            "NEAR_PERFECT" to listOf(List(999) { pass } + listOf(fail)),
            "NEAR_ZERO" to listOf(List(999) { fail } + listOf(pass)),
        )
        return mapOf(
            "schema" to 1, "scope" to "EXPERIMENTAL_SYNTHETIC_ONLY",
            "realMeasurements" to "NOT_ASSESSED",
            "cases" to demos.map { (id, operations) -> evaluate(operations) + ("case" to id) },
        )
    }
}
