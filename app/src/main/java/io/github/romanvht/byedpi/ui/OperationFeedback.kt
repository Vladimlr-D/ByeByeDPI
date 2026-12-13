package io.github.romanvht.byedpi.ui

import android.animation.ValueAnimator
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import com.google.android.material.progressindicator.LinearProgressIndicator
import io.github.romanvht.byedpi.R

internal fun Context.operationMotionEnabled(): Boolean {
    if (appearanceSnapshot().motion == AppearanceMotion.REDUCED) return false
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        ValueAnimator.areAnimatorsEnabled()
    } else {
        Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }
}

internal fun Context.operationMotionDuration(baseMs: Long): Long =
    if (!operationMotionEnabled()) 0L
    else if (appearanceSnapshot().motion == AppearanceMotion.SMOOTH) baseMs * 3 / 2
    else baseMs

/** Projects the controller's counters. A missing or inconsistent denominator cannot display a percentage. */
internal fun LinearProgressIndicator.renderOperationProgress(active: Boolean, done: Long, total: Long?) {
    val planned = total?.takeIf { it in 1..Int.MAX_VALUE.toLong() && done in 0..it }
    val motion = context.operationMotionEnabled()
    val indeterminate = active && planned == null && motion
    val visible = active && (planned != null || indeterminate)
    if (isIndeterminate != indeterminate) {
        visibility = View.INVISIBLE
        isIndeterminate = indeterminate
    }
    isVisible = visible
    if (planned != null && visible) {
        max = planned.toInt()
        if (progress != done.toInt()) setProgressCompat(done.toInt(), motion && isAttachedToWindow && isShown)
    }
    if (!visible || !motion) jumpDrawablesToCurrentState()
}

/** Inline feedback for existing suspend IO handlers. The work completes independently of the indicator. */
internal class InlineOperationFeedback(context: Context) : LinearLayout(context) {
    private val ui = R2Ui(context)
    private val active = mutableMapOf<Any, Int>()
    private val label = ui.label("", 13, R.color.lab_muted)
    private val indicator = LinearProgressIndicator(context).apply {
        trackColor = ui.color(R.color.lab_border)
        setIndicatorColor(ui.color(R.color.lab_accent))
    }

    init {
        orientation = VERTICAL
        isVisible = false
        label.accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        ui.add(this, label)
        ui.add(this, indicator, 3)
    }

    suspend fun <T> during(@StringRes status: Int, block: suspend () -> T): T {
        val operation = Any()
        active[operation] = status
        render()
        return try {
            block()
        } finally {
            active.remove(operation)
            render()
        }
    }

    private fun render() {
        val status = active.values.lastOrNull()
        isVisible = status != null
        if (status != null) label.setText(status)
        indicator.renderOperationProgress(status != null, 0, null)
    }
}
