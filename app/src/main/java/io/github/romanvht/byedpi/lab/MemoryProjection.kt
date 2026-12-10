package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Single-flight optional IO. Awaiting clients can cancel without joining a blocked SQLite call.
 * The process owns the outstanding operation, and does not start replacements while it is stuck.
 */
internal class MemoryWorkLane(private val scope: CoroutineScope) {
    private val occupied = AtomicBoolean(false)

    fun <T> tryStart(action: suspend () -> T): Deferred<Result<T>>? {
        if (!occupied.compareAndSet(false, true)) return null
        val job = scope.async {
            try {
                Result.success(action())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure<T>(error)
            }
        }
        job.invokeOnCompletion { occupied.set(false) }
        return job
    }
}

internal object ResearchMemoryLanes {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val read = MemoryWorkLane(scope)
    val projection = MemoryWorkLane(scope)
}

/** Replays only a persisted, append-only report with its original epoch. Store-level gates remain authoritative. */
internal class MemoryProjectionCursor(
    private val runId: String,
    private val epoch: String,
    private val record: suspend (ResearchMeasurement, ResearchReport, Int) -> MemoryWriteResult,
    private val compare: suspend (ResearchReport, ResearchPairDesign) -> MemoryWriteResult,
) {
    private var next = 0
    private var stale = false

    suspend fun project(report: ResearchReport): Boolean {
        require(report.id == runId && report.memoryEpoch == epoch && report.controlMode == ResearchControlMode.STRICT)
        require(report.measurements.size >= next)
        if (stale) return false
        while (next < report.measurements.size) {
            val row = report.measurements[next]
            val pair = row.pair
            val result = when {
                row.workerTask?.runId != runId -> MemoryWriteResult.SERIES_INELIGIBLE
                pair == null -> record(row, report, next)
                pair.baseline != pair.design.baselineFirst(pair.block) &&
                    (pair.block == pair.design.plannedBlocks || pair.block == pair.design.rejectionLook) ->
                    compare(report, pair.design)
                else -> MemoryWriteResult.SERIES_INELIGIBLE
            }
            if (result == MemoryWriteResult.STALE_EPOCH) {
                stale = true
                return false
            }
            next++
        }
        return true
    }
}

/**
 * At most one pending immutable checkpoint plus one in-flight checkpoint.
 * Conflation is safe because the persisted report includes all preceding rows.
 * Never writes a research checkpoint; only the owner may do that.
 */
internal class MemoryProjectionSession private constructor(private val pending: Channel<ResearchReport>) {
    fun offer(report: ResearchReport): Boolean = pending.trySend(report).isSuccess
    fun finish() { pending.close() }

    companion object {
        fun start(
            lane: MemoryWorkLane, runId: String, epoch: String,
            record: suspend (ResearchMeasurement, ResearchReport, Int) -> MemoryWriteResult,
            compare: suspend (ResearchReport, ResearchPairDesign) -> MemoryWriteResult,
            onUnavailable: (String) -> Unit = {},
        ): MemoryProjectionSession? {
            val pending = Channel<ResearchReport>(Channel.CONFLATED)
            val cursor = MemoryProjectionCursor(runId, epoch, record, compare)
            val job = lane.tryStart {
                try {
                    for (report in pending) {
                        if (!cursor.project(report)) {
                            onUnavailable("MEMORY_PROJECTION_STALE_EPOCH")
                            break
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    onUnavailable("MEMORY_PROJECTION_FAILED_JOURNAL_RETAINED")
                } finally {
                    pending.cancel()
                }
            } ?: run { pending.cancel(); return null }
            job.invokeOnCompletion { pending.cancel() }
            return MemoryProjectionSession(pending)
        }
    }
}
