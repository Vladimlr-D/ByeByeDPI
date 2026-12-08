package io.github.romanvht.byedpi.lab

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class StrategyTrialTest {
    @Test fun languageRegistryMatchesPinnedNativeOptionNamesAndArities() {
        val source = File("src/main/cpp/byedpi/main.c").readText().substringAfter("const struct option options[]")
            .substringBefore("{0}")
        val declarations = Regex("""\{"([\w-]+)",\s*([01]),\s*0,\s*'(.)'\}""").findAll(source)
            .associate { it.groupValues[1] to (it.groupValues[3].single() to (it.groupValues[2] == "1")) }
        val registry = StrategyArguments.languageOptions()
        assertEquals(declarations, registry.associate { it.option to (it.flag to it.takesValue) })
        assertTrue(registry.size > 40)
        assertFalse(registry.single { it.option == "connect-to" }.isolated)
    }

    @Test fun formatterPreservesArgumentValuesOrderAndExecutablePrefixes() {
        val expression = """ --split 6+s --comment="music \"sample\""  -r-2+s --hosts="{list:My list}" """
        val original = StrategyArguments.parse(expression)
        val formatted = original.formatted()
        assertNotEquals(expression, formatted)
        assertEquals(original.options, StrategyArguments.parse(formatted).options)
        val executable = "ciadpi --split 6+s"
        assertEquals(executable, StrategyArguments.parse(executable).formatted())
    }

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
