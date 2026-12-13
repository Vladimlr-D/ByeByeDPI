package io.github.romanvht.byedpi.ui

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.LinearLayout

/** Shared workspace geometry in dp. Decisions use the measured pane or window. */
internal object AdaptiveWorkspace {
    const val TOUCH_TARGET_DP = 48
    const val PANEL_INSET_DP = 8

    fun split(context: Context, width: Int, startPercent: Int, startMinimum: Int, endMinimum: Int): Boolean {
        val density = context.resources.displayMetrics.density
        val scale = context.appearanceSnapshot().layoutFontScale(context.resources.configuration.fontScale).coerceAtLeast(1f)
        val widthDp = width / density
        return widthDp * startPercent / 100 >= startMinimum * scale &&
            widthDp * (100 - startPercent) / 100 >= endMinimum * scale
    }
}

/** Keeps related panes in one hierarchy as the window changes width or text scale. */
internal class AdaptivePaneGroup(
    context: Context,
    private val first: View,
    private val second: View,
    private val startPercent: Int,
    private val horizontalGapDp: Int,
) : LinearLayout(context) {
    private var wide: Boolean? = null

    init {
        gravity = Gravity.TOP
        addView(first)
        addView(second)
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val density = resources.displayMetrics.density
        val gap = (horizontalGapDp * density + 0.5f).toInt()
        val horizontal = AdaptiveWorkspace.split(context, MeasureSpec.getSize(widthSpec) - gap,
            startPercent, (680 * startPercent) / 100, (680 * (100 - startPercent)) / 100)
        if (wide != horizontal) {
            wide = horizontal
            orientation = if (horizontal) HORIZONTAL else VERTICAL
            first.layoutParams = LayoutParams(if (horizontal) 0 else LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT, if (horizontal) startPercent.toFloat() else 0f)
            second.layoutParams = LayoutParams(if (horizontal) 0 else LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT, if (horizontal) (100 - startPercent).toFloat() else 0f).apply {
                if (horizontal) marginStart = gap else topMargin = (8 * density + 0.5f).toInt()
            }
        }
        super.onMeasure(widthSpec, heightSpec)
    }
}

/** Lays out the same controls on reflow, preserving their state, focus and accessibility nodes. */
internal class AdaptiveControlGrid(context: Context, private val minCellDp: Int, private val maxColumns: Int) : GridLayout(context) {
    private var appliedColumns = 0

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val scaledCell = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP,
            minCellDp * context.appearanceSnapshot().layoutFontScale(resources.configuration.fontScale).coerceAtLeast(1f), resources.displayMetrics)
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
