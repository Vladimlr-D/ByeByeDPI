package io.github.romanvht.byedpi

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.romanvht.byedpi.benchmark.verifyBenchmarkListener
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppBenchmarkDeviceTest {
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
