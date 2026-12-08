package io.github.romanvht.byedpi.benchmark

import io.github.romanvht.byedpi.lab.*

/** Exercises the production reservation and recovery path with a deterministic probe supplier. */
internal suspend fun researchRecoveryFixture(id: String): Observation {
    val resources = List(12) { index -> ResearchResource("https://control-$index.example", "core") }
    val profile = ResearchProfile.quick
    val plan = ResearchPlan(false, "", 3, resources, emptyList(), profile, 90, 60, 30, "fixture", 0,
        emptyList(), emptyMap(), "fixture.example", manualCommands = listOf("-s6+s"))
    var batches = 0
    var recoveries = 0
    val runner = ResearchRunner(
        now = { 0L },
        measure = { candidate, selected, phase, generation, targets ->
            batches++
            if (id == "route-loss-12") throw ResearchBatchFault(
                ResearchTransportIssue(ResearchPathStage.CONTEXT, "NETWORK_CHANGED", 0, 0, 12, retryable = false))
            val failures = if (id == "persistent-12" || id == "single-12" && batches == 1) 1 else 0
            val samples = targets.mapIndexed { index, resource ->
                val failed = index < failures
                ResearchProbe(resource.url, resource.category, 9L, !failed,
                    statusCode = if (failed) null else 200, failure = if (failed) ProbeFailure.SOCKS else null,
                    pathStage = if (failed) ResearchPathStage.SOCKS_GREETING else ResearchPathStage.DESTINATION_HTTP)
            }
            transportIssue(samples, targets.size)?.let { throw ResearchBatchFault(it) }
            ResearchMeasurement(candidate.args.original, null, generation, phase, selected, samples, "fixture", 0)
        },
        save = {},
        recoverTransport = { recoveries++ },
    )
    val initial = ResearchReport("fixture-run", 0, plan)
    val outcome = try {
        runner.run(initial).outcome?.name
    } catch (fault: ResearchBatchFault) {
        fault.issue.reason
    }
    val checkpoint = checkNotNull(runner.current)
    val expected = when (id) {
        "clear-12" -> listOf("MANUAL_COMPLETE", 1, 0, 12, 12, 0)
        "single-12" -> listOf("MANUAL_COMPLETE", 2, 1, 24, 12, 1)
        "persistent-12" -> listOf("SOCKS_BATCH", 2, 1, 24, 0, 1)
        "route-loss-12" -> listOf("NETWORK_CHANGED", 1, 0, 12, 0, 0)
        else -> throw BenchmarkBlocked("UNKNOWN_RECOVERY_FIXTURE")
    }
    val actual = listOf(outcome, batches, recoveries, checkpoint.reservedProbes, checkpoint.probesUsed,
        checkpoint.lastTransportIssue?.invalid ?: 0)
    val fields = listOf("outcome", "attempts", "recoveries", "reserved", "scored", "lastInvalid")
    return Observation("engine.recovery.$id.v1", benchmarkJson.toJsonTree(fields.zip(expected).toMap()),
        benchmarkJson.toJsonTree(fields.zip(actual).toMap()), benchmarkJson.toJsonTree(mapOf(
            "fixture" to id, "plannedPerAttempt" to 12, "invalidFirstAttempt" to
                if (id in setOf("single-12", "persistent-12")) 1 else 0,
            "networkProbePerformed" to false, "productionLearningWriter" to "none",
        )))
}
