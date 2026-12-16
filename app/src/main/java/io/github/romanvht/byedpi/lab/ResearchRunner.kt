package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

internal class ResearchRunner(
    private val now: () -> Long,
    private val measure: suspend (Candidate, ResearchProfile, ResearchPhase, Int, List<ResearchResource>) -> ResearchMeasurement,
    private val save: suspend (ResearchReport) -> Unit,
    private val pauseRequested: () -> Boolean = { false },
    private val runRouteControl: Boolean = false,
    private val recoverTransport: (suspend (ResearchTransportIssue) -> Unit)? = null,
    private val currentMeasurementOrigin: ResearchMeasurementOrigin? = null,
    private val controlProbesPerBatch: (ResearchPhase) -> Int = { 0 },
    private val trialAdaptiveMutation: Boolean = false,
    private val recommendInShadow: (suspend (ResearchReport, ResearchMeasurement, ResearchProfile) -> MemoryShadow?)? = null,
    private val shadowContextCurrent: (ResearchReport) -> Boolean = { true },
    private val onRetryStarted: (Candidate, ResearchPhase, Int) -> Unit = { _, _, _ -> },
    private val prepareCheckpoint: suspend (ResearchReport) -> ResearchReport = { it },
    private val onExitBoundary: suspend () -> Unit = {},
    private val shadowLane: ResearchShadowLane = researchShadowLane,
) {
    var current: ResearchReport? = null
        private set

    private class Finished(val reason: ResearchOutcome) : RuntimeException()
    private data class ScreeningAttempt(val candidate: Candidate, val isRetry: Boolean = false)

    suspend fun run(checkpoint: ResearchReport, screeningWorkers: Int = 1,
                    currentScreeningLimit: () -> Int = { screeningWorkers }): ResearchReport = coroutineScope {
        require(screeningWorkers in ResearchWorkerPolicy.levels)
        val plan = checkpoint.plan
        val modern = checkpoint.algorithmVersion >= ResearchReport.MULTIFACTOR_ALGORITHM
        val verifyImprovement = checkpoint.algorithmVersion >= ResearchReport.CONFIRMED_IMPROVEMENT_ALGORITHM
        val expert = plan.expert ?: ResearchExpert()
        require(expert.isValid() && plan.stopRules?.validExtraLimits() != false)
        require(plan.contentSearchRevision == null || checkpoint.algorithmVersion >= ResearchReport.FULL_COVERAGE_ALGORITHM &&
            io.github.romanvht.byedpi.benchmark.validContentCalibration(plan))
        val initialElapsed = checkpoint.elapsedMs
        val deadline = plan.timeLimitSeconds?.times(1000L)
        val started = now()
        var report = checkpoint.copy(outcome = null, issue = null, memoryShadow = null, informationGainShadow = null,
            pairedFutilityShadow = null)
        current = report
        val measurementIndex = ResearchMeasurementIndex()
        val shadow = ResearchShadowRead<MemoryShadow>(this, lane = shadowLane)
        val adaptive = checkpoint.controlMode == ResearchControlMode.ADAPTIVE && !checkpoint.isManual
        var adaptiveShadowStarted = false
        val staged = checkpoint.algorithmVersion >= ResearchReport.STRATIFIED_ALGORITHM && plan.stopRules != null
        val fullCoverage = checkpoint.algorithmVersion >= ResearchReport.FULL_COVERAGE_ALGORITHM
        val depth = ResearchDepthPolicy.resolve(plan.profile, checkpoint.algorithmVersion, staged, checkpoint.isManual)
        val screen = depth.screening
        val advanced = depth.validation
        fun belongsToCurrentEvidence(measurement: ResearchMeasurement): Boolean =
            currentMeasurementOrigin == null || measurement.origin == currentMeasurementOrigin &&
                measurement.rankingReceipt(report) != null && measurement.scoringVersion == ADAPTIVE_SCORING_VERSION

        suspend fun persist() {
            report = prepareCheckpoint(report)
            current = report
            save(report)
        }

        suspend fun reserveBatch(profile: ResearchProfile, resources: List<ResearchResource>, phase: ResearchPhase,
                                 batches: Int = 1, allowPartial: Boolean = false): Int {
            currentCoroutineContext().ensureActive()
            if (pauseRequested()) throw Finished(ResearchOutcome.PAUSED)
            if (deadline != null && initialElapsed + now() - started >= deadline) throw Finished(ResearchOutcome.TIME)
            require(batches > 0)
            val perBatch = resources.size.toLong() * profile.repeats + controlProbesPerBatch(phase)
            require(perBatch >= 0)
            val probeLimit = if (plan.stopRules == null) plan.maxProbes.toLong()
                else (plan.stopRules.probeLimit ?: Int.MAX_VALUE).toLong()
            val probeCapacity = if (perBatch == 0L) batches.toLong() else
                ((probeLimit - report.reservedProbes).coerceAtLeast(0L) / perBatch)
            if (probeCapacity == 0L || !allowPartial && probeCapacity < batches)
                throw Finished(ResearchOutcome.BUDGET)
            val perBatchBytes = perBatch * ResearchExpert.MAX_HTTP_BYTES_PER_PROBE
            val responseBudget = expert.responseBudgetKiB?.takeIf { plan.stopRules == null }?.times(1024L)
                ?: Long.MAX_VALUE
            val byteCapacity = if (perBatchBytes == 0L) batches.toLong() else
                ((responseBudget - report.reservedHttpBytes).coerceAtLeast(0L) / perBatchBytes)
            if (byteCapacity == 0L || !allowPartial && byteCapacity < batches)
                throw Finished(ResearchOutcome.RESPONSE_BUDGET)
            val granted = minOf(batches.toLong(), probeCapacity, byteCapacity).toInt()
            report = report.copy(reservedProbes = (report.reservedProbes + perBatch * granted).toInt(),
                reservedHttpBytes = report.reservedHttpBytes + perBatchBytes * granted,
                elapsedMs = initialElapsed + now() - started)
            // One durable reservation for this wave; no task starts before save returns.
            // Paired statistical looks still reserve all-or-nothing.
            persist()
            return granted
        }

        suspend fun checkpointFault(fault: ResearchBatchFault) {
                report = report.copy(lastTransportIssue = fault.issue, elapsedMs = initialElapsed + now() - started)
                persist()
        }

        suspend fun mergeReadyShadow() {
            val advice = shadow.poll() ?: return
            if (pauseRequested()) return
            val applicable = try {
                shadowContextCurrent(report)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            if (applicable) report = report.copy(memoryShadow = advice)
        }

        suspend fun commit(candidate: Candidate, profile: ResearchProfile, phase: ResearchPhase, generation: Int,
                           resources: List<ResearchResource>, measured: ResearchMeasurement): ResearchMeasurement {
            check(measured.command == candidate.args.original && measured.profile == profile &&
                measured.phase == phase && measured.generation == generation) { "Measurement does not belong to its task" }
            measured.workerTask?.let { task ->
                check(task.runId == report.id && !measurementIndex.containsAttempt(report.measurements, task.attemptId)) {
                    "Worker attempt is stale or already committed"
                }
            }
            val result = measured.copy(expectedResources = resources, scoringVersion = ADAPTIVE_SCORING_VERSION)
            if (currentMeasurementOrigin != null && (!belongsToCurrentEvidence(result) ||
                    !result.acceptsEvidence(report))) {
                val issue = ResearchTransportIssue(ResearchPathStage.CONTEXT, "MEASUREMENT_EVIDENCE_REJECTED",
                    result.total, result.total, resources.size * profile.repeats, retryable = false)
                val fault = ResearchBatchFault(issue)
                checkpointFault(fault)
                throw fault
            }
            val previousMeasurements = report.measurements
            report = report.copy(measurements = previousMeasurements + result, manualPending = null, elapsedMs = initialElapsed + now() - started)
            measurementIndex.appended(previousMeasurements, report.measurements, result)
            mergeReadyShadow()
            persist()
            if (phase == ResearchPhase.SCREENING) {
                if (adaptive && !adaptiveShadowStarted && report.memoryEpoch != null &&
                    result.routeEvidence(report) != null) {
                    adaptiveShadowStarted = true
                    recommendInShadow?.let { recommend ->
                        val snapshot = report
                        shadow.prepare { recommend(snapshot, result, advanced) }
                    }
                }
                shadow.afterScreeningSaved()
            }
            return result
        }

        suspend fun record(candidate: Candidate, profile: ResearchProfile, phase: ResearchPhase, generation: Int,
                           resources: List<ResearchResource>, allowRetry: Boolean = true, pair: ResearchPairMember? = null): ResearchMeasurement {
            if (pair == null) reserveBatch(profile, resources, phase)
            val measured = try {
                measure(candidate, profile, phase, generation, resources)
            } catch (fault: ResearchBatchFault) {
                checkpointFault(fault)
                val recovery = recoverTransport
                if (!allowRetry || !fault.issue.retryable || recovery == null) throw fault
                recovery(fault.issue)
                reserveBatch(profile, resources, phase)
                try {
                    onRetryStarted(candidate, phase, generation)
                    measure(candidate, profile, phase, generation, resources)
                } catch (repeated: ResearchBatchFault) {
                    checkpointFault(repeated)
                    throw repeated
                }
            }
            val result = commit(candidate, profile, phase, generation, resources, measured.copy(pair = pair))
            if (pauseRequested()) throw Finished(ResearchOutcome.PAUSED)
            return result
        }

        fun cachedResult(
            candidate: Candidate, profile: ResearchProfile, phase: ResearchPhase, generation: Int,
            resources: List<ResearchResource> = plan.resources,
        ): ResearchMeasurement? = measurementIndex.matching(report.measurements, candidate.args.original, profile, phase, generation)
            .lastOrNull {
                belongsToCurrentEvidence(it) && (!verifyImprovement || report.assessment(it).validity == MeasurementValidity.VALID)
            }?.takeIf { it.expectedResources == null || it.expectedResources == resources }

        suspend fun cached(candidate: Candidate, profile: ResearchProfile, phase: ResearchPhase, generation: Int,
                           resources: List<ResearchResource> = plan.resources): ResearchMeasurement =
            cachedResult(candidate, profile, phase, generation, resources) ?: record(candidate, profile, phase, generation, resources)

        suspend fun <T> withoutRejectedLocalBatch(measurement: suspend () -> T): T? =
            try {
                measurement()
            } catch (fault: ResearchBatchFault) {
                if (!fault.issue.localBatchFailure || recoverTransport == null) throw fault
                null
            }

        suspend fun screenGeneration(candidates: List<Candidate>, generation: Int, resources: List<ResearchResource>):
            List<Pair<Candidate, ResearchMeasurement>> {
            val phase = ResearchPhase.SCREENING
            if (screeningWorkers <= 1) return candidates.mapNotNull { candidate ->
                try {
                    withoutRejectedLocalBatch { cached(candidate, screen, phase, generation, resources) }?.let { candidate to it }
                } catch (fault: ResearchBatchFault) {
                    if (!adaptive || !fault.issue.screeningShapeRejected) throw fault
                    null
                }
            }
            val results = linkedMapOf<Candidate, ResearchMeasurement>()
            val pending = ArrayDeque<ScreeningAttempt>()
            for (candidate in candidates) {
                val existing = cachedResult(candidate, screen, phase, generation, resources)
                if (existing == null) pending.addLast(ScreeningAttempt(candidate)) else results[candidate] = existing
            }
            coroutineScope {
                val running = linkedMapOf<ScreeningAttempt, Deferred<Result<ResearchMeasurement>>>()
                var stop: Finished? = null
                var failure: Throwable? = null
                while (pending.isNotEmpty() || running.isNotEmpty()) {
                    if (pending.isNotEmpty() && stop == null && failure == null) {
                        val permitted = currentScreeningLimit().coerceAtMost(screeningWorkers)
                        if (permitted < 1) stop = Finished(ResearchOutcome.PAUSED)
                        while (stop == null && pending.isNotEmpty() && running.size < permitted) {
                            val requested = if (adaptive) minOf(pending.size, permitted - running.size) else 1
                            val granted = try {
                                reserveBatch(screen, resources, phase, batches = requested, allowPartial = adaptive)
                            } catch (limit: Finished) {
                                stop = limit
                                break
                            }
                            repeat(granted) {
                                val attempt = pending.removeFirst()
                                running[attempt] = async {
                                    try {
                                        if (attempt.isRetry) onRetryStarted(attempt.candidate, phase, generation)
                                        Result.success(measure(attempt.candidate, screen, phase, generation, resources))
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (error: Exception) {
                                        Result.failure(error)
                                    }
                                }
                            }
                        }
                    }
                    if (running.isEmpty()) break
                    // Each available slot can claim the next task. The scheduler alone writes checkpoints.
                    val (attempt, response) = select<Pair<ScreeningAttempt, Result<ResearchMeasurement>>> {
                        running.forEach { (attempt, deferred) -> deferred.onAwait { attempt to it } }
                    }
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
                    // Shared execution integrity failure is not a candidate-local
                    // retry. Cancel and join siblings instead of draining more batches.
                    if (isProbeExecutionFault(error.issue.reason)) throw error
                    val recover = recoverTransport
                    when {
                        adaptive && error.issue.screeningShapeRejected -> Unit
                        !attempt.isRetry && error.issue.retryable && recover != null -> {
                            if (failure == null && stop == null) {
                                try {
                                    recover(error.issue)
                                    pending.addFirst(attempt.copy(isRetry = true))
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (recoveryFailure: Exception) {
                                    failure = recoveryFailure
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

        suspend fun validate(candidate: Candidate, profile: ResearchProfile, generation: Int): List<ResearchMeasurement> {
            val validations = measurementIndex.matching(report.measurements, candidate.args.original, profile,
                ResearchPhase.VALIDATION, generation).filter {
                belongsToCurrentEvidence(it) && (!verifyImprovement || report.assessment(it).validity == MeasurementValidity.VALID)
            }.toMutableList()
            repeat((2 - validations.size).coerceAtLeast(0)) {
                val result = record(candidate, profile, ResearchPhase.VALIDATION, generation, plan.resources)
                if (!verifyImprovement || report.assessment(result).validity == MeasurementValidity.VALID) {
                    validations.add(result)
                }
            }
            return validations
        }

        suspend fun confirmPaired(candidate: Candidate, baseline: Candidate, profile: ResearchProfile, generation: Int):
            List<ResearchMeasurement>? {
            val comparisonOrdinal = measurementIndex.maxComparisonOrdinal(report.measurements) + 1
            val design = ResearchPairDesign(candidate.args.original, comparisonOrdinal,
                plannedBlocks = expert.confirmationBlocks ?: 32, margin = (expert.pairedMarginBasisPoints ?: 500) / 10_000.0)
            val rows = mutableListOf<ResearchMeasurement>()
            val firstLook = design.rejectionLook ?: design.plannedBlocks
            for (block in 1..design.plannedBlocks) {
                // Reserve through the next statistical look before collecting its first probe.
                if (block == 1) reserveBatch(profile, plan.resources, ResearchPhase.VALIDATION, batches = firstLook * 2)
                if (block == firstLook + 1) reserveBatch(profile, plan.resources, ResearchPhase.VALIDATION, batches = (design.plannedBlocks - firstLook) * 2)
                val order = if (design.baselineFirst(block)) listOf(true, false) else listOf(false, true)
                for (original in order) {
                    rows += record(if (original) baseline else candidate, profile, ResearchPhase.VALIDATION,
                        generation, plan.resources, allowRetry = false, pair = ResearchPairMember(design, block, original))
                }
                if (block == design.rejectionLook) {
                    val interim = report.evaluatePairs(design, rows)
                    if (interim.earlyRejection) return null
                    if (adaptive) {
                        val advice = pairedFutilityAdvice(design, interim,
                            plan.resources.count { !it.category.isOptionalResearchCategory() })
                        if (advice != null) {
                            report = report.copy(pairedFutilityShadow = advice)
                            // The next durable reservation (or final save) carries the advice.
                            // No extra write, no new look, no early stop.
                            current = report
                        }
                    }
                }
            }
            if (report.evaluatePairs(design, rows).verdict != PairedVerdict.IMPROVED) return null
            return rows.filter { it.pair?.baseline == false }
        }

        val target = plan.targetStability

        suspend fun searchUntilDone(): ResearchOutcome {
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
                creationSlots = screeningWorkers.takeIf { adaptive &&
                    checkpoint.algorithmVersion >= ResearchReport.CREATION_POOL_ALGORITHM })
            val direct = Candidate(StrategyArguments.parse(""))
            val baseline = Candidate(StrategyArguments.parse(plan.baseline))
            // Adaptive screening has its own real loopback proof. Do not spend a full
            // resource batch on an upfront direct test. Improvement still compares against
            // the original in independent A/B or B/A blocks at the validation stage.
            if (!adaptive) {
                if (runRouteControl) withoutRejectedLocalBatch { record(direct, screen, ResearchPhase.CONTROL, 0, plan.resources) }
                else cached(direct, screen, ResearchPhase.CONTROL, 0)
            }
            if (plan.improve && !adaptive) {
                val original = if (runRouteControl) record(baseline, screen, ResearchPhase.CONTROL, 0, plan.resources)
                    else cached(baseline, screen, ResearchPhase.CONTROL, 0)
                if (runRouteControl && report.assessment(original).validity != MeasurementValidity.VALID) {
                    val issue = ResearchTransportIssue(ResearchPathStage.UNKNOWN, "ORIGINAL_STRATEGY_NOT_MEASURABLE",
                        original.total, 0, plan.resources.size * screen.repeats, false)
                    val fault = ResearchBatchFault(issue)
                    report = report.copy(lastTransportIssue = issue)
                    persist()
                    throw fault
                }
                recommendInShadow?.let { recommend ->
                    val snapshot = report
                    shadow.prepare { recommend(snapshot, original, advanced) }
                }
            }
            var generation = report.measurements.maxOfOrNull { it.generation }?.coerceAtLeast(1) ?: 1
            var dryGenerations = 0
            var rejectedGenerations = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                if (pauseRequested()) return ResearchOutcome.PAUSED
                if (plan.stopRules?.generationLimit?.let { generation > it } == true) return ResearchOutcome.BUDGET
                val older = report.measurements.filter { it.generation < generation && belongsToCurrentEvidence(it) }
                val candidates = search.generation(generation, older, report::assessment)
                if (candidates.isEmpty()) {
                    dryGenerations++
                    if (!modern || dryGenerations >= 8) return ResearchOutcome.EXHAUSTED
                    generation++
                    continue
                }
                dryGenerations = 0
                val screenResources = if (staged && !fullCoverage) screeningResources(plan.resources, plan.seed, generation) else plan.resources
                val rankedAssessments = screenGeneration(candidates, generation, screenResources)
                    .map { it to report.assessment(it.second) }
                    .sortedWith(compareByDescending<Pair<Pair<Candidate, ResearchMeasurement>, ResearchAssessment>> {
                        if (modern) screeningSearchPriority(plan, it.second) ?: Double.NEGATIVE_INFINITY else it.first.second.score
                    }.thenBy { it.second.latencyP50Ms ?: Long.MAX_VALUE })
                val ranked = rankedAssessments.map { it.first }
                if (ranked.isEmpty()) {
                    if (++rejectedGenerations == 2) throw ResearchBatchFault(checkNotNull(report.lastTransportIssue))
                    generation++
                    continue
                }
                rejectedGenerations = 0
                if (currentMeasurementOrigin != null) {
                    val advice = report.informationGainAdvice(ranked.map { it.second }, generation)
                    if (advice != report.informationGainShadow) {
                        report = report.copy(informationGainShadow = advice)
                        persist()
                    }
                }
                // A zero score is a legitimate resource result; keep exploring once infrastructure is established.
                val finalists = selectScreeningCohort(plan, rankedAssessments, expert.finalistCount) { it.second }
                for ((rank, entry) in finalists.map { it.first }.withIndex()) {
                    val (candidate, measured) = entry
                    if (!screeningCandidateHasEvidence(plan, report.assessment(measured))) continue
                    val selection = depth.comparison
                    // Full-catalog screening is still a preliminary control scope.
                    // Identical profile and catalog do not make it a STANDARD comparison.
                    val precheck = if (selection == screen && screenResources == plan.resources &&
                        !(fullCoverage && adaptive)) measured
                        else withoutRejectedLocalBatch { cached(candidate, selection, ResearchPhase.COMPARISON, generation) } ?: continue
                    if (plan.contentSearchRevision != null) {
                        // Pilot: full content comparison and two independent attempts,
                        // not the old HTTP target or paired superiority decision.
                        if (report.assessment(precheck).contentCalibration?.allPassed != true) continue
                        if (plan.improve) withoutRejectedLocalBatch {
                            cached(baseline, selection, ResearchPhase.COMPARISON, generation)
                        }
                        withoutRejectedLocalBatch { validate(candidate, advanced, generation) }
                        continue
                    }
                    if (report.assessment(precheck).successfulTrialRate?.let { it > 0 } != true ||
                        target != null && !precheck.meetsTarget(plan) && (rank != 0 || report.confirmed.isNotEmpty())
                    ) continue
                    if (plan.improve && currentMeasurementOrigin != null) {
                        val paired = withoutRejectedLocalBatch { confirmPaired(candidate, baseline, advanced, generation) } ?: continue
                        if (target != null && paired.all { it.meetsTarget(plan) }) return ResearchOutcome.TARGET
                        continue
                    }
                    val validations = withoutRejectedLocalBatch { validate(candidate, advanced, generation) } ?: continue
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
                    val finalResults = if (needsExploration)
                        withoutRejectedLocalBatch { validate(candidate, finalProfile, generation) } ?: continue
                    else validations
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

        val outcome = try {
            if (deadline == null) searchUntilDone()
            else withTimeoutOrNull((deadline - initialElapsed).coerceAtLeast(0L)) { searchUntilDone() } ?: ResearchOutcome.TIME
        } catch (done: Finished) {
            done.reason
        } finally {
            shadow.cancel()
            onExitBoundary()
        }
        report = report.copy(outcome = outcome, elapsedMs = initialElapsed + now() - started)
        persist()
        report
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
