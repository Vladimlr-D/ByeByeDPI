package io.github.romanvht.byedpi.lab

/** A new candidate starts with a single complete pass; only finalists receive
 * more repeats. Do not change timeout, SNI or concurrency of an explicit profile.
 * Versioned historical runs keep their original schedules; Manual is unchanged.
 */
internal data class ResearchDepthPolicy(
    val screening: ResearchProfile, val comparison: ResearchProfile, val validation: ResearchProfile,
) {
    companion object {
        fun resolve(profile: ResearchProfile?, algorithm: Int, staged: Boolean, manual: Boolean = false): ResearchDepthPolicy {
            val progressive = algorithm >= ResearchReport.PROGRESSIVE_DEPTH_ALGORITHM && !manual
            val fullCoverage = algorithm >= ResearchReport.FULL_COVERAGE_ALGORITHM
            val screen = profile?.let { if (progressive) it.copy(repeats = 1) else it }
                ?: if (staged && !fullCoverage) ResearchProfile.quick.copy(repeats = 2) else ResearchProfile.quick
            val comparison = profile?.let { if (progressive) it.copy(repeats = it.repeats.coerceAtMost(3)) else it }
                ?: ResearchProfile.balanced
            return ResearchDepthPolicy(screen, comparison, profile ?: ResearchProfile.precise)
        }
    }
}
