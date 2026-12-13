package io.github.romanvht.byedpi.ui

import kotlin.math.ceil

/** Size the workspace by available Android dp and font scale, never model name
 * or physical pixels. Preserve metric readability on medium tablets.
 */
internal data class LaboratoryWindowLayout(val widthDp: Int, val fontScale: Float, val allowRail: Boolean = true,
    val navigation: AppearanceNavigation = AppearanceNavigation.AUTO, val heightDp: Int = Int.MAX_VALUE) {
    private val scale = fontScale.takeIf { it.isFinite() && it >= 1f } ?: 1f
    val railDp = if (allowRail) WorkspaceNavigationPolicy.railDp(widthDp, scale, navigation, heightDp) else 0
    val contentDp = (widthDp - 24 - if (railDp > 0) railDp + 8 else 0).coerceAtLeast(0)
    val splitSettings = contentDp >= 816 && scale <= 1.15f
    val compactControls = contentDp / scale < 456f
    val detailDp = (contentDp - 8).coerceAtLeast(240)
    val rankingWidths: List<Int> get() = rankingWidths(WorkspacePresentation())

    fun rankingWidths(presentation: WorkspacePresentation): List<Int> {
        val widths = listOf(48, 172, 106, 76, 80, 98, 96, 66, 66, 108, 48)
            .map { ceil(it * scale).toInt() }.toMutableList()
        // Use spare tablet width for long command/status/evidence labels.
        // Leave the readable minimum unchanged if horizontal scrolling is needed.
        val visibleWidth = widths.indices.filter(presentation::columnVisible).sumOf { widths[it] }
        val extra = (contentDp - visibleWidth - 8).coerceIn(0, 240)
        widths[1] += extra / 2
        widths[2] += extra / 4
        widths[9] += extra - extra / 2 - extra / 4
        return widths
    }
}
