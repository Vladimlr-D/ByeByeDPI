package io.github.romanvht.byedpi.lab

import com.google.gson.Gson
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class ResearchPairedScoringTest {
    private val targets = listOf(ResearchResource("https://a.example", "startup"), ResearchResource("https://b.example", "preview"))
    private val profile = ResearchProfile.quick
    private fun id() = UUID.randomUUID().toString()
    private val report = ResearchReport(id(), 0, ResearchPlan(true, "-s1", 1, targets, emptyList(), profile,
        90, 60, 200, "controlled", 17L, emptyList(), emptyMap(), "fixture.example"))
    private fun control(): ResearchControlTrail {
        val payload = knowledgeDigest("test-object")
        val before = ResearchControlWitness(id(), id(), 10, knowledgeDigest("test-route"), 200, 11, payload)
        return ResearchControlTrail(knowledgeDigest("test-contract"), 11, payload, 11, 12,
            before, before.copy(id = id(), elapsedMs = 13))
    }
    private val origin = ResearchMeasurementOrigin(1837, "0123456", id())

    private fun samples(design: ResearchPairDesign, works: (baseline: Boolean, resource: Int) -> Boolean): List<ResearchMeasurement> =
        (1..design.plannedBlocks).flatMap { block ->
            val first = design.baselineFirst(block)
            listOf(first, !first).map { baseline ->
                val task = ResearchWorkerTask(report.id, id(), id(), id())
                val row = ResearchMeasurement(if (baseline) report.plan.baseline else design.candidate,
                    null, 1, ResearchPhase.VALIDATION, profile,
                    targets.mapIndexed { index, resource ->
                        val successful = works(baseline, index)
                        ResearchProbe(resource.url, resource.category, 9L, successful,
                            failure = ProbeFailure.TIMEOUT.takeUnless { successful }, socksReplyCode = 0,
                            plannedOrdinal = index + 1, repeatOrdinal = 1, deadlineMs = 3000)
                    }, "fixture", 100, targets, ADAPTIVE_SCORING_VERSION, task, origin,
                    pair = ResearchPairMember(design, block, baseline))
                row.copy(routeReceipt = ResearchRouteReceipt(task, origin, report.plan.networkHandle, id(), row.appliedStrategyHash(), control()))
            }
        }

    @Test fun creationAndImprovementJsonExportKeepsRouteReceiptsSeparateFromApplicationSessions() {
        val row = samples(ResearchPairDesign("-s2", 1, 64)) { _, _ -> true }.first()
        for (improve in listOf(false, true)) {
            val plan = report.plan.copy(improve = improve)
            for ((rows, expected) in listOf(listOf(row) to 1, listOf(row, row) to 0,
                listOf(row.copy(command = "-s999")) to 0, listOf(row.copy(routeReceipt = null)) to 0,
                emptyList<ResearchMeasurement>() to 0)) {
                val snapshot = report.copy(plan = plan, measurements = rows)
                val json = com.google.gson.JsonParser.parseString(exportResearchJson(snapshot)).asJsonObject
                val shadow = json.getAsJsonObject("functionalEvidenceShadow")
                assertEquals(expected, shadow["uniqueStrictRouteReceipts"].asInt)
                assertEquals(if (rows.size == 2) 2 else 0, shadow["replayedStrictRouteReceipts"].asInt)
                assertEquals(0, shadow["qualifiedApplicationSessions"].asInt)
                assertEquals("NOT_MEASURED", shadow["status"].asString)
                assertTrue(json["functionalStability"].isJsonNull)
                assertEquals(snapshot, Gson().fromJson(json, ResearchReport::class.java))
            }
        }
    }

    @Test fun alternatingIndependentBlocksCanConfirmImprovement() {
        val design = ResearchPairDesign("-s2", 1, 64)
        val rows = samples(design) { baseline, _ -> !baseline }
        assertEquals(listOf(true, false, false, true), rows.take(4).map { it.pair?.baseline })
        val result = report.evaluatePairs(design, rows)
        assertEquals(PairedVerdict.IMPROVED, result.verdict)
        assertEquals(64, result.validBlocks)
        assertEquals(ConfirmationLook.FINAL, result.assessedLook)
        assertFalse(result.earlyRejection)
        assertTrue(result.effects.all { it.lower > design.margin })
        assertEquals(listOf("-s2"), report.copy(measurements = rows).confirmed.map { it.command })
    }

    @Test fun standardControlSupportsPairedResearchButNotAttestationOrLearning() {
        val design = ResearchPairDesign("-s2", 1, 64)
        val rows = samples(design) { baseline, _ -> !baseline }.map { row ->
            val trail = ResearchStandardControlTrail(ResearchControlEndpoint.ANDROID.contractSha256, 12, 14,
                ResearchStandardObservation(id(), 10, null), ResearchStandardObservation(id(), 11, 0),
                ResearchStandardObservation(id(), 15, null), ResearchStandardObservation(id(), 16, 0))
            row.copy(routeReceipt = checkNotNull(row.routeReceipt).copy(control = null, standard = trail))
        }
        val standard = report.copy(measurements = rows, controlMode = ResearchControlMode.STANDARD)
        assertEquals(PairedVerdict.IMPROVED, standard.evaluatePairs(design, rows).verdict)
        assertEquals(listOf("-s2"), standard.confirmed.map { it.command })
        assertNull(rows.first().attestedExternalRoute(standard))
        assertNull(standard.pairedKnowledge(design))
        assertNull(rows.first().routeEvidence(standard.copy(controlMode = ResearchControlMode.STRICT)))

        val row = rows.first()
        val receipt = checkNotNull(row.routeReceipt)
        val trail = checkNotNull(receipt.standard)
        val changed = row.copy(routeReceipt = receipt.copy(standard = trail.copy(
            endpointFingerprint = ResearchControlEndpoint.CLOUDFLARE.contractSha256)))
        assertEquals(PairedVerdict.INSUFFICIENT_EVIDENCE, standard.evaluatePairs(design, listOf(changed) + rows.drop(1)).verdict)
        assertNull(row.copy(routeReceipt = receipt.copy(standard =
            trail.copy(directAfter = trail.directAfter.copy(elapsedMs = 5015)))).routeEvidence(standard))
        assertNull(row.copy(routeReceipt = receipt.copy(standard =
            trail.copy(workerAfter = trail.directAfter))).routeEvidence(standard))
    }

    @Test fun memoryAgingUsesTheObservationTimeInsteadOfCheckpointRewriteTime() {
        val design = ResearchPairDesign("-s2", 1, 64)
        val rows = samples(design) { baseline, _ -> !baseline }.mapIndexed { index, row ->
            row.copy(observedAtMs = 100L + index)
        }
        val measured = report.copy(updatedAt = 900L, measurements = rows)
        val restored = measured.copy(updatedAt = 10_000L)
        val original = checkNotNull(measured.pairedKnowledge(design))
        assertEquals(227L, original.value.capturedAtMs)
        assertEquals(original, restored.pairedKnowledge(design))
    }

    @Test fun failingMandatoryPreviewOutweighsImprovedStartup() {
        val design = ResearchPairDesign("-s2", 1, 64)
        val rows = samples(design) { baseline, resource -> if (resource == 0) !baseline else baseline }
        assertEquals(PairedVerdict.DEGRADED, report.evaluatePairs(design, rows).verdict)
        assertTrue(report.copy(measurements = rows).confirmed.isEmpty())
    }

    @Test fun missingRouteSwappedOrderAndReplayInvalidateWholeBlocks() {
        val design = ResearchPairDesign("-s2", 1, 64)
        val rows = samples(design) { baseline, _ -> !baseline }
        val edited = rows.toMutableList()
        edited[0] = rows[0].copy(routeReceipt = null)
        edited[2] = rows[3]
        edited[3] = rows[2]
        edited[8] = rows[4].copy(pair = rows[8].pair)
        val result = report.evaluatePairs(design, edited)
        assertEquals(61, result.validBlocks)
        assertEquals(3, result.excludedBlocks)
        assertEquals(PairedVerdict.INSUFFICIENT_EVIDENCE, result.verdict)
        assertTrue(report.copy(measurements = edited).confirmed.isEmpty())
    }

    @Test fun equivalentRequiresACompleteScheduleWithAPreciseInterval() {
        val design = ResearchPairDesign("-s2", 1, 64)
        val rows = samples(design) { _, _ -> true }
        assertEquals(PairedVerdict.INSUFFICIENT_EVIDENCE, report.evaluatePairs(design, rows).verdict)
        assertTrue(report.evaluatePairs(design, rows.dropLast(2)).effects.isEmpty())
        val precise = design.copy(plannedBlocks = 1024)
        assertEquals(PairedVerdict.PRACTICALLY_EQUIVALENT, report.evaluatePairs(precise, samples(precise) { _, _ -> true }).verdict)
    }

    @Test fun registeredInterimLookMayRejectButNeverPromote() {
        val design = ResearchPairDesign("-s2", 1, 64)
        val improved = samples(design) { baseline, _ -> !baseline }.take(64)
        val degraded = samples(design) { baseline, _ -> baseline }.take(64)
        assertEquals(PairedVerdict.INSUFFICIENT_EVIDENCE, report.evaluatePairs(design, improved).verdict)
        assertEquals(PairedVerdict.INSUFFICIENT_EVIDENCE, report.evaluatePairs(design, degraded.dropLast(2)).verdict)
        val interim = report.evaluatePairs(design, degraded)
        assertEquals(PairedVerdict.DEGRADED, interim.verdict)
        assertEquals(ConfirmationLook.INTERIM, interim.assessedLook)
        assertTrue(interim.earlyRejection)
    }

    @Test fun interimLookCannotUseLaterBlocksOrMixGenerations() {
        val design = ResearchPairDesign("-s2", 1, 64)
        val rows = samples(design) { baseline, _ -> baseline }
        val interimSize = checkNotNull(design.rejectionLook) * 2
        val prefix = rows.take(interimSize)
        assertEquals(PairedVerdict.DEGRADED, report.evaluatePairs(design, prefix).verdict)
        val shifted = rows.drop(2).take(interimSize)
        assertEquals(PairedVerdict.INSUFFICIENT_EVIDENCE, report.evaluatePairs(design, shifted).verdict)
        assertEquals(PairedVerdict.INSUFFICIENT_EVIDENCE, report.evaluatePairs(design,
            prefix.dropLast(2) + prefix.takeLast(2).map { it.copy(generation = 2) }).verdict)
    }

    @Test fun corruptedStoredPairAndReceiptCannotProduceAConfirmedResult() {
        val design = ResearchPairDesign("-s2", 1, 64)
        val sample = samples(design) { baseline, _ -> !baseline }.first()
        val gson = Gson()
        val json = gson.toJsonTree(sample).asJsonObject.apply {
            getAsJsonObject("pair").remove("design")
            getAsJsonObject("routeReceipt").remove("task")
        }
        val restored = gson.fromJson(json, ResearchMeasurement::class.java)
        assertNull(restored.routeEvidence(report))
        assertFalse(checkNotNull(restored.pair).isValid())
        assertTrue(report.copy(measurements = listOf(restored)).confirmed.isEmpty())
    }

    private suspend fun runControlledSearch(initial: ResearchReport, accepted: MutableList<ResearchReport>): ResearchReport {
        val runner = ResearchRunner({ 0L }, { candidate, profile, phase, generation, resources ->
            val task = ResearchWorkerTask(initial.id, id(), id(), id())
            val works = candidate.args.original.isNotBlank() && candidate.args.original != initial.plan.baseline
            val row = ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                resources.mapIndexed { index, resource ->
                    ResearchProbe(resource.url, resource.category, 9L, works, failure = ProbeFailure.TIMEOUT.takeUnless { works },
                        socksReplyCode = 0, plannedOrdinal = index + 1, repeatOrdinal = 1, deadlineMs = 3000)
                }, "controlled", 100, resources, ADAPTIVE_SCORING_VERSION, task, origin)
            row.copy(routeReceipt = ResearchRouteReceipt(task, origin, initial.plan.networkHandle, id(), row.appliedStrategyHash(), control()))
        }, { accepted.add(it) }, runRouteControl = true, currentMeasurementOrigin = origin,
            recommendInShadow = { _, _, _ -> MemoryShadow(KnowledgeLevel.L3, ShadowReason.RECHECK_REGRESSION, "unrelated", 4) })
        return runner.run(initial, screeningWorkers = 3)
    }

    @Test fun productionRunnerUsesReservedFreshAlternatingConfirmationsInsteadOfReusingTheScreeningWinner() = runBlocking {
        val initial = report.copy(plan = report.plan.copy(expert = ResearchExpert(confirmationBlocks = 32)))
        val accepted = mutableListOf<ResearchReport>()
        val completed = runControlledSearch(initial, accepted)
        assertEquals(ResearchOutcome.TARGET, completed.outcome)
        val comparison = completed.pairedDecisions().single()
        assertEquals(PairedVerdict.IMPROVED, comparison.second.verdict)
        val pairs = completed.measurements.filter { it.pair != null }
        assertEquals(64, pairs.size)
        assertEquals(listOf(true, false, false, true), pairs.take(4).map { it.pair?.baseline })
        assertEquals(64, pairs.mapNotNull { it.workerTask?.attemptId }.distinct().size)
        assertTrue(accepted.any { it.pairedDecisions().lastOrNull()?.second?.verdict == PairedVerdict.INSUFFICIENT_EVIDENCE })
        assertEquals(listOf(comparison.first.candidate), completed.confirmed.map { it.command })
        assertEquals(ShadowReason.RECHECK_REGRESSION, completed.memoryShadow?.reason)
        assertNotNull(completed.informationGainShadow)
    }

    @Test fun budgetExhaustionDoesNotStartHalfAPair() = runBlocking {
        val initial = report.copy(plan = report.plan.copy(maxProbes = 100, expert = ResearchExpert(confirmationBlocks = 32)))
        val stopped = runControlledSearch(initial, mutableListOf())
        val paired = stopped.measurements.filter { it.pair != null }
        assertEquals(ResearchOutcome.BUDGET, stopped.outcome)
        assertEquals(32, paired.size)
        assertTrue(paired.groupBy { it.pair?.block }.values.all { it.size == 2 })
        assertTrue(stopped.reservedProbes <= initial.plan.maxProbes)
        assertTrue(stopped.confirmed.isEmpty())
    }

    @Test fun confirmationDoesNotStartIfTheFirstRegisteredLookCannotFit() = runBlocking {
        val initial = report.copy(plan = report.plan.copy(maxProbes = 38, expert = ResearchExpert(confirmationBlocks = 32)))
        val stopped = runControlledSearch(initial, mutableListOf())
        assertEquals(ResearchOutcome.BUDGET, stopped.outcome)
        assertTrue(stopped.measurements.none { it.pair != null })
    }

    @Test fun optimisticBoundCannotRejectAnActuallyImprovedCompletion() {
        val random = kotlin.random.Random(21)
        repeat(1000) {
            val n = random.nextInt(4, 130)
            val k = n / 2
            val alpha = 0.05 / random.nextInt(1, 1000)
            val prefix = List(k) { random.nextInt(-5, 6) / 5.0 }
            val full = prefix + List(n - k) { random.nextInt(-5, 6) / 5.0 }
            val ceiling = optimisticFinalLowerBound(prefix.average(), k, n, alpha)
            assertTrue(boundedMeanInterval(full, alpha).lower <= ceiling)
        }
    }

    @Test fun futilityAdviceIsConservativeAndDoesNotMakeAStatisticalVerdict() {
        val design = ResearchPairDesign("-s2", 1, 32)
        val same = samples(design) { _, _ -> true }
        val interim = report.evaluatePairs(design, same.take(32))
        val advice = checkNotNull(pairedFutilityAdvice(design, interim, targets.size))
        assertTrue(advice.improvementImpossible)
        assertEquals(32, advice.remainingBatches)
        assertEquals(PairedVerdict.INSUFFICIENT_EVIDENCE, interim.verdict)
        val better = samples(design) { baseline, _ -> !baseline }
        assertFalse(checkNotNull(pairedFutilityAdvice(design, report.evaluatePairs(design, better.take(32)), targets.size)).improvementImpossible)
        assertEquals(PairedVerdict.IMPROVED, report.evaluatePairs(design, better).verdict)
        assertNull(pairedFutilityAdvice(design, report.evaluatePairs(design, same), targets.size))
        assertNull(pairedFutilityAdvice(design, interim.copy(excludedBlocks = 1), targets.size))
        assertNull(pairedFutilityAdvice(design, interim, 3))
    }

    @Test fun informationGainAdvisesAnUnsampledMandatoryResourceOnlyAfterValidScreening() {
        val design = ResearchPairDesign("-s2", 1, 64)
        val sample = samples(design) { baseline, _ -> !baseline }.last()
        val screen = sample.copy(phase = ResearchPhase.SCREENING, pair = null,
            expectedResources = listOf(targets.first()), probes = listOf(sample.probes.first()))
        assertNull(report.informationGainAdvice(listOf(screen.copy(routeReceipt = null)), screen.generation))
        val advice = checkNotNull(report.informationGainAdvice(listOf(screen), screen.generation))
        assertEquals(2, advice.resourceOrdinal)
        assertEquals(0, advice.priorObservations)
        assertTrue(advice.expectedBits > expectedProbeInformation(0.0, 1))
    }
}
