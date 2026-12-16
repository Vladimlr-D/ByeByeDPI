package io.github.romanvht.byedpi.ui

/** Window size classes, not device identifiers. A desktop window may be compact. */
internal enum class WorkspaceSize { COMPACT, MEDIUM, EXPANDED;
    companion object {
        fun fromWidth(widthDp: Int): WorkspaceSize = when {
            widthDp < 600 -> COMPACT
            widthDp < 1200 -> MEDIUM
            else -> EXPANDED
        }
    }
}

internal enum class WorkspaceSlot(val size: WorkspaceSize, val expert: Boolean) {
    COMPACT_SIMPLE(WorkspaceSize.COMPACT, false), COMPACT_EXPERT(WorkspaceSize.COMPACT, true),
    MEDIUM_SIMPLE(WorkspaceSize.MEDIUM, false), MEDIUM_EXPERT(WorkspaceSize.MEDIUM, true),
    EXPANDED_SIMPLE(WorkspaceSize.EXPANDED, false), EXPANDED_EXPERT(WorkspaceSize.EXPANDED, true);

    companion object {
        fun resolve(widthDp: Int, expert: Boolean): WorkspaceSlot =
            entries.first { it.size == WorkspaceSize.fromWidth(widthDp) && it.expert == expert }
    }
}

/** Only optional latency columns and dashboard presentation are configurable.
 * Identity, status, stability, evidence, coverage and actions cannot be hidden. */
internal data class WorkspacePresentation(
    val showP50: Boolean = true,
    val showP95: Boolean = true,
    val leaderboardFirst: Boolean = false,
    val showLeaderboard: Boolean = true,
    val showHomeMetrics: Boolean = true,
    val libraryFirst: Boolean = false,
) {
    fun columnVisible(index: Int): Boolean = when (index) {
        7 -> showP50
        8 -> showP95
        else -> true
    }

    fun encode(): String = listOf(showP50, showP95, leaderboardFirst, showLeaderboard, showHomeMetrics, libraryFirst)
        .joinToString("") { if (it) "1" else "0" }

    companion object {
        fun defaults(): Map<WorkspaceSlot, WorkspacePresentation> =
            WorkspaceSlot.entries.associateWith { WorkspacePresentation() }

        fun decode(raw: String?, legacy: Boolean = false): WorkspacePresentation? {
            if (raw == null || raw.length != (if (legacy) 4 else 6) ||
                raw.any { it != '0' && it != '1' }) return null
            return WorkspacePresentation(raw[0] == '1', raw[1] == '1', raw[2] == '1', raw[3] == '1',
                showHomeMetrics = legacy || raw[4] == '1', libraryFirst = !legacy && raw[5] == '1')
        }
    }
}

/** Rail placement retains a readable content area, even with large system fonts.
 * User SIDE is a preference, not permission to clip the content. */
internal object WorkspaceNavigationPolicy {
    fun railDp(widthDp: Int, fontScale: Float, selection: AppearanceNavigation, heightDp: Int = Int.MAX_VALUE): Int {
        val scale = fontScale.takeIf { it.isFinite() && it >= 1f } ?: 1f
        val minimum = when (selection) {
            AppearanceNavigation.BOTTOM -> return 0
            AppearanceNavigation.AUTO -> 1200
            AppearanceNavigation.SIDE -> 840
        }
        if (widthDp < minimum || (widthDp - 186) / scale < 600f || heightDp / scale < 440f) return 0
        if (selection == AppearanceNavigation.AUTO && scale > 1.15f) return 0
        return 154
    }
}
