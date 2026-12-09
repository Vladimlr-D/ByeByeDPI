package io.github.romanvht.byedpi

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.romanvht.byedpi.benchmark.ResearchLoopbackMode
import io.github.romanvht.byedpi.benchmark.verifyBenchmarkListener
import io.github.romanvht.byedpi.benchmark.verifyResearchLoopback
import io.github.romanvht.byedpi.benchmark.verifyWorkerPool
import io.github.romanvht.byedpi.lab.WorkerIsolationStore
import io.github.romanvht.byedpi.lab.workerResources
import io.github.romanvht.byedpi.lab.workerRuntimeLimit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppBenchmarkDeviceTest {
    @Test
    fun operationalModesUseTheResearchRunnerAndRealWorkersWithMemoryDisabled() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        org.junit.Assume.assumeTrue(workerResources(context).hardLimit >= 2)
        for (mode in ResearchLoopbackMode.entries) {
            val evidence = verifyResearchLoopback(context, mode)
            assertEquals(evidence.expected, evidence.actual)
            assertEquals("ANDROID_LOOPBACK", evidence.metadata["scope"])
            assertEquals(false, evidence.metadata["workingMemoryWritten"])
            assertEquals(false, evidence.metadata["externalRouteVerified"])
        }
    }

    @Test
    fun manualBt14ExercisesAllEightSizesWithoutWritingCertificates() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        org.junit.Assume.assumeTrue(workerResources(context).hardLimit >= 8)
        val before = WorkerIsolationStore(context).availableLevels()
        runBlocking {
            for (requested in 1..8) {
                val evidence = verifyWorkerPool(context, requested, manual = true)
                assertEquals(evidence.expected, evidence.actual)
                assertEquals(requested, evidence.input.asJsonObject.getAsJsonArray("workers").size())
                assertEquals(false, evidence.metadata["externalRouteVerified"])
            }
        }
        assertEquals(before, WorkerIsolationStore(context).availableLevels())
    }

    @Test
    fun bt14ChecksEveryResourceAdmittedLevelWithRealAndroidProcesses() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val levels = listOf(1, 2, 4, 8).takeWhile { it <= workerRuntimeLimit(context) }
        runBlocking {
            for (level in levels) {
                val evidence = verifyWorkerPool(context, level)
                assertEquals(evidence.expected, evidence.actual)
                assertEquals("ANDROID_LOOPBACK", evidence.metadata["scope"])
                assertEquals(false, evidence.metadata["externalRouteVerified"])
            }
        }
        assertEquals(levels, WorkerIsolationStore(context).availableLevels())
    }

    @Test
    fun isolatedWorkerCarriesOneProductionProbeToTheControlledLoopbackEndpoint() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val observation = runBlocking { verifyBenchmarkListener(context) }
        assertEquals("engine.listener.loopback.v1", observation.testId)
        assertEquals(observation.expected, observation.actual)
        assertTrue(observation.input.asJsonObject.get("workerPid").asInt > 0)
        assertEquals(true, observation.metadata["bodyVerified"])
    }
}
