package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

class StrategyTrialTest {
    @Test fun seedReplaysBothGenerationsAndAvoidsDuplicates() {
        val first = StrategyTrial(234, "-s5")
        val second = StrategyTrial(234, "-s5")
        val initial = first.initial()
        assertEquals(initial, second.initial())
        assertNotEquals(initial, StrategyTrial(789, "-s5").initial())
        val next = first.refine(initial.last())
        assertEquals(next, second.refine(initial.last()))
        assertEquals(initial.size + next.size, (initial + next).toSet().size)
        assertEquals("-s5", initial.first())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonTrialOptions() {
        StrategyTrial(1, "--ip 0.0.0.0")
    }
}
