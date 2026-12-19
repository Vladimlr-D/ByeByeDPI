package io.github.romanvht.byedpi.benchmark

import java.math.BigDecimal
import kotlin.math.round

/** Presentation snapshot for a single synthetic reader run. Never re-evaluates measurements. */
internal class LocalReaderReport(results: List<ReaderResult>) {
    val evaluatedCount = results.count { it.score != null }
    val rows = results.mapIndexed { index, result -> LocalReaderReportRow(index + 1, result) }

    fun asText(): String = buildString {
        appendLine("Локальная проверка · Топ‑10")
        appendLine("Оценено профилей: $evaluatedCount из ${rows.size}")
        rows.forEach { appendLine(); appendLine(it.text) }
    }.trimEnd()
}

internal class LocalReaderReportRow(place: Int, result: ReaderResult) {
    val profile = result.profile
    val text: String = buildString {
        val total = result.score
        if (total != null) append("$place. ")
        appendLine("Профиль $profile")
        appendLine("Сетевой рейтинг (локальный) · ${total?.let(::formatReaderPercent) ?: "не оценено"}")
        val slots = result.sessions.groupingBy { it.index }.eachCount()
        val identifiers = result.sessions.groupingBy { it.nonce }.eachCount()
        val usable = result.sessions.count {
            it.index in 1..5 && slots[it.index] == 1 && identifiers[it.nonce] == 1 &&
                it.nonce.isNotBlank() && it.elapsedMs >= 0
        }
        val hasInvalid = usable != result.sessions.size
        appendLine("Покрытие ${usable * 20}% · сеансы $usable/5")
        if (total != null) {
            appendLine("Функции ${result.functions}% · стабильность ${result.stability}% · скорость ${formatReaderPercent(result.speed)}")
            result.comparisonScore?.let {
                appendLine("Сравнение: среднее двух худших сеансов · ${formatReaderPercent(it)}")
                val alternative = checkNotNull(result.bottomTwoStability)
                if (alternative != result.stability) {
                    // Functions and speed are identical. Each stability point contributes 1/4 p.p.
                    val delta = BigDecimal.valueOf((alternative - result.stability).toLong())
                        .divide(BigDecimal.valueOf(4)).stripTrailingZeros().toPlainString().replace('.', ',')
                    appendLine("Разница +$delta п.п.: стабильность ${result.stability}% → $alternative%; функции и скорость те же.")
                }
            }
        }
        if (!hasInvalid && result.fullFailureSessions.isNotEmpty()) {
            appendLine("Полностью сорваны сеансы: " + result.fullFailureSessions.joinToString())
        }
        append(when {
            hasInvalid -> "Недостоверные замеры: есть повторы или некорректные записи"
            !result.complete -> "Неполные данные"
            result.failures.isNotEmpty() -> "Есть обязательные отказы"
            total == 100.0 -> "Все требования выполнены"
            else -> "Превышено время открытия"
        })
        if (!hasInvalid && result.failures.isNotEmpty()) append("\nОтказы: " + result.failures.joinToString())
    }
}

private fun formatReaderPercent(value: Double) = when {
    value > 99 && value < 100 -> ">99%"
    value > 0 && value < 1 -> "<1%"
    else -> "${round(value).toInt()}%"
}
