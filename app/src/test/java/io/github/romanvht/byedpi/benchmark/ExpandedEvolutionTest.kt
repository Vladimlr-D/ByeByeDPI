package io.github.romanvht.byedpi.benchmark

import io.github.romanvht.byedpi.lab.ResearchPhase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ExpandedEvolutionTest {
    @Test fun frozenSuiteHas64DistinctSeedsAndEightTruthFamilies() {
        for (stress in EvolutionMemoryStress.entries) {
            val tasks = expandedEvolutionTasks(stress)
            assertEquals(64, tasks.size)
            assertEquals(tasks, expandedEvolutionTasks(stress))
            assertEquals(64, tasks.map { it.id }.toSet().size)
            assertEquals(64, tasks.map { it.seed }.toSet().size)
            assertEquals(8, tasks.groupBy { it.family }.size)
            assertTrue(tasks.groupBy { it.family }.values.all { it.size == 8 })
            assertTrue(tasks.none { it.seed in setOf(41L, 73L) })
            assertTrue(tasks.none { it.decoy in it.accepted })
            val forbidden = when (stress) {
                EvolutionMemoryStress.CLEAN -> emptySet()
                EvolutionMemoryStress.STALE -> setOf("-T2", "-T4")
                EvolutionMemoryStress.MISLEADING -> setOf("-T1", "-T8")
            }
            assertTrue(tasks.none { it.accepted.any { key -> key in forbidden } })
            for (task in tasks) {
                for (key in task.accepted) for (index in 0 until task.resourceCount) {
                    assertTrue(task.succeeds(key, ResearchPhase.VALIDATION, index))
                }
                val decoy = task.decoy ?: continue
                assertFalse(task.succeeds(decoy, ResearchPhase.VALIDATION, task.resourceCount - 1))
                if (task.family == EvolutionOracleFamily.SCREENING_DRIFT)
                    assertTrue(task.succeeds(decoy, ResearchPhase.SCREENING, task.resourceCount - 1))
                else assertFalse(task.succeeds(decoy, ResearchPhase.SCREENING, task.resourceCount - 1))
            }
        }
    }

    @Test(timeout = 120000) fun expandedFixtureRunsBothArmsAndPreservesNoLiveClaim() = runBlocking {
        val observation = executeExpandedEvolutionHoldout(EvolutionComparisonMode.VERSION, EvolutionMemoryStress.CLEAN)
        assertEquals(observation.expected, observation.actual)
        val evidence = observation.input.asJsonObject
        val rows = evidence.getAsJsonArray("records").map { it.asJsonObject }
        assertEquals(64, rows.size)
        assertEquals(32, rows.count { it.get("referenceFirst").asBoolean })
        assertFalse(evidence.getAsJsonObject("evaluation").get("eligibleForLiveClaim").asBoolean)
        for (row in rows) {
            for (key in listOf("reference", "candidate")) {
                val arm = row.getAsJsonObject(key)
                assertTrue(arm.get("reservedProbes").asInt <= 120)
                assertTrue(arm.get("measuredBatches").asInt > 0)
                if (row.get("family").asString == "UNREACHABLE") {
                    assertEquals("UNRESOLVED", arm.getAsJsonObject("arm").get("resolution").asString)
                }
            }
        }
    }

    @Test fun invalidStressModeCombinationsAreRejectedBeforeExecution() {
        val value = com.google.gson.JsonObject().apply {
            addProperty("mode", "VERSION")
            addProperty("stress", "STALE")
        }
        assertTrue(runCatching { BenchmarkCapability.EVOLUTION_EXPANDED.validate(value, 60) }.exceptionOrNull() is ScenarioRejected)
        value.addProperty("mode", "LEARNED")
        BenchmarkCapability.EVOLUTION_EXPANDED.validate(value, 60)
        value.addProperty("stress", "MISLEADING")
        assertTrue(runCatching { BenchmarkCapability.EVOLUTION_EXPANDED.validate(value, 60) }.exceptionOrNull() is ScenarioRejected)
    }
}
