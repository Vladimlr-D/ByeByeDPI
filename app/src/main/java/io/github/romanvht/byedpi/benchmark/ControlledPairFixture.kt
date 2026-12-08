package io.github.romanvht.byedpi.benchmark

import io.github.romanvht.byedpi.lab.*
import java.util.UUID

/** Deterministic outcome labels for App Benchmark; receipt IDs are unique per fixture run. */
internal fun controlledPairReport(now: Long, routeName: String = "fixture-route"): ResearchReport {
    fun id() = UUID.randomUUID().toString()
    val resources = listOf(ResearchResource("https://control.invalid/", "core"))
    val profile = ResearchProfile.quick
    val plan = ResearchPlan(true, "-s1", 1, resources, emptyList(), profile, 90, 60, 200,
        "controlled", 17L, emptyList(), emptyMap(), "fixture.invalid")
    val report = ResearchReport(id(), now, plan)
    val origin = ResearchMeasurementOrigin(1, "0123456", id())
    val payload = knowledgeDigest("controlled-object")
    val route = knowledgeDigest(routeName)
    val design = ResearchPairDesign("-s2", 1, 64)
    val rows = (1..design.plannedBlocks).flatMap { block ->
        val first = design.baselineFirst(block)
        listOf(first, !first).map { baseline ->
            val task = ResearchWorkerTask(report.id, id(), id(), id())
            val before = ResearchControlWitness(id(), id(), 10, route, 200, 17, payload)
            val control = ResearchControlTrail(knowledgeDigest("fixture-contract"), 17, payload, 12, 3012,
                before, before.copy(id = id(), elapsedMs = 3013))
            val probe = ResearchProbe(resources.single().url, "core", if (baseline) 3000 else 20,
                !baseline, statusCode = if (baseline) null else 200, failure = ProbeFailure.TIMEOUT.takeIf { baseline },
                socksReplyCode = 0, plannedOrdinal = 1, repeatOrdinal = 1, deadlineMs = 3000)
            val row = ResearchMeasurement(if (baseline) "-s1" else "-s2", "-s1", 1,
                ResearchPhase.VALIDATION, profile, listOf(probe), "fixture", 100, resources,
                ADAPTIVE_SCORING_VERSION, task, origin, pair = ResearchPairMember(design, block, baseline))
            row.copy(routeReceipt = ResearchRouteReceipt(task, origin, report.plan.networkHandle, id(), row.appliedStrategyHash(), control))
        }
    }
    return report.copy(measurements = rows)
}
