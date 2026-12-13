package io.github.romanvht.byedpi.ui

import android.content.Context
import android.content.res.Configuration
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Button
import androidx.appcompat.app.AlertDialog
import androidx.annotation.StringRes
import io.github.romanvht.byedpi.R

internal fun AppearancePreset.titleRes(): Int = when (this) {
    AppearancePreset.CLASSIC -> R.string.nps_preset_classic
    AppearancePreset.MINIMAL -> R.string.nps_preset_minimal
    AppearancePreset.EXPERT -> R.string.nps_preset_expert
    AppearancePreset.AMOLED -> R.string.nps_preset_amoled
}

/** Edit a local immutable draft. No preference write or activity recreation
 * takes place until Apply. Preview is deliberately synthetic, not telemetry. */
internal class AppearanceEditor(
    private val context: Context,
    initial: AppearanceProfile,
    private val onApply: (AppearanceProfile) -> Unit,
) {
    private var draft = initial
    private val ui = R2Ui(context)
    private val body = ui.column().apply {
        val pad = ui.dp(16)
        setPadding(pad, pad, pad, pad)
    }
    private val preview = ui.column()
    private val controls = ui.column()
    private val summaries = mutableListOf<() -> Unit>()

    fun show() {
        ui.add(body, ui.label(context.getText(R.string.nps_preview_title), 16, bold = true))
        ui.add(body, preview, 8)
        ui.add(body, controls, 12)
        choice(R.string.nps_appearance_title, AppearancePreset.entries,
            { context.getString(it.titleRes()) }, { draft.preset }) {
            draft = draft.choosePreset(it)
        }
        choice(R.string.theme_settings, AppearanceTheme.entries,
            { context.getString(when (it) {
                AppearanceTheme.SYSTEM -> R.string.r5_theme_system
                AppearanceTheme.LIGHT -> R.string.r5_theme_light
                AppearanceTheme.DARK -> R.string.r5_theme_dark
                AppearanceTheme.AMOLED -> R.string.nps_preset_amoled
            }) }, { draft.theme }) { draft = draft.copy(theme = it) }
        choice(R.string.nps_accent, listOf("classic", "blue", "violet", "amber", "rose", "green"),
            { context.getString(when (it) {
                "blue" -> R.string.nps_blue
                "violet" -> R.string.nps_violet
                "amber" -> R.string.nps_amber
                "rose" -> R.string.nps_rose
                "green" -> R.string.nps_green
                else -> R.string.nps_preset_classic
            }) }, { draft.accent }) { draft = draft.copy(accent = it) }
        choice(R.string.nps_density, AppearanceDensity.entries,
            { context.getString(when (it) {
                AppearanceDensity.COMPACT -> R.string.nps_compact
                AppearanceDensity.STANDARD -> R.string.nps_standard
                AppearanceDensity.SPACIOUS -> R.string.nps_spacious
            }) }, { draft.density }) { draft = draft.copy(density = it) }
        choice(R.string.nps_text_scale, (85..130 step 5).toList(), { "$it%" },
            { draft.textPercent }) { draft = draft.copy(textPercent = it) }
        choice(R.string.nps_corners, (0..24).toList(), { context.getString(R.string.nps_dp, it) },
            { draft.cornerDp }) { draft = draft.copy(cornerDp = it) }
        choice(R.string.nps_opacity, (90..100).toList(), { "$it%" },
            { draft.panelOpacityPercent }) { draft = draft.copy(panelOpacityPercent = it) }
        choice(R.string.nps_motion, AppearanceMotion.entries,
            { context.getString(when (it) {
                AppearanceMotion.REDUCED -> R.string.nps_reduced
                AppearanceMotion.STANDARD -> R.string.nps_standard
                AppearanceMotion.SMOOTH -> R.string.nps_smooth
            }) }, { draft.motion }) { draft = draft.copy(motion = it) }
        choice(R.string.nps_optional_details, listOf(false, true),
            { context.getString(if (it) R.string.nps_show else R.string.nps_hide) },
            { draft.showOptionalDetails }) { draft = draft.copy(showOptionalDetails = it) }
        refresh()
        val scroll = ScrollView(context).apply {
            isFillViewport = true
            addView(body)
        }
        val dialog = AlertDialog.Builder(context)
            .setTitle(R.string.nps_appearance_title)
            .setView(scroll)
            .setNeutralButton(R.string.nps_reset_draft, null)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.nps_apply) { _, _ ->
                if (draft.isValid()) onApply(draft)
            }.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                draft = AppearanceProfile.builtIn(AppearancePreset.CLASSIC)
                refresh()
            }
        }
        dialog.show()
    }

    private fun <T> choice(@StringRes title: Int, options: List<T>, label: (T) -> String,
                           selected: () -> T, change: (T) -> Unit) {
        ui.add(controls, ui.label(context.getText(title), 13, R.color.lab_muted), 8)
        val button = Button(context).apply {
            isAllCaps = false
            minimumHeight = ui.dp(AdaptiveWorkspace.TOUCH_TARGET_DP)
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setOnClickListener {
                AlertDialog.Builder(context).setTitle(title)
                    .setSingleChoiceItems(options.map(label).toTypedArray(), options.indexOf(selected())) { d, i ->
                        change(options[i])
                        d.dismiss()
                        refresh()
                    }.setNegativeButton(android.R.string.cancel, null).show()
            }
        }
        summaries += { button.text = label(selected()); button.contentDescription =
            context.getString(title) + ": " + label(selected()) }
        ui.add(controls, button, 2)
    }

    private fun refresh() {
        summaries.forEach { it() }
        val config = Configuration(context.resources.configuration)
        val night = when (draft.theme) {
            AppearanceTheme.SYSTEM -> config.uiMode and Configuration.UI_MODE_NIGHT_MASK
            AppearanceTheme.LIGHT -> Configuration.UI_MODE_NIGHT_NO
            AppearanceTheme.DARK, AppearanceTheme.AMOLED -> Configuration.UI_MODE_NIGHT_YES
        }
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        val previewContext = context.createConfigurationContext(config)
        val tokens = R2Ui(previewContext, appearance = draft)
        preview.removeAllViews()
        preview.setBackgroundColor(tokens.color(R.color.lab_background))
        val pad = tokens.dp(8)
        preview.setPadding(pad, pad, pad, pad)
        val card = tokens.panel(emphasized = true)
        tokens.add(card, tokens.label(context.getText(R.string.nps_preview_sample), 15, bold = true))
        tokens.add(card, tokens.label(context.getText(R.string.nps_preview_accent), 14, R.color.lab_accent), 6)
        tokens.add(card, tokens.label(context.getText(R.string.nps_preview_text), 13, R.color.lab_muted), 4)
        if (draft.showOptionalDetails)
            tokens.add(card, tokens.label(context.getText(R.string.nps_preview_details), 12), 4)
        tokens.add(preview, card)
    }
}
