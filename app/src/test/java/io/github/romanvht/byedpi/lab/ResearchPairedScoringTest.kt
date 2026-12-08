package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class ResearchPairedScoringTest {
    private val targets = listOf(ResearchResource("https://a.example", "startup"), ResearchResource("https://b.example", "preview"))
    private val profile = ResearchProfile.quick
    private fun id() = UUID.randomUUID().toString()
    private val report = ResearchReport(id(), 0, ResearchPlan(true, "-s1", 1, targets, emptyList(), profile,
        90, 60, 200, "controlled", 17L, emptyList(), emptyMap(), "fixture.example"))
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
                row.copy(routeReceipt = ResearchRouteReceipt(task, origin, report.plan.networkHandle, id(), row.appliedStrategyHash()))
            }
        }

    @Test fun alternatingIndependentBlocksCanConfirmImprovement() {
        val design = ResearchPairDesign("-s2", 1, 64)
        val rows = samples(design) { baseline, _ -> !baseline }
        assertEquals(listOf(true, false, false, true), rows.take(4).map { it.pair?.baseline })
        val result = report.evaluatePairs(design, rows)
        assertEquals(PairedVerdict.IMPROVED, result.verdict)
        assertEquals(64, result.validBlocks)
        assertTrue(result.effects.all { it.lower > design.margin })
        assertEquals(listOf("-s2"), report.copy(measurements = rows).confirmed.map { it.command })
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
}
