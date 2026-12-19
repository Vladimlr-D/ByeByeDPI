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

    @Test fun localFormulaRepeatabilityFromFreshSessions() = runBlocking<Unit> {
        // Margin declared before the run. A host-repeatability check, not an Android threshold.
        val margin = 2.0
        val samples = linkedMapOf<String, MutableList<Pair<Double, Double>>>()
        val nonces = mutableSetOf<String>()
        repeat(6) { round ->
            val rows = withTimeout(45000) { runReaderBench {} }.associateBy { it.profile }
            assertEquals(('A'..'J').map { it.toString() }.toSet(), rows.keys)
            for ((profile, row) in rows) {
                assertTrue("$profile round $round: incomplete", row.complete)
                assertTrue(row.sessions.all { nonces.add(it.nonce) })
                samples.getOrPut(profile) { mutableListOf() }.add(row.score!! to row.comparisonScore!!)
            }
            val fast = rows.getValue("A")
            val slow = rows.getValue("E")
            val partial = rows.getValue("G")
            val total = rows.getValue("H")
            val none = rows.getValue("J")
            assertEquals(100.0, fast.score!!, 0.0)
            assertEquals(100, slow.functions)
            assertEquals(0.0, slow.speed, 0.0)
            assertTrue(slow.fullFailureSessions.isEmpty())
            assertEquals(partial.functions, total.functions)
            assertEquals(2, partial.failures.size)
            assertEquals(2, total.failures.size)
            assertTrue(partial.fullFailureSessions.isEmpty())
            assertEquals(listOf(2), total.fullFailureSessions)
            assertEquals(12.5, total.comparisonScore!! - total.score!!, 1e-8)
            assertEquals(0.0, partial.comparisonScore!! - partial.score!!, 1e-8)
            assertTrue(partial.score!! > total.score!!)
            // Clamp-speed of partial/full fixtures is deterministic here; shared speed noise
            // may differ by scheduling, so comparison equality uses the frozen margin.
            assertEquals(partial.comparisonScore!!, total.comparisonScore!!, margin)
            assertEquals(0.0, none.score!!, 0.0)
            assertEquals(0.0, none.comparisonScore!!, 0.0)
        }
        assertEquals(300, nonces.size)
        for ((profile, observed) in samples) {
            val a = observed.map { it.first }
            val b = observed.map { it.second }
            val primarySpan = a.maxOrNull()!! - a.minOrNull()!!
            val comparisonSpan = b.maxOrNull()!! - b.minOrNull()!!
            println("LOCAL_RATING_REPEAT $profile primarySpan=$primarySpan comparisonSpan=$comparisonSpan")
            assertTrue("$profile primary span $primarySpan", primarySpan <= margin)
            assertTrue("$profile comparison span $comparisonSpan", comparisonSpan <= margin)
        }
    }

    @Test fun incompleteAndInvalidObservationsDoNotBecomeZero() {
        val failed = (1..5).map { ReaderSession(it, "slot$it", false, false, 220) }
        assertEquals(0.0, ReaderResult("zero", failed).score!!, 0.0)
        val invalid = listOf(failed.dropLast(1),
            failed.map { it.copy(nonce = "replayed") },
            failed.map { if (it.index == 2) it.copy(elapsedMs = -1) else it },
            failed.map { if (it.index == 2) it.copy(index = 1) else it })
        invalid.forEach { rows ->
            val result = ReaderResult("invalid", rows)
            assertFalse(result.complete)
            assertNull(result.score)
            assertNull(result.comparisonScore)
        }
    }
}
