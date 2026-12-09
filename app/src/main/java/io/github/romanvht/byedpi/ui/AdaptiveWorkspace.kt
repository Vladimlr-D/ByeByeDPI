package io.github.romanvht.byedpi.ui

import android.content.Context
import android.util.TypedValue
import android.widget.GridLayout

/** Shared workspace geometry in dp. Decisions use the measured pane or window. */
internal object AdaptiveWorkspace {
    const val TOUCH_TARGET_DP = 48
    const val PANEL_INSET_DP = 8

    fun split(context: Context, width: Int, startPercent: Int, startMinimum: Int, endMinimum: Int): Boolean {
        val density = context.resources.displayMetrics.density
        val scale = context.resources.configuration.fontScale.coerceAtLeast(1f)
        val widthDp = width / density
        return widthDp * startPercent / 100 >= startMinimum * scale &&
            widthDp * (100 - startPercent) / 100 >= endMinimum * scale
    }
}

/** Lays out the same controls on reflow, preserving their state, focus and accessibility nodes. */
internal class AdaptiveControlGrid(context: Context, private val minCellDp: Int, private val maxColumns: Int) : GridLayout(context) {
    private var appliedColumns = 0

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val scaledCell = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP,
            minCellDp * resources.configuration.fontScale.coerceAtLeast(1f), resources.displayMetrics)
        val columns = (MeasureSpec.getSize(widthSpec) / scaledCell).toInt().coerceIn(1, maxColumns)
        if (appliedColumns != columns) {
            appliedColumns = columns
            // Clear previous column spans before reducing the column count.
            for (index in 0 until childCount) getChildAt(index).layoutParams = LayoutParams()
            columnCount = columns
            for (index in 0 until childCount) getChildAt(index).layoutParams = LayoutParams(
                spec(index / columns, TOP), spec(index % columns, FILL, 1f),
            ).apply {
                width = 0
                height = LayoutParams.WRAP_CONTENT
            }
        }
        super.onMeasure(widthSpec, heightSpec)
    }
}
