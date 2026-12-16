package io.github.romanvht.byedpi.lab

internal enum class RankingColumn { RANK, COMMAND, STABILITY, RATING, COVERAGE, TRIALS, P50, P95 }

internal data class RankingSortValue(
    val rank: Int, val command: String, val confirmed: Boolean,
    val stability: Double?, val rating: Double?, val coverage: Double,
    val trials: Double, val p50: Long?, val p95: Long?,
)

/** UI order only. A different sort never promotes a preliminary result.
 * Unknown metrics are last in both directions. Original rank is the stable tie breaker.
 */
internal fun <T> sortRankingRows(rows: List<T>, column: RankingColumn, descending: Boolean,
                                value: (T) -> RankingSortValue): List<T> {
    fun number(v: RankingSortValue): Double? = when (column) {
        RankingColumn.RANK -> v.rank.toDouble()
        RankingColumn.STABILITY -> v.stability
        RankingColumn.RATING -> v.rating
        RankingColumn.COVERAGE -> v.coverage
        RankingColumn.TRIALS -> v.trials
        RankingColumn.P50 -> v.p50?.toDouble()
        RankingColumn.P95 -> v.p95?.toDouble()
        RankingColumn.COMMAND -> null
    }
    return rows.map { it to value(it) }.sortedWith { a, b ->
        val x = a.second
        val y = b.second
        if (x.confirmed != y.confirmed) return@sortedWith if (x.confirmed) -1 else 1
        val comparison = if (column == RankingColumn.COMMAND) {
            x.command.compareTo(y.command, ignoreCase = true) * if (descending) -1 else 1
        } else {
            val left = number(x)?.takeIf(Double::isFinite)
            val right = number(y)?.takeIf(Double::isFinite)
            when {
                left == null && right == null -> 0
                left == null -> 1
                right == null -> -1
                else -> left.compareTo(right) * if (descending) -1 else 1
            }
        }
        if (comparison != 0) comparison else x.rank.compareTo(y.rank)
    }.map { it.first }
}
