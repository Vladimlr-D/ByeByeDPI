package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

class ResearchMeasurementIndexTest {
    private val profile = ResearchProfile.quick
    private fun row(i: Int, command: String = "-s2", generation: Int = 1,
                    phase: ResearchPhase = ResearchPhase.SCREENING): ResearchMeasurement =
        ResearchMeasurement(command, null, generation, phase, profile,
            emptyList(), "fixture", 100, workerTask = ResearchWorkerTask("run", "task-$i", "attempt-$i", "worker-$i"))

    @Test fun incrementalIndexMatchesOrderedHistoryAndRejectsRepeatedAttempts() {
        val index = ResearchMeasurementIndex()
        var rows = emptyList<ResearchMeasurement>()
        repeat(300) { i ->
            val next = row(i, command = "-s${i % 7}", generation = i % 4,
                phase = if (i % 2 == 0) ResearchPhase.SCREENING else ResearchPhase.VALIDATION)
            assertFalse(index.containsAttempt(rows, "attempt-$i"))
            val appended = rows + next
            index.appended(rows, appended, next)
            rows = appended
            assertTrue(index.containsAttempt(rows, "attempt-$i"))
        }
        for (command in 0..6) for (generation in 0..3) for (phase in ResearchPhase.entries) {
            val expected = rows.filter { it.command == "-s$command" && it.generation == generation && it.phase == phase }
            assertEquals(expected, index.matching(rows, "-s$command", profile, phase, generation))
        }
        assertFalse(index.containsAttempt(rows, "unknown"))
    }

    @Test fun restoredOrReplacedCheckpointRebuildsAllDerivedKeys() {
        val index = ResearchMeasurementIndex()
        val design = ResearchPairDesign("-s2", 7, 32)
        val first = row(1).copy(pair = ResearchPairMember(design, 1, false))
        val old = listOf(first, row(2))
        assertEquals(7, index.maxComparisonOrdinal(old))
        assertTrue(index.containsAttempt(old, "attempt-1"))
        val replacement = listOf(row(3), row(4, phase = ResearchPhase.COMPARISON))
        assertFalse(index.containsAttempt(replacement, "attempt-1"))
        assertEquals(0, index.maxComparisonOrdinal(replacement))
        assertEquals(listOf(replacement[0]), index.matching(replacement, "-s2", profile, ResearchPhase.SCREENING, 1))
        val next = replacement + first
        index.appended(replacement, next, first)
        assertEquals(7, index.maxComparisonOrdinal(next))
        assertTrue(index.containsAttempt(next, "attempt-1"))
    }
}
