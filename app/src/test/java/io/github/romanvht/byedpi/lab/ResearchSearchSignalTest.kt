package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

class ResearchSearchSignalTest {
    private fun response(url: String, status: Int = 404, category: String = "core") =
        ResearchProbe(url, category, 200, false, status, ProbeFailure.HTTP_STATUS,
            bytes = 60, pathStage = ResearchPathStage.DESTINATION_HTTP, socksReplyCode = 0,
            transportDetail = "HTTP_STATUS_OUTSIDE_CONTRACT")
    private fun sample(url: String, category: String = "core") =
        response(url, 200, category).copy(success = true, failure = null, bytes = 120,
            transportDetail = "HTTP_SAMPLE_VERIFIED")
    private fun timeout(url: String, category: String = "core") =
        ResearchProbe(url, category, 5000, false, failure = ProbeFailure.TIMEOUT,
            pathStage = ResearchPathStage.DESTINATION_TLS, socksReplyCode = 0)
    private fun row(probes: List<ResearchProbe>, repeats: Int = 1, command: String = "-s2") =
        ResearchMeasurement(command, null, 1, ResearchPhase.SCREENING,
            ResearchProfile.balanced.copy(repeats = repeats, timeoutSeconds = 5), probes,
            "fixture", 0, probes.map { ResearchResource(it.url, it.category) }.distinct(), ADAPTIVE_SCORING_VERSION)
    private fun plan(resources: List<ResearchResource>, version: Int? = SEARCH_SIGNAL_VERSION) =
        ResearchPlan(false, "", 42L, resources, emptyList(), null, 90, 60, 2000, "fixture", 1,
            emptyList(), emptyMap(), "fixture.test", searchSignalVersion = version)

    @Test fun responseOnlyCandidateCanBeExploredWithoutBecomingSuccessful() {
        val measurement = row(listOf(response("https://a.test/"), response("https://b.test/", 403)))
        val result = measurement.assessment()
        val p = plan(measurement.expectedResources!!)
        assertEquals(0.0, result.successfulTrialRate!!, 0.0)
        assertEquals(0.0, result.stability!!, 0.0)
        assertEquals(50.0, result.searchSignal!!.rating, 0.0)
        assertEquals(2, result.searchSignal!!.responseProbes)
        assertEquals(0, result.searchSignal!!.sampleProbes)
        assertTrue(screeningCandidateHasEvidence(p, result))
        assertFalse(screeningCandidateHasEvidence(p.copy(searchSignalVersion = null), result))
        assertFalse(measurement.meetsTarget(p))
    }

    @Test fun historicalShapeOf87TrialsRetainsOriginalStabilityAndSeparatesResponses() {
        // Synthetic fixture of 1 consistently accepted resource, 20 response-only,
        // 8 no-response resources. Not a reconstruction of the owner's new screenshot.
        val probes = (0 until 29).flatMap { n -> List(3) {
            val url = "https://r$n.test/"
            when {
                n == 0 -> sample(url)
                n <= 20 -> response(url)
                else -> timeout(url)
            }
        } }
        val result = row(probes, 3).assessment()
        val signal = result.searchSignal!!
        assertEquals(3.0 / 87 * 100, result.stability!!, 0.00001)
        assertEquals(87, signal.totalProbes)
        assertEquals(63, signal.responseProbes)
        assertEquals(3, signal.sampleProbes)
        assertEquals(33.0 / 87 * 100, signal.rating, 0.00001)
    }

    @Test fun incompleteInvalidAndUnknownTimingNeverProduceSignal() {
        val a = sample("https://a.test/")
        val good = row(listOf(a, a), 2)
        assertNull(good.copy(probes = listOf(a)).assessment().searchSignal)
        assertNull(good.copy(probes = listOf(a, a.copy(success = false, failure = ProbeFailure.IO))).assessment().searchSignal)
        assertNull(good.copy(probes = listOf(a, a.copy(pathStage = null))).assessment().searchSignal)
        assertEquals(0, measureSearchSignal(listOf(timeout(a.url).copy(statusCode = 200)), 5000)!!.responseProbes)
        assertEquals(0, measureSearchSignal(listOf(response(a.url).copy(elapsedMs = 5001)), 5000)!!.responseProbes)
        assertEquals(0, measureSearchSignal(listOf(response(a.url).copy(socksReplyCode = null)), 5000)!!.responseProbes)
    }

    @Test fun optionalAndLargeCategoriesCannotDominateTheSignal() {
        val many = (1..10).map { sample("https://a$it.test/") }
        val other = timeout("https://image.test/", "images")
        val optional = response("https://extra.test/", category = "morphe-extra")
        val a = row(many + other).assessment().searchSignal!!
        val b = row(many + other + optional).assessment().searchSignal!!
        assertEquals(50.0, a.rating, 0.0)
        assertEquals(a, b)
    }

    @Test fun reportUsesFrozenNewPolicyOnlyForPreliminaryRanking() {
        val resources = listOf("https://a.test/", "https://b.test/", "https://c.test/").map { ResearchResource(it, "core") }
        val a = row(listOf(response(resources[0].url), response(resources[1].url), response(resources[2].url)), command = "-s2")
        val b = row(listOf(sample(resources[0].url), timeout(resources[1].url), timeout(resources[2].url)), command = "-s3")
        val report = ResearchReport("run", 0, plan(resources), listOf(a, b))
        assertTrue(report.ranking(a) > report.ranking(b))
        assertEquals(a, report.preliminaryCandidates(1).single())
        val old = report.copy(plan = report.plan.copy(searchSignalVersion = null))
        assertTrue(old.ranking(b) > old.ranking(a))
        val final = a.copy(phase = ResearchPhase.VALIDATION)
        assertEquals(report.assessment(final).networkRating!!, report.ranking(final), 0.0)
    }

    @Test fun responseOnlyRankingCannotOccupyEveryFinalistOrParentSlot() {
        val resource = ResearchResource("https://a.test/", "core")
        val responseOnly = row(listOf(response(resource.url)), command = "-s2")
        val another = responseOnly.copy(command = "-s3")
        val verified = row(listOf(sample(resource.url)), command = "-s4")
        val ordered = listOf(responseOnly, another, verified)
        val p = plan(listOf(resource))
        assertEquals(listOf(responseOnly, verified), selectScreeningCohort(p, ordered, 2) { it.assessment() })
        assertEquals(listOf(verified), selectScreeningCohort(p, ordered, 1) { it.assessment() })
        assertEquals(ordered.take(2), selectScreeningCohort(p.copy(searchSignalVersion = null), ordered, 2) { it.assessment() })
        assertEquals(ordered.take(2), selectScreeningCohort(p, ordered.take(2), 2) { it.assessment() })
        assertEquals(emptyList<ResearchMeasurement>(), selectScreeningCohort(p, ordered, 0) { it.assessment() })
        val bad = verified.copy(probes = listOf(verified.probes.single().copy(pathStage = null)))
        assertEquals(listOf(responseOnly, another),
            selectScreeningCohort(p, listOf(responseOnly, another, bad), 2) { it.assessment() })
    }
}
