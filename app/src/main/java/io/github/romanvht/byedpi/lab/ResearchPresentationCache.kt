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

internal class ResearchPresentationCache {
    private var previous: ResearchReport? = null
    private var cached: ResearchDisplaySummary? = null

    fun clear() {
        previous = null
        cached = null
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
