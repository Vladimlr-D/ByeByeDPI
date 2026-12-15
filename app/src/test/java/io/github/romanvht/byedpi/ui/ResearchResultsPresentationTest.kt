package io.github.romanvht.byedpi.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResearchResultsPresentationTest {
    private val early = ResultsItem("early", 1, false, false, "", "99%", "4/6", "", "")
    private val confirmed = ResultsItem("confirmed", 2, true, false, "", "96%", "6/6", "", "")
    private val other = ResultsItem("other", 3, true, true, "", "92%", "6/6", "", "")

    @Test fun highPreliminaryValueDoesNotDisplaceDefaultConfirmedFocus() {
        assertEquals(confirmed, resultsFocus(listOf(early, confirmed, other), null))
        assertEquals(early, resultsFocus(listOf(early, confirmed, other), early.key))
        assertEquals(confirmed, resultsFocus(listOf(confirmed), early.key))
        assertEquals(early, resultsFocus(listOf(early), null))
        assertNull(resultsFocus(emptyList(), confirmed.key))
    }
    @Test fun missingEvidenceIsDistinctFromAnUnstartedOrRunningResearch() {
        assertEquals(ResultsState.EMPTY, resultsState(false, false, false, false))
        assertEquals(ResultsState.RUNNING, resultsState(true, true, false, true))
        assertEquals(ResultsState.UNAVAILABLE, resultsState(false, true, false, false))
        assertEquals(ResultsState.BLOCKED, resultsState(false, true, true, true))
        assertEquals(ResultsState.RESULTS, resultsState(false, true, false, true))
    }
    @Test fun sidePaneNeedsEnoughUsableWidthAndOrdinaryFontSize() {
        assertTrue(resultsColumns(780, 1f))
        assertFalse(resultsColumns(779, 1f))
        assertFalse(resultsColumns(1020, 1.3f))
    }
}
