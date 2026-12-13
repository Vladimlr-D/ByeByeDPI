package io.github.romanvht.byedpi.ui

import android.content.Context
import android.content.res.Configuration
import io.github.romanvht.byedpi.R

/** Native/XML controls use the same presentation selection as the programmatic
 * R2Ui layer. No process-wide display metrics or system settings are mutated. */
internal object NativeAppearance {
    fun effectiveScale(systemScale: Float, percent: Int): Float =
        (systemScale.takeIf { it.isFinite() && it > 0f } ?: 1f) * percent.coerceIn(85, 130) / 100f

    fun scaledContext(base: Context, profile: AppearanceProfile): Context {
        if (profile.textPercent == 100) return base
        return base.createConfigurationContext(Configuration().apply {
            fontScale = effectiveScale(base.resources.configuration.fontScale, profile.textPercent)
        })
    }

    fun applyTheme(context: Context, profile: AppearanceProfile) {
        if (profile.theme == AppearanceTheme.AMOLED) context.theme.applyStyle(R.style.NpsAmoled, true)
        val accent = when (profile.accent) {
            "blue" -> R.style.NpsAccentBlue
            "violet" -> R.style.NpsAccentViolet
            "amber" -> R.style.NpsAccentAmber
            "rose" -> R.style.NpsAccentRose
            "green" -> R.style.NpsAccentGreen
            else -> 0
        }
        if (accent != 0) context.theme.applyStyle(accent, true)
        if (profile.cornerDp != 13) {
            context.resources.obtainTypedArray(R.array.nps_corner_overlays).let { values ->
                try {
                    val style = values.getResourceId(profile.cornerDp, 0)
                    if (style != 0) context.theme.applyStyle(style, true)
                } finally { values.recycle() }
            }
        }
        when (profile.density) {
            AppearanceDensity.COMPACT -> context.theme.applyStyle(R.style.NpsCompact, true)
            AppearanceDensity.SPACIOUS -> context.theme.applyStyle(R.style.NpsSpacious, true)
            else -> Unit
        }
    }
}
