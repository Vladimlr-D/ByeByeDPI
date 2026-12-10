package io.github.romanvht.byedpi.lab

import io.github.romanvht.byedpi.services.measureUntilWorkerExit

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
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
            }, save = {}, runRouteControl = true, recoverTransport = { recoveries++ })
            val result = runner.run(initial, screeningWorkers = workers)
            assertEquals(ResearchOutcome.TARGET, result.outcome)
            assertEquals(2, attempts.getValue(ResearchPhase.CONTROL to ""))
            assertEquals(2, attempts.getValue(ResearchPhase.SCREENING to checkNotNull(affectedCandidate)))
            assertEquals(2, recoveries)
            assertTrue(result.measurements.none { it.phase == ResearchPhase.CONTROL || it.command == affectedCandidate })
            assertEquals(result.probesUsed + 8, result.reservedProbes)
            assertEquals("SOCKS_BATCH", result.lastTransportIssue?.reason)
        }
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
            ResearchTransportIssue(ResearchPathStage.DESTINATION_HTTP, "LOCAL_CONTROL_FAILED", 1, 1, 1,
                retryable = true, isolatedLocalControl = true),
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
        val result = runner.run(report().copy(plan = testPlan))
        assertEquals(ResearchOutcome.TARGET, result.outcome)
        val quick = byPhase.getValue(ResearchPhase.SCREENING)
        assertTrue(quick.all { it.size == 6 && it.map(ResearchResource::category).toSet() == categories.toSet() })
        assertTrue(quick.all { it == screeningResources(resources, testPlan.seed, 1) })
        assertTrue(byPhase.getValue(ResearchPhase.COMPARISON).all { it == resources })
        assertEquals(listOf(resources, resources), byPhase.getValue(ResearchPhase.VALIDATION))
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

    @Test fun slowShadowDoesNotDelayScreeningAndIsCancelledAtCompletion() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val checkpoints = mutableListOf<ResearchReport>()
        val initial = report().copy(plan = plan.copy(improve = true, baseline = "-s6+s -d2+s", maxProbes = 10))
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
            if (phase == ResearchPhase.SCREENING) entered.await()
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                resources.flatMap { resource -> List(profile.repeats) { ResearchProbe(resource.url, resource.category, 3, false) } },
                "fixture", 100)
        }, save = { checkpoints.add(it) }, recommendInShadow = { _, _, _ ->
            entered.complete(Unit)
            try { awaitCancellation() } finally { cancelled.complete(Unit) }
        }, shadowDispatcher = Dispatchers.Unconfined)
        val result = withTimeout(3_000) { runner.run(initial, screeningWorkers = 2) }
        assertEquals(ResearchOutcome.BUDGET, result.outcome)
        assertTrue(result.measurements.any { it.phase == ResearchPhase.SCREENING })
        assertTrue(cancelled.isCompleted)
        assertNull(result.memoryShadow)
        assertEquals(result, checkpoints.last())
    }

    @Test fun failedShadowFallsBackWithoutChangingTheSearch() = runBlocking {
        val failures = mutableListOf<String>()
        val initial = report().copy(plan = plan.copy(improve = true, baseline = "-s6+s -d2+s", maxProbes = 10))
        suspend fun run(withFailure: Boolean): ResearchReport {
            val recommendation: (suspend (ResearchReport, ResearchMeasurement, ResearchProfile) -> MemoryShadow?)? =
                if (withFailure) ({ _, _, _ -> error("Controlled memory failure") }) else null
            return ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
                ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                    resources.flatMap { resource -> List(profile.repeats) { ResearchProbe(resource.url, resource.category, 3, false) } },
                    "fixture", 100)
            }, save = {}, recommendInShadow = recommendation, shadowDispatcher = Dispatchers.Unconfined,
                onShadowUnavailable = { failures.add(it) }).run(initial)
        }
        val baseline = withTimeout(3_000) { run(false) }
        val failed = withTimeout(3_000) { run(true) }
        assertEquals(baseline, failed)
        assertEquals(listOf("MEMORY_SHADOW_READ_FAILED"), failures)
    }

    @Test fun readyShadowIsPublishedByOwnerAndDoesNotSteerCandidates() = runBlocking {
        val initial = report().copy(plan = plan.copy(improve = true, baseline = "-s6+s -d2+s", maxProbes = 10))
        val shadow = MemoryShadow(KnowledgeLevel.L3, ShadowReason.RECHECK_GAIN, "fixture-key", 2)
        val checkpoints = mutableListOf<ResearchReport>()
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                resources.flatMap { resource -> List(profile.repeats) { ResearchProbe(resource.url, resource.category, 3, false) } },
                "fixture", 100)
        }, save = { checkpoints.add(it) }, recommendInShadow = { snapshot, original, _ ->
            assertEquals(initial.id, snapshot.id)
            assertEquals(initial.plan.baseline, original.command)
            shadow
        }, shadowDispatcher = Dispatchers.Unconfined)
        val result = withTimeout(3_000) { runner.run(initial) }
        assertEquals(shadow, result.memoryShadow)
        assertEquals(shadow, checkpoints.first { it.measurements.any { row -> row.phase == ResearchPhase.SCREENING } }.memoryShadow)
        val withoutAdvice = withTimeout(3_000) {
            runner({ 0L }, { _, _ -> false }).run(initial)
        }
        assertEquals(withoutAdvice.measurements.map { it.command to it.phase }, result.measurements.map { it.command to it.phase })
        assertEquals(withoutAdvice.outcome, result.outcome)
    }

    @Test fun cancellationDiscardsRunLocalAdviceWithoutLateCheckpoint() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val screening = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val checkpoints = mutableListOf<ResearchReport>()
        val initial = report().copy(plan = plan.copy(improve = true, baseline = "-s6+s -d2+s", maxProbes = 10))
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
            if (phase == ResearchPhase.SCREENING) {
                entered.await()
                screening.complete(Unit)
                awaitCancellation()
            }
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                resources.map { ResearchProbe(it.url, it.category, 3, false) }, "fixture", 100)
        }, save = { checkpoints.add(it) }, recommendInShadow = { _, _, _ ->
            entered.complete(Unit)
            try { awaitCancellation() } finally { stopped.complete(Unit) }
        }, shadowDispatcher = Dispatchers.Unconfined)
        withTimeout(3_000) {
            val job = launch { runner.run(initial) }
            screening.await()
            job.cancelAndJoin()
        }
        assertTrue(stopped.isCompleted)
        assertTrue(checkpoints.isNotEmpty())
        assertTrue(checkpoints.all { it.id == initial.id && it.memoryShadow == null })
        assertTrue(checkpoints.last().measurements.none { it.phase == ResearchPhase.SCREENING })
    }

    @Test fun defaultGenerationCanFeedEightActualScreeningSlots() = runBlocking {
        val initial = report().copy(plan = plan.copy(workerPolicy = ResearchWorkerPolicy(true, 8)))
        val allStarted = CompletableDeferred<Unit>()
        var firstGenerationStarted = 0
        var inFlight = 0
        var peak = 0
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
            if (phase == ResearchPhase.SCREENING && generation == 1) {
                peak = maxOf(peak, ++inFlight)
                if (++firstGenerationStarted == 8) allStarted.complete(Unit)
                try { allStarted.await() } finally { inFlight-- }
            }
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                resources.flatMap { resource -> List(profile.repeats) { ResearchProbe(resource.url, resource.category, 3, false) } },
                "fixture", 100)
        }, save = {})
        val result = withTimeout(3_000) { runner.run(initial, screeningWorkers = 8) }
        assertEquals(8, peak)
        assertEquals(8, result.measurements.count { it.phase == ResearchPhase.SCREENING && it.generation == 1 })
        assertEquals(0, inFlight)
        assertEquals(ResearchOutcome.BUDGET, result.outcome)
    }

    @Test fun workerSizedGenerationIsReproducibleAndHonorsExplicitLimit() {
        val sized = plan.copy(workerPolicy = ResearchWorkerPolicy(true, 8))
        val first = AdaptiveSearch(sized, minimumCandidates = 8).generation(1, emptyList())
        val repeated = AdaptiveSearch(sized, minimumCandidates = 8).generation(1, emptyList())
        assertEquals(8, first.size)
        assertEquals(first.map { it.args.key() }, repeated.map { it.args.key() })
        assertEquals(8, first.map { it.args.key() }.distinct().size)
        val later = AdaptiveSearch(sized, minimumCandidates = 8).generation(2, emptyList())
        assertEquals(8, later.size)
        val explicit = sized.copy(expert = ResearchExpert(generationSize = 3))
        assertEquals(3, AdaptiveSearch(explicit, minimumCandidates = 8).generation(1, emptyList()).size)
    }

    @Test fun localControlFailureOfOneOfEightWorkersIsBoundedAndOtherTasksContinue() = runBlocking {
        for (retrySucceeds in listOf(true, false)) {
            val attempts = mutableMapOf<String, Int>()
            var affected: String? = null
            var recoveries = 0
            val initial = report().copy(plan = plan.copy(workerPolicy = ResearchWorkerPolicy(true, 8),
                maxProbes = 40))
            val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
                if (phase == ResearchPhase.SCREENING && generation == 2) {
                    if (affected == null) affected = candidate.args.original
                    if (candidate.args.original == affected) {
                        val count = (attempts[checkNotNull(affected)] ?: 0) + 1
                        attempts[checkNotNull(affected)] = count
                        if (count == 1 || !retrySucceeds) throw ResearchBatchFault(
                            ResearchTransportIssue(ResearchPathStage.DESTINATION_HTTP, "LOCAL_CONTROL_FAILED",
                                1, 1, 1, retryable = true, isolatedLocalControl = true))
                    }
                }
                ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                    resources.flatMap { resource -> List(profile.repeats) { ResearchProbe(resource.url, resource.category, 3, false) } },
                    "fixture", 100)
            }, save = {}, recoverTransport = { recoveries++ })
            val result = withTimeout(3_000) { runner.run(initial, screeningWorkers = 8) }
            assertEquals(ResearchOutcome.BUDGET, result.outcome)
            assertNotNull(affected)
            assertEquals(2, attempts.getValue(checkNotNull(affected)))
            assertEquals(1, recoveries)
            assertEquals(if (retrySucceeds) 8 else 7,
                result.measurements.count { it.phase == ResearchPhase.SCREENING && it.generation == 2 })
            assertTrue(result.measurements.any { it.phase == ResearchPhase.SCREENING && it.generation > 2 })
            assertEquals(if (retrySucceeds) 1 else 0, result.measurements.count {
                it.phase == ResearchPhase.SCREENING && it.generation == 2 && it.command == affected
            })
        }
    }

    @Test fun persistentLocalControlFailuresStopAfterTwoEmptyGenerations() = runBlocking {
        val generations = mutableSetOf<Int>()
        var attempts = 0
        var recoveries = 0
        val initial = report().copy(plan = plan.copy(workerPolicy = ResearchWorkerPolicy(true, 8),
            stopRules = ResearchStopRules(null, null)))
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
            if (phase == ResearchPhase.SCREENING) {
                generations.add(generation)
                attempts++
                throw ResearchBatchFault(ResearchTransportIssue(ResearchPathStage.DESTINATION_HTTP,
                    "LOCAL_CONTROL_FAILED", 1, 1, 1, true, isolatedLocalControl = true))
            }
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                resources.map { ResearchProbe(it.url, it.category, 3, false) }, "fixture", 100)
        }, save = {}, recoverTransport = { recoveries++ })
        val error = withTimeout(3_000) { runCatching { runner.run(initial, screeningWorkers = 8) }.exceptionOrNull() }
        assertTrue(error is ResearchBatchFault)
        assertEquals(setOf(1, 2), generations)
        assertEquals(32, attempts)
        assertEquals(16, recoveries)
        assertTrue(checkNotNull(runner.current).measurements.none { it.phase == ResearchPhase.SCREENING })
    }

    @Test fun peerCheckpointIsCommittedWhileAnotherWorkerIsRecovering() = runBlocking {
        val recoveryEntered = CompletableDeferred<Unit>()
        val peerCommitted = CompletableDeferred<Unit>()
        var first: String? = null
        var failed = false
        var recoveries = 0
        val initial = report().copy(plan = plan.copy(maxProbes = 20))
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
            if (phase == ResearchPhase.SCREENING && generation == 1) {
                if (first == null) first = candidate.args.original
                if (candidate.args.original == first && !failed) {
                    failed = true
                    throw ResearchBatchFault(ResearchTransportIssue(ResearchPathStage.DESTINATION_HTTP,
                        "LOCAL_CONTROL_FAILED", 1, 1, 1, true, isolatedLocalControl = true))
                }
                if (candidate.args.original != first) recoveryEntered.await()
            }
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                resources.map { ResearchProbe(it.url, it.category, 3, false) }, "fixture", 100)
        }, save = { checkpoint ->
            if (checkpoint.measurements.any { it.phase == ResearchPhase.SCREENING && it.command != first }) {
                peerCommitted.complete(Unit)
            }
        }, recoverTransport = {
            recoveries++
            recoveryEntered.complete(Unit)
            peerCommitted.await()
        })
        val result = withTimeout(3_000) { runner.run(initial, screeningWorkers = 2) }
        assertEquals(1, recoveries)
        assertTrue(peerCommitted.isCompleted)
        assertEquals(1, result.measurements.count { it.phase == ResearchPhase.SCREENING && it.generation == 1 && it.command == first })
        assertEquals(ResearchOutcome.BUDGET, result.outcome)
    }

    @Test fun singleWorkerHonorsRuntimeAdmissionBeforeScreening() = runBlocking {
        var screened = 0
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
            if (phase == ResearchPhase.SCREENING) screened++
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                resources.flatMap { resource -> List(profile.repeats) { ResearchProbe(resource.url, resource.category, 3, false) } },
                "fixture", 100)
        }, save = {})
        val result = runner.run(report(), screeningWorkers = 1, currentScreeningLimit = { 0 })
        assertEquals(ResearchOutcome.PAUSED, result.outcome)
        assertEquals(0, screened)
        assertEquals(1, result.reservedProbes)
        assertTrue(result.measurements.all { it.phase == ResearchPhase.CONTROL })
    }

    @Test fun runtimeAdmissionIsRecheckedBeforeEveryNewScreeningAttempt() = runBlocking {
        for (workers in 1..8) {
            var limit = 1
            var screened = 0
            val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
                if (phase == ResearchPhase.SCREENING) {
                    screened++
                    limit = 0
                }
                ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                    resources.flatMap { resource -> List(profile.repeats) { ResearchProbe(resource.url, resource.category, 3, false) } },
                    "fixture", 100)
            }, save = {})
            val result = runner.run(report(), screeningWorkers = workers, currentScreeningLimit = { limit })
            assertEquals(ResearchOutcome.PAUSED, result.outcome)
            assertEquals(1, screened)
            assertEquals(1, result.measurements.count { it.phase == ResearchPhase.SCREENING })
            assertEquals(2, result.reservedProbes)
        }
    }

    @Test fun workerExitCancelsIncompleteMeasurementAndProducesLocalRetryableFault() = runBlocking {
        val measuring = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val fault = withTimeout(3_000) {
            runCatching {
                measureUntilWorkerExit(
                    awaitExitSignal = { measuring.await() },
                    exitFault = { ResearchBatchFault(ResearchTransportIssue(ResearchPathStage.WORKER_START,
                        "WORKER_EXITED_DURING_MEASUREMENT", 1, 1, 4, retryable = true)) },
                ) {
                    measuring.complete(Unit)
                    try { awaitCancellation() } finally { cancelled.complete(Unit) }
                }
            }.exceptionOrNull()
        }
        assertTrue(fault is ResearchBatchFault)
        val issue = (fault as ResearchBatchFault).issue
        assertTrue(issue.localBatchFailure)
        assertTrue(issue.workerExited)
        assertEquals(1, issue.invalid)
        assertTrue(cancelled.isCompleted)
    }

    @Test fun completedMeasurementCancelsItsExitWatcher() = runBlocking {
        val watching = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val result = withTimeout(3_000) {
            measureUntilWorkerExit(
                awaitExitSignal = {
                    watching.complete(Unit)
                    try { awaitCancellation() } finally { cancelled.complete(Unit) }
                },
                exitFault = { error("Live worker must not be classified as exited") },
            ) {
                watching.await()
                42
            }
        }
        assertEquals(42, result)
        assertTrue(cancelled.isCompleted)
    }

    @Test fun cancellationOfMeasurementOwnerDoesNotBecomeWorkerFailure() = runBlocking {
        val watching = CompletableDeferred<Unit>()
        val measuring = CompletableDeferred<Unit>()
        val watcherStopped = CompletableDeferred<Unit>()
        val measurementStopped = CompletableDeferred<Unit>()
        var exitClassifications = 0
        withTimeout(3_000) {
            val owner = launch {
                measureUntilWorkerExit(
                    awaitExitSignal = {
                        watching.complete(Unit)
                        try { awaitCancellation() } finally { watcherStopped.complete(Unit) }
                    },
                    exitFault = {
                        exitClassifications++
                        error("Owner cancellation is not a worker exit")
                    },
                ) {
                    measuring.complete(Unit)
                    try { awaitCancellation() } finally { measurementStopped.complete(Unit) }
                }
            }
            watching.await()
            measuring.await()
            owner.cancelAndJoin()
        }
        assertEquals(0, exitClassifications)
        assertTrue(watcherStopped.isCompleted)
        assertTrue(measurementStopped.isCompleted)
    }

    @Test fun weakCompleteComparisonDoesNotSpendTwoExpensiveConfirmations() = runBlocking {
        val targets = (1..10).map { ResearchResource("https://example.org/$it", "web") }
        val initial = report().copy(plan = plan.copy(resources = targets, profile = ResearchProfile.quick,
            targetPercent = 90, maxProbes = 150))
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                resources.flatMap { resource -> List(profile.repeats) {
                    ResearchProbe(resource.url, resource.category, 3, phase != ResearchPhase.CONTROL && resource == targets.first())
                } }, "fixture", 100)
        }, save = {})
        val result = withTimeout(3_000) { runner.run(initial, screeningWorkers = 2) }
        assertEquals(ResearchOutcome.BUDGET, result.outcome)
        assertTrue(result.measurements.any { it.phase == ResearchPhase.SCREENING && it.successes > 0 })
        assertTrue(result.measurements.none { it.phase == ResearchPhase.VALIDATION })
        assertTrue(result.confirmed.isEmpty())
    }

    @Test fun weakFirstConfirmationDoesNotStartSecondButRetainsMeasurement() = runBlocking {
        val targets = (1..10).map { ResearchResource("https://example.org/$it", "web") }
        val initial = report().copy(plan = plan.copy(resources = targets, targetPercent = 90, maxProbes = 200))
        var firstCandidate: String? = null
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
            if (phase == ResearchPhase.VALIDATION && firstCandidate == null) firstCandidate = candidate.args.original
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                resources.flatMap { resource -> List(profile.repeats) {
                    ResearchProbe(resource.url, resource.category, 3, when (phase) {
                        ResearchPhase.CONTROL -> false
                        ResearchPhase.VALIDATION -> resource == targets.first()
                        else -> true
                    })
                } }, "fixture", 100)
        }, save = {})
        val result = withTimeout(3_000) { runner.run(initial) }
        assertEquals(ResearchOutcome.BUDGET, result.outcome)
        assertNotNull(firstCandidate)
        assertEquals(1, result.measurements.count { it.phase == ResearchPhase.VALIDATION &&
            it.command == firstCandidate && it.generation == 1 })
        assertTrue(result.confirmed.isEmpty())
    }

    @Test fun isolatedFailureDuringValidationDoesNotDiscardPeerCandidate() = runBlocking {
        var first: String? = null
        var recoveries = 0
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
            if (phase == ResearchPhase.VALIDATION) {
                if (first == null) first = candidate.args.original
                if (candidate.args.original == first) throw ResearchBatchFault(
                    ResearchTransportIssue(ResearchPathStage.SOCKS_CONNECT, "SOCKS_BATCH", 1, 1, 1,
                        retryable = true, isolatedConnectTimeout = true))
            }
            ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                resources.map { ResearchProbe(it.url, it.category, 3, phase != ResearchPhase.CONTROL) }, "fixture", 100)
        }, save = {}, recoverTransport = { recoveries++ })
        val result = withTimeout(3_000) { runner.run(report(), screeningWorkers = 2) }
        assertEquals(ResearchOutcome.TARGET, result.outcome)
        assertEquals(1, recoveries)
        assertTrue(result.confirmed.isNotEmpty())
        assertTrue(result.confirmed.none { it.command == first })
        assertTrue(result.measurements.none { it.phase == ResearchPhase.VALIDATION && it.command == first })
    }

    @Test fun bothModesUseShortReferenceButImprovementKeepsFullOriginalAndProfile() = runBlocking {
        val targets = (1..10).map { ResearchResource("https://example.org/$it", "web") }
        for (improve in listOf(false, true)) for (selected in listOf(null, ResearchProfile.precise)) {
            val initial = report().copy(plan = plan.copy(resources = targets, improve = improve,
                baseline = if (improve) "-s5" else "", profile = selected, stopRules = ResearchStopRules(900, null)))
            val control = mutableListOf<Triple<String, ResearchProfile, List<ResearchResource>>>()
            val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
                if (phase == ResearchPhase.SCREENING) throw CancellationException("Controlled end")
                if (phase == ResearchPhase.CONTROL) control.add(Triple(candidate.args.original, profile, resources))
                ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                    resources.flatMap { resource -> List(profile.repeats) { ResearchProbe(resource.url, resource.category, 3, true) } },
                    "fixture", 100)
            }, save = {}, runRouteControl = true)
            assertTrue(runCatching { runner.run(initial) }.exceptionOrNull() is CancellationException)
            val chosen = selected ?: ResearchProfile.quick.copy(repeats = 2)
            val reference = Triple("", ResearchProfile.quick.copy(repeats = 2, sni = chosen.sni),
                screeningResources(targets, initial.plan.seed, 0))
            assertEquals(if (improve) listOf(reference, Triple("-s5", chosen, targets)) else listOf(reference), control)
        }
    }

    @Test fun simultaneousPeerMeasurementTakesPrecedenceOverRouteCheck() {
        val before = ResearchWorkerProgress("a", 1, ResearchPhase.SCREENING, ResearchWorkerStage.BEFORE, 0, 4, 0L)
        val measuring = before.copy(attemptId = "b", slot = 2, stage = ResearchWorkerStage.MEASURING)
        assertTrue(listOf(before).onlyCheckingRoute())
        assertFalse(listOf(before, measuring).onlyCheckingRoute())
        assertFalse(listOf(measuring).onlyCheckingRoute())
        assertFalse(listOf(before.copy(stage = ResearchWorkerStage.CLEANUP)).onlyCheckingRoute())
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
