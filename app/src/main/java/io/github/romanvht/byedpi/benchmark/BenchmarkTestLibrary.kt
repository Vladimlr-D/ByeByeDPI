package io.github.romanvht.byedpi.benchmark

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.github.romanvht.byedpi.lab.*
import io.github.romanvht.byedpi.diagnostics.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.UUID

/** Inputs are selected from app assets. Scenario data cannot define an oracle or supply an executable target. */
internal class BenchmarkTestLibrary(
    private val asset: (String) -> InputStream,
    private val verifyListener: suspend () -> Observation = { throw BenchmarkBlocked("ANDROID_WORKER_REQUIRED") },
    private val observeMorphe: suspend (BenchmarkStep) -> Observation = { throw BenchmarkBlocked("USER_OBSERVATION_REQUIRED") },
    private val verifyCheckpoint: suspend (BenchmarkSandbox) -> Observation = { throw BenchmarkBlocked("ANDROID_CHECKPOINT_STORE_REQUIRED") },
    private val verifyWorkers: suspend (Int) -> Observation = { throw BenchmarkBlocked("ANDROID_WORKER_REQUIRED") },
    private val verifyManualWorkers: suspend (Int) -> Observation = { throw BenchmarkBlocked("ANDROID_WORKER_REQUIRED") },
    private val verifyPairedMemory: suspend (BenchmarkSandbox) -> Observation = { throw BenchmarkBlocked("MEMORY_ADAPTER_REQUIRED") },
    private val verifyResearchModes: suspend (ResearchLoopbackMode) -> Observation = { throw BenchmarkBlocked("ANDROID_WORKER_REQUIRED") },
    private val verifyExactObjectLoopback: suspend () -> Observation = { throw BenchmarkBlocked("ANDROID_WORKER_REQUIRED") },
    // Preserve the established trailing-lambda Memory callback contract.
    private val verifyMemory: suspend (BenchmarkSandbox) -> Observation = { throw BenchmarkBlocked("MEMORY_ADAPTER_REQUIRED") },
) {
    suspend fun execute(capability: BenchmarkCapability, step: BenchmarkStep, sandbox: BenchmarkSandbox): Observation =
        when (capability) {
            BenchmarkCapability.SCORING -> score(fixture(step), step.params.string("fixtureId"))
            BenchmarkCapability.FUNCTIONAL_SCORING -> verifyFunctionalScoringV5()
            BenchmarkCapability.EVIDENCE_GATE -> verifyEvidenceGate()
            BenchmarkCapability.PAIRED_SCORING -> verifyPairedScoringContract()
            BenchmarkCapability.EVOLUTION_CONTRACT -> verifyEvolutionContract(EvolutionComparisonMode.valueOf(step.params.string("mode")))
            BenchmarkCapability.EVOLUTION_EXECUTION -> executeEvolutionHoldout(EvolutionComparisonMode.valueOf(step.params.string("mode")))
            BenchmarkCapability.WHITELIST -> whitelist(fixture(step))
            BenchmarkCapability.ISOLATION -> sandbox.verifyIsolation()
            BenchmarkCapability.LISTENER -> verifyListener()
            BenchmarkCapability.WORKER_ISOLATION -> verifyWorkers(step.params.string("levelId").toInt())
            BenchmarkCapability.MANUAL_WORKER_ISOLATION -> verifyManualWorkers(step.params.string("levelId").toInt())
            BenchmarkCapability.RESEARCH_LOOPBACK -> verifyResearchModes(ResearchLoopbackMode.valueOf(step.params.string("mode")))
            BenchmarkCapability.EXACT_OBJECT_LOOPBACK -> verifyExactObjectLoopback()
            BenchmarkCapability.REPORT -> BenchmarkReport.verifyTestArchive()
            BenchmarkCapability.CRASH_CAPSULE -> verifyCrashCapsule(sandbox)
            BenchmarkCapability.CHECKPOINT -> verifyCheckpoint(sandbox)
            BenchmarkCapability.JOURNAL -> verifyJournalRecovery(sandbox)
            BenchmarkCapability.MEMORY -> verifyMemory(sandbox)
            BenchmarkCapability.PAIRED_MEMORY -> verifyPairedMemory(sandbox)
            BenchmarkCapability.DNS -> dns()
            BenchmarkCapability.PARSER -> parser()
            BenchmarkCapability.RECOVERY -> researchRecoveryFixture(step.params.string("fixtureId"))
            BenchmarkCapability.MORPHE -> observeMorphe(step)
            else -> throw BenchmarkBlocked(capability.reason ?: "HANDLER_UNAVAILABLE")
        }

    private fun verifyFunctionalScoringV5(): Observation {
        val profile = FunctionalProfile("benchmark-video-fixture", 1, listOf(
            FunctionalScenarioSpec("playback", 50, true, 2),
            FunctionalScenarioSpec("feed", 20, true, 2),
            FunctionalScenarioSpec("images", 15, false, 2),
            FunctionalScenarioSpec("seek", 15, true, 2),
            FunctionalScenarioSpec("extension", 0, false, 2),
        ))
        val all = profile.scenarios.flatMap { spec -> (1..spec.plannedBlocks).map { block ->
            FunctionalObservation(spec.id, block,
                if (spec.weight == 0) FunctionalOutcome.FAILURE else FunctionalOutcome.SUCCESS)
        } }
        val weak = all.map { if (it.scenarioId == "playback" && it.block == 2)
            it.copy(outcome = FunctionalOutcome.FAILURE) else it }
        val reachable = all.map { if (it.scenarioId == "playback" && it.block == 2)
            it.copy(outcome = FunctionalOutcome.REACHABLE_ONLY) else it }
        val full = assessFunctionalQuality(profile, all)
        val partial = assessFunctionalQuality(profile, reachable)
        val degraded = assessFunctionalQuality(profile, weak)
        val replay = assessFunctionalQuality(profile, all + all.first())
        val rawStatus = ResearchProbe("https://fixture.invalid/", "web", 100, false, statusCode = 404,
            failure = ProbeFailure.HTTP_STATUS, pathStage = ResearchPathStage.DESTINATION_HTTP, socksReplyCode = 0,
            transportDetail = "HTTP_STATUS_OUTSIDE_CONTRACT")
        val response = endpointObservations(listOf(rawStatus))
        val expected = mapOf("fullQuality" to 100.0, "extensionQuality" to 0.0, "degradedQuality" to 75.0,
            "criticalSatisfied" to false, "reachableQuality" to null, "qualifiedBlocks" to 7, "plannedBlocks" to 8,
            "replayRejected" to true, "replayQuality" to null, "httpResponseRate" to 100.0, "httpContractSuccess" to false)
        val actual = mapOf("fullQuality" to full.qualityPercent,
            "extensionQuality" to full.scenarios.last().successPercent, "degradedQuality" to degraded.qualityPercent,
            "criticalSatisfied" to degraded.criticalSatisfied, "reachableQuality" to partial.qualityPercent,
            "qualifiedBlocks" to partial.requiredBlocksQualified, "plannedBlocks" to partial.requiredBlocksPlanned,
            "replayRejected" to replay.structuralError, "replayQuality" to replay.qualityPercent,
            "httpResponseRate" to response?.responseRate, "httpContractSuccess" to rawStatus.success)
        return Observation("scoring.functional-v5.v1", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
            benchmarkJson.toJsonTree(mapOf("profile" to profile, "complete" to all, "degraded" to weak,
                "reachableOnly" to reachable, "duplicate" to all + all.first(), "rawStatus" to rawStatus)),
            mapOf("scope" to "CONTROLLED_FIXTURE", "scoringMode" to "V5_SHADOW", "externalRouteVerified" to false,
                "appFunctionVerified" to false, "workingMemoryWritten" to false))
    }

    private fun verifyEvidenceGate(): Observation {
        fun id() = UUID.randomUUID().toString()
        val target = ResearchResource("https://control.invalid/", "core")
        val profile = ResearchProfile.quick.copy(repeats = 2)
        val plan = ResearchPlan(false, "", 1, listOf(target), emptyList(), profile, 90, 60, 2,
            "fixture", 7, emptyList(), emptyMap(), "")
        val report = ResearchReport(id(), 0, plan)
        val task = ResearchWorkerTask(report.id, id(), id(), id())
        val origin = ResearchMeasurementOrigin(1, "0000000", id())
        val success = ResearchProbe(target.url, target.category, 20, true, 200,
            pathStage = ResearchPathStage.DESTINATION_HTTP, socksReplyCode = 0, plannedOrdinal = 1, repeatOrdinal = 1,
            deadlineMs = 3000, transportDetail = "HTTP_SAMPLE_VERIFIED")
        val failure = success.copy(elapsedMs = 3000, success = false, statusCode = null, failure = ProbeFailure.TIMEOUT,
            plannedOrdinal = 2, repeatOrdinal = 2, transportDetail = "PROBE_DEADLINE")
        val unverified = ResearchMeasurement("-s1", null, 1, ResearchPhase.COMPARISON, profile, listOf(success, failure),
            "fixture", 17, plan.resources, ADAPTIVE_SCORING_VERSION, task, origin)
        val payload = knowledgeDigest("controlled-test-content")
        val observer = id()
        val before = ResearchControlWitness(id(), observer, 10, knowledgeDigest("controlled-route"), 200, 23, payload)
        val control = ResearchControlTrail(knowledgeDigest("controlled-contract"), 23, payload, 12, 14,
            before, before.copy(id = id(), elapsedMs = 16))
        val proof = ResearchRouteReceipt(task, origin, plan.networkHandle, id(), unverified.appliedStrategyHash(), control)
        val row = unverified.copy(routeReceipt = proof)
        val stale = row.copy(routeReceipt = proof.copy(task = task.copy(attemptId = id())))
        val wrongNetwork = report.copy(plan = plan.copy(networkHandle = 8))
        val drift = row.copy(routeReceipt = proof.copy(control = control.copy(after = control.after.copy(routeFingerprint = knowledgeDigest("different-route")))))
        val staleControl = row.copy(routeReceipt = proof.copy(control = control.copy(after = control.after.copy(elapsedMs = 12_000))))
        val wrongStrategy = row.copy(engine = "different applied arguments")
        val incomplete = row.copy(probes = listOf(success))
        val expected = mapOf("matched" to listOf("VALID_SUCCESS", "VALID_FAILURE"), "unverified" to listOf("INVALID", "INVALID"),
            "staleAttempt" to listOf("INVALID", "INVALID"), "wrongNetwork" to listOf("INVALID", "INVALID"),
            "wrongStrategy" to listOf("INVALID", "INVALID"), "drift" to listOf("INVALID", "INVALID"),
            "expiredControl" to listOf("INVALID", "INVALID"), "incomplete" to listOf("INVALID"), "unverifiedScoring" to false)
        val actual = mapOf("matched" to row.evidenceOutcomes(report), "unverified" to unverified.evidenceOutcomes(report),
            "staleAttempt" to stale.evidenceOutcomes(report), "wrongNetwork" to row.evidenceOutcomes(wrongNetwork),
            "wrongStrategy" to wrongStrategy.evidenceOutcomes(report), "drift" to drift.evidenceOutcomes(report),
            "expiredControl" to staleControl.evidenceOutcomes(report), "incomplete" to incomplete.evidenceOutcomes(report), "unverifiedScoring" to (report.assessment(unverified).networkRating != null))
        return Observation("scoring.evidence-gate.v1", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
            input = benchmarkJson.toJsonTree(mapOf("sampleCount" to 2, "deadlineMs" to 3000)),
            metadata = mapOf("scope" to "CONTROLLED_FIXTURE", "externalRouteVerified" to false, "workingMemoryWritten" to false))
    }

    private fun verifyCrashCapsule(sandbox: BenchmarkSandbox): Observation {
        val directory = sandbox.crashEvidenceDirectory()
        val store = CrashEvidence(directory)
        store.prepare()
        val id = UUID.randomUUID().toString()
        val sample = "https://private.example/path?token=capsule-marker"
        val issue = IllegalStateException("The specified child already has a parent", IllegalArgumentException(sample))
        val breadcrumb = EntryBreadcrumb(id, ResearchEntry.REPORT, EntryMilestone.REPORT_BIND, 0)
        val safeBuild = DiagnosticBuild("controlled", 0, null, RESEARCH_CORE_VERSION,
            ADAPTIVE_SCORING_VERSION, KnowledgePackageCodec.SCHEMA)
        val capsule = CrashCapsule(1, id, safeBuild, id, 0, "BENCHMARK", 0, 0, false, listOf(breadcrumb), issue.crashTrace())
        val saved = store.record(capsule)
        val restored = CrashEvidence(directory).snapshot().singleOrNull()
        val expected = mapOf("persisted" to true, "identityPreserved" to true, "viewOwnershipClassified" to true,
            "privateMessageOmitted" to true, "unavailableStoreRejected" to true)
        val actual = mapOf("persisted" to saved, "identityPreserved" to (restored == capsule),
            "viewOwnershipClassified" to (restored?.errors?.firstOrNull()?.messageCode == "VIEW_ALREADY_ATTACHED"),
            "privateMessageOmitted" to (saved && !directory.resolve("$id.json").readText().contains(sample)),
            "unavailableStoreRejected" to !CrashEvidence(directory.resolve("missing")).record(capsule))
        return Observation("reliability.crash-capsule.v1", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
            input = benchmarkJson.toJsonTree(mapOf("operation" to "REPORT_BIND", "fault" to "VIEW_ALREADY_ATTACHED")),
            metadata = mapOf("source" to "CONTROLLED_EXCEPTION", "scope" to "BENCHMARK_SCRATCH", "terminatedProcess" to false))
    }

    private suspend fun verifyJournalRecovery(sandbox: BenchmarkSandbox): Observation = withContext(Dispatchers.IO) {
        val directory = sandbox.journalDirectory()
        val build = DiagnosticBuild("benchmark", 0, null, RESEARCH_CORE_VERSION,
            ADAPTIVE_SCORING_VERSION, KnowledgePackageCodec.SCHEMA)
        val snapshot = DiagnosticSnapshot("none", null, false, false)
        val journal = DiagnosticSessions(directory, build, { 0L }, { 0L }, { snapshot })
        val session = journal.begin(DiagnosticOrigin.BENCHMARK)
        val committed = directory.resolve("${session.sessionId}.json")
        val before = committed.readBytes()
        val blockedPath = directory.resolve("${session.sessionId}.json.pending")
        check(blockedPath.mkdir())
        val fault = try {
            runCatching { journal.append(session.sessionId, DiagnosticCategory.GENERAL,
                DiagnosticKind.RUN_STATE, DiagnosticDetails()) }.exceptionOrNull()
        } finally {
            if (blockedPath.exists()) check(blockedPath.delete())
        }
        val preserved = before.contentEquals(committed.readBytes())
        val writer = journal.recentForExport(1, 8192).writer
        val added = journal.append(session.sessionId, DiagnosticCategory.GENERAL,
            DiagnosticKind.CHECKPOINT, DiagnosticDetails(checkpointSaved = true))
        val closed = journal.close(session.sessionId)
        val expected = mapOf("rejected" to true, "previousBytesPreserved" to true, "reportedWriterFailures" to 1L,
            "checkpointRetained" to true, "closed" to true)
        val actual = mapOf("rejected" to (fault is java.io.IOException), "previousBytesPreserved" to preserved,
            "reportedWriterFailures" to writer.failures["ATOMIC_WRITE_FAILED"],
            "checkpointRetained" to (added && closed?.events?.any { it.kind == DiagnosticKind.CHECKPOINT } == true),
            "closed" to (closed?.closedAt != null))
        Observation("reliability.journal-recovery.v1", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
            input = benchmarkJson.toJsonTree(mapOf("fault" to "TEMP_PATH_IS_DIRECTORY")),
            metadata = mapOf("scope" to "BENCHMARK_SCRATCH", "protectedStoresWritten" to false))
    }

    private fun fixture(step: BenchmarkStep): JsonObject =
        asset("${step.params.string("fixtureId")}.json").bufferedReader(Charsets.UTF_8).use {
            JsonParser.parseReader(it).asJsonObject
        }

    private fun score(fixture: JsonObject, id: String): Observation {
        val groups = fixture.getAsJsonArray("resources").map { it.asJsonObject }
        val resources = groups.map { ResearchResource("https://${it.string("id").lowercase()}.example", "core") }
        val probes = groups.zip(resources).flatMap { (group, resource) ->
            group.getAsJsonArray("probes").map { sample ->
                val row = sample.asJsonObject
                val type = row.string("status")
                ResearchProbe(resource.url, resource.category,
                    row.get("latencyMs").takeUnless(JsonElement::isJsonNull)?.asLong ?: 0L,
                    type == "success", failure = when (type) {
                        "infrastructure_error" -> ProbeFailure.SOCKS
                        "valid_failure" -> ProbeFailure.HTTP_STATUS
                        else -> null
                    })
            }
        }
        val repeats = groups.first().getAsJsonArray("probes").size()
        val profile = ResearchProfile.quick.copy(repeats = repeats)
        val plan = ResearchPlan(false, "", 1, resources, emptyList(), profile, 90, 60, 100,
            "fixture", 0, emptyList(), emptyMap(), "fixture.example")
        val measurement = ResearchMeasurement("-s1", null, 1, ResearchPhase.VALIDATION, profile, probes,
            "fixture", 0, resources, ADAPTIVE_SCORING_VERSION)
        val report = ResearchReport("fixture", 0, plan)
        val assessment = report.assessment(measurement)
        val eligible = strategyKnowledge(measurement, report, "70a4ca5d-4825-4698-a18c-c1b51e8cf85d", 0, 0) != null
        val expected = fixture.getAsJsonObject("expected").deepCopy().apply {
            // Frozen oracle for nearest-rank P95 on the nine successful observations.
            if (id == "scoring-mixed-01") addProperty("p95Ms", 90)
        }
        val candidates = mapOf(
            "resourceCount" to assessment.resourceCount, "plannedProbes" to repeats * resources.size,
            "completedProbes" to assessment.totalProbes, "successfulProbes" to assessment.successfulProbes,
            "stableResources" to assessment.consistentlyReached, "availableResources" to assessment.reachedResources,
            "stabilityPercent" to assessment.stability, "availabilityPercent" to assessment.availability,
            "probeSuccessPercent" to assessment.successfulTrialRate, "p50Ms" to assessment.latencyP50Ms,
            "p95Ms" to assessment.latencyP95Ms, "learningEligible" to eligible,
        )
        val actual = candidates.filterKeys(expected::has)
        val testId = if (id == "scoring-mixed-01") "scoring.mixed.v1" else "scoring.invalid.v1"
        return Observation(testId, expected, benchmarkJson.toJsonTree(actual), fixture,
            mapOf("scoringVersion" to ADAPTIVE_SCORING_VERSION, "quantile" to "nearest_rank", "latencyUnit" to "ms",
                "writeTarget" to "none", "sampleSize" to assessment.successfulProbes))
    }

    private fun whitelist(fixture: JsonObject): Observation {
        val entries = fixture.getAsJsonObject("groups")
        val shape = listOf("A", "B", "C").map { entries.getAsJsonObject(it) }
        val groups = shape.mapIndexed { index, group ->
            DiagnosticGroup(List(group.get("total").asInt) { "https://group-$index-$it.example" })
        }
        val samples = groups.flatMapIndexed { index, group ->
            group.resources.mapIndexed { resourceIndex, url ->
                val probe = if (resourceIndex < shape[index].get("available").asInt) {
                    ProbeResult(mapOf(ProbeStage.TLS to 5L), status = 200, addressPrefix = "fixture-${resourceIndex % 6}")
                } else ProbeResult(emptyMap(), failedStage = ProbeStage.TCP, error = ProbeError.TIMEOUT)
                DiagnosticSample(index, url, 1, probe)
            }
        }
        val route = DiagnosticRoute(DiagnosticTransport.WIFI, null, fixture.flag("routeVerified"), emptyList(), false)
        val diagnostic = DiagnosticRun(0, route, groups, 1, 5000, 0, ProbeStage.HTTP, ALLOWLIST_PRESET_VERSION,
            samples, DiagnosticExit.DONE, ALLOWLIST_CLASSIFIER_V2)
        val finding = classifyAllowlist(diagnostic)
        val actual = mapOf("classification" to when (finding) {
            AllowlistFinding.REACHABLE -> "not_detected"
            else -> finding.name.lowercase()
        }, "available" to samples.count { it.result.authenticatedReachability() }, "total" to samples.size,
            "requiresFullConfirmationOfPresence" to (finding != AllowlistFinding.REACHABLE))
        return Observation("whitelist.clear.v1", fixture.get("expected"), benchmarkJson.toJsonTree(actual), fixture,
            mapOf("classifierVersion" to ALLOWLIST_CLASSIFIER_V2, "physicalNetwork" to false))
    }

    private fun dns(): Observation {
        val outcomes = listOf(10L to DnsOutcome.ADDRESS, 90L to DnsOutcome.ADDRESS, 3000L to DnsOutcome.TIMEOUT,
            1L to DnsOutcome.ADDRESS)
        val samples = outcomes.mapIndexed { index, (delay, result) ->
            DnsObservation("offline", "fixture.example", DnsQueryType.A, index + 1, index == 3, result, delay)
        }
        val result = DnsSummary.measured(samples)
        val expected = mapOf("measured" to 3, "responses" to 2, "p50" to 10, "p95" to 90)
        val actual = mapOf("measured" to result.measurements.size, "responses" to result.protocolResponses,
            "p50" to result.latency?.p50Ms, "p95" to result.latency?.p95Ms)
        return Observation("dns.statistics.v1", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
            benchmarkJson.toJsonTree(samples))
    }

    private fun parser(): Observation {
        val source = "-d1 -s6+s -s15+s -s20+s -s30+s"
        val args = StrategyArguments.parse(source)
        val expected = mapOf("source" to source, "tail" to listOf("-d", "1", "-s", "6+s", "-s", "15+s", "-s", "20+s", "-s", "30+s"))
        val actual = mapOf("source" to args.original, "tail" to args.isolatedArgv(10222, "fixture.example").takeLast(10))
        return Observation("engine.parser.v1", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
            benchmarkJson.toJsonTree(mapOf("args" to source, "socketOpened" to false)))
    }
}

internal data class Observation(
    val testId: String,
    val expected: JsonElement,
    val actual: JsonElement,
    val input: JsonElement,
    val metadata: Map<String, Any> = emptyMap(),
)

internal class BenchmarkBlocked(val code: String) : RuntimeException(code)
