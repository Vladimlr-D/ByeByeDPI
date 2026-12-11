package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

class RankingPresentationTest {
    private val rows = listOf(
        RankingSortValue(1, "-s1", true, 80.0, 81.0, 100.0, 90.0, 250, 400),
        RankingSortValue(2, "-s2", true, 90.0, 90.0, 100.0, 94.0, 200, 320),
        RankingSortValue(3, "-s3", false, null, 99.0, 100.0, 100.0, 100, null),
        RankingSortValue(4, "-s4", false, 50.0, 55.0, 100.0, 50.0, 300, 450),
    )
    @Test fun sortingNeverPromotesPreliminaryAndUnknownRemainsLast() {
        fun order(c: RankingColumn, d: Boolean) = sortRankingRows(rows, c, d) { it }.map { it.rank }
        assertEquals(listOf(2, 1, 3, 4), order(RankingColumn.RATING, true))
        assertEquals(listOf(1, 2, 4, 3), order(RankingColumn.STABILITY, false))
        assertEquals(listOf(2, 1, 4, 3), order(RankingColumn.STABILITY, true))
        assertEquals(listOf(2, 1, 4, 3), order(RankingColumn.P95, false))
        assertEquals(listOf(1, 2, 3, 4), order(RankingColumn.COVERAGE, true))
    }
}
