package io.github.romanvht.byedpi.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import io.github.romanvht.byedpi.R
import kotlin.math.PI
import kotlin.math.sin

internal class R2Ui(private val context: Context, private val researchWorkspace: Boolean = false,
    private val appearance: AppearanceProfile = context.appearanceSnapshot()) {

    /** Only callers that explicitly classify a detail as optional may suppress it.
     * Required warnings, statuses, metrics and actions never use this helper.
     * The persisted user toggle, not the preset name, is authoritative.
     */
    val showOptionalDetails: Boolean get() = appearance.showOptionalDetails

    fun optionalText(value: CharSequence?): CharSequence? = value.takeIf { showOptionalDetails }

    fun dp(value: Int): Int = (context.resources.displayMetrics.density * value + .5f).toInt()

    private fun baseColor(@ColorRes id: Int): Int {
        if (appearance.theme == AppearanceTheme.AMOLED) {
            when (id) {
                R.color.lab_background, R.color.r10_workspace_background, R.color.r2_gradient_top,
                R.color.r2_gradient_mid -> return Color.BLACK
                R.color.lab_surface, R.color.r2_card_top, R.color.r10_workspace_surface,
                R.color.r10_workspace_card -> return Color.rgb(17, 17, 17)
                R.color.r10_workspace_row_alt -> return Color.rgb(24, 24, 24)
                R.color.lab_border, R.color.r10_workspace_border -> return Color.rgb(60, 60, 60)
                R.color.r2_highlight_surface, R.color.r10_workspace_selected -> return Color.rgb(17, 41, 34)
                R.color.lab_accent, R.color.r2_highlight_border, R.color.r10_workspace_accent -> return Color.rgb(101, 211, 172)
                R.color.lab_text -> return Color.rgb(243, 243, 243)
                R.color.lab_muted -> return Color.rgb(184, 184, 184)
            }
        }
        return ContextCompat.getColor(context, if (!researchWorkspace) id else when (id) {
        R.color.lab_background -> R.color.r10_workspace_background
        R.color.lab_surface -> R.color.r10_workspace_surface
        R.color.lab_border -> R.color.r10_workspace_border
        R.color.r2_card_top -> R.color.r10_workspace_card
        R.color.r2_highlight_surface -> R.color.r10_workspace_selected
        R.color.r2_highlight_border -> R.color.r10_workspace_accent
        R.color.lab_accent, R.color.lab_success -> R.color.r10_workspace_accent
        else -> id
        })
    }

    private val accentColor by lazy {
        AppearanceColors.accent(appearance.accent, !context.resources.getBoolean(R.bool.netevolve_light),
            baseColor(R.color.lab_accent), listOf(baseColor(R.color.lab_background),
                baseColor(R.color.lab_surface), baseColor(R.color.r2_card_top),
                baseColor(R.color.r2_highlight_surface)))
    }

    fun color(@ColorRes id: Int): Int = when (id) {
        R.color.lab_accent, R.color.r2_highlight_border, R.color.r10_workspace_accent ->
            if (appearance.accent == "classic") baseColor(id) else accentColor
        R.color.r2_highlight_surface, R.color.r10_workspace_selected ->
            if (appearance.accent == "classic") baseColor(id)
            else AppearanceColors.blend(accentColor, baseColor(R.color.lab_surface), 9)
        else -> baseColor(id)
    }

    fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    fun row() = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun label(
        value: CharSequence,
        size: Int = 14,
        @ColorRes tint: Int = R.color.lab_text,
        bold: Boolean = false,
    ) = TextView(context).apply {
        text = value
        // The activity/preview configuration already includes the chosen font scale.
        textSize = size.toFloat()
        setTextColor(color(tint))
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    fun icon(@DrawableRes drawable: Int, @ColorRes tint: Int = R.color.lab_accent) =
        ImageView(context).apply {
            setImageResource(drawable)
            imageTintList = ColorStateList.valueOf(color(tint))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        }

    fun panel(
        padding: Int = 12,
        emphasized: Boolean = false,
        danger: Boolean = false,
    ): LinearLayout = column().apply {
        background = surface(emphasized, danger)
        val inset = dp(appearance.spacing(padding))
        setPadding(inset, inset, inset, inset)
    }

    fun surface(emphasized: Boolean = false, danger: Boolean = false): GradientDrawable {
        val top = when {
            danger -> R.color.r2_danger_surface
            emphasized -> R.color.r2_highlight_surface
            else -> R.color.r2_card_top
        }
        val stroke = when {
            danger -> R.color.r2_danger
            emphasized -> R.color.r2_highlight_border
            else -> R.color.lab_border
        }
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(panelColor(top, danger), panelColor(R.color.lab_surface, danger))
        ).apply {
            cornerRadius = dp(appearance.cornerDp).toFloat()
            setStroke(dp(1), color(stroke))
        }
    }

    internal fun panelColor(id: Int, danger: Boolean = false): Int =
        if (danger || appearance.panelOpacityPercent == 100) color(id)
        else AppearanceColors.blend(color(id), color(R.color.lab_background), appearance.panelOpacityPercent)

    fun styleR3Button(button: com.google.android.material.button.MaterialButton, primary: Boolean) {
        button.minHeight = maxOf(button.minHeight, dp(AdaptiveWorkspace.TOUCH_TARGET_DP))
        button.minimumHeight = maxOf(button.minimumHeight, dp(AdaptiveWorkspace.TOUCH_TARGET_DP))
        val dark = !context.resources.getBoolean(R.bool.netevolve_light)
        val radius = if (appearance.cornerDp == 13) 9 else appearance.cornerDp
        button.cornerRadius = dp(radius)
        button.strokeWidth = dp(1)
        val fill = color(if (primary) R.color.r2_highlight_surface else R.color.lab_surface)
        val stroke = color(if (primary) R.color.r2_highlight_border else R.color.lab_border)
        val ink = color(if (primary) R.color.lab_accent else R.color.lab_text)
        val states = arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf())
        if (!dark && primary && appearance.accent == "classic") {
            button.backgroundTintList = null
            val gradient = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(0, 143, 157), Color.rgb(103, 88, 197))).apply { cornerRadius = dp(radius).toFloat() }
            val blocked = GradientDrawable().apply {
                cornerRadius = dp(radius).toFloat()
                setColor(color(R.color.lab_surface))
            }
            button.background = android.graphics.drawable.StateListDrawable().apply {
                addState(states[0], blocked)
                addState(states[1], RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), gradient, null))
            }
            button.setTextColor(ColorStateList(states, intArrayOf(color(R.color.lab_muted), Color.WHITE)))
        } else {
            button.strokeColor = ColorStateList.valueOf(stroke)
            button.backgroundTintList = ColorStateList(states, intArrayOf(color(R.color.lab_surface), fill))
            button.setTextColor(ColorStateList(states, intArrayOf(color(R.color.lab_muted), ink)))
        }
    }

    fun clickable(view: View, action: () -> Unit) {
        view.minimumWidth = maxOf(view.minimumWidth, dp(AdaptiveWorkspace.TOUCH_TARGET_DP))
        view.minimumHeight = maxOf(view.minimumHeight, dp(AdaptiveWorkspace.TOUCH_TARGET_DP))
        view.isFocusable = true
        view.isClickable = true
        view.foreground = RippleDrawable(
            ColorStateList.valueOf(ColorUtils.setAlphaComponent(color(R.color.lab_accent), 48)),
            null,
            GradientDrawable().apply {
                cornerRadius = dp(appearance.cornerDp).toFloat()
                setColor(Color.WHITE)
            },
        )
        view.setOnClickListener { action() }
    }

    fun add(column: LinearLayout, view: View, gap: Int = 0) {
        column.addView(view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(appearance.spacing(gap)) })
    }

    fun equal(row: LinearLayout, view: View, gap: Int = 0) {
        row.addView(view, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(appearance.spacing(gap)) })
    }

    fun actionRow(
        @DrawableRes glyph: Int,
        title: CharSequence,
        subtitle: CharSequence? = null,
        trailing: CharSequence = "›",
        danger: Boolean = false,
        action: () -> Unit,
    ): View = row().apply {
        val tint = if (danger) R.color.r2_danger else R.color.lab_accent
        background = surface(danger = danger)
        setPadding(dp(9), dp(6), dp(10), dp(6))
        minimumHeight = dp(52)
        val badge = icon(glyph, tint).apply {
            background = surface(emphasized = !danger, danger = danger)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        addView(badge, LinearLayout.LayoutParams(dp(35), dp(35)))
        val words = column().apply {
            add(this, label(title, 14, bold = true))
            subtitle?.let { add(this, label(it, 12, R.color.lab_muted), 2) }
        }
        addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply {
            marginStart = dp(10)
            marginEnd = dp(8)
        })
        if (trailing.isNotEmpty()) addView(label(trailing, 17, tint, true))
        clickable(this, action)
    }

    fun tile(
        @DrawableRes glyph: Int,
        title: CharSequence,
        highlighted: Boolean = false,
        action: () -> Unit,
    ): View = panel(padding = 7, emphasized = highlighted).apply {
        minimumHeight = dp(72)
        gravity = Gravity.CENTER
        val symbol = icon(glyph)
        addView(symbol, LinearLayout.LayoutParams(dp(24), dp(24)))
        add(this, label(title, 12, bold = highlighted).apply { gravity = Gravity.CENTER }, 4)
        clickable(this, action)
    }
}

/** Draws an arc for a measured ratio. A missing measurement shows the unfilled track. */
internal class R2MetricRing(context: Context) : View(context) {
    private val ui = R2Ui(context)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val circle = RectF()
    private var fraction: Float? = null
    private var drawnFraction: Float? = null
    private var transition: ValueAnimator? = null
    private var displayValue: String = ""
    var accent: Int = ui.color(R.color.lab_accent)

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES }

    fun setMeasurement(value: String, ratio: Float? = null) {
        displayValue = value
        contentDescription = value
        val target = ratio?.takeIf(Float::isFinite)?.coerceIn(0f, 1f)
        val old = drawnFraction
        if (target != fraction) {
            transition?.cancel()
            transition = null
            fraction = target
            drawnFraction = target
            if (old != null && target != null && isAttachedToWindow && isShown && context.operationMotionEnabled()) {
                transition = ValueAnimator.ofFloat(old, target).apply {
                    duration = context.operationMotionDuration(180L)
                    addUpdateListener {
                        drawnFraction = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            }
        }
        invalidate()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) finishTransition()
    }

    override fun onDetachedFromWindow() {
        finishTransition()
        super.onDetachedFromWindow()
    }

    private fun finishTransition() {
        transition?.cancel()
        transition = null
        drawnFraction = fraction
    }

    override fun onDraw(canvas: Canvas) {
        val radius = minOf(width, height) * .40f
        val x = width / 2f
        val y = height / 2f
        circle.set(x - radius, y - radius, x + radius, y + radius)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = ui.dp(5).toFloat()
        paint.color = ui.color(R.color.lab_border)
        canvas.drawArc(circle, 135f, 270f, false, paint)
        drawnFraction?.let {
            paint.shader = LinearGradient(
                circle.left, circle.bottom, circle.right, circle.top,
                ui.color(R.color.r2_secondary), accent, Shader.TileMode.CLAMP
            )
            if (it > 0) canvas.drawArc(circle, 135f, 270f * it, false, paint)
            paint.shader = null
        }
        paint.style = Paint.Style.FILL
        paint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        paint.textSize = (context.resources.displayMetrics.scaledDensity * 16).coerceAtMost(width * .29f)
        paint.textAlign = Paint.Align.CENTER
        paint.color = ui.color(if (fraction == null) R.color.lab_muted else R.color.lab_text)
        canvas.drawText(displayValue, x, y - (paint.ascent() + paint.descent()) / 2, paint)
    }
}

/** The wave pattern illustrates the power control and does not encode a measurement. */
internal class R2PowerBackdrop(context: Context) : View(context) {
    private val ui = R2Ui(context)
    private val curve = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var active: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val x = width / 2f
        val y = height / 2f
        val radius = minOf(x, y) * .81f
        val accent = ui.color(R.color.r2_power_edge)
        val secondary = ui.color(R.color.r2_secondary)
        val fill = ui.color(R.color.r2_power_core)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = ui.dp(1).toFloat()
        paint.shader = LinearGradient(
            0f, y, width.toFloat(), y,
            intArrayOf(0, ColorUtils.setAlphaComponent(secondary, 130), ColorUtils.setAlphaComponent(accent, 92), 0),
            null, Shader.TileMode.CLAMP
        )
        for (line in 0..3) {
            curve.reset()
            for (step in 0..64) {
                val t = step / 64f
                val pointY = y + (sin((t * 6 * PI) + line * .78) * radius * (0.20 + line * .024)).toFloat()
                if (step == 0) curve.moveTo(0f, pointY) else curve.lineTo(t * width, pointY)
            }
            canvas.drawPath(curve, paint)
        }
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            x, y, radius * 1.24f,
            intArrayOf(ColorUtils.setAlphaComponent(accent, if (active) 90 else 64), 0),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawCircle(x, y, radius * 1.24f, paint)
        paint.shader = RadialGradient(
            x, y - radius * .15f, radius * 1.12f,
            intArrayOf(fill, ui.color(R.color.r2_power_mid), accent),
            floatArrayOf(0f, .74f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(x, y, radius, paint)
        paint.shader = null
        paint.color = accent
        paint.strokeWidth = ui.dp(if (active) 3 else 2).toFloat()
        paint.style = Paint.Style.STROKE
        canvas.drawCircle(x, y, radius, paint)
        paint.color = ColorUtils.setAlphaComponent(secondary, 120)
        paint.strokeWidth = ui.dp(1).toFloat()
        canvas.drawCircle(x, y, radius + ui.dp(5), paint)
    }
}

internal class R2TrendView(
    context: Context,
    private val values: List<Float>,
    private val target: Float? = null,
) : View(context) {
    private val ui = R2Ui(context)
    private val series = Path()
    private val area = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onDraw(canvas: Canvas) {
        if (values.size < 2) return
        val padding = ui.dp(5).toFloat()
        val lastX = width - padding
        val bottom = height - padding
        target?.let {
            val y = bottom - (bottom - padding) * it.coerceIn(0f, 1f)
            paint.color = ui.color(R.color.lab_muted)
            paint.strokeWidth = ui.dp(1).toFloat()
            paint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(ui.dp(5).toFloat(), ui.dp(4).toFloat()), 0f)
            canvas.drawLine(padding, y, lastX, y, paint)
            paint.pathEffect = null
        }
        series.reset()
        for ((index, value) in values.withIndex()) {
            val x = padding + (lastX - padding) * index / values.lastIndex
            val y = bottom - (bottom - padding) * value.coerceIn(0f, 1f)
            if (index == 0) series.moveTo(x, y) else series.lineTo(x, y)
        }
        area.set(series)
        area.lineTo(lastX, bottom)
        area.lineTo(padding, bottom)
        area.close()
        val accent = ui.color(R.color.lab_accent)
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            0f, padding, 0f, bottom, ColorUtils.setAlphaComponent(accent, 92),
            ColorUtils.setAlphaComponent(accent, 12), Shader.TileMode.CLAMP
        )
        canvas.drawPath(area, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.color = accent
        paint.strokeWidth = ui.dp(2).toFloat()
        canvas.drawPath(series, paint)
    }
}
