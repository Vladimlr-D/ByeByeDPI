package io.github.romanvht.byedpi.activities

import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import io.github.romanvht.byedpi.benchmark.ReaderResult
import io.github.romanvht.byedpi.benchmark.runReaderBench
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.round

class LocalReaderActivity : AppCompatActivity() {
    private var task: Job? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val padding = (16 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding * 2, padding, padding * 2)
        }
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun label(value: String, size: Float) = TextView(this).apply {
            text = value
            textSize = size
            setPadding(0, padding / 2, 0, padding / 2)
        }
        column.addView(Button(this).apply {
            text = "Назад в приложение"
            setOnClickListener { finish() }
        })
        column.addView(label("Локальная проверка · Топ‑10", 22f))
        column.addView(label("10 профилей стенда с заданными задержками и отказами. " +
            "Каждый проходит 5 сеансов на устройстве. Функции 60%, стабильность 25%, скорость 15%.", 15f))
        val status = label("Готово к запуску", 15f)
        val action = Button(this).apply { text = "Запустить" }
        column.addView(action)
        column.addView(status)
        column.addView(rows)
        setContentView(ScrollView(this).apply { addView(column) })
        action.setOnClickListener {
            if (task?.isActive == true) {
                task?.cancel()
                action.isEnabled = false
                return@setOnClickListener
            }
            rows.removeAllViews()
            action.text = "Отменить"
            status.text = "Выполнено 0 из 50"
            task = lifecycleScope.launch {
                try {
                    val results = runReaderBench { count ->
                        withContext(Dispatchers.Main) { status.text = "Выполнено $count из 50" }
                    }
                    status.text = "Оценено профилей: ${results.count { it.complete }} из 10"
                    results.forEachIndexed { index, result ->
                        rows.addView(label(describe(index + 1, result), 16f))
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    status.text = "Отменено"
                    throw cancelled
                } catch (_: Exception) {
                    status.text = "Ошибка стенда · не оценено"
                } finally {
                    action.text = "Запустить"
                    action.isEnabled = true
                }
            }
        }
    }

    override fun onDestroy() {
        task?.cancel()
        super.onDestroy()
    }

    private fun percent(value: Double) = when {
        value > 99 && value < 100 -> ">99%"
        value > 0 && value < 1 -> "<1%"
        else -> "${round(value).toInt()}%"
    }

    private fun describe(place: Int, row: ReaderResult) = buildString {
        val total = row.score
        if (total != null) append("$place. ")
        appendLine("Профиль ${row.profile}")
        appendLine("Сетевой рейтинг (локальный) · ${total?.let(::percent) ?: "не оценено"}")
        appendLine("Покрытие ${row.sessions.size * 20}% · сеансы ${row.sessions.size}/5")
        if (total != null) {
            appendLine("Функции ${row.functions}% · стабильность ${row.stability}% · скорость ${percent(row.speed)}")
            row.comparisonScore?.let { appendLine("Сравнение: среднее двух худших сеансов · ${percent(it)}") }
        }
        if (row.fullFailureSessions.isNotEmpty()) {
            appendLine("Полностью сорваны сеансы: " + row.fullFailureSessions.joinToString())
        }
        append(when {
            !row.complete -> "Неполные данные"
            total == 100.0 -> "Все требования выполнены"
            row.failures.isEmpty() -> "Превышено время открытия"
            else -> "Есть обязательные отказы"
        })
        if (row.failures.isNotEmpty()) append("\nОтказы: " + row.failures.joinToString())
    }
}
