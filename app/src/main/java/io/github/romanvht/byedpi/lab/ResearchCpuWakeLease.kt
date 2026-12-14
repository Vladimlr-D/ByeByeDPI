package io.github.romanvht.byedpi.lab

import android.content.Context
import android.os.PowerManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val CPU_LEASE_MS = 120_000L
private const val CPU_RENEWAL_MS = 30_000L

/** Both clocks are monotonic; only elapsedRealtime includes deep sleep. */
internal fun researchCpuSuspendMs(elapsedDeltaMs: Long, uptimeDeltaMs: Long): Long =
    (elapsedDeltaMs - uptimeDeltaMs).coerceAtLeast(0)

/**
 * The foreground research owns the lease, not an Activity or worker. No
 * unbounded acquisition: renewal stops with the owner, and even process/cleanup
 * failure leaves at most the finite system lease. Unavailable power control is
 * diagnosed rather than treated as permission to accept invalid timings.
 */
internal suspend fun <T> withResearchCpuLease(
    acquire: () -> Unit,
    release: () -> Unit,
    onState: suspend (String) -> Unit,
    renewalDelayMs: Long = CPU_RENEWAL_MS,
    onFinalizeStep: suspend (String) -> Unit = {},
    work: suspend () -> T,
): T = coroutineScope {
    require(renewalDelayMs > 0)
    var held = false
    var renewal: Job? = null
    try {
        held = try { acquire(); true } catch (_: RuntimeException) { false }
        onState(if (held) "RESEARCH_CPU_WAKE_LOCK_ACQUIRED" else "RESEARCH_CPU_WAKE_LOCK_UNAVAILABLE")
        if (held) renewal = launch {
            while (isActive) {
                delay(renewalDelayMs)
                val renewed = try { acquire(); true } catch (_: RuntimeException) { false }
                if (!renewed) {
                    onState("RESEARCH_CPU_WAKE_LOCK_RENEWAL_FAILED")
                    break
                }
            }
        }
        work()
    } finally {
        withContext(NonCancellable) {
            // Join before releasing so a renewal cannot reacquire after close.
            onFinalizeStep("WAKE_RENEWAL_JOIN_BEGIN")
            renewal?.cancelAndJoin()
            onFinalizeStep("WAKE_RENEWAL_JOIN_END")
            val released = try { release(); true } catch (_: RuntimeException) { false }
            if (held || !released) {
                onState(if (released) "RESEARCH_CPU_WAKE_LEASE_ENDED" else "RESEARCH_CPU_WAKE_LOCK_RELEASE_FAILED")
            }
        }
    }
}

internal suspend fun <T> withResearchCpuWakeLease(
    context: Context,
    onState: suspend (String) -> Unit,
    onFinalizeStep: suspend (String) -> Unit = {},
    work: suspend () -> T,
): T {
    var lock: PowerManager.WakeLock? = null
    return withResearchCpuLease(
        acquire = {
            val current = lock ?: checkNotNull(context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NetEvolve:research").apply {
                    setReferenceCounted(false)
                }.also { lock = it }
            current.acquire(CPU_LEASE_MS)
        },
        release = { lock?.takeIf { it.isHeld }?.release() },
        onState = onState,
        onFinalizeStep = onFinalizeStep,
        work = work,
    )
}
