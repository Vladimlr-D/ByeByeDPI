package io.github.romanvht.byedpi.activities

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.text.format.Formatter
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.lab.ManagedStorage
import io.github.romanvht.byedpi.lab.StorageGroup
import io.github.romanvht.byedpi.lab.StorageSlice
import io.github.romanvht.byedpi.ui.R2Ui
import io.github.romanvht.byedpi.ui.InlineOperationFeedback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DataManagerActivity : BaseActivity() {
    private val ui by lazy { R2Ui(this) }
    private val storage by lazy { ManagedStorage(this) }
    private lateinit var card: LinearLayout
    private lateinit var feedback: InlineOperationFeedback
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lab)
        findViewById<View>(R.id.lab_navigation).visibility = View.GONE
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            setTitle(R.string.r3_data_title)
            setNavigationIcon(R.drawable.ic_close)
            setNavigationContentDescription(android.R.string.cancel)
            setNavigationOnClickListener { finish() }
        }
        val panel = findViewById<LinearLayout>(R.id.lab_content)
        feedback = InlineOperationFeedback(this)
        ui.add(panel, feedback)
        card = ui.panel()
        ui.add(panel, card, 6)
        ui.add(panel, ui.actionRow(R.drawable.r2_database, getText(R.string.r3_data_analysis)) { update() }, 8)
        ui.add(panel, ui.actionRow(R.drawable.ic_close, getText(R.string.r3_data_cleanup), danger = true) { confirmCleanup() }, 8)
        update()
    }

    private fun update() {
        work(R.string.r3_data_analysis) { showSizes() }
    }

    private suspend fun showSizes() {
        val slices = withContext(Dispatchers.IO) { storage.sizes() }
        val total = slices.sumOf(StorageSlice::bytes)
        card.removeAllViews()
        val header = ui.row()
        header.addView(StorageDonut(this@DataManagerActivity, slices), LinearLayout.LayoutParams(ui.dp(106), ui.dp(106)))
        header.addView(ui.column().apply {
            ui.add(this, ui.label(Formatter.formatFileSize(this@DataManagerActivity, total), 22, bold = true))
            ui.add(this, ui.label(getText(R.string.r3_data_total), 12, R.color.lab_muted), 4)
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(14) })
        ui.add(card, header)
        for (slice in slices) {
            val row = ui.row()
            row.addView(ui.label(getText(names.getValue(slice.group)), 13, colors.getValue(slice.group)),
                LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(ui.label(Formatter.formatFileSize(this@DataManagerActivity, slice.bytes), 13))
            ui.add(card, row, 8)
        }
    }

    private fun confirmCleanup() {
        work(R.string.r3_data_cleanup) {
            val forecast = withContext(Dispatchers.IO) { storage.previewExpiredCache(System.currentTimeMillis()) }
            val bytes = Formatter.formatFileSize(this@DataManagerActivity, forecast.sumOf { it.size })
            val builder = AlertDialog.Builder(this@DataManagerActivity).setTitle(R.string.r3_data_cleanup)
                .setMessage(getString(R.string.r3_data_candidates, forecast.size, bytes))
                .setNegativeButton(android.R.string.cancel, null)
            if (forecast.isNotEmpty()) builder.setPositiveButton(android.R.string.ok) { _, _ ->
                work(R.string.r3_data_cleanup) {
                    val result = withContext(Dispatchers.IO) { storage.cleanExpiredCache(forecast, System.currentTimeMillis()) }
                    AlertDialog.Builder(this@DataManagerActivity).setMessage(getString(R.string.r3_data_result, result.removed,
                        Formatter.formatFileSize(this@DataManagerActivity, result.bytes)))
                        .setPositiveButton(android.R.string.ok, null).show()
                    showSizes()
                }
            }
            builder.show()
        }
    }

    private fun work(phase: Int, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        lifecycleScope.launch {
            try {
                feedback.during(phase, block)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Toast.makeText(this@DataManagerActivity, R.string.r10_feedback_storage_error, Toast.LENGTH_SHORT).show()
            } finally {
                busy = false
            }
        }
    }

    private class StorageDonut(context: Context, private val slices: List<StorageSlice>) : View(context) {
        private val ui = R2Ui(context)
        private val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = ui.dp(11).toFloat() }
        private val oval = RectF()

        override fun onDraw(canvas: Canvas) {
            val inset = brush.strokeWidth
            oval.set(inset, inset, width - inset, height - inset)
            brush.color = ui.color(R.color.lab_border)
            canvas.drawArc(oval, 0f, 360f, false, brush)
            val total = slices.sumOf(StorageSlice::bytes)
            if (total <= 0) return
            var start = -90f
            for ((group, bytes) in slices) {
                val sweep = 360f * bytes / total
                brush.color = ui.color(colors.getValue(group))
                canvas.drawArc(oval, start, sweep, false, brush)
                start += sweep
            }
        }
    }

    private companion object {
        val names = mapOf(
            StorageGroup.STRATEGIES to R.string.r3_data_strategies, StorageGroup.LAB to R.string.lab_tools,
            StorageGroup.MONITOR to R.string.r3_monitor_title, StorageGroup.DIAGNOSTICS to R.string.diagnostics,
            StorageGroup.CACHE to R.string.r3_data_cache, StorageGroup.OTHER to R.string.r3_data_other,
        )
        val colors = mapOf(
            StorageGroup.STRATEGIES to R.color.lab_accent, StorageGroup.LAB to R.color.r2_secondary,
            StorageGroup.MONITOR to R.color.r2_diag_secondary, StorageGroup.DIAGNOSTICS to R.color.r2_diag_warning,
            StorageGroup.CACHE to R.color.r2_danger, StorageGroup.OTHER to R.color.lab_muted,
        )
    }
}
