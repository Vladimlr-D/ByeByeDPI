package io.github.romanvht.byedpi.activities

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import androidx.core.content.ContextCompat
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.lab.DnsSummary
import kotlin.math.log10

internal class DnsDistributionView(context: Context, private val summary: DnsSummary) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density
    private val textColor = ContextCompat.getColor(context, R.color.lab_muted)
    private val guideColor = ContextCompat.getColor(context, R.color.lab_border)
    private val dotColor = ContextCompat.getColor(context, R.color.lab_accent)
    private val percentileColor = ContextCompat.getColor(context, R.color.lab_success)
    private val ticks = longArrayOf(1, 10, 100, 1_000, 10_000)

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val side = 15 * density
        val width = (width - 2 * side).coerceAtLeast(1f)
        val middle = height * 0.38f
        val max = log10(15_000.0)
        fun x(ms: Long): Float = side + (log10(ms.coerceIn(1, 15_000).toDouble()) / max).toFloat() * width
        paint.strokeWidth = density
        paint.textSize = 10 * density
        paint.textAlign = Paint.Align.CENTER
        for (tick in ticks) {
            val x = x(tick)
            paint.color = guideColor
            canvas.drawLine(x, 2 * density, x, height - 19 * density, paint)
            paint.color = textColor
            val label = when (tick) { 1_000L -> "1k"; 10_000L -> "10k"; else -> tick.toString() }
            canvas.drawText(label, x, height - 4 * density, paint)
        }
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
            canvas.drawCircle(x(latency.p95Ms), middle + 13 * density, 3 * density, paint)
        }
    }
}
