package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import io.github.romanvht.byedpi.services.ResearchStartResult
import io.github.romanvht.byedpi.services.researchStartBlocker
import org.junit.Assert.*
import org.junit.Test

class ResearchRunnerTest {
    private val plan = ResearchPlan(
        improve = false, baseline = "", seed = 854,
        resources = listOf(ResearchResource("https://example.org/", "web")),
        listNames = listOf("Control"), profile = ResearchProfile.quick, targetPercent = 100,
        durationSeconds = 10, maxProbes = 30, networkLabel = "test", networkHandle = 33,
        templates = emptyList(), hostLists = emptyMap(), sni = "example.org",
    )

    @Test fun accountingSeparatesRestoredRowsCommittedSegmentAndRejectedObservations() {
        fun row(phase: ResearchPhase, count: Int, attempt: String) = ResearchMeasurement(
            "-s1", null, 1, phase, ResearchProfile.quick,
            List(count) { ResearchProbe("https://example.org/", "web", 7, true) },
            "test", 12, workerTask = ResearchWorkerTask("run", attempt, attempt, "worker"))
        val before = report().copy(measurements = listOf(row(ResearchPhase.SCREENING, 232, "prior")), reservedProbes = 300)
        val tracker = ResearchAttemptProgressTracker(before.probesUsed.toLong(), before.reservedProbes.toLong())
        val current = listOf(row(ResearchPhase.SCREENING, 232, "screen"),
            row(ResearchPhase.COMPARISON, 87, "compare"),
            row(ResearchPhase.VALIDATION, 145, "v1"),
            row(ResearchPhase.VALIDATION, 145, "v2"),
            row(ResearchPhase.VALIDATION, 145, "v3"))
        for (measurement in current) {
            val id = checkNotNull(measurement.workerTask).attemptId
            tracker.begin(id, measurement.total)
            repeat(measurement.total) { tracker.observed(id) }
            tracker.finish(id)
        }
        tracker.begin("rejected", 145)
        repeat(142) { tracker.observed("rejected") }
        tracker.finish("rejected")
        val end = before.copy(measurements = before.measurements + current, reservedProbes = 5516)
        val accounting = end.probeAccounting(tracker.snapshot())
        assertEquals(986L, accounting.committedTotal)
        assertEquals(232L, accounting.committedAtSegmentStart)
        assertEquals(754L, accounting.committedInSegment)
        assertEquals(896L, accounting.observedInSegment)
        assertEquals(142L, accounting.observedMinusCommittedInSegment)
        assertEquals(5216L, accounting.reservedInSegment)
        assertEquals(mapOf("SCREENING" to 464L, "COMPARISON" to 87L, "VALIDATION" to 435L), accounting.committedByPhase)
        assertEquals(0, accounting.duplicateAttemptRows)
        assertEquals(1, end.copy(measurements = end.measurements + current.first()).probeAccounting(null).duplicateAttemptRows)
        assertNull(end.probeAccounting(null).committedInSegment)
    }

    @Test fun resumeSeparatesBusyOrUnavailableFromActualNetworkChange() {
        val same = ResearchConnection(33, "Wi-Fi", null)
        assertNull(researchStartBlocker(plan, false, same))
        assertEquals(ResearchStartResult.BUSY, researchStartBlocker(plan, true, same))
        assertEquals(ResearchStartResult.NETWORK_UNAVAILABLE, researchStartBlocker(plan, false, null))
        assertEquals(ResearchStartResult.NETWORK_CHANGED, researchStartBlocker(plan, false, same.copy(handle = 44)))
        assertEquals(ResearchStartResult.INVALID_WORKER_POLICY,
            researchStartBlocker(plan.copy(workerPolicy = ResearchWorkerPolicy(true, 9)), false, same))
    }

    @Test fun concurrentScreeningCommitsIndependentSuccessBeforeReportingWorkerFailure() = runBlocking {
        val bothStarted = CompletableDeferred<Unit>()
        val faultRecorded = CompletableDeferred<Unit>()
        val entered = mutableListOf<String>()
        val checkpoints = mutableListOf<ResearchReport>()
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
            if (phase == ResearchPhase.SCREENING) {
                entered.add(candidate.args.original)
                if (entered.size == 2) bothStarted.complete(Unit)
                bothStarted.await()
                if (candidate.args.original == entered.first()) {
                    throw ResearchBatchFault(ResearchTransportIssue(ResearchPathStage.SOCKS_CONNECT,
                        "CONTROLLED_FAILURE", 1, 1, 1, false))
                }
                faultRecorded.await()
            }
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                resources.map { ResearchProbe(it.url, it.category, 3, true) }, "applied", 100,
                workerTask = ResearchWorkerTask("run", candidate.args.original, "attempt-${entered.size}-$phase", "slot"))
        }, {
            checkpoints.add(it)
            if (it.lastTransportIssue?.reason == "CONTROLLED_FAILURE") faultRecorded.complete(Unit)
        })
        val stopped = withTimeout(3_000) { runCatching { runner.run(report(), screeningWorkers = 2) }.exceptionOrNull() }
        assertTrue(stopped is ResearchBatchFault)
        assertEquals(2, entered.distinct().size)
        val last = checkpoints.last()
        assertEquals(entered.last(), last.measurements.single { it.phase == ResearchPhase.SCREENING }.command)
        assertEquals("CONTROLLED_FAILURE", last.lastTransportIssue?.reason)
        assertEquals(3, last.reservedProbes)
    }

    @Test fun aFreeWorkerCanStartTheNextTaskWhileAnotherWorkerIsStillBusy() = runBlocking {
        val thirdStarted = CompletableDeferred<Unit>()
        val order = mutableListOf<String>()
        var started = 0
        var inFlight = 0
        var peak = 0
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
            if (phase == ResearchPhase.SCREENING) {
                val slot = ++started
                peak = maxOf(peak, ++inFlight)
                order += "start:$slot"
                try {
                    if (slot == 1) thirdStarted.await()
                    if (slot == 3) thirdStarted.complete(Unit)
                } finally {
                    order += "end:$slot"
                    inFlight--
                }
            }
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                resources.map { ResearchProbe(it.url, it.category, 3, true) }, "fixture", 321)
        }, save = {})
        val result = withTimeout(3_000) { runner.run(report(), screeningWorkers = 2) }
        assertEquals(2, peak)
        assertTrue(order.indexOf("start:3") < order.indexOf("end:1"))
        assertEquals(0, inFlight)
        val screened = result.measurements.filter { it.phase == ResearchPhase.SCREENING }
        assertEquals(screened.size, screened.map(ResearchMeasurement::command).distinct().size)
        assertEquals(ResearchOutcome.TARGET, result.outcome)
    }

    @Test fun duplicateWorkerAttemptCannotProduceAnotherAcceptedMeasurement() = runBlocking {
        val saved = mutableListOf<ResearchReport>()
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                resources.map { ResearchProbe(it.url, it.category, 3, true) }, "applied", 100,
                workerTask = ResearchWorkerTask("run", candidate.args.original, "same-attempt", "slot"))
        }, { saved.add(it) })
        assertTrue(runCatching { runner.run(report()) }.exceptionOrNull() is IllegalStateException)
        assertEquals(1, saved.last().measurements.size)
    }

    @Test fun repeatedLocalConnectTimeoutDoesNotStopOtherSearchWorkOrEnterScoring() = runBlocking {
        for (workers in listOf(1, 2)) {
            val attempts = mutableMapOf<Pair<ResearchPhase, String>, Int>()
            var affectedCandidate: String? = null
            var recoveries = 0
            val retryStarts = mutableListOf<Pair<ResearchPhase, String>>()
            val initial = report().copy(plan = plan.copy(maxProbes = 40,
                resources = plan.resources + ResearchResource("https://other.invalid/", "web")))
            val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
                if (phase == ResearchPhase.SCREENING && affectedCandidate == null) affectedCandidate = candidate.args.original
                val key = phase to candidate.args.original
                attempts[key] = attempts.getOrDefault(key, 0) + 1
                if (phase == ResearchPhase.CONTROL || phase == ResearchPhase.SCREENING && candidate.args.original == affectedCandidate) {
                    throw ResearchBatchFault(ResearchTransportIssue(ResearchPathStage.SOCKS_CONNECT,
                        "SOCKS_BATCH", 2, 1, 2, true, isolatedConnectTimeout = true))
                }
                ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                    resources.map { ResearchProbe(it.url, it.category, 3, true) }, "fixture", 321)
            }, save = {}, runRouteControl = true, recoverTransport = { recoveries++ },
                onRetryStarted = { candidate, phase, _ -> retryStarts.add(phase to candidate.args.original) })
            val result = runner.run(initial, screeningWorkers = workers)
            assertEquals(ResearchOutcome.TARGET, result.outcome)
            assertEquals(2, attempts.getValue(ResearchPhase.CONTROL to ""))
            assertEquals(2, attempts.getValue(ResearchPhase.SCREENING to checkNotNull(affectedCandidate)))
            assertEquals(2, recoveries)
            assertEquals(listOf(ResearchPhase.CONTROL to "", ResearchPhase.SCREENING to checkNotNull(affectedCandidate)), retryStarts)
            assertTrue(result.measurements.none { it.phase == ResearchPhase.CONTROL || it.command == affectedCandidate })
            assertEquals(result.probesUsed + 8, result.reservedProbes)
            assertEquals("SOCKS_BATCH", result.lastTransportIssue?.reason)
        }
    }

    @Test fun adaptiveScreeningSkipsOnlyReferenceVerifiedShapeRejectionWithoutRetry() = runBlocking {
        for (workers in listOf(1, 2)) {
            var affected: String? = null
            var failures = 0
            val initial = report().copy(controlMode = ResearchControlMode.ADAPTIVE,
                plan = plan.copy(maxProbes = 100, expert = ResearchExpert(finalistCount = 2)))
            val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
                if (phase == ResearchPhase.SCREENING) {
                    if (affected == null) affected = candidate.args.original
                    if (candidate.args.original == affected) {
                        failures++
                        throw ResearchBatchFault(ResearchTransportIssue(ResearchPathStage.DESTINATION_HTTP,
                            "LOCAL_CONTROL_SHAPE_REJECTED", 1, 1, 1, false,
                            isolatedRequestShapeRejected = true))
                    }
                }
                ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                    resources.flatMap { resource -> List(profile.repeats) { ResearchProbe(resource.url, resource.category, 3, true) } },
                    "fixture", 321)
            }, save = {}, recoverTransport = { error("reference-verified rejection must not retry the candidate") })
            val result = withTimeout(3_000) { runner.run(initial, screeningWorkers = workers) }
            assertEquals(1, failures)
            assertEquals(ResearchOutcome.TARGET, result.outcome)
            assertTrue(result.measurements.none { it.command == affected })
            assertTrue(result.measurements.any { it.phase == ResearchPhase.VALIDATION })
        }
    }

    @Test fun adaptiveScreeningSurvivesRepeatedIsolatedHttpControlInterruption() = runBlocking {
        var affected: String? = null
        var retries = 0
        var failed = 0
        val initial = report().copy(controlMode = ResearchControlMode.ADAPTIVE,
            plan = plan.copy(maxProbes = 100, expert = ResearchExpert(finalistCount = 2)))
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
            if (phase == ResearchPhase.SCREENING) {
                if (affected == null) affected = candidate.args.original
                if (candidate.args.original == affected) {
                    failed++
                    val probe = ResearchProbe("http://127.0.0.1/", "core", 100, false,
                        failure = ProbeFailure.RESPONSE, pathStage = ResearchPathStage.DESTINATION_HTTP,
                        socksReplyCode = 0, transportDetail = "IO_ERROR")
                    val local = LocalSocksResult(probe, false, 0, null,
                        LocalControlEndpointState.INCOMPLETE_REQUEST)
                    throw ResearchBatchFault(checkNotNull(local.preflightIssue(true)))
                }
            }
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                resources.flatMap { resource -> List(profile.repeats) { ResearchProbe(resource.url, resource.category, 3, true) } },
                "fixture", 321)
        }, save = {}, recoverTransport = { retries++ })
        val result = withTimeout(3_000) { runner.run(initial, screeningWorkers = 2) }
        assertEquals(2, failed)
        assertEquals(1, retries)
        assertEquals(ResearchOutcome.TARGET, result.outcome)
        assertTrue(result.measurements.none { it.command == affected })
        assertTrue(result.measurements.any { it.phase == ResearchPhase.VALIDATION })
        assertTrue(result.reservedProbes > result.probesUsed)
    }

    @Test fun adaptiveFinalistLocalFailureDoesNotDiscardOtherCandidates() = runBlocking {
        var affected: String? = null
        var retries = 0
        val initial = report().copy(controlMode = ResearchControlMode.ADAPTIVE,
            plan = plan.copy(maxProbes = 100, expert = ResearchExpert(finalistCount = 2)))
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
            if (phase == ResearchPhase.VALIDATION) {
                if (affected == null) affected = candidate.args.original
                if (candidate.args.original == affected) throw ResearchBatchFault(
                    ResearchTransportIssue(ResearchPathStage.LISTENER_TCP, "LOCAL_CONTROL_FAILED",
                        1, 1, 1, true, isolatedLocalPreflight = true))
            }
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                resources.flatMap { resource -> List(profile.repeats) { ResearchProbe(resource.url, resource.category, 3, true) } },
                "fixture", 321)
        }, save = {}, recoverTransport = { retries++ })
        val result = withTimeout(3_000) { runner.run(initial, screeningWorkers = 2) }
        assertEquals(1, retries)
        assertEquals(ResearchOutcome.TARGET, result.outcome)
        assertTrue(result.measurements.none { it.phase == ResearchPhase.VALIDATION && it.command == affected })
        assertTrue(result.measurements.any { it.phase == ResearchPhase.VALIDATION })
    }

    @Test fun anUnlimitedRunStopsAfterTwoGenerationsWithoutAnyUsableBatch() = runBlocking {
        val screeningGenerations = mutableSetOf<Int>()
        val initial = report().copy(plan = plan.copy(stopRules = ResearchStopRules(null, null)))
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
            if (phase == ResearchPhase.SCREENING) {
                screeningGenerations.add(generation)
                throw ResearchBatchFault(ResearchTransportIssue(ResearchPathStage.SOCKS_CONNECT,
                    "SOCKS_BATCH", 2, 1, 2, true, isolatedConnectTimeout = true))
            }
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                resources.map { ResearchProbe(it.url, it.category, 3, true) }, "fixture", 321)
        }, save = {}, recoverTransport = {})
        val failure = withTimeout(3_000) { runCatching { runner.run(initial, screeningWorkers = 2) }.exceptionOrNull() }
        assertTrue(failure is ResearchBatchFault)
        assertEquals(setOf(1, 2), screeningGenerations)
        assertTrue(checkNotNull(runner.current).measurements.all { it.phase == ResearchPhase.CONTROL })
    }

    @Test fun manualPartialResultPreservesOtherStrategiesAndNeverCountsTheRejectedBatch() = runBlocking {
        val commands = listOf("-s1", "-s2")
        val initial = report().copy(plan = plan.copy(manualCommands = commands,
            resources = plan.resources + ResearchResource("https://other.invalid/", "web")))
        val localFailures = listOf(
            ResearchTransportIssue(ResearchPathStage.SOCKS_CONNECT, "SOCKS_BATCH", 2, 1, 2, true, isolatedConnectTimeout = true),
            ResearchTransportIssue(ResearchPathStage.WORKER_START, "WORKER_EXITED_DURING_MEASUREMENT", 1, 1, 2, true),
            ResearchTransportIssue(ResearchPathStage.DESTINATION_TLS, "STANDARD_CONTROL_BEFORE_WORKER_ANDROID_TLS", 0, 0, 2,
                retryable = true, isolatedStandardControl = true),
        )
        for ((failure, failAll) in localFailures.flatMap { issue -> listOf(issue to false, issue to true) }) {
            val attempts = mutableListOf<String>()
            val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
                attempts.add(candidate.args.original)
                if (candidate.args.original == commands.first() || failAll)
                    throw ResearchBatchFault(failure)
                ResearchMeasurement(candidate.args.original, null, generation, phase, profile,
                    resources.map { ResearchProbe(it.url, it.category, 3, true) }, "fixture", 321)
            }, save = {}, recoverTransport = {})
            val result = runCatching { runner.run(initial) }
            val checkpoint = checkNotNull(runner.current)
            if (failAll) {
                assertTrue(result.exceptionOrNull() is ResearchBatchFault)
                assertEquals(0, checkpoint.probesUsed)
                assertEquals(8, checkpoint.reservedProbes)
            } else {
                assertEquals(ResearchOutcome.MANUAL_PARTIAL, result.getOrThrow().outcome)
                assertEquals(listOf("-s2"), checkpoint.measurements.map(ResearchMeasurement::command))
                assertEquals(2, checkpoint.probesUsed)
                assertEquals(6, checkpoint.reservedProbes)
            }
            assertEquals(2, attempts.count { it == commands.first() })
        }
    }

    @Test fun unattestedHttpSuccessIsDiagnosticOnlyInAutomaticAndManualRuns() = runBlocking {
        fun id() = java.util.UUID.randomUUID().toString()
        val origin = ResearchMeasurementOrigin(1836, "abcdef0", id())
        for (manual in listOf(false, true)) {
            val saved = mutableListOf<ResearchReport>()
            val initial = report().copy(plan = plan.copy(manualCommands = listOf("-s2").takeIf { manual }))
            val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
                ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                    resources.map { ResearchProbe(it.url, it.category, 3, true, statusCode = 200) }, "applied", 100,
                    workerTask = ResearchWorkerTask(initial.id, id(), id(), id()), origin = origin)
            }, { saved.add(it) }, currentMeasurementOrigin = origin)
            val fault = runCatching { runner.run(initial) }.exceptionOrNull() as ResearchBatchFault
            assertEquals("MEASUREMENT_EVIDENCE_REJECTED", fault.issue.reason)
            assertEquals(1, fault.issue.invalid)
            assertTrue(saved.all { it.measurements.isEmpty() })
            assertEquals(0, saved.last().probesUsed)
        }
    }

    @Test fun searchesBeyondTwoGenerationsAndStopsAtProbeBudget() = runBlocking {
        var clock = 0L
        val runner = runner({ clock }, { _, _ -> clock += 50; false })
        val result = runner.run(report())
        assertEquals(ResearchOutcome.BUDGET, result.outcome)
        assertTrue(result.measurements.maxOf { it.generation } > 2)
        assertEquals(plan.maxProbes, result.reservedProbes)
        assertTrue(result.confirmed.isEmpty())
    }

    @Test fun confirmsCandidateTwiceBeforeReportingTarget() = runBlocking {
        val result = runner({ 0L }, { _, phase -> phase != ResearchPhase.CONTROL }).run(report())
        assertEquals(ResearchOutcome.TARGET, result.outcome)
        assertEquals(2, result.measurements.count { it.phase == ResearchPhase.VALIDATION })
        assertEquals(1, result.confirmed.size)
    }

    @Test fun timeOnlyImprovementConfirmsOnlyCandidatesThatBeatTheOriginal() = runBlocking {
        val baseline = "-s6+s -d2+s"
        val improvePlan = plan.copy(improve = true, baseline = baseline,
            stopRules = ResearchStopRules(null, 2))
        suspend fun run(originalWorks: Boolean): ResearchReport {
            var clock = 0L
            return runner({ clock }, { candidate, phase ->
                clock += 50
                phase != ResearchPhase.CONTROL && (candidate.args.original != baseline || originalWorks)
            }).run(report().copy(plan = improvePlan))
        }
        val tied = run(true)
        assertEquals(ResearchOutcome.TIME, tied.outcome)
        assertTrue(tied.measurements.any { it.phase == ResearchPhase.VALIDATION })
        assertTrue(tied.confirmed.isEmpty())
        val improved = run(false)
        assertEquals(ResearchOutcome.TIME, improved.outcome)
        assertTrue(improved.confirmed.isNotEmpty())
        assertTrue(improved.confirmed.all { finalist ->
            val original = improved.measurements.first {
                it.command == baseline && it.generation == finalist.generation && it.phase == ResearchPhase.COMPARISON
            }
            improved.improves(finalist, original)
        })
    }

    @Test fun olderIncompleteScreeningCannotBecomeAParent() {
        val resources = listOf(ResearchResource("https://example.org/", "web"), ResearchResource("https://example.net/", "edge"))
        val researchPlan = plan.copy(resources = resources)
        val row = ResearchMeasurement("-s10+s -d20+s", null, 1, ResearchPhase.SCREENING, ResearchProfile.quick,
            listOf(ResearchProbe(resources.first().url, "web", 7, true)), "engine", 12)
        val saved = report().copy(plan = researchPlan, measurements = listOf(row))
        val next = AdaptiveSearch(researchPlan).generation(2, saved.measurements, saved::assessment)
        assertEquals(MeasurementValidity.INCOMPLETE, saved.assessment(row).validity)
        assertTrue(next.isNotEmpty())
        assertTrue(next.none { it.parent == row.command })
    }

    @Test fun elapsedBudgetCancelsAStalledMeasurement() = runBlocking {
        val result = runner({ 0L }, { _, _ -> delay(5_000); true })
            .run(report().copy(plan = plan.copy(durationSeconds = 1)))
        assertEquals(ResearchOutcome.TIME, result.outcome)
        assertTrue(result.measurements.isEmpty())
        assertEquals(1, result.reservedProbes)
    }

    @Test fun keepsExplorationSlotsEvenWithManyParentsAndTemplates() {
        val templates = (100..115).map { "-s${it}+s" }
        val search = AdaptiveSearch(plan.copy(templates = templates))
        val first = search.generation(1, emptyList())
        assertTrue(first.count { it.args.original in templates } <= 3)
        assertNotEquals(first, AdaptiveSearch(plan.copy(seed = 42, templates = templates)).generation(1, emptyList()))
        val measurements = (10..14).map {
            ResearchMeasurement("-s$it+s -d${it + 10}+s -o${it + 20}+s", null, 1, ResearchPhase.SCREENING,
                ResearchProfile.quick, listOf(ResearchProbe("https://example.org/", "web", 7, true)), "engine", 12)
        }
        val following = search.generation(2, measurements)
        assertTrue(following.any { it.parent != null })
        assertTrue(following.any { it.parent == null && it.args.original !in templates })
        assertEquals(following.size, following.map { it.args.key() }.distinct().size)
    }

    @Test fun resumesCompletedBatchesWithoutReissuingThem() = runBlocking {
        val invoked = mutableListOf<String>()
        val first = runner({ 0L }, { candidate, phase ->
            if (phase == ResearchPhase.SCREENING && invoked.size == 2) throw CancellationException()
            invoked.add(candidate.args.original)
            false
        })
        assertTrue(runCatching { first.run(report()) }.exceptionOrNull() is CancellationException)
        val checkpoint = checkNotNull(first.current)
        assertEquals(2, checkpoint.probesUsed)
        assertEquals(3, checkpoint.reservedProbes)
        val resumed = mutableListOf<String>()
        val result = runner({ 0L }, { candidate, _ ->
            resumed.add(candidate.args.original)
            false
        }).run(checkpoint)
        assertEquals(ResearchOutcome.BUDGET, result.outcome)
        assertTrue(resumed.none { it in invoked })
        assertEquals(plan.maxProbes - 1, result.probesUsed)
    }

    @Test fun handlesRelativeSyntaxAndRetainsNonMutableOptions() {
        val source = "-d1 -s6+s -s15+s -s20+s -s30+s --hosts \":example.org www.example.org\""
        val parsed = StrategyArguments.parse(source)
        assertEquals(source, parsed.original)
        val argv = parsed.isolatedArgv(10222, "example.org")
        assertTrue(argv.containsAll(listOf("-d", "1", "-s", "6+s", "15+s", "20+s", "30+s")))
        assertEquals(":example.org www.example.org", argv.last())
        val search = AdaptiveSearch(plan.copy(improve = true, baseline = source))
        val first = search.generation(1, emptyList())
        assertTrue(first.isNotEmpty())
        assertEquals(first, search.generation(1, emptyList()))
        assertTrue(first.all { it.parent == source && it.args.options.last() == parsed.options.last() })
    }

    @Test fun responseBudgetPersistsAcrossRecovery() = runBlocking {
        val settings = ResearchExpert(responseBudgetKiB = 16)
        val outcome = runner({ 0L }, { _, _ -> false }).run(report().copy(plan = plan.copy(expert = settings)))
        assertEquals(ResearchOutcome.RESPONSE_BUDGET, outcome.outcome)
        assertEquals(2, outcome.probesUsed)
        assertEquals(16_384L, outcome.reservedHttpBytes)
        val resumed = runner({ 0L }, { _, _ -> error("Budget must block this probe") }).run(outcome)
        assertEquals(ResearchOutcome.RESPONSE_BUDGET, resumed.outcome)
        assertEquals(outcome.measurements, resumed.measurements)
    }

    @Test fun reservedArgumentAndQuotedValuesSurviveGeneratedVariants() {
        val source = """-s6+s -d9+s --hosts ":domain.example" -l ":C:\local dir\fallback" """
        val baseline = StrategyArguments.parse(source)
        val search = AdaptiveSearch(plan.copy(improve = true, baseline = source,
            expert = ResearchExpert(fixedFlags = "s")))
        val choices = (1..5).flatMap { search.generation(it, emptyList()) }
        assertTrue(choices.isNotEmpty())
        for (candidate in choices) {
            assertEquals(baseline.options.filter { it.flag == 's' }, candidate.args.options.filter { it.flag == 's' })
            assertEquals(candidate.args.options, StrategyArguments.parse(candidate.args.original).options)
        }
    }

    @Test fun automaticBorderlineFinalistNeedsAnIndependentExploratoryPair() = runBlocking {
        val auto = plan.copy(profile = null, targetPercent = 80, maxProbes = 150)
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, _ ->
            val probes = List(profile.repeats) { repeat ->
                val failed = phase == ResearchPhase.CONTROL ||
                    profile == ResearchProfile.precise && repeat == 0
                ResearchProbe(auto.resources.single().url, "web", 7, !failed)
            }
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                probes, "test engine", 12)
        }, {})
        val result = runner.run(report().copy(plan = auto))
        assertEquals(ResearchOutcome.TARGET, result.outcome)
        assertEquals(2, result.measurements.count {
            it.phase == ResearchPhase.VALIDATION && it.profile == ResearchProfile.exploratory
        })
        assertEquals(ResearchProfile.precise, result.confirmed.single().profile)
    }

    @Test fun independentlyEnablesTimeAndStabilityGoalsWithoutLegacyBudgets() = runBlocking {
        suspend fun run(target: Int?, seconds: Int?, succeed: Boolean): ResearchReport {
            var clock = 0L
            val newPlan = plan.copy(maxProbes = 1, durationSeconds = 0, targetPercent = 1,
                expert = ResearchExpert(responseBudgetKiB = 16), stopRules = ResearchStopRules(target, seconds))
            return runner({ clock }, { _, _ -> clock += 50; succeed }).run(report().copy(plan = newPlan))
        }
        assertEquals(ResearchOutcome.TARGET, run(995, null, true).outcome)
        assertEquals(ResearchOutcome.TARGET, run(995, 10, true).outcome)
        val timeOnly = run(null, 3, true)
        assertEquals(ResearchOutcome.TIME, timeOnly.outcome)
        assertTrue(timeOnly.probesUsed > 2)
        assertTrue(timeOnly.confirmed.isNotEmpty())
        assertEquals(ResearchOutcome.TIME, run(995, 1, false).outcome)
    }

    @Test fun disabledGoalsContinueUntilExplicitCancellationAndPreserveCompletedWork() = runBlocking {
        val noGoals = plan.copy(maxProbes = 1, durationSeconds = 0, stopRules = ResearchStopRules(null, null))
        val roundTrip = com.google.gson.Gson().let { gson ->
            gson.fromJson(gson.toJson(noGoals), ResearchPlan::class.java)
        }
        assertNull(roundTrip.targetStability)
        assertNull(roundTrip.timeLimitSeconds)
        var calls = 0
        val runner = runner({ 0L }, { _, _ ->
            if (++calls == 50) throw CancellationException("Test stop")
            true
        })
        assertTrue(runCatching { runner.run(report().copy(plan = roundTrip)) }.exceptionOrNull() is CancellationException)
        val saved = checkNotNull(runner.current)
        assertNull(saved.outcome)
        assertEquals(49, saved.probesUsed)
        assertTrue(saved.confirmed.isNotEmpty())
    }

    @Test fun newStabilityGoalRequiresEveryRepeatForEachStableResource() {
        val profile = ResearchProfile.balanced
        val newPlan = plan.copy(profile = profile, stopRules = ResearchStopRules(800, null),
            resources = (0..1).map { ResearchResource("https://example.org/$it", "web") })
        val probes = (0..5).map { index ->
            val url = "https://example.org/${index / 3}"
            ResearchProbe(url, "web", 7, index != 2)
        }
        val measured = ResearchMeasurement("-s1", null, 1, ResearchPhase.VALIDATION, profile, probes, "test", 0)
        assertTrue(measured.meets(80))
        assertFalse(measured.meetsTarget(newPlan))
        assertTrue(measured.meetsTarget(newPlan.copy(stopRules = ResearchStopRules(500, null))))
        assertFalse(measured.copy(probes = probes.take(2)).meetsTarget(newPlan))
    }

    @Test fun screeningSamplesEveryCategoryBeforeFullComparisonAndValidation() = runBlocking {
        val categories = listOf("core", "images", "video")
        val resources = categories.flatMap { category ->
            (1..5).map { ResearchResource("https://example.org/$category/$it", category) }
        }
        val testPlan = plan.copy(resources = resources, stopRules = ResearchStopRules(950, null))
        val byPhase = linkedMapOf<ResearchPhase, MutableList<List<ResearchResource>>>()
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, selected ->
            byPhase.getOrPut(phase) { mutableListOf() }.add(selected)
            val samples = selected.flatMap { row -> List(profile.repeats) {
                ResearchProbe(row.url, row.category, 9L, phase != ResearchPhase.CONTROL)
            } }
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                samples, "test engine", 12)
        }, {})
        val result = runner.run(report().copy(plan = testPlan, algorithmVersion = ResearchReport.CREATION_POOL_ALGORITHM))
        assertEquals(ResearchOutcome.TARGET, result.outcome)
        val quick = byPhase.getValue(ResearchPhase.SCREENING)
        assertTrue(quick.all { it.size == 6 && it.map(ResearchResource::category).toSet() == categories.toSet() })
        assertTrue(quick.all { it == screeningResources(resources, testPlan.seed, 1) })
        assertTrue(byPhase.getValue(ResearchPhase.COMPARISON).all { it == resources })
        assertEquals(listOf(resources, resources), byPhase.getValue(ResearchPhase.VALIDATION))
    }

    @Test fun fullCoverageScreeningUsesEveryResourceInBothModesAndRespectsExplicitProfile() = runBlocking {
        val targets = (1..29).map { ResearchResource("https://example.org/$it", "web") }
        for (improve in listOf(false, true)) for (profile in listOf(null, ResearchProfile.precise)) {
            val seen = mutableListOf<Pair<List<ResearchResource>, ResearchProfile>>()
            val testPlan = plan.copy(improve = improve, baseline = if (improve) "-s2" else "",
                resources = targets, profile = profile, stopRules = ResearchStopRules(null, null))
            val runner = ResearchRunner({ 0L }, { candidate, actual, phase, generation, selected ->
                if (phase == ResearchPhase.SCREENING) {
                    seen += selected to actual
                    throw CancellationException("screening fixture")
                }
                ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, actual,
                    selected.flatMap { resource -> List(actual.repeats) { ResearchProbe(resource.url, resource.category, 9L, true) } },
                    "fixture", 100)
            }, {})
            assertTrue(runCatching { runner.run(report().copy(plan = testPlan, algorithmVersion = ResearchReport.FULL_COVERAGE_ALGORITHM)) }
                .exceptionOrNull() is CancellationException)
            assertEquals(listOf(targets to (profile ?: ResearchProfile.quick)), seen)
        }
    }

    @Test fun progressiveDepthAlwaysScreensOnceBeforeSelectedProfileInBothModes() = runBlocking {
        val targets = (1..29).map { ResearchResource("https://example.org/$it", "web") }
        val custom = ResearchProfile("fixture", 0, 7, 6, 9, "fixture.test")
        for (improve in listOf(false, true)) for (profile in listOf(null) + ResearchProfile.builtIns + custom) {
            val stages = mutableListOf<Pair<ResearchPhase, ResearchProfile>>()
            val testPlan = plan.copy(improve = improve, baseline = if (improve) "-s2" else "",
                resources = targets, profile = profile, stopRules = ResearchStopRules(null, null))
            val runner = ResearchRunner({ 0L }, { candidate, actual, phase, generation, selected ->
                assertEquals(targets, selected)
                stages += phase to actual
                if (phase == ResearchPhase.VALIDATION) throw CancellationException("validation fixture")
                ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, actual,
                    selected.flatMap { resource -> List(actual.repeats) { ResearchProbe(resource.url, resource.category, 9L, true) } },
                    "fixture", 100)
            }, {})
            val failure = runCatching { runner.run(report().copy(plan = testPlan,
                algorithmVersion = ResearchReport.PROGRESSIVE_DEPTH_ALGORITHM,
                controlMode = ResearchControlMode.ADAPTIVE)) }.exceptionOrNull()
            assertTrue(failure is CancellationException)
            assertTrue(stages.any { it.first == ResearchPhase.SCREENING })
            assertTrue(stages.filter { it.first == ResearchPhase.SCREENING }.all { it.second == (profile ?: ResearchProfile.quick).copy(repeats = 1) })
            assertEquals((profile ?: ResearchProfile.balanced).repeats.coerceAtMost(3),
                stages.first { it.first == ResearchPhase.COMPARISON }.second.repeats)
            assertEquals(profile ?: ResearchProfile.precise, stages.last().second)
        }
    }

    @Test fun fullCoverageAdaptiveScreenDoesNotReplaceControlComparison() = runBlocking {
        for (improve in listOf(false, true)) {
            val phases = mutableListOf<ResearchPhase>()
            val testPlan = plan.copy(improve = improve, baseline = if (improve) "-s2" else "",
                stopRules = ResearchStopRules(null, null))
            val runner = ResearchRunner({ 0L }, { candidate, actual, phase, generation, selected ->
                phases.add(phase)
                if (phase == ResearchPhase.COMPARISON) throw CancellationException("control comparison reached")
                ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, actual,
                    selected.flatMap { resource -> List(actual.repeats) { ResearchProbe(resource.url, resource.category, 9L, true) } },
                    "fixture", 100)
            }, {})
            val failure = runCatching { runner.run(report().copy(plan = testPlan,
                algorithmVersion = ResearchReport.FULL_COVERAGE_ALGORITHM,
                controlMode = ResearchControlMode.ADAPTIVE)) }.exceptionOrNull()
            assertTrue(failure is CancellationException)
            assertTrue(phases.contains(ResearchPhase.SCREENING))
            assertEquals(ResearchPhase.COMPARISON, phases.last())
            assertFalse(ResearchPhase.VALIDATION in phases)
        }
    }

    @Test fun stagedProbeAndGenerationLimitsAreDurableAndIndependent() = runBlocking {
        for (improve in listOf(false, true)) {
            val bounded = plan.copy(improve = improve, baseline = if (improve) "-s2" else "",
                stopRules = ResearchStopRules(null, null, probeLimit = 3))
            val initial = report().copy(plan = bounded, controlMode = ResearchControlMode.ADAPTIVE)
            val runner = runner({ 0L }, { _, _ -> false })
            val result = runner.run(initial, screeningWorkers = 8)
            assertEquals(ResearchOutcome.BUDGET, result.outcome)
            assertEquals(3, result.reservedProbes)
            assertEquals(3, result.probesUsed)
            val byGeneration = bounded.copy(stopRules = ResearchStopRules(null, null, generationLimit = 1))
            val last = runner.run(report().copy(plan = byGeneration, controlMode = ResearchControlMode.ADAPTIVE), screeningWorkers = 8)
            assertEquals(ResearchOutcome.BUDGET, last.outcome)
            assertTrue(last.measurements.isNotEmpty())
            assertTrue(last.measurements.all { it.generation <= 1 })
            assertFalse(ResearchStopRules(null, null, probeLimit = -1).validExtraLimits())
        }
    }

    @Test fun pauseSavesCompletedBatchAndResumeDoesNotRepeatIt() = runBlocking {
        var requested = false
        var controlCalls = 0
        val first = ResearchRunner({ 0L }, { candidate, profile, phase, generation, selected ->
            if (phase == ResearchPhase.CONTROL) controlCalls++
            requested = true
            val samples = selected.flatMap { row -> List(profile.repeats) {
                ResearchProbe(row.url, row.category, 9L, false)
            } }
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                samples, "test engine", 12)
        }, {}, pauseRequested = { requested })
        val paused = first.run(report())
        assertEquals(ResearchOutcome.PAUSED, paused.outcome)
        assertTrue(paused.canResume)
        assertEquals(1, paused.probesUsed)
        val resumed = runner({ 0L }, { _, phase ->
            if (phase == ResearchPhase.CONTROL) controlCalls++
            true
        }).run(paused)
        assertEquals(ResearchOutcome.TARGET, resumed.outcome)
        assertEquals(1, controlCalls)
    }

    @Test fun slowShadowReadStartsAfterSavedScreeningAndDoesNotBlockTheNextCandidate() = runBlocking {
        val firstScreenSaved = CompletableDeferred<Unit>()
        val readStarted = CompletableDeferred<Unit>()
        val readCancelled = CompletableDeferred<Unit>()
        var screens = 0
        var progressedWhileReading = false
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
            if (phase == ResearchPhase.SCREENING) {
                if (++screens == 1) assertFalse(readStarted.isCompleted)
                if (screens == 2) {
                    withTimeout(1_000) { readStarted.await() }
                    progressedWhileReading = !readCancelled.isCompleted
                }
            }
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                resources.map { ResearchProbe(it.url, it.category, 3, false) }, "fixture", 100)
        }, save = {
            if (it.measurements.any { row -> row.phase == ResearchPhase.SCREENING }) firstScreenSaved.complete(Unit)
        }, recommendInShadow = { _, _, _ ->
            check(firstScreenSaved.isCompleted)
            readStarted.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                readCancelled.complete(Unit)
            }
        }, shadowLane = ResearchShadowLane())
        val result = withTimeout(3_000) {
            runner.run(report().copy(plan = plan.copy(improve = true, baseline = "-s6+s -d2+s")))
        }
        assertTrue(progressedWhileReading)
        // The owner must not join optional IO. Verify cooperative cancellation
        // independently after the runner has already returned.
        withTimeout(1_000) { readCancelled.await() }
        assertNull(result.memoryShadow)
        assertTrue(result.measurements.count { it.phase == ResearchPhase.SCREENING } >= 2)
        assertNotNull(result.outcome)
    }

    @Test fun shadowResultFromNoLongerApplicableContextIsNotSaved() = runBlocking {
        val returned = CompletableDeferred<Unit>()
        val checked = CompletableDeferred<Unit>()
        var screens = 0
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
            if (phase == ResearchPhase.SCREENING && ++screens > 1) {
                withTimeout(1_000) { returned.await() }
                delay(20)
            }
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                resources.map { ResearchProbe(it.url, it.category, 3, false) }, "fixture", 100)
        }, save = { assertNull(it.memoryShadow) }, recommendInShadow = { _, _, _ ->
            returned.complete(Unit)
            MemoryShadow(KnowledgeLevel.L0, ShadowReason.NO_MATCHED_EVIDENCE)
        }, shadowContextCurrent = {
            checked.complete(Unit)
            false
        }, shadowLane = ResearchShadowLane())
        val result = withTimeout(3_000) {
            runner.run(report().copy(plan = plan.copy(improve = true, baseline = "-s6+s -d2+s")))
        }
        assertTrue(checked.isCompleted)
        assertNull(result.memoryShadow)
        assertNotNull(result.outcome)
    }

    @Test fun adaptiveWaveReservesOnlyAffordableTasksBeforeAnyWorkerStartsInBothModes() = runBlocking {
        for (improve in listOf(false, true)) {
            var durable = 0
            var emptySaves = 0
            var started = 0
            val initial = report().copy(controlMode = ResearchControlMode.ADAPTIVE,
                plan = plan.copy(improve = improve, baseline = if (improve) "-s6+s -d1" else "", maxProbes = 3))
            val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
                assertEquals(ResearchPhase.SCREENING, phase)
                assertEquals(3, durable)
                started++
                ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                    resources.flatMap { resource -> List(profile.repeats) { ResearchProbe(resource.url, resource.category, 3, true) } },
                    "fixture", 321)
            }, save = {
                durable = it.reservedProbes
                if (it.measurements.isEmpty() && it.reservedProbes > 0) emptySaves++
            })
            val result = runner.run(initial, screeningWorkers = 8)
            assertEquals(ResearchOutcome.BUDGET, result.outcome)
            assertEquals(3, started)
            assertEquals(1, emptySaves)
            assertEquals(3, result.reservedProbes)
            assertEquals(3, result.probesUsed)
        }
    }

    @Test fun retryEligibilityDoesNotMarkAnAttemptWhenTheRetryBudgetIsExhausted() = runBlocking {
        var attempts = 0
        var retryStarts = 0
        var recoveries = 0
        val initial = report().copy(controlMode = ResearchControlMode.ADAPTIVE,
            plan = plan.copy(maxProbes = 1))
        val runner = ResearchRunner({ 0L }, { _, _, _, _, _ ->
            attempts++
            throw ResearchBatchFault(ResearchTransportIssue(ResearchPathStage.SOCKS_CONNECT,
                "SOCKS_BATCH", 1, 1, 1, true, isolatedConnectTimeout = true))
        }, save = {}, recoverTransport = { recoveries++ }, onRetryStarted = { _, _, _ -> retryStarts++ })
        val result = runner.run(initial)
        assertEquals(ResearchOutcome.BUDGET, result.outcome)
        assertEquals(1, attempts)
        assertEquals(1, recoveries)
        assertEquals(0, retryStarts)
        assertEquals(1, result.reservedProbes)
    }

    @Test fun failedWaveReservationNeverStartsAnyWorker() = runBlocking {
        var started = 0
        val runner = ResearchRunner({ 0L }, { _, _, _, _, _ ->
            started++
            error("Worker must not start before the durable reservation")
        }, save = { throw java.io.IOException("fixture checkpoint failure") })
        val result = runCatching { runner.run(report().copy(controlMode = ResearchControlMode.ADAPTIVE), screeningWorkers = 8) }
        assertTrue(result.exceptionOrNull() is java.io.IOException)
        assertEquals(0, started)
    }


    private fun report() = ResearchReport("run", 0, plan)

    private fun runner(
        now: () -> Long,
        success: suspend (Candidate, ResearchPhase) -> Boolean,
    ) = ResearchRunner(now, { candidate, profile, phase, generation, _ ->
        ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
            List(profile.repeats) { ResearchProbe(plan.resources.single().url, "web", 7, success(candidate, phase)) },
            "test engine", 12)
    }, {})
}
