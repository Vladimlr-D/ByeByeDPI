package io.github.romanvht.byedpi.ui

import org.junit.Assert.*
import org.junit.Test

class LaboratoryWindowLayoutTest {
    @Test fun huaweiLandscapePrioritizesFullTableAndExpertPanes() {
        val layout = LaboratoryWindowLayout(1024, 1f)
        assertEquals(0, layout.railDp)
        assertTrue(layout.splitSettings)
        assertFalse(layout.compactControls)
        assertTrue(layout.rankingWidths.sum() <= layout.contentDp)
        assertTrue(layout.rankingWidths[1] > 172)
    }

    @Test fun mediumAndPortraitTabletsDoNotLoseControlsOrShrinkColumns() {
        val minimum = LaboratoryWindowLayout(360, 1f).rankingWidths
        for (width in listOf(600, 674, 800, 840, 960, 1024, 1100, 1280)) {
            val layout = LaboratoryWindowLayout(width, 1f)
            assertTrue(layout.rankingWidths.zip(minimum).all { (actual, min) -> actual >= min })
            assertTrue(layout.detailDp <= layout.contentDp)
        }
        assertFalse(LaboratoryWindowLayout(674, 1f).splitSettings)
        assertTrue(LaboratoryWindowLayout(1280, 1f).railDp > 0)
    }

    @Test fun largerFontsKeepScrollableColumnsAndSingleColumnForm() {
        val layout = LaboratoryWindowLayout(1024, 1.65f)
        assertEquals(0, layout.railDp)
        assertFalse(layout.splitSettings)
        assertTrue(layout.rankingWidths.sum() > layout.contentDp)
        assertTrue(layout.rankingWidths.zip(LaboratoryWindowLayout(1024, 1f).rankingWidths)
            .all { (large, normal) -> large >= normal })
        assertTrue(LaboratoryWindowLayout(360, 1.65f).compactControls)
    }

    @Test fun hiddenLatencyColumnsReleaseWidthWithoutShrinkingRequiredCells() {
        val layout = LaboratoryWindowLayout(1000, 1f, allowRail = false)
        val baseline = layout.rankingWidths
        val compact = layout.rankingWidths(WorkspacePresentation(showP50 = false, showP95 = false))
        assertTrue(compact[1] > baseline[1])
        for (index in baseline.indices.filter { it !in 7..8 }) {
            assertTrue(compact[index] >= baseline[index])
        }
    }
}
