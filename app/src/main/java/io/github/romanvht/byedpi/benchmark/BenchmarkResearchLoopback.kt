package io.github.romanvht.byedpi.benchmark

import android.content.Context
import android.os.SystemClock
import io.github.romanvht.byedpi.data.Configuration
import io.github.romanvht.byedpi.lab.*
import io.github.romanvht.byedpi.services.NativeWorkerPool
import io.github.romanvht.byedpi.services.NativeWorkerUnavailable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

internal enum class ResearchLoopbackMode(val expectedOutcome: ResearchOutcome, val expectedPhase: ResearchPhase) {
    ANALYZE(ResearchOutcome.MANUAL_COMPLETE, ResearchPhase.MANUAL),
    CREATE(ResearchOutcome.TARGET, ResearchPhase.VALIDATION),
    IMPROVE(ResearchOutcome.BUDGET, ResearchPhase.COMPARISON),
}

internal const val RESEARCH_LOOPBACK_PROBE_LIMIT = 12

private class LoopbackProofRejected(val phase: ResearchPhase, val evidence: LocalSocksResult) : IllegalStateException()

internal fun ResearchProbe.asSingleResourceTrial(resource: ResearchResource): ResearchProbe =
    copy(url = resource.url, category = resource.category, plannedOrdinal = 1, repeatOrdinal = 1)

/** Fixed local endpoint with independent request and response checks. All reports stay in App Benchmark. */
internal suspend fun verifyResearchLoopback(context: Context, mode: ResearchLoopbackMode): Observation {
    fun checkEnvironment() {
        requireIdleWorkerBenchmark(context)
        val blocker = ResearchWorkerPolicy(true, 2).admission(productionWorkerLimits(context)).blocker
        if (blocker != null) throw BenchmarkBlocked(blocker)
    }
    checkEnvironment()
    val resource = ResearchResource("http://127.0.0.1/", "web")
    val plan = ResearchPlan(improve = mode == ResearchLoopbackMode.IMPROVE,
        baseline = if (mode == ResearchLoopbackMode.IMPROVE) "-s1" else "", seed = 854, resources = listOf(resource),
        listNames = emptyList(), profile = ResearchProfile.quick, targetPercent = 100, durationSeconds = 25,
        maxProbes = RESEARCH_LOOPBACK_PROBE_LIMIT, networkLabel = "loopback", networkHandle = 0, templates = emptyList(),
        hostLists = emptyMap(), sni = "fixture.example", manualCommands = listOf("-s1").takeIf { mode == ResearchLoopbackMode.ANALYZE },
        expert = ResearchExpert(availabilityWeight = 60, repeatabilityWeight = 40, latencyWeight = 0,
            generationSize = 3, finalistCount = 1))
    val initial = ResearchReport(UUID.randomUUID().toString(), System.currentTimeMillis(), plan)
    var checkpoint: ResearchReport? = null
    val simultaneousRequests = CompletableDeferred<Unit>()
    val arrivals = AtomicInteger()
    val overlapTimedOut = AtomicBoolean()
    var rejected: LoopbackProofRejected? = null
    val result = try {
        NativeWorkerPool.use(context, 2) { lease ->
            val runner = ResearchRunner(SystemClock::elapsedRealtime, { candidate, profile, phase, generation, resources ->
                check(resources == listOf(resource) && profile.repeats == 1)
                checkEnvironment()
                lease.runAvailable({ port ->
                    Configuration(candidate.args.isolatedArgv(port, plan.sni), "127.0.0.1", port)
                }) { worker ->
                    val local = localSocksProbe(worker.port, numericLoopback = true) {
                        if (phase == ResearchPhase.SCREENING) {
                            if (arrivals.incrementAndGet() == 2) simultaneousRequests.complete(Unit)
                            if (withTimeoutOrNull(2_000) { simultaneousRequests.await() } == null) overlapTimedOut.set(true)
                        }
                    }
                    checkEnvironment()
                    if (!local.matched || !local.probe.success || local.probe.transportDetail != "CONTROL_BODY_VERIFIED")
                        throw LoopbackProofRejected(phase, local)
                    ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                        listOf(local.probe.asSingleResourceTrial(resource)), "android-loopback", worker.pid,
                        workerTask = ResearchWorkerTask(initial.id, "$generation:$phase:${candidate.args.original}",
                            UUID.randomUUID().toString(), worker.id))
                }
            }, save = { checkpoint = it })
            runner.run(initial, screeningWorkers = 2)
        }
    } catch (unavailable: NativeWorkerUnavailable) {
        if (unavailable.code == "WORKER_POOL_BUSY") throw BenchmarkBlocked(unavailable.code)
        throw unavailable
    } catch (failure: LoopbackProofRejected) {
        rejected = failure
        checkpoint ?: initial
    }
    requireIdleWorkerBenchmark(context)
    val expected = mapOf("outcome" to mode.expectedOutcome.name, "phaseObserved" to true, "checkpointConsistent" to true,
        "actualSamples" to true, "concurrentEndpointRequests" to !result.isManual, "cleanupConfirmed" to true)
    val actual = mapOf("outcome" to result.outcome?.name, "phaseObserved" to result.measurements.any { it.phase == mode.expectedPhase },
        "checkpointConsistent" to (result == checkpoint && result.measurements.size == result.probesUsed &&
            result.probesUsed <= RESEARCH_LOOPBACK_PROBE_LIMIT),
        "actualSamples" to (rejected == null && result.measurements.isNotEmpty() && result.measurements.all {
            it.workerTask != null && it.routeReceipt == null && result.assessment(it).validity == MeasurementValidity.VALID
        }),
        "concurrentEndpointRequests" to (simultaneousRequests.isCompleted && !overlapTimedOut.get()),
        "cleanupConfirmed" to NativeWorkerPool.cleanupConfirmed)
    val input = mapOf("mode" to mode.name, "runId" to result.id, "elapsedMs" to result.elapsedMs, "reservedProbes" to result.reservedProbes,
        "probes" to result.measurements.map { sample -> mapOf("phase" to sample.phase.name, "attempt" to sample.workerTask?.attemptId,
            "worker" to sample.workerTask?.workerInstanceId, "pid" to sample.activePid, "latencyMs" to sample.medianMs) },
        "rejectedProbe" to rejected?.let { rejection ->
            val probe = rejection.evidence.probe
            mapOf("phase" to rejection.phase.name, "endpointMatched" to rejection.evidence.matched,
                "stage" to probe.pathStage?.name, "failure" to probe.failure?.name, "detail" to probe.transportDetail,
                "socksReplyCode" to probe.socksReplyCode, "elapsedMs" to probe.elapsedMs, "deadlineMs" to probe.deadlineMs)
        })
    return Observation("engine.research-loopback.v2", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
        benchmarkJson.toJsonTree(input), mapOf("scope" to "ANDROID_LOOPBACK", "externalRouteVerified" to false, "workingMemoryWritten" to false))
}
