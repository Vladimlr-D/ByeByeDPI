package io.github.romanvht.byedpi.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import io.github.romanvht.byedpi.R

/** Native geometry of the approved #tools screen. Actions belong to its host. */
internal class ToolsViews(private val context: Context, private val ui: R2Ui) {
    fun card(@StringRes title: Int, @StringRes subtitle: Int) = ui.column().apply {
        background = surface(13)
        setPadding(ui.dp(13), ui.dp(11), ui.dp(13), ui.dp(11))
        ui.add(this, text(title, 15, bold = true))
        ui.add(this, text(subtitle, 12, R.color.lab_muted), 5)
    }

    fun item(@DrawableRes icon: Int, @StringRes title: Int, @StringRes subtitle: Int, open: () -> Unit): View =
        ui.row().apply {
            background = surface(11)
            setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8))
            minimumHeight = ui.dp(56)

            addView(ui.icon(icon).apply {
                background = surface(10, R.color.r2_highlight_surface, null)
                setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
            }, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)))

            addView(ui.column().apply {
                ui.add(this, text(title, 14, bold = true))
                ui.add(this, text(subtitle, 12, R.color.lab_muted), 2)
            }, LinearLayout.LayoutParams(0, -2, 1f).apply {
                marginStart = ui.dp(10)
                marginEnd = ui.dp(10)
            })
            addView(ui.label("›", 16, R.color.lab_muted).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
            ui.clickable(this, open)
        }

    fun report(@StringRes title: Int, @StringRes subtitle: Int, export: () -> Unit): View = ui.row().apply {
        background = surface(9)
        minimumHeight = ui.dp(49)
        setPadding(ui.dp(7), ui.dp(6), ui.dp(7), ui.dp(6))
        addView(ui.icon(R.drawable.r4_file), LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply {
            marginEnd = ui.dp(6)
        })
        addView(ui.column().apply {
            ui.add(this, text(title, 13, bold = true))
            ui.add(this, text(subtitle, 12, R.color.lab_muted))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        ui.clickable(this, export)
    }

    fun button(
        @StringRes title: Int,
        @DrawableRes icon: Int? = null,
        primary: Boolean = false,
        danger: Boolean = false,
        action: () -> Unit,
    ): View = ui.row().apply {
        gravity = Gravity.CENTER
        minimumHeight = ui.dp(42)
        val ink = when {
            danger -> R.color.r2_danger
            primary -> R.color.lab_accent
            else -> R.color.lab_text
        }
        background = surface(
            9,
            if (primary) R.color.r2_highlight_surface else R.color.lab_surface,
            if (danger) R.color.r2_danger else if (primary) R.color.lab_accent else R.color.lab_border,
        )
        setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6))
        if (icon != null) {
            addView(ui.icon(icon, ink), LinearLayout.LayoutParams(ui.dp(16), ui.dp(16)).apply {
                marginEnd = ui.dp(5)
            })
        }
        addView(text(title, 14, ink, bold = true).apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(-2, -2))
        ui.clickable(this, action)
    }

    private fun text(
        @StringRes label: Int,
        size: Int,
        @ColorRes tint: Int = R.color.lab_text,
        bold: Boolean = false,
    ) = ui.label(context.getText(label), size, tint).apply {
        includeFontPadding = false
        if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }

    private fun surface(radius: Int, @ColorRes fill: Int = R.color.lab_surface, @ColorRes stroke: Int? = R.color.lab_border) =
        GradientDrawable().apply {
            setColor(ui.color(fill))
            cornerRadius = ui.dp(radius).toFloat()
            if (stroke != null) setStroke(ui.dp(1), ui.color(stroke))
        }
}
