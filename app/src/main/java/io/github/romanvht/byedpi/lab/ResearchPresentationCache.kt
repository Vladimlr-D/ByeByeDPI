package io.github.romanvht.byedpi.lab

/** Report copies for progress/reservations keep the same immutable measurement list.
 * Never compare a deep history on each worker event, and never reuse across a changed
 * scoring/evidence context. Cache lifetime belongs to a single screen.
 */
internal fun ResearchReport.samePresentationEvidence(other: ResearchReport): Boolean =
    id == other.id && measurements === other.measurements && plan == other.plan &&
        algorithmVersion == other.algorithmVersion && engineVersion == other.engineVersion &&
        controlMode == other.controlMode

internal data class ResearchDisplaySummary(
    val leaders: List<ResearchMeasurement>,
    val bestStability: Double?,
    val originalStability: Double?,
    val preliminaryStability: Double?,
    val trend: List<Double>,
    val candidatesChecked: Int,
    val probesUsed: Int,
)

internal data class ResearchRankedEvidence(
    val measurement: ResearchMeasurement, val confirmed: Boolean,
    val assessment: ResearchAssessment, val eligibleResources: Int,
    val localVerified: Boolean,
) {
    val displayStability: Double? get() =
        assessment.stability.takeUnless { !confirmed && measurement.profile.repeats == 1 }
}

internal class ResearchPresentationCache {
    private var rankingReport: ResearchReport? = null
    private var rankingRows: List<ResearchRankedEvidence> = emptyList()

    /** Single evidence projection for overview and detailed ranking. */
    fun ranking(report: ResearchReport, leaders: List<ResearchMeasurement> = summary(report).leaders): List<ResearchRankedEvidence> {
        if (rankingReport?.samePresentationEvidence(report) == true) return rankingRows
        val confirmed = leaders.distinctBy(ResearchMeasurement::presentationStrategyKey).take(10)
        val preliminary = report.preliminaryCandidates(10 - confirmed.size,
            confirmed.map(ResearchMeasurement::presentationStrategyKey).toSet())
        rankingRows = (confirmed.map { it to true } + preliminary.map { it to false }).mapNotNull { (row, proven) ->
            val assessment = report.assessment(row)
            if (assessment.successfulTrialRate == null) return@mapNotNull null
            ResearchRankedEvidence(row, proven, assessment, report.plan.resources.count {
                (row.scoringVersion ?: 0) < 3 || !it.category.isOptionalResearchCategory()
            }, proven && row.routeEvidence(report)?.controlScope()?.mode == ResearchControlMode.STANDARD)
        }
        rankingReport = report
        return rankingRows
    }

    private var previous: ResearchReport? = null
    private var cached: ResearchDisplaySummary? = null

    fun clear() {
        previous = null
        cached = null
        rankingReport = null
        rankingRows = emptyList()
    }

    fun summary(report: ResearchReport): ResearchDisplaySummary {
        if (previous?.samePresentationEvidence(report) == true) return checkNotNull(cached)
        val leaders = report.confirmed
        val assessed = leaders.map { it to report.assessment(it).stability }
        val original = report.measurements.lastOrNull {
            it.phase == ResearchPhase.CONTROL && it.command == report.plan.baseline
        }?.let { report.assessment(it).stability }
        val preliminary = report.measurements.asReversed().asSequence()
            .filter { it.phase != ResearchPhase.CONTROL }
            .map(report::assessment)
            .firstOrNull { it.validity == MeasurementValidity.VALID }?.stability
        val summary = ResearchDisplaySummary(
            leaders, assessed.mapNotNull { it.second }.maxOrNull(), original, preliminary,
            assessed.groupBy { it.first.generation }.toSortedMap().values.mapNotNull { rows ->
                rows.mapNotNull { it.second }.maxOrNull()
            }, report.candidatesChecked, report.probesUsed)
        previous = report
        cached = summary
        return summary
    }
}

/** Immutable, presentation-only dashboard snapshot. Compute on a background
 * dispatcher; the UI binds already calculated values. No shared mutable scorer
 * state, no strategy changes, and no reuse across different run evidence. */
internal data class ResearchDashboardEvidence(
    val report: ResearchReport,
    val summary: ResearchDisplaySummary,
    val rows: List<ResearchRankedEvidence>,
    val weakestReachability: Double?,
    val maxGeneration: Int,
) {
    fun matches(other: ResearchReport): Boolean = report.samePresentationEvidence(other)

    companion object {
        fun compute(report: ResearchReport): ResearchDashboardEvidence {
            val cache = ResearchPresentationCache()
            val summary = cache.summary(report)
            return ResearchDashboardEvidence(report, summary, cache.ranking(report, summary.leaders),
                summary.leaders.firstOrNull()?.weakestCategoryReachability(),
                report.measurements.maxOfOrNull { it.generation } ?: 0)
        }
    }
}
