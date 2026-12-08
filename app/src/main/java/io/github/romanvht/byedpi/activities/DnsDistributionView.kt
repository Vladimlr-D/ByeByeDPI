package io.github.romanvht.byedpi.activities

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import androidx.core.content.ContextCompat
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.lab.DnsSummary
import kotlin.math.log10

internal class DnsDistributionView(
    context: Context,
    private val summary: DnsSummary?,
    private val scaleEndMs: Long,
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density
    private val textColor = ContextCompat.getColor(context, R.color.lab_muted)
    private val guideColor = ContextCompat.getColor(context, R.color.lab_border)
    private val dotColor = ContextCompat.getColor(context, R.color.lab_accent)
    private val percentileColor = ContextCompat.getColor(context, R.color.lab_success)
    private val ticks = longArrayOf(1, 3, 10, 30, 100, 300, 1_000, 3_000, 10_000, 15_000)
    private val axisEnd = ticks.firstOrNull { it >= maxOf(1_000, scaleEndMs) } ?: maxOf(ticks.last(), scaleEndMs)
    private val shownTicks = ticks.takeWhile { it <= axisEnd }
    private val scaleEnd = log10(axisEnd.toDouble())
    private val marker = Path()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val side = 8 * density
        val width = (width - 2 * side).coerceAtLeast(1f)
        val middle = height * 0.50f
        fun x(ms: Long): Float = side + (log10(ms.coerceAtLeast(1).toDouble()) / scaleEnd).toFloat() * width
        paint.strokeWidth = density
        paint.textSize = 9 * density
        paint.textAlign = Paint.Align.CENTER
        for (tick in shownTicks) {
            val x = x(tick)
            if (summary == null) {
                paint.color = textColor
                val label = if (tick >= 1_000) "${tick / 1_000}k" else tick.toString()
                canvas.drawText(label, x, middle + 4 * density, paint)
            } else {
                paint.color = guideColor
                canvas.drawLine(x, 0f, x, height.toFloat(), paint)
            }
        }
        if (summary == null) return
        paint.color = dotColor
        paint.alpha = 155
        for ((index, sample) in summary.addresses.withIndex()) {
            val offset = (index % 7 - 3) * 2.5f * density
            canvas.drawCircle(x(sample.elapsedMs), middle + offset, 2 * density, paint)
        }
        paint.color = percentileColor
        paint.alpha = 255
        paint.strokeWidth = 2 * density
        summary.latency?.let { latency ->
            canvas.drawLine(x(latency.p50Ms), middle - 13 * density, x(latency.p50Ms), middle + 13 * density, paint)
            val p95 = x(latency.p95Ms)
            marker.rewind()
            marker.moveTo(p95, middle + 8 * density)
            marker.lineTo(p95 - 4 * density, middle + 15 * density)
            marker.lineTo(p95 + 4 * density, middle + 15 * density)
            marker.close()
            canvas.drawPath(marker, paint)
        }
    }
}
