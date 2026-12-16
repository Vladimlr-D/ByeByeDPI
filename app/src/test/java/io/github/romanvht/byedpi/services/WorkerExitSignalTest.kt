package io.github.romanvht.byedpi.services

import kotlinx.coroutines.*
import kotlinx.coroutines.selects.select
import org.junit.Assert.*
import org.junit.Test

class WorkerExitSignalTest {
    @Test fun engineExceptionReachesSelectAsLocalExitNotification() = runBlocking {
        val exit = async { awaitWorkerExitSignal { throw IllegalStateException("Native engine process exited") } }
        val measured = async { awaitCancellation() }
        val result = select<String> {
            exit.onAwait { "WORKER_EXITED_DURING_MEASUREMENT" }
            measured.onAwait { "unexpected" }
        }
        measured.cancelAndJoin()
        assertEquals("WORKER_EXITED_DURING_MEASUREMENT", result)
    }

    @Test fun cancellationRemainsCancellation() = runBlocking {
        assertTrue(runCatching { awaitWorkerExitSignal { throw CancellationException("stop") } }
            .exceptionOrNull() is CancellationException)
    }
}
