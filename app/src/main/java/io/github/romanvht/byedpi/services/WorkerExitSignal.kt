package io.github.romanvht.byedpi.services

import kotlinx.coroutines.CancellationException

/** NativeEngine.awaitExit reports actual process termination as an exception.
 * Convert that notification to a normal select result so the caller can attach
 * the correct attempt-local fault. Cancellation is not a process failure.
 */
internal suspend fun awaitWorkerExitSignal(awaitExit: suspend () -> Unit) {
    try {
        awaitExit()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: IllegalStateException) {
        // Native engine exit notification, not successful measurement.
    }
}
