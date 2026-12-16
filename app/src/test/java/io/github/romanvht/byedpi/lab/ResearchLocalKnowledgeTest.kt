package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

internal object LocalKnowledgeFixture {
    fun id() = UUID.randomUUID().toString()
    fun report(knownNetwork: Boolean = true, epoch: String? = null): ResearchReport {
        val resource = ResearchResource("https://target.fixture.test/", "core")
        val plan = ResearchPlan(false, "", 42L, listOf(resource), emptyList(), ResearchProfile.quick,
            90, 60, 200, "Wi-Fi", 22L, emptyList(), emptyMap(), "fixture.test",
            context = ResearchContext(null, if (knownNetwork) "known" else null, null, null, emptyList()))
        return ResearchReport(id(), 1L, plan, controlMode = ResearchControlMode.ADAPTIVE,
            adaptiveFromSequence = 0, memoryEpoch = epoch)
    }
    fun row(report: ResearchReport, origin: ResearchMeasurementOrigin, phase: ResearchPhase,
            command: String = "-s2", success: Boolean = true): ResearchMeasurement {
        val task = ResearchWorkerTask(report.id, id(), id(), id())
        val resource = report.plan.resources.single()
        val probe = ResearchProbe(resource.url, "core", 100, success, statusCode = if (success) 200 else null,
            failure = if (success) null else ProbeFailure.TIMEOUT, socksReplyCode = 0,
            plannedOrdinal = 1, repeatOrdinal = 1, deadlineMs = 3000)
        val row = ResearchMeasurement(command, null, 1, phase, ResearchProfile.quick, listOf(probe),
            "native argv", 321, report.plan.resources, ADAPTIVE_SCORING_VERSION, task, origin, observedAtMs = 1000)
        val proof = if (phase == ResearchPhase.SCREENING) {
            ResearchRouteReceipt(task, origin, report.plan.networkHandle, id(), row.appliedStrategyHash(),
                screening = ResearchScreeningControlTrail(id(), task.workerInstanceId, 321, 100, 101, 200,
                    report.plan.networkHandle, true, 200, 0, "CONTROL_BODY_VERIFIED"))
        } else {
            ResearchRouteReceipt(task, origin, report.plan.networkHandle, id(), row.appliedStrategyHash(),
                standard = ResearchStandardControlTrail(ResearchControlEndpoint.ANDROID.contractSha256, 101, 200,
                    ResearchStandardObservation(id(), 98, null), ResearchStandardObservation(id(), 100, 0),
                    ResearchStandardObservation(id(), 201, null), ResearchStandardObservation(id(), 202, 0)))
        }
        return row.copy(routeReceipt = proof)
    }
    fun origin() = ResearchMeasurementOrigin(1847, "a".repeat(40), id())
}

class ResearchLocalKnowledgeTest {
    private val fixture = LocalKnowledgeFixture

    @Test fun screeningIsOnlyL1AndInvalidOrHistoricalRowsNeverEnroll() {
        val report = fixture.report()
        val row = fixture.row(report, fixture.origin(), ResearchPhase.SCREENING)
        val snapshot = report.copy(measurements = listOf(row))
        val local = snapshot.localHypothesesAt(0).single()
        assertEquals(1, local.level)
        assertTrue(local.positive)
        assertNull(row.attestedExternalRoute(snapshot))
        assertTrue(snapshot.copy(adaptiveFromSequence = 1).localHypothesesAt(0).isEmpty())
        assertTrue(snapshot.copy(measurements = listOf(row.copy(routeReceipt = null))).localHypothesesAt(0).isEmpty())
        val failed = fixture.row(report, fixture.origin(), ResearchPhase.SCREENING, success = false)
        val negative = report.copy(measurements = listOf(failed)).localHypothesesAt(0).single()
        assertEquals(1, negative.level)
        assertFalse(negative.positive)
    }

    @Test fun onlyIndependentFullChecksProduceL2() {
        val report = fixture.report()
        val origin = fixture.origin()
        val first = fixture.row(report, origin, ResearchPhase.VALIDATION)
        val second = fixture.row(report, origin, ResearchPhase.VALIDATION)
        val snapshot = report.copy(measurements = listOf(first, second))
        assertEquals(listOf(1), snapshot.localHypothesesAt(0).map { it.level })
        assertEquals(listOf(1, 2), snapshot.localHypothesesAt(1).map { it.level })
        assertEquals(listOf(1), report.copy(measurements = listOf(first, first)).localHypothesesAt(1).map { it.level })
        val otherContext = fixture.row(report, fixture.origin(), ResearchPhase.VALIDATION)
        assertEquals(listOf(1), report.copy(measurements = listOf(first, otherContext)).localHypothesesAt(1).map { it.level })
    }

    @Test fun projectedCountsAndScopeStayExactAcrossPositiveNegativeAndVersionedRows() {
        val report = fixture.report()
        val origin = fixture.origin()
        val first = fixture.row(report, origin, ResearchPhase.VALIDATION, success = false)
        val second = fixture.row(report, origin, ResearchPhase.VALIDATION, success = true)
        val snapshot = report.copy(measurements = listOf(first, second))
        val entries = snapshot.localHypothesesAt(1)
        assertEquals(listOf(1, 2), entries.map { it.level })
        assertEquals(listOf(1, 1), entries.map { it.successfulProbes })
        assertEquals(listOf(1, 2), entries.map { it.totalProbes })
        assertEquals(listOf(true, false), entries.map { it.positive })
        assertEquals(listOf(100.0, 0.0), entries.map { it.stability })
        assertTrue(entries.all { it.scope == snapshot.localKnowledgeScope(second) })
        assertEquals(entries, snapshot.localHypothesesAt(1))
        val old = first.copy(scoringVersion = LEGACY_ADAPTIVE_SCORING_VERSION)
        assertEquals(listOf(1), snapshot.copy(measurements = listOf(old, second)).localHypothesesAt(1).map { it.level })
    }

    @Test fun unknownNetworkDoesNotShareScopeAcrossRuns() {
        val a = fixture.report(false)
        val b = fixture.report(false)
        val origin = fixture.origin()
        assertNotEquals(a.localKnowledgeScope(fixture.row(a, origin, ResearchPhase.SCREENING)),
            b.localKnowledgeScope(fixture.row(b, origin, ResearchPhase.SCREENING)))
        val c = fixture.report()
        val d = fixture.report()
        assertEquals(c.localKnowledgeScope(fixture.row(c, origin, ResearchPhase.SCREENING)),
            d.localKnowledgeScope(fixture.row(d, fixture.origin(), ResearchPhase.SCREENING)))
    }

    @Test fun incompletePairCannotBecomeLocalConfirmation() {
        val base = fixture.report()
        val report = base.copy(plan = base.plan.copy(improve = true, baseline = "-s1"))
        val design = ResearchPairDesign("-s2", 1, plannedBlocks = 2)
        val origin = fixture.origin()
        val rows = (1..2).flatMap { block ->
            val first = design.baselineFirst(block)
            listOf(first, !first).map { baseline ->
                fixture.row(report, origin, ResearchPhase.VALIDATION,
                    if (baseline) "-s1" else "-s2", success = !baseline)
                    .copy(pair = ResearchPairMember(design, block, baseline))
            }
        }
        val snapshot = report.copy(measurements = rows)
        assertTrue(snapshot.localHypothesesAt(1).isEmpty())
        val paired = snapshot.localHypothesesAt(3).single()
        assertEquals(2, paired.level)
        assertEquals("PAIRED_COMPARISON", paired.kind)
        assertNotNull(paired.pairedDecision)
        assertNull(snapshot.pairedKnowledge(design))
    }
}
