package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

class ResearchAssessmentTest {
    @Test fun statusObservationsAreNotPromotedToFunctionalOrContractSuccess() {
        // Reproduces counts from field report 645e0e3b without importing user URLs.
        val statuses = listOf(200, 301, 301, 302, 303, 405) + List(12) { 404 } + List(3) { 400 }
        val rows = (statuses.mapIndexed { index, status ->
            List(3) {
                val ok = status == 200
                ResearchProbe("https://r$index.example.org/", "web", 280, ok, statusCode = status,
                    failure = if (ok) null else ProbeFailure.HTTP_STATUS,
                    pathStage = ResearchPathStage.DESTINATION_HTTP, socksReplyCode = 0,
                    transportDetail = if (ok) "HTTP_SAMPLE_VERIFIED" else "HTTP_STATUS_OUTSIDE_CONTRACT")
            }
        } + (21..28).map { index ->
            List(3) { ResearchProbe("https://r$index.example.org/", "web", 5000, false,
                failure = ProbeFailure.TIMEOUT, pathStage = ResearchPathStage.DESTINATION_TLS, socksReplyCode = 0) }
        }).flatten()
        val measurement = measure(*rows.toTypedArray()).copy(profile = ResearchProfile.balanced)
        val result = measurement.assessment()
        assertEquals(MeasurementValidity.VALID, result.validity)
        assertEquals(3, result.successfulProbes)
        assertEquals(100.0 / 29.0, result.stability!!, 0.00001)
        val observation = checkNotNull(result.endpointObservations)
        assertEquals(87, observation.totalProbes)
        assertEquals(63, observation.httpStatusesObserved)
        assertEquals(60, observation.outsideRequestContract)
        assertEquals(24, observation.withoutHttpStatus)
        assertEquals(36, observation.httpStatusCounts[404])
        assertEquals(280L, observation.httpStatusLatencyP50Ms)
        assertEquals(21, observation.resourcesWithAnyStatus)
        assertEquals(21, observation.resourcesWithAllStatuses)
        assertEquals(100.0 * 21 / 29, observation.resourceAvailability, 0.0001)
        assertEquals("image-endpoint", ResearchResource("https://i.ytimg.com", "custom").observedEndpointRole())
        assertEquals("video-endpoint", ResearchResource("https://rr1.example.googlevideo.com", "custom").observedEndpointRole())
        assertEquals("other-endpoint", ResearchResource("https://googlevideo.com.example.org", "video").observedEndpointRole())
        assertNull(measurement.copy(probes = rows.dropLast(1)).assessment().endpointObservations)
        val invalid = rows.toMutableList().apply { this[0] = this[0].copy(success = false, failure = ProbeFailure.SOCKS) }
        assertNull(measurement.copy(probes = invalid).assessment().endpointObservations)
    }

    @Test fun comparisonRequiresTheSameResourcesAndRejectsResourceRegression() {
        val a = probe("a", "core", true, 1000)
        val b = probe("b", "core", true, 1000)
        val c = probe("c", "core", false, 1000)
        val resources = listOf(a, b, c).map { ResearchResource(it.url, it.category) }
        val plan = ResearchPlan(true, "-s1", 1, resources, emptyList(), null, 90, 60, 12,
            "test", 11, emptyList(), emptyMap(), "example.org")
        val report = ResearchReport("run", 0, plan)
        val original = measure(a, a, b, b, c, c).copy(expectedResources = resources, scoringVersion = ADAPTIVE_SCORING_VERSION)
        val healthy = original.copy(probes = original.probes.map { it.copy(success = true, elapsedMs = 100) })
        assertTrue(report.improves(healthy, original))
        val replaced = resources.map { if (it.url == c.url) it.copy(url = "https://different.example.org/") else it }
        val wrongTarget = healthy.copy(expectedResources = replaced,
            probes = healthy.probes.map { if (it.url == c.url) it.copy(url = replaced.last().url) else it })
        assertFalse(report.improves(wrongTarget, original))
        val maskedRegression = healthy.copy(probes = healthy.probes.mapIndexed { index, item ->
            if (index == 0) item.copy(success = false) else item
        })
        assertFalse(report.improves(maskedRegression, original))
        assertFalse(report.improves(healthy.copy(scoringVersion = 2), original))
    }

    @Test fun morpheServicesHaveSeparateCountsAndPreserveOlderScoreSemantics() {
        val playback = probe("a", "core", true, 10)
        val extra = probe("b", "morphe-extra", false, 20)
        val legacy = measure(playback, playback, extra, extra).copy(scoringVersion = 2)
        val scored = legacy.copy(scoringVersion = ADAPTIVE_SCORING_VERSION)
        assertEquals(50.0, legacy.assessment().stability!!, 0.0001)
        val assessment = scored.assessment()
        assertEquals(100.0, assessment.stability!!, 0.0001)
        assertEquals(2, assessment.totalProbes)
        assertEquals(2, assessment.optionalServiceProbes)
        assertEquals(0, assessment.successfulOptionalServiceProbes)
        assertTrue(scored.meets(90))
        assertFalse(legacy.meets(90))
        assertEquals(MeasurementValidity.INFRASTRUCTURE, scored.copy(probes = listOf(playback, playback, extra,
            extra.copy(failure = ProbeFailure.SOCKS))).assessment().validity)
    }

    @Test fun manualUsesEveryRequestedCountWithoutCertificateAndIgnoresRecommendations() {
        val missingProof = WorkerLimits(capability = 8, certified = 0, runtime = 1, route = 1)
        for (requested in 1..8) {
            val manual = ResearchWorkerPolicy.fromPreference("manual-$requested")
            val admitted = manual.admission(missingProof)
            assertTrue(admitted.allowed)
            assertEquals(requested, admitted.count)
            assertEquals("WORKER_MANUAL_UNCERTIFIED", admitted.notice)
            val adaptive = ResearchWorkerPolicy.fromPreference("auto-$requested").admission(missingProof)
            assertEquals(1, adaptive.count)
            if (requested > 1) assertEquals("WORKER_ROUTE_PROOF_REQUIRED", adaptive.notice)
        }
        for (invalid in listOf("manual-9", "auto-0", "custom-1", "auto", 4)) {
            assertFalse(ResearchWorkerPolicy.fromPreference(invalid).admission(missingProof).allowed)
        }
        for (fixed in listOf(false, true)) {
            val hardStop = ResearchWorkerPolicy(fixed, 8).admission(
                missingProof.copy(hardLimit = 0, hardReason = "WORKER_THERMAL_CRITICAL"))
            assertEquals(0, hardStop.count)
            assertEquals("WORKER_THERMAL_CRITICAL", hardStop.blocker)
        }
        assertEquals("WORKER_CAPABILITY_LIMIT", ResearchWorkerPolicy(true, 8).admission(missingProof.copy(capability = 4)).blocker)
        val independentlyProven = WorkerLimits(8, 8, 8, 8)
        assertEquals(listOf(1, 2, 2, 4, 4, 4, 4, 8),
            (1..8).map { ResearchWorkerPolicy(false, it).admission(independentlyProven).count })
        assertEquals(2, ResearchWorkerPolicy(false, 8).admission(WorkerLimits(8, 4, 3, 8)).count)
    }
    @Test fun distinguishesReachabilityFromRepeatabilityAndLatency() {
        val measurement = measure(
            probe("a", "core", true, 10), probe("a", "core", true, 30),
            probe("b", "images", true, 80), probe("b", "images", false, 700),
            probe("c", "video", true, 90), probe("c", "video", true, 100),
        )
        val assessment = measurement.assessment()
        assertEquals(100.0, assessment.availability!!, 0.0001)
        assertEquals(2 * 100.0 / 3, assessment.stability!!, 0.0001)
        assertEquals(80L, assessment.latencyP50Ms)
        assertEquals(100L, assessment.latencyP95Ms)
        assertTrue(assessment.latencyP95LowConfidence)
        assertEquals(600L, assessment.inspectedHttpBytes)
        assertEquals(0.0, assessment.networkRating!!, 0.0001)
        assertEquals(50.0, measurement.weakestCategoryReachability()!!, 0.0001)
        assertFalse(measurement.meets(90))
    }

    @Test fun missingReadingsAreNotRecordedAsZero() {
        val empty = measure().assessment()
        assertNull(empty.availability)
        assertNull(empty.stability)
        assertNull(empty.networkRating)
        assertFalse(empty.latencyP95LowConfidence)
        val partial = measure(probe("a", "core", true, 20)).assessment()
        assertEquals(MeasurementValidity.INCOMPLETE, partial.validity)
        assertNull(partial.availability)
        assertNull(partial.stability)
        assertNull(partial.networkRating)
        val quick = measure(probe("a", "core", true, 20)).copy(profile = ResearchProfile.quick).assessment()
        assertEquals(100.0, quick.stability!!, 0.0001)
    }

    @Test fun completeZeroSuccessCycleStillHasZeroScores() {
        val complete = measure(probe("a", "core", false, 50), probe("a", "core", false, 50))
        val assessment = complete.assessment()
        assertEquals(MeasurementValidity.VALID, assessment.validity)
        assertEquals(0.0, assessment.stability!!, 0.0001)
        assertEquals(0.0, assessment.availability!!, 0.0001)
        assertEquals(0.0, assessment.successfulTrialRate!!, 0.0001)
        assertNull(assessment.latencyP95Ms)
    }

    @Test fun normalizedLatencyAndWeightsChangeComparableRanking() {
        val quick = measure(probe("a", "core", true, 50), probe("a", "core", true, 50))
        val slow = measure(probe("a", "core", true, 4500), probe("a", "core", true, 4500))
        assertTrue(quick.assessment().networkRating!! > slow.assessment().networkRating!!)
        val withoutLatency = ResearchExpert(availabilityWeight = 60, repeatabilityWeight = 40, latencyWeight = 0)
        assertEquals(100.0, slow.assessment(withoutLatency).networkRating!!, 0.0001)
        assertFalse(ResearchExpert(availabilityWeight = 65).isValid())
    }

    @Test fun expiredHistoryKeepsEveryResumableRunAndUsesLastUpdate() {
        val plan = ResearchPlan(false, "", 1, emptyList(), emptyList(), null, 90, 60, 12,
            "test", 11, emptyList(), emptyMap(), "example.org")
        val cutoff = 7 * 86_400_000L
        val report = ResearchReport("run", 0, plan, outcome = ResearchOutcome.TARGET, updatedAt = 10L)
        assertFalse(report.isExpired(cutoff, 7))
        assertTrue(report.isExpired(cutoff + 10, 7))
        assertFalse(report.isExpired(cutoff * 2, 0))
        for (outcome in listOf(null, ResearchOutcome.STOPPED, ResearchOutcome.NETWORK_CHANGED, ResearchOutcome.INTERRUPTED)) {
            assertFalse(report.copy(outcome = outcome).isExpired(cutoff * 2, 7))
        }
    }

    @Test fun carrierSelectionRequiresAUniqueMatchAndSessionRequiresTheSameHandle() {
        val a = ResearchNetworkProfile("asarta", "ASARTA", "Wi-Fi", null, ResearchProfile.balanced)
        val b = ResearchNetworkProfile("t2", "T2", "LTE/5G", "25020", ResearchProfile.precise)
        val cellular = ResearchConnection(93, "LTE/5G", "25020")
        assertEquals(b, ResearchNetworkProfile.automatic(listOf(a, b), cellular))
        assertNull(ResearchNetworkProfile.automatic(listOf(b, b.copy(id = "duplicate")), cellular))
        assertNull(ResearchNetworkProfile.automatic(listOf(a, b), ResearchConnection(95, "Wi-Fi", null)))
        assertFalse(b.matches(cellular.copy(carrierCode = "25001")))
        val plan = ResearchPlan(false, "", 1, emptyList(), emptyList(), null, 90, 60, 12, cellular.label,
            cellular.handle, emptyList(), emptyMap(), "example.org",
            context = ResearchContext("org.telegram.messenger", b.id, b.name, b.carrierCode, listOf("telegram_universal")))
        assertTrue(cellular.matches(plan))
        assertFalse(cellular.copy(carrierCode = "25001").matches(plan))
        assertFalse(cellular.copy(handle = 94).matches(plan))
    }

    @Test fun missingEntireResourceAndSocksFailuresRemainUnscored() {
        val first = probe("a", "core", true, 10)
        val valid = measure(first, first)
        assertEquals(MeasurementValidity.VALID, valid.assessment().validity)
        val expected = listOf(ResearchResource(first.url, first.category),
            ResearchResource("https://absent.example.org/", "video"))
        assertEquals(MeasurementValidity.INCOMPLETE, valid.assessment(expected = expected).validity)
        val invalid = first.copy(success = false, failure = ProbeFailure.SOCKS)
        val assessment = measure(first, invalid).assessment()
        assertEquals(MeasurementValidity.INFRASTRUCTURE, assessment.validity)
        assertNull(assessment.successfulTrialRate)
        assertNull(assessment.latencyP95Ms)
        assertNull(assessment.networkRating)
        assertEquals(2, assessment.totalProbes)
        assertEquals(1, assessment.successfulProbes)
    }

    @Test fun preliminaryBoardKeepsTenComparableUniqueStrategiesAndLeavesTheJournalUntouched() {
        val fastProbe = probe("a", "core", true, 10)
        val targets = listOf(ResearchResource(fastProbe.url, fastProbe.category))
        val initial = ResearchReport("run", 0, ResearchPlan(false, "", 1, targets, emptyList(), null, 90, 60, 200,
            "test", 11, emptyList(), emptyMap(), "example.org"))
        val screening = measure(fastProbe, fastProbe.copy(success = false)).copy(phase = ResearchPhase.SCREENING,
            scoringVersion = ADAPTIVE_SCORING_VERSION, command = "-s1")
        assertEquals(listOf(screening), initial.copy(measurements = listOf(screening)).preliminaryCandidates(10))
        val ranked = (1..13).map { index -> screening.copy(command = "-s$index",
            probes = List(2) { fastProbe.copy(elapsedMs = index * 10L) }) }
        val alias = ranked.first().copy(command = "-s 1")
        val invalid = ranked.first().copy(command = "-s25", probes = listOf(fastProbe,
            fastProbe.copy(success = false, failure = ProbeFailure.SOCKS)))
        val rows = initial.copy(measurements = ranked + alias + invalid)
        val top = rows.preliminaryCandidates(10)
        assertEquals((1..10).map { "-s$it" }, top.map(ResearchMeasurement::presentationStrategyKey))
        assertEquals(15, rows.measurements.size)
        assertTrue(rows.confirmed.isEmpty())
        val differentProfile = ranked.first().copy(command = "-s26", profile = screening.profile.copy(timeoutSeconds = 12))
        assertEquals(listOf(differentProfile), rows.copy(measurements = rows.measurements + differentProfile).preliminaryCandidates(10))
    }

    private fun measure(vararg probes: ResearchProbe) =
        ResearchMeasurement("-s6+s", null, 1, ResearchPhase.VALIDATION, ResearchProfile.balanced.copy(repeats = 2),
            probes.toList(), "test", 1)

    private fun probe(id: String, kind: String, success: Boolean, elapsedMs: Long) =
        ResearchProbe("https://$id.example.org/", kind, elapsedMs, success, bytes = 100)
}
