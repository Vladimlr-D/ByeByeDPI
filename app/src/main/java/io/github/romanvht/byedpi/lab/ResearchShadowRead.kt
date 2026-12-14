package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Optional read-only advice has one process-wide lane, independent of the
 * research's structured job. A non-cooperative database read or cancellation
 * callback may outlive the run, but cannot delay its completion or multiply
 * across runs. No writes, network IO, new workers or stale advice in this lane.
 * The permit is released only after work AND any cancellation call return. */
internal class ResearchShadowLane {
    private val busy = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    internal class Handle<T>(val deferred: Deferred<T?>, private val scope: CoroutineScope,
                             private val release: () -> Unit) {
        private var workFinished = false
        private var cancelling = false
        private var released = false

        @Synchronized private fun releaseIfReady() {
            if (workFinished && !cancelling && !released) {
                released = true
                release()
            }
        }

        @Synchronized fun completed() {
            workFinished = true
            releaseIfReady()
        }

        fun cancel() {
            synchronized(this) {
                if (workFinished || cancelling || released) return
                cancelling = true
            }
            // CancellationSignal.cancel() can synchronously call native code.
            // Never execute it on the research owner or await it from there.
            scope.launch {
                try { deferred.cancel() } finally {
                    synchronized(this@Handle) {
                        cancelling = false
                        releaseIfReady()
                    }
                }
            }
        }
    }

    fun <T> start(dispatcher: CoroutineDispatcher, timeoutMs: Long,
                  read: suspend () -> T?): Handle<T>? {
        require(timeoutMs > 0)
        if (!busy.compareAndSet(false, true)) return null
        val started = System.nanoTime()
        val budgetNanos = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        val task = scope.async(dispatcher, start = CoroutineStart.LAZY) {
            try {
                val value = read()
                value.takeIf { System.nanoTime() - started <= budgetNanos }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
        val handle = Handle(task, scope) { busy.set(false) }
        // Timeout dispatches cancellation via the lane, not Kotlin's shared
        // delay scheduler. A native CancellationSignal handler cannot block it.
        val expiry = scope.launch(start = CoroutineStart.LAZY) {
            delay(timeoutMs)
            handle.cancel()
        }
        task.invokeOnCompletion {
            expiry.cancel()
            handle.completed()
        }
        expiry.start()
        task.start()
        return handle
    }
}

internal val researchShadowLane = ResearchShadowLane()

/** Run-local consumption. The owner invalidates the handle in its finally. */
internal class ResearchShadowRead<T>(
    private val owner: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val timeoutMs: Long = 1_500L,
    private val lane: ResearchShadowLane = researchShadowLane,
) {
    private var prepared: (suspend () -> T?)? = null
    private var active: ResearchShadowLane.Handle<T>? = null

    fun prepare(read: suspend () -> T?) {
        check(prepared == null && active == null)
        prepared = read
    }

    /** Do not even start the optional query until a real screening checkpoint was saved.
     * If a previous run's optional read is still unwinding, skip rather than queue. */
    fun afterScreeningSaved() {
        val read = prepared ?: return
        prepared = null
        if (owner.isActive) active = lane.start(dispatcher, timeoutMs, read)
    }

    /** No waiting for pending work; call only from the single checkpoint owner. */
    suspend fun poll(): T? {
        currentCoroutineContext().ensureActive()
        val completed = active?.deferred?.takeIf { it.isCompleted } ?: return null
        active = null
        return if (completed.isCancelled) null else completed.await()
    }

    fun cancel() {
        prepared = null
        val previous = active
        active = null
        previous?.cancel()
    }
}
