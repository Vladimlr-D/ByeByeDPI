package io.github.romanvht.byedpi.lab

/**
 * Ephemeral scheduler index over the immutable checkpoint measurement list.
 * No evidence decision is cached. The scheduler still applies its current
 * receipt, resource and assessment predicates to the matching rows.
 */
internal class ResearchMeasurementIndex {
    private data class Key(val command: String, val profile: ResearchProfile, val phase: ResearchPhase, val generation: Int)
    private var indexed: List<ResearchMeasurement>? = null
    private val attempts = hashSetOf<String>()
    private val groups = hashMapOf<Key, MutableList<ResearchMeasurement>>()
    private var maxOrdinal = 0

    private fun add(row: ResearchMeasurement) {
        row.workerTask?.attemptId?.let(attempts::add)
        val key = Key(row.command, row.profile, row.phase, row.generation)
        groups.getOrPut(key) { mutableListOf() }.add(row)
        maxOrdinal = maxOf(maxOrdinal, row.pair?.design?.comparisonOrdinal ?: 0)
    }

    private fun synchronize(rows: List<ResearchMeasurement>) {
        if (indexed === rows) return
        attempts.clear()
        groups.clear()
        maxOrdinal = 0
        rows.forEach(::add)
        indexed = rows
    }

    /** Called only by the checkpoint owner immediately after appending a row. */
    fun appended(previous: List<ResearchMeasurement>, next: List<ResearchMeasurement>, row: ResearchMeasurement) {
        if (indexed === previous && next.size == previous.size + 1 && next.lastOrNull() === row) {
            add(row)
            indexed = next
        } else synchronize(next)
    }

    fun containsAttempt(rows: List<ResearchMeasurement>, attemptId: String): Boolean {
        synchronize(rows)
        return attemptId in attempts
    }

    fun matching(rows: List<ResearchMeasurement>, command: String, profile: ResearchProfile,
                 phase: ResearchPhase, generation: Int): List<ResearchMeasurement> {
        synchronize(rows)
        return groups[Key(command, profile, phase, generation)].orEmpty()
    }

    fun maxComparisonOrdinal(rows: List<ResearchMeasurement>): Int {
        synchronize(rows)
        return maxOrdinal
    }
}
