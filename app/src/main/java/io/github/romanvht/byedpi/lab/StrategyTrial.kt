package io.github.romanvht.byedpi.lab

import kotlin.random.Random

/** A bounded search over the current engine's positive, absolute --split positions. */
internal class StrategyTrial(val seed: Long, val baseline: String) {
    private val random = Random(seed)
    private val seen = linkedSetOf(baseline)
    private val splitOption = Regex("-s([1-9][0-9]{0,2})")

    init {
        require(baseline.isBlank() || baseline.split(' ').all(splitOption::matches))
    }

    fun initial(): List<String> = listOf(baseline) + (1..48).shuffled(random).asSequence()
        .map { position -> "$baseline -s$position".trim() }
        .filter(seen::add)
        .take(4)
        .toList()

    fun refine(parent: String): List<String> {
        require(parent in seen)
        val options = parent.split(' ').filter(String::isNotEmpty)
        val mutations = options.indices.flatMap { index ->
            val old = splitOption.matchEntire(options[index])!!.groupValues[1].toInt()
            listOf(-2, -1, 1, 2).mapNotNull { delta ->
                val updated = old + delta
                if (updated !in 1..999) null else options.toMutableList()
                    .apply { this[index] = "-s$updated" }.joinToString(" ")
            }
        }
        val candidates = if (mutations.isEmpty()) (1..48).map { "-s$it" } else mutations
        return candidates.shuffled(random).asSequence().filter(seen::add).take(4).toList()
    }
}
