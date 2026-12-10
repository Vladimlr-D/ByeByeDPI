package io.github.romanvht.byedpi.benchmark

import android.content.Context
import io.github.romanvht.byedpi.data.Configuration
import io.github.romanvht.byedpi.lab.*
import io.github.romanvht.byedpi.services.NativeWorkerPool
import io.github.romanvht.byedpi.services.NativeWorkerUnavailable

/** Real native worker/HTTP I/O, but only to a bounded, controlled local fixture. */
internal suspend fun verifyExactObjectAdapter(context: Context): Observation {
    fun checkEnvironment() {
        requireIdleWorkerBenchmark(context)
        ResearchWorkerPolicy(true, 1).admission(productionWorkerLimits(context)).blocker?.let {
            throw BenchmarkBlocked(it)
        }
    }
    checkEnvironment()
    val samples = try {
        NativeWorkerPool.use(context, 1) { lease ->
            LocalExactObjectFixture.entries.map { fixture ->
                checkEnvironment()
                lease.runAvailable({ port ->
                    Configuration(StrategyArguments.parse("").isolatedArgv(port, "fixture.example"), "127.0.0.1", port)
                }) { worker ->
                    val observed = localSocksProbe(worker.port, exactFixture = fixture)
                    checkEnvironment()
                    Triple(fixture, observed, worker.id)
                }
            }
        }
    } catch (unavailable: NativeWorkerUnavailable) {
        if (unavailable.code == "WORKER_POOL_BUSY") throw BenchmarkBlocked(unavailable.code)
        throw unavailable
    }
    checkEnvironment()
    val results = samples.associate { (fixture, result, _) -> fixture to result }
    val genuine = results.getValue(LocalExactObjectFixture.GENUINE).probe
    val wrong = results.getValue(LocalExactObjectFixture.WRONG_BODY).probe
    val missing = results.getValue(LocalExactObjectFixture.NOT_FOUND).probe
    val expected = mapOf("requestsMatched" to true, "separateAttempts" to true,
        "genuineVerified" to true, "wrongBodyRejected" to true, "missingRejected" to true,
        "boundContracts" to true, "identityAssigned" to true, "cleanupConfirmed" to true)
    val actual = mapOf("requestsMatched" to samples.all { it.second.matched },
        "separateAttempts" to (samples.map { it.third }.distinct().size == samples.size),
        "genuineVerified" to (genuine.success && genuine.verifiedBodyBytes == 4 &&
            genuine.verifiedBodySha256 == "230d8358dc8e8890b4c58deeb62912ee2f20357ae92a5cc861b98e68fe31acb5"),
        "wrongBodyRejected" to (!wrong.success && wrong.statusCode == 200 && wrong.transportDetail == "CONTROL_BODY_HASH" &&
            wrong.verifiedBodySha256 == null),
        "missingRejected" to (!missing.success && missing.statusCode == 404 && missing.failure == ProbeFailure.HTTP_STATUS &&
            missing.verifiedBodySha256 == null),
        "boundContracts" to samples.all { it.second.probe.objectContractFingerprint?.matches(Regex("[a-f0-9]{64}")) == true },
        "identityAssigned" to samples.all { it.second.probe.plannedOrdinal == 1 && it.second.probe.repeatOrdinal == 1 &&
            it.second.probe.deadlineMs == 3000 },
        "cleanupConfirmed" to NativeWorkerPool.cleanupConfirmed)
    val input = samples.map { (fixture, result, worker) ->
        val probe = result.probe
        mapOf("fixture" to fixture.name, "workerId" to worker, "endpointMatched" to result.matched,
            "elapsedMs" to probe.elapsedMs, "httpStatus" to probe.statusCode, "failure" to probe.failure?.name,
            "detail" to probe.transportDetail, "verifiedBodyBytes" to probe.verifiedBodyBytes,
            "verifiedBodySha256" to probe.verifiedBodySha256, "objectFingerprint" to probe.objectContractFingerprint,
            "endpointRxBytes" to result.endpointRxBytes, "endpointTxBytes" to result.endpointTxBytes)
    }
    return Observation("engine.exact-object-loopback.v1", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
        benchmarkJson.toJsonTree(input), mapOf("scope" to "ANDROID_LOOPBACK", "externalRouteVerified" to false,
            "appFunctionVerified" to false, "workingMemoryWritten" to false))
}
