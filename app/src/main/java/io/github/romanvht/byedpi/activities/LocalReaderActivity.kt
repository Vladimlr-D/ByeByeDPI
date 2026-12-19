package io.github.romanvht.byedpi.activities

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import io.github.romanvht.byedpi.benchmark.LocalReaderReport
import io.github.romanvht.byedpi.benchmark.runReaderBench
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
        column.addView(label("Нажми на профиль, чтобы открыть его карточку.", 14f))
        var report: LocalReaderReport? = null
        val copyReport = Button(this).apply {
            text = "Копировать локальный отчёт"
            isEnabled = false
            setOnClickListener {
                val snapshot = report ?: return@setOnClickListener
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Локальная проверка NetEvolve", snapshot.asText()))
                Toast.makeText(this@LocalReaderActivity, "Отчёт скопирован", Toast.LENGTH_SHORT).show()
            }
        }
        column.addView(copyReport)
        column.addView(rows)
        setContentView(ScrollView(this).apply { addView(column) })
        action.setOnClickListener {
            if (task?.isActive == true) {
                task?.cancel()
                action.isEnabled = false
                return@setOnClickListener
            }
            report = null
            copyReport.isEnabled = false
            rows.removeAllViews()
            action.text = "Отменить"
            status.text = "Выполнено 0 из 50"
            task = lifecycleScope.launch {
                try {
                    val results = runReaderBench { count ->
                        withContext(Dispatchers.Main) { status.text = "Выполнено $count из 50" }
                    }
                    val snapshot = LocalReaderReport(results)
                    status.text = "Оценено профилей: ${snapshot.evaluatedCount} из ${snapshot.rows.size}"
                    snapshot.rows.forEach { row ->
                        rows.addView(label(row.text, 16f).apply {
                            isFocusable = true
                            setOnClickListener {
                                AlertDialog.Builder(this@LocalReaderActivity)
                                    .setTitle("Карточка профиля ${row.profile}")
                                    .setMessage(row.text)
                                    .setPositiveButton("Закрыть", null)
                                    .show()
                            }
                        })
                    }
                    report = snapshot
                    copyReport.isEnabled = true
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
}
