package io.github.romanvht.byedpi.benchmark

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LocalTransferIntegrityTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun fixedSizeClassificationDistinguishesDataAndMissingObservation() {
        for (size in TransferBodySize.entries) {
            val reference = ByteArray(size.bytes) { it.toByte() }
            assertEquals(TransferIntegrityOutcome.COMPLETE, classifyTransferIntegrity(reference, reference.clone()))
            assertEquals(TransferIntegrityOutcome.TRUNCATED, classifyTransferIntegrity(reference, reference.copyOf(reference.size - 1)))
            assertEquals(TransferIntegrityOutcome.TRUNCATED, classifyTransferIntegrity(reference, byteArrayOf()))
            assertEquals(TransferIntegrityOutcome.CORRUPTED, classifyTransferIntegrity(reference, reference.clone().also { it[0] = 1 }))
            assertEquals(TransferIntegrityOutcome.CORRUPTED, classifyTransferIntegrity(reference, reference.copyOf(reference.size + 1)))
            assertEquals(TransferIntegrityOutcome.UNKNOWN, classifyTransferIntegrity(reference, null))
        }
    }

    @Test fun realLoopbackTimeoutIsUnobserved() = runBlocking {
        val result = withTimeout(6000) {
            localTransfer(ByteArray(16 * 1024), 16 * 1024) { CompletableDeferred<Unit>().await() }
        }
        assertNull(result)
    }

    @Test fun cancelActiveLocalTransferDoesNotReturnAnObservation() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val blocked = CompletableDeferred<Unit>()
        val task = async { localTransfer(ByteArray(24 * 1024), 24 * 1024) { entered.complete(Unit); blocked.await() } }
        withTimeout(2000) { entered.await() }
        withTimeout(2000) { task.cancelAndJoin() }
        assertTrue(task.isCancelled)
    }

    @Test fun factoryScenarioRunsThroughExistingBenchmarkRunnerAndRetainsOnlyLocalEvidence() = runBlocking {
        val assets = File("src/main/assets/benchmark")
        val entry = factoryBenchmarks.single { it.id == "BT21" }
        assertEquals("BT21_Local_Transfer.netest", entry.asset)
        val scenario = BenchmarkScenarioCodec.decode(File(assets, checkNotNull(entry.asset)).inputStream())
        val runner = BenchmarkRunner(BenchmarkTestLibrary({ File(assets, it).inputStream() }),
            { System.nanoTime() / 1_000_000 }, System::currentTimeMillis)
        val snapshot = runner.run(scenario, BenchmarkBuild("test", null, null, null, null, null, null),
            BenchmarkDisk(folder.newFolder()), BenchmarkControl())
        assertEquals(BenchmarkState.COMPLETED, snapshot.state)
        assertEquals(List(6) { Verdict.PASS }, snapshot.results.map { it.status })
        assertEquals(6, snapshot.raw.size)
        for ((index, record) in snapshot.raw.withIndex()) {
            val row = record.fixture.asJsonObject
            val expected = if (index < 3) 16384 else 24576
            assertEquals(expected, row.get("expectedBytes").asInt)
            assertEquals(if (index % 3 == 1) expected - 1 else expected, row.get("receivedBytes").asInt)
            assertEquals(listOf("COMPLETE", "TRUNCATED", "CORRUPTED")[index % 3], row.get("outcome").asString)
            assertEquals(index % 3 == 0, row.get("expectedSha256").asString == row.get("receivedSha256").asString)
            assertEquals(false, record.metadata["qualifiedApplicationSession"])
            assertEquals(false, record.metadata["workingMemoryWritten"])
            assertEquals(false, record.metadata["productionControlChanged"])
        }
    }
}
