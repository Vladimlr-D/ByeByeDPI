package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class ResearchShadowReadTest {
    @Test fun startsOnlyAfterSavedScreeningAndConsumesAtMostOnce() = runBlocking {
        coroutineScope {
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val read = ResearchShadowRead<String>(this, Dispatchers.Default)
            read.prepare { started.complete(Unit); release.await(); "advice" }
            assertFalse(started.isCompleted)
            assertNull(read.poll())
            read.afterScreeningSaved()
            withTimeout(1_000) { started.await() }
            assertNull(read.poll())
            release.complete(Unit)
            val advice = withTimeout(2_000) {
                var value: String? = null
                while (value == null) {
                    value = read.poll()
                    if (value == null) yield()
                }
                value
            }
            assertEquals("advice", advice)
            assertNull(read.poll())
        }
    }

    @Test fun cancellationDiscardsPreparedOrPendingAdvice() = runBlocking {
        coroutineScope {
            val started = CompletableDeferred<Unit>()
            val stopped = CompletableDeferred<Unit>()
            val read = ResearchShadowRead<String>(this, Dispatchers.Default)
            read.prepare { error("must not start") }
            read.cancel()
            read.afterScreeningSaved()
            assertNull(read.poll())
            read.prepare { started.complete(Unit); try { awaitCancellation() } finally { stopped.complete(Unit) } }
            read.afterScreeningSaved()
            withTimeout(1_000) { started.await() }
            read.cancel()
            withTimeout(1_000) { stopped.await() }
            assertNull(read.poll())
        }
    }

    @Test fun optionalFailureAndCooperativeTimeoutDoNotCancelTheOwner() = runBlocking {
        coroutineScope {
            val read = ResearchShadowRead<String>(this, Dispatchers.Default)
            val entered = CompletableDeferred<Unit>()
            read.prepare { entered.complete(Unit); error("memory unavailable") }
            read.afterScreeningSaved()
            withTimeout(1_000) { entered.await() }
            assertNull(read.poll())
        }
        coroutineScope {
            val stopped = CompletableDeferred<Unit>()
            val read = ResearchShadowRead<String>(this, Dispatchers.Default, 100)
            read.prepare { try { awaitCancellation() } finally { stopped.complete(Unit) } }
            read.afterScreeningSaved()
            withTimeout(2_000) { stopped.await() }
            assertNull(read.poll())
        }
    }
}
