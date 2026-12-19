package io.github.romanvht.byedpi.benchmark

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
        appendLine("Покрытие ${result.sessions.size * 20}% · сеансы ${result.sessions.size}/5")
        if (total != null) {
            appendLine("Функции ${result.functions}% · стабильность ${result.stability}% · скорость ${formatReaderPercent(result.speed)}")
            result.comparisonScore?.let {
                appendLine("Сравнение: среднее двух худших сеансов · ${formatReaderPercent(it)}")
            }
        }
        if (result.fullFailureSessions.isNotEmpty()) {
            appendLine("Полностью сорваны сеансы: " + result.fullFailureSessions.joinToString())
        }
        append(when {
            !result.complete -> "Неполные данные"
            result.failures.isNotEmpty() -> "Есть обязательные отказы"
            total == 100.0 -> "Все требования выполнены"
            else -> "Превышено время открытия"
        })
        if (result.failures.isNotEmpty()) append("\nОтказы: " + result.failures.joinToString())
    }
}

private fun formatReaderPercent(value: Double) = when {
    value > 99 && value < 100 -> ">99%"
    value > 0 && value < 1 -> "<1%"
    else -> "${round(value).toInt()}%"
}
