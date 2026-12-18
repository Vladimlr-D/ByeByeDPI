package io.github.romanvht.byedpi.benchmark

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class LocalReaderBenchTest {
    @Test fun frozenComponentsAndReplay() {
        val rows = (1..5).map { ReaderSession(it, "id$it", true, true, 600) }
        assertEquals(92.5, ReaderResult("A", rows).score!!, 0.0)
        assertNull(ReaderResult("A", rows.drop(1)).score)
        assertNull(ReaderResult("A", rows.map { it.copy(nonce = "same") }).score)
        assertEquals(100.0, ReaderResult("A", rows.map { it.copy(elapsedMs = 200) }).score!!, 0.0)
    }

    @Test fun comparisonKeepsFullFailuresVisibleWithoutChangingPrimaryScore() {
        val full = (1..5).map { ReaderSession(it, "id$it", it != 2, it != 2, 200) }
        val single = ReaderResult("H", full)
        assertEquals(60.0, single.score!!, 0.0)
        assertEquals(72.5, single.comparisonScore!!, 0.0)
        assertEquals(listOf(2), single.fullFailureSessions)
        val repeated = ReaderResult("R", full.map { if (it.index == 4) it.copy(opened = false, read = false) else it })
        assertEquals(45.0, repeated.comparisonScore!!, 0.0)
        assertEquals(listOf(2, 4), repeated.fullFailureSessions)
        assertNull(ReaderResult("M", full.dropLast(1)).comparisonScore)
        assertNull(ReaderResult("D", full.map { it.copy(nonce = "same") }).comparisonScore)
    }

    @Test fun realLocalResponder() = runBlocking<Unit> {
        val results = withTimeout(45000) { runReaderBench {} }
        assertEquals(10, results.size)
        assertTrue(results.all { it.complete })
        assertEquals(50, results.flatMap { it.sessions }.distinctBy { it.nonce }.size)
        assertEquals(0.0, results.single { it.profile == "J" }.score!!, 0.0)
        assertEquals(50, results.single { it.profile == "G" }.stability)
        assertEquals(0, results.single { it.profile == "H" }.stability)
        assertEquals(0.0, results.single { it.profile == "E" }.speed, 0.0)
    }
}
