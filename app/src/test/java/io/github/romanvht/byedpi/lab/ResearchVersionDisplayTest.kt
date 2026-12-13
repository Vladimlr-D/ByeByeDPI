package io.github.romanvht.byedpi.lab

import io.github.romanvht.byedpi.BuildConfig
import org.junit.Assert.*
import org.junit.Test

class ResearchVersionDisplayTest {
    @Test fun packageDisplayUsesActualBuildAndCurrentAlgorithm() {
        val match = checkNotNull(Regex("R([1-9][0-9]*)\\.([1-9][0-9]*) • N\\.A\\.E\\. ([1-9][0-9]*)").matchEntire(BuildConfig.VERSION_NAME))
        assertEquals(BuildConfig.VERSION_CODE, match.groupValues[2].toInt())
        assertEquals(ResearchReport.CURRENT_ALGORITHM, match.groupValues[3].toInt())
        assertTrue(ResearchReport.CURRENT_ALGORITHM >= ResearchReport.SCOPED_SCREENING_ALGORITHM)
    }
}
