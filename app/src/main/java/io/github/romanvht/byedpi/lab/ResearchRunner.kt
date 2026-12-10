package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext

internal class ResearchRunner(
    private val now: () -> Long,
    private val measure: suspend (Candidate, ResearchProfile, ResearchPhase, Int, List<ResearchResource>) -> ResearchMeasurement,
    private val save: suspend (ResearchReport) -> Unit,
    private val pauseRequested: () -> Boolean = { false },
    private val runRouteControl: Boolean = false,
    private val recoverTransport: (suspend (ResearchTransportIssue) -> Unit)? = null,
    private val currentMeasurementOrigin: ResearchMeasurementOrigin? = null,
    private val controlProbesPerBatch: () -> Int = { 0 },
    private val trialAdaptiveMutation: Boolean = false,
    private val recommendInShadow: (suspend (ResearchReport, ResearchMeasurement, ResearchProfile) -> MemoryShadow?)? = null,
    private val shadowDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val onShadowUnavailable: (String) -> Unit = {},
) {
    var current: ResearchReport? = null
        private set

    private class Finished(val reason: ResearchOutcome) : RuntimeException()
    private data class ScreeningAttempt(val candidate: Candidate, val isRetry: Boolean = false)
    private sealed interface ScreeningCompletion {
        val attempt: ScreeningAttempt
        data class Measured(override val attempt: ScreeningAttempt, val result: Result<ResearchMeasurement>) : ScreeningCompletion
        data class Recovered(override val attempt: ScreeningAttempt, val result: Result<Unit>) : ScreeningCompletion
    }

    suspend fun run(checkpoint: ResearchReport, screeningWorkers: Int = 1,
                    currentScreeningLimit: () -> Int = { screeningWorkers }): ResearchReport = coroutineScope {
        require(screeningWorkers in ResearchWorkerPolicy.levels)
        val plan = checkpoint.plan
        val study = checkpoint.objectStudy
        if (study != null) {
            require(runRouteControl && currentMeasurementOrigin != null &&
                checkpoint.measurements.isEmpty() && checkpoint.reservedProbes == 0 &&
                checkpoint.reservedHttpBytes == 0L && checkpoint.elapsedMs == 0L &&
                study.isValidFor(plan)) { "Unqualified or resumed exact-object study" }
        }
        val modern = checkpoint.algorithmVersion >= ResearchReport.MULTIFACTOR_ALGORITHM
        val verifyImprovement = checkpoint.algorithmVersion >= ResearchReport.CONFIRMED_IMPROVEMENT_ALGORITHM
        val expert = plan.expert ?: ResearchExpert()
        require(expert.isValid())
        val initialElapsed = checkpoint.elapsedMs
        val deadline = plan.timeLimitSeconds?.times(1000L)
        val started = now()
        var report = checkpoint.copy(outcome = null, issue = null, memoryShadow = null, informationGainShadow = null)
        current = report
        // The advice is run-local and read-only; only this scheduler may publish it.
        var shadowAdvice: Deferred<MemoryShadow?>? = null
        fun shadowUnavailable(reason: String) {
            // Optional diagnostics must never turn a failed recommendation into a failed research run.
            try { onShadowUnavailable(reason) } catch (_: Exception) { }
        }
        fun startShadow(original: ResearchMeasurement, profile: ResearchProfile) {
            val recommend = recommendInShadow ?: return
            val snapshot = report
            shadowAdvice = async(shadowDispatcher) {
                try {
                    val completed = withTimeoutOrNull(5_000L) {
                        Result.success(recommend(snapshot, original, profile))
                    }
                    if (completed == null) shadowUnavailable("MEMORY_SHADOW_TIMEOUT")
                    completed?.getOrThrow()
                } catch (cancelled: CancellationException) {
                    // A cancelled optional read is not a failed measurement. Parent cancellation still propagates.
                    currentCoroutineContext().ensureActive()
                    shadowUnavailable("MEMORY_SHADOW_CANCELLED")
                    null
                } catch (_: Exception) {
                    shadowUnavailable("MEMORY_SHADOW_READ_FAILED")
                    null
                }
            }
        }
        suspend fun takeReadyShadow(): MemoryShadow? {
            val advice = shadowAdvice ?: return null
            if (!advice.isCompleted) return null // Never wait for Memory in the measurement path.
            shadowAdvice = null
            return try {
                currentCoroutineContext().ensureActive()
                advice.await()
            } catch (cancelled: CancellationException) {
                currentCoroutineContext().ensureActive()
                null
            }
        }
        val staged = checkpoint.algorithmVersion >= ResearchReport.STRATIFIED_ALGORITHM && plan.stopRules != null
        val screen = plan.profile ?: if (staged) ResearchProfile.quick.copy(repeats = 2) else ResearchProfile.quick
        val advanced = plan.profile ?: ResearchProfile.precise
        fun belongsToCurrentEvidence(measurement: ResearchMeasurement): Boolean =
            currentMeasurementOrigin == null || measurement.origin == currentMeasurementOrigin &&
                measurement.routeEvidence(report) != null && measurement.scoringVersion == ADAPTIVE_SCORING_VERSION

        suspend fun reserveBatch(profile: ResearchProfile, resources: List<ResearchResource>, batches: Int = 1) {
                currentCoroutineContext().ensureActive()
                if (pauseRequested()) throw Finished(ResearchOutcome.PAUSED)
                if (deadline != null && initialElapsed + now() - started >= deadline) throw Finished(ResearchOutcome.TIME)
                val planned = (resources.size.toLong() * profile.repeats + controlProbesPerBatch()) * batches
                val reserved = report.reservedProbes + planned
                if (reserved > Int.MAX_VALUE || plan.stopRules == null && reserved > plan.maxProbes)
                    throw Finished(ResearchOutcome.BUDGET)
                val reservation = planned * ResearchExpert.MAX_HTTP_BYTES_PER_PROBE
                val responseBudget = expert.responseBudgetKiB?.takeIf { plan.stopRules == null }?.times(1024L)
                if (report.reservedHttpBytes > Long.MAX_VALUE - reservation ||
                    responseBudget != null && report.reservedHttpBytes + reservation > responseBudget) {
                    throw Finished(ResearchOutcome.RESPONSE_BUDGET)
                }
                report = report.copy(reservedProbes = reserved.toInt(),
                    reservedHttpBytes = report.reservedHttpBytes + reservation,
                    elapsedMs = initialElapsed + now() - started)
                current = report
                save(report)
        }

        suspend fun checkpointFault(fault: ResearchBatchFault) {
                report = report.copy(lastTransportIssue = fault.issue, elapsedMs = initialElapsed + now() - started)
                current = report
                save(report)
        }

        suspend fun commit(candidate: Candidate, profile: ResearchProfile, phase: ResearchPhase, generation: Int,
                           resources: List<ResearchResource>, measured: ResearchMeasurement): ResearchMeasurement {
            check(measured.command == candidate.args.original && measured.profile == profile &&
                measured.phase == phase && measured.generation == generation) { "Measurement does not belong to its task" }
            measured.workerTask?.let { task ->
                check(task.runId == report.id && report.measurements.none { it.workerTask?.attemptId == task.attemptId }) {
                    "Worker attempt is stale or already committed"
                }
            }
            val result = measured.copy(expectedResources = resources, scoringVersion = ADAPTIVE_SCORING_VERSION)
            if (currentMeasurementOrigin != null && (!belongsToCurrentEvidence(result) ||
                    result.evidenceOutcomes(report).any { it == EvidenceOutcome.INVALID } || result.probes.isEmpty())) {
                val issue = ResearchTransportIssue(ResearchPathStage.CONTEXT, "MEASUREMENT_EVIDENCE_REJECTED",
                    result.total, result.total, resources.size * profile.repeats, retryable = false)
                val fault = ResearchBatchFault(issue)
                checkpointFault(fault)
                throw fault
            }
            // Commit only a completed advice snapshot together with the owner's valid checkpoint.
            val advice = if (phase == ResearchPhase.CONTROL) null else takeReadyShadow()
            report = report.copy(measurements = report.measurements + result, manualPending = null,
                memoryShadow = advice ?: report.memoryShadow, elapsedMs = initialElapsed + now() - started)
            current = report
            save(report)
            return result
        }

        suspend fun record(candidate: Candidate, profile: ResearchProfile, phase: ResearchPhase, generation: Int,
                           resources: List<ResearchResource>, allowRetry: Boolean = true, pair: ResearchPairMember? = null,
                           studyMember: ExactObjectStudyMember? = null, preReserved: Boolean = false): ResearchMeasurement {
            if (pair == null && !preReserved) reserveBatch(profile, resources)
            val measured = try {
                measure(candidate, profile, phase, generation, resources)
            } catch (fault: ResearchBatchFault) {
                checkpointFault(fault)
                val recovery = recoverTransport
                if (!allowRetry || !fault.issue.retryable || recovery == null) throw fault
                recovery(fault.issue)
                reserveBatch(profile, resources)
                try {
                    measure(candidate, profile, phase, generation, resources)
                } catch (repeated: ResearchBatchFault) {
                    checkpointFault(repeated)
                    throw repeated
                }
            }
            val result = commit(candidate, profile, phase, generation, resources,
                measured.copy(pair = pair, objectStudyMember = studyMember))
            if (pauseRequested()) throw Finished(ResearchOutcome.PAUSED)
            return result
        }

        fun cachedResult(
            candidate: Candidate, profile: ResearchProfile, phase: ResearchPhase, generation: Int,
            resources: List<ResearchResource> = plan.resources,
        ): ResearchMeasurement? = report.measurements.lastOrNull {
            it.command == candidate.args.original && it.profile == profile && it.phase == phase && it.generation == generation &&
                belongsToCurrentEvidence(it) && (!verifyImprovement || report.assessment(it).validity == MeasurementValidity.VALID)
        }?.takeIf { it.expectedResources == null || it.expectedResources == resources }

        suspend fun cached(candidate: Candidate, profile: ResearchProfile, phase: ResearchPhase, generation: Int,
                           resources: List<ResearchResource> = plan.resources): ResearchMeasurement =
            cachedResult(candidate, profile, phase, generation, resources) ?: record(candidate, profile, phase, generation, resources)

        suspend fun withoutRejectedLocalBatch(measurement: suspend () -> ResearchMeasurement): ResearchMeasurement? =
            try {
                measurement()
            } catch (fault: ResearchBatchFault) {
                if (!fault.issue.localBatchFailure || recoverTransport == null) throw fault
                null
            }

        suspend fun screenGeneration(candidates: List<Candidate>, generation: Int, resources: List<ResearchResource>):
            List<Pair<Candidate, ResearchMeasurement>> {
            val phase = ResearchPhase.SCREENING
            // Use the same admission, reservation and recovery path for every pool size.
            val results = linkedMapOf<Candidate, ResearchMeasurement>()
            val pending = ArrayDeque<ScreeningAttempt>()
            for (candidate in candidates) {
                val existing = cachedResult(candidate, screen, phase, generation, resources)
                if (existing == null) pending.addLast(ScreeningAttempt(candidate)) else results[candidate] = existing
            }
            coroutineScope {
                val running = linkedMapOf<ScreeningAttempt, Deferred<Result<ResearchMeasurement>>>()
                val recovering = linkedMapOf<ScreeningAttempt, Deferred<Result<Unit>>>()
                var stop: Finished? = null
                var failure: Throwable? = null
                while (pending.isNotEmpty() || running.isNotEmpty() || recovering.isNotEmpty()) {
                    if (pauseRequested() && stop == null) stop = Finished(ResearchOutcome.PAUSED)
                    if (stop != null || failure != null) {
                        // A retry is optional after a stop; do not wait for its backoff to enqueue work.
                        recovering.values.forEach { it.cancel() }
                        recovering.clear()
                    }
                    if (pending.isNotEmpty() && stop == null && failure == null) {
                        val permitted = currentScreeningLimit().coerceAtMost(screeningWorkers)
                        if (permitted < 1) stop = Finished(ResearchOutcome.PAUSED)
                        while (stop == null && pending.isNotEmpty() && running.size + recovering.size < permitted) {
                            val attempt = pending.removeFirst()
                            try {
                                reserveBatch(screen, resources)
                            } catch (limit: Finished) {
                                stop = limit
                                break
                            }
                            running[attempt] = async {
                                try {
                                    Result.success(measure(attempt.candidate, screen, phase, generation, resources))
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    Result.failure(error)
                                }
                            }
                        }
                    }
                    if (running.isEmpty() && recovering.isEmpty()) break
                    // Recoveries reserve only their own logical slot. Peer completions remain selectable.
                    // The scheduler alone owns checkpoints, budgets and enqueueing a retry.
                    val completion = select<ScreeningCompletion> {
                        running.forEach { (attempt, deferred) ->
                            deferred.onAwait { ScreeningCompletion.Measured(attempt, it) }
                        }
                        recovering.forEach { (attempt, deferred) ->
                            deferred.onAwait { ScreeningCompletion.Recovered(attempt, it) }
                        }
                    }
                    if (completion is ScreeningCompletion.Recovered) {
                        recovering.remove(completion.attempt)
                        val error = completion.result.exceptionOrNull()
                        if (error != null) {
                            if (failure == null) failure = error
                        } else if (failure == null && stop == null) {
                            pending.addFirst(completion.attempt.copy(isRetry = true))
                        }
                        continue
                    }
                    val measured = completion as ScreeningCompletion.Measured
                    val (attempt, response) = measured
                    running.remove(attempt)
                    val sample = response.getOrNull()
                    if (sample != null) {
                        results[attempt.candidate] = commit(attempt.candidate, screen, phase, generation, resources, sample)
                        continue
                    }
                    val error = checkNotNull(response.exceptionOrNull())
                    if (error !is ResearchBatchFault) {
                        if (failure == null) failure = error
                        continue
                    }
                    checkpointFault(error)
                    val recover = recoverTransport
                    when {
                        !attempt.isRetry && error.issue.retryable && recover != null -> {
                            if (failure == null && stop == null) {
                                recovering[attempt] = async {
                                    try {
                                        recover(error.issue)
                                        Result.success(Unit)
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (recoveryFailure: Exception) {
                                        Result.failure(recoveryFailure)
                                    }
                                }
                            }
                        }
                        attempt.isRetry && error.issue.localBatchFailure && recover != null -> Unit
                        else -> if (failure == null) failure = error
                    }
                }
                failure?.let { throw it }
                stop?.let { throw it }
                if (pauseRequested()) throw Finished(ResearchOutcome.PAUSED)
            }
            return candidates.mapNotNull { candidate -> results[candidate]?.let { candidate to it } }
        }

        // A below-target full comparison may still be worth a confirmation when
        // close to the goal. This is a scheduling heuristic, not evidence of failure.
        fun nearCreationTarget(sample: ResearchMeasurement): Boolean {
            val goal = plan.targetStability ?: return true
            if (plan.improve || sample.meetsTarget(plan)) return true
            val result = report.assessment(sample)
            if (result.validity != MeasurementValidity.VALID ||
                (sample.expectedResources ?: plan.resources) != plan.resources) return false
            val weakest = if (plan.stopRules == null) sample.weakestCategoryReachability()
                else result.weakestCategoryStability
            return weakest != null && weakest >= (goal - 10.0).coerceAtLeast(0.0) &&
                (result.successfulTrialRate ?: 0.0) > 0
        }

        suspend fun validate(candidate: Candidate, profile: ResearchProfile, generation: Int): List<ResearchMeasurement> {
            val validations = report.measurements.filter { it.phase == ResearchPhase.VALIDATION &&
                it.command == candidate.args.original && it.generation == generation && it.profile == profile &&
                    belongsToCurrentEvidence(it) && (!verifyImprovement || report.assessment(it).validity == MeasurementValidity.VALID) }.toMutableList()
            repeat((2 - validations.size).coerceAtLeast(0)) {
                if (validations.isNotEmpty() && !nearCreationTarget(validations.last())) return validations
                val result = withoutRejectedLocalBatch {
                    record(candidate, profile, ResearchPhase.VALIDATION, generation, plan.resources)
                } ?: return validations
                if (!verifyImprovement || report.assessment(result).validity == MeasurementValidity.VALID) {
                    validations.add(result)
                }
            }
            return validations
        }

        suspend fun confirmPaired(candidate: Candidate, baseline: Candidate, profile: ResearchProfile, generation: Int):
            List<ResearchMeasurement>? {
            val comparisonOrdinal = (report.measurements.maxOfOrNull { it.pair?.design?.comparisonOrdinal ?: 0 } ?: 0) + 1
            val design = ResearchPairDesign(candidate.args.original, comparisonOrdinal,
                plannedBlocks = expert.confirmationBlocks ?: 32, margin = (expert.pairedMarginBasisPoints ?: 500) / 10_000.0)
            val rows = mutableListOf<ResearchMeasurement>()
            val firstLook = design.rejectionLook ?: design.plannedBlocks
            for (block in 1..design.plannedBlocks) {
                // Reserve through the next statistical look before collecting its first probe.
                if (block == 1) reserveBatch(profile, plan.resources, batches = firstLook * 2)
                if (block == firstLook + 1) reserveBatch(profile, plan.resources, batches = (design.plannedBlocks - firstLook) * 2)
                val order = if (design.baselineFirst(block)) listOf(true, false) else listOf(false, true)
                for (original in order) {
                    val measured = withoutRejectedLocalBatch {
                        record(if (original) baseline else candidate, profile, ResearchPhase.VALIDATION,
                            generation, plan.resources, allowRetry = false, pair = ResearchPairMember(design, block, original))
                    } ?: return null
                    rows += measured
                }
                if (block == design.rejectionLook && report.evaluatePairs(design, rows).earlyRejection) return null
            }
            if (report.evaluatePairs(design, rows).verdict != PairedVerdict.IMPROVED) return null
            return rows.filter { it.pair?.baseline == false }
        }

        val target = plan.targetStability

        suspend fun searchUntilDone(): ResearchOutcome {
            if (study != null) {
                val profile = requireNotNull(plan.profile)
                // Use the canonical reservation, isolated measurement and checkpoint
                // path. Do not rank, stop on a V4 target or start adaptive Memory.
                for ((index, block) in study.blocks().withIndex()) {
                    val resources = listOf(block.contract.resource)
                    reserveBatch(profile, resources, batches = 3)
                    for (role in ExactObjectStudyRole.entries) {
                        val command = if (role == ExactObjectStudyRole.CANDIDATE) study.candidate else study.reference
                        record(Candidate(StrategyArguments.parse(command)), profile, ResearchPhase.CONTROL,
                            index + 1, resources, allowRetry = false, preReserved = true,
                            studyMember = ExactObjectStudyMember(block.contract.scenarioId, block.block, role))
                    }
                }
                return ResearchOutcome.MANUAL_COMPLETE
            }
            val manual = plan.manualCommands
            if (manual != null) {
                val profile = requireNotNull(plan.profile)
                var accepted = 0
                var rejected = false
                for ((index, command) in manual.withIndex()) {
                    val measurement = withoutRejectedLocalBatch {
                        cached(Candidate(StrategyArguments.parse(command)), profile, ResearchPhase.MANUAL, index + 1)
                    }
                    if (measurement == null) rejected = true else accepted++
                }
                if (!rejected) return ResearchOutcome.MANUAL_COMPLETE
                if (accepted == 0) throw ResearchBatchFault(checkNotNull(report.lastTransportIssue))
                return ResearchOutcome.MANUAL_PARTIAL
            }
            // Until Learning Progress is independently validated, saved recommendations cannot steer production.
            val search = AdaptiveSearch(if (currentMeasurementOrigin == null) plan else plan.copy(priorCommands = null),
                checkpoint.algorithmVersion, trialAdaptiveMutation = trialAdaptiveMutation,
                minimumCandidates = plan.workerPolicy?.requested ?: screeningWorkers)
            val direct = Candidate(StrategyArguments.parse(""))
            val baseline = Candidate(StrategyArguments.parse(plan.baseline))
            // The no-strategy reference is a short orientation sample in both
            // staged modes, independent of the selected candidate test profile.
            // Each actual worker batch still requires both boundary controls.
            // Improvement additionally measures the original on the full plan.
            val initialControlResources = if (runRouteControl && staged)
                screeningResources(plan.resources, plan.seed, 0) else plan.resources
            val initialControlProfile = if (runRouteControl && staged)
                ResearchProfile.quick.copy(repeats = 2, sni = screen.sni) else screen
            if (runRouteControl) withoutRejectedLocalBatch {
                record(direct, initialControlProfile, ResearchPhase.CONTROL, 0, initialControlResources)
            } else cached(direct, screen, ResearchPhase.CONTROL, 0)
            if (plan.improve) {
                val original = if (runRouteControl) record(baseline, screen, ResearchPhase.CONTROL, 0, plan.resources)
                    else cached(baseline, screen, ResearchPhase.CONTROL, 0)
                if (runRouteControl && report.assessment(original).validity != MeasurementValidity.VALID) {
                    val issue = ResearchTransportIssue(ResearchPathStage.UNKNOWN, "ORIGINAL_STRATEGY_NOT_MEASURABLE",
                        original.total, 0, plan.resources.size * screen.repeats, false)
                    val fault = ResearchBatchFault(issue)
                    report = report.copy(lastTransportIssue = issue)
                    current = report
                    save(report)
                    throw fault
                }
                startShadow(original, advanced)
            }
            var generation = report.measurements.maxOfOrNull { it.generation }?.coerceAtLeast(1) ?: 1
            var dryGenerations = 0
            var rejectedGenerations = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                if (pauseRequested()) return ResearchOutcome.PAUSED
                val snapshot = report
                val candidates = withContext(Dispatchers.Default) {
                    val older = snapshot.measurements.filter { it.generation < generation && belongsToCurrentEvidence(it) }
                    search.generation(generation, older, snapshot::assessment)
                }
                if (candidates.isEmpty()) {
                    dryGenerations++
                    if (!modern || dryGenerations >= 8) return ResearchOutcome.EXHAUSTED
                    generation++
                    continue
                }
                dryGenerations = 0
                val screenResources = if (staged) screeningResources(plan.resources, plan.seed, generation) else plan.resources
                val measuredRows = screenGeneration(candidates, generation, screenResources)
                val rankingSnapshot = report
                val ranked = withContext(Dispatchers.Default) {
                    measuredRows.map { it to rankingSnapshot.ranking(it.second) }
                        .sortedWith(compareByDescending<Pair<Pair<Candidate, ResearchMeasurement>, Double>> { it.second }
                            .thenBy { it.first.second.medianMs ?: Long.MAX_VALUE }).map { it.first }
                }
                if (ranked.isEmpty()) {
                    if (++rejectedGenerations == 2) throw ResearchBatchFault(checkNotNull(report.lastTransportIssue))
                    generation++
                    continue
                }
                rejectedGenerations = 0
                if (currentMeasurementOrigin != null) {
                    val evidenceSnapshot = report
                    val advice = withContext(Dispatchers.Default) {
                        evidenceSnapshot.informationGainAdvice(ranked.map { it.second }, generation)
                    }
                    if (advice != report.informationGainShadow) {
                        report = report.copy(informationGainShadow = advice)
                        current = report
                        save(report)
                    }
                }
                // A zero score is a legitimate resource result; keep exploring once infrastructure is established.
                for ((rank, entry) in ranked.take(expert.finalistCount).withIndex()) {
                    val (candidate, measured) = entry
                    if (report.assessment(measured).successfulTrialRate?.let { it > 0 } != true) continue
                    val selection = plan.profile ?: ResearchProfile.balanced
                    val precheck = if (selection == screen && screenResources == plan.resources) measured
                        else withoutRejectedLocalBatch { cached(candidate, selection, ResearchPhase.COMPARISON, generation) } ?: continue
                    if (report.assessment(precheck).successfulTrialRate?.let { it > 0 } != true ||
                        target != null && !precheck.meetsTarget(plan) &&
                            (rank != 0 || report.confirmed.isNotEmpty() || !nearCreationTarget(precheck))
                    ) continue
                    if (plan.improve && currentMeasurementOrigin != null) {
                        val paired = confirmPaired(candidate, baseline, advanced, generation) ?: continue
                        if (target != null && paired.all { it.meetsTarget(plan) }) return ResearchOutcome.TARGET
                        continue
                    }
                    val validations = validate(candidate, advanced, generation)
                    if (validations.size < 2) continue
                    if (verifyImprovement && plan.improve) {
                        val original = cached(baseline, advanced, ResearchPhase.COMPARISON, generation)
                        if (!validations.all { report.improves(it, original) }) continue
                    }
                    if (target == null || validations.any { !it.meetsTarget(plan) }) continue
                    // Borderline automatic finalists get a separate, longer pair of tests.
                    val floor = validations.mapNotNull(ResearchMeasurement::weakestCategoryReachability).minOrNull()
                    val needsExploration = modern && plan.profile == null && floor != null &&
                        floor < 100.0 && floor <= target + 3
                    val finalProfile = if (needsExploration) ResearchProfile.exploratory else advanced
                    val finalResults = if (needsExploration) validate(candidate, finalProfile, generation) else validations
                    if (finalResults.size < 2 || finalResults.any { !it.meetsTarget(plan) } ||
                        currentMeasurementOrigin != null && !report.matchesControlPair(finalResults.takeLast(2))) continue
                    if (!plan.improve) return ResearchOutcome.TARGET
                    val comparison = cached(baseline, finalProfile, ResearchPhase.COMPARISON, generation)
                    if (!modern && finalResults.minOf { it.score } > comparison.score) return ResearchOutcome.TARGET
                    if (modern && finalResults.all { report.improves(it, comparison) }) return ResearchOutcome.TARGET
                }
                generation++
            }
        }

        try {
            val outcome = try {
                if (deadline == null) searchUntilDone()
                else withTimeoutOrNull((deadline - initialElapsed).coerceAtLeast(0L)) { searchUntilDone() } ?: ResearchOutcome.TIME
            } catch (done: Finished) {
                done.reason
            }
            val advice = takeReadyShadow()
            report.copy(outcome = outcome, memoryShadow = advice ?: report.memoryShadow,
                elapsedMs = initialElapsed + now() - started).also {
                current = it
                save(it)
            }
        } finally {
            // Do not await late advice to complete the report or let it publish into a later run.
            // Structured cancellation retains ownership of the child (blocking DB calls still need separate isolation).
            shadowAdvice?.let { pending ->
                if (!pending.isCompleted) shadowUnavailable("MEMORY_SHADOW_NOT_READY")
                pending.cancel()
            }
        }
    }
}

/** Use a rotating deterministic sample shared by all candidates in the generation. */
internal fun screeningResources(
    resources: List<ResearchResource>,
    seed: Long,
    generation: Int,
): List<ResearchResource> = resources.groupBy(ResearchResource::category).values.flatMapIndexed { index, group ->
    val random = kotlin.random.Random(seed xor (generation.toLong() shl 32) xor index.toLong())
    group.shuffled(random).take(2)
}
