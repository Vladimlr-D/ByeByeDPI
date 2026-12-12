package io.github.romanvht.byedpi.services

/** Called on the pool's owner dispatcher. Discovery can suspend; check and claim
 * must not suspend. A duplicate proposal has never started a native process.
 */
internal suspend fun claimWorkerPort(
    occupied: MutableSet<Int>,
    attempts: Int = 32,
    discover: suspend () -> Int,
    verify: () -> Unit = {},
): Int? {
    require(attempts > 0)
    repeat(attempts) {
        val candidate = discover()
        verify()
        if (candidate in 1..65535 && occupied.add(candidate)) return candidate
    }
    return null
}
