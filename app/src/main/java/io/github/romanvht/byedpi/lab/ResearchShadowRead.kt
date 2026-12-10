package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

/** Run-local, read-only advice. Only the research owner may consume or discard it. */
internal class ResearchShadowRead<T>(
    private val owner: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val timeoutMs: Long = 1_500L,
) {
    private var prepared: (suspend () -> T?)? = null
    private var active: Deferred<T?>? = null

    fun prepare(read: suspend () -> T?) {
        check(prepared == null && active == null)
        prepared = read
    }

    /** Do not even start the optional query until a real screening checkpoint was saved. */
    fun afterScreeningSaved() {
        val read = prepared ?: return
        prepared = null
        active = owner.async(dispatcher) {
            try {
                withTimeoutOrNull(timeoutMs) { read() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
    }

    /** No waiting for pending work; call only from the single checkpoint owner. */
    suspend fun poll(): T? {
        currentCoroutineContext().ensureActive()
        val completed = active?.takeIf { it.isCompleted } ?: return null
        active = null
        return if (completed.isCancelled) null else completed.await()
    }

    fun cancel() {
        prepared = null
        active?.cancel()
        active = null
    }
}
