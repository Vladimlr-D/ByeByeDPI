package io.github.romanvht.byedpi.ui

import org.junit.Assert.*
import org.junit.Test

class WorkspacePresentationTest {
    @Test fun sixWorkspaceSlotsStayIndependentAndRoundTrip() {
        val base = AppearanceProfile.builtIn(AppearancePreset.CLASSIC)
        val changed = WorkspacePresentation(showP50 = false, showP95 = false, leaderboardFirst = true)
        val profile = base.copy(workspaces = base.workspaces + (WorkspaceSlot.MEDIUM_EXPERT to changed))
        assertEquals(profile, AppearanceProfileCodec.decode(AppearanceProfileCodec.encode(profile)))
        assertEquals(WorkspacePresentation(), profile.workspace(800))
        assertEquals(changed, profile.copy(preset = AppearancePreset.EXPERT).workspace(800))
        assertEquals(WorkspacePresentation(), profile.copy(preset = AppearancePreset.EXPERT).workspace(400))
        assertEquals(WorkspacePresentation(), profile.copy(preset = AppearancePreset.EXPERT).workspace(1400))
        for (index in 0..10) assertEquals(index !in 7..8, changed.columnVisible(index))
    }

    @Test fun revisionOneMigratesAndInvalidWorkspaceCannotBeApplied() {
        val encoded = AppearanceProfileCodec.encode(AppearanceProfile.builtIn(AppearancePreset.CLASSIC))
        val legacy = encoded.filterKeys { !it.startsWith("workspace_") } + ("revision" to "1")
        assertEquals(WorkspacePresentation.defaults(), AppearanceProfileCodec.decode(legacy)?.workspaces)
        assertNull(AppearanceProfileCodec.decode(encoded + ("workspace_MEDIUM_EXPERT" to "00000")))
        assertNull(AppearanceProfileCodec.decode(encoded - "workspace_COMPACT_SIMPLE"))
        val revisionTwo = encoded.mapValues { (key, value) ->
            if (key.startsWith("workspace_")) value.take(4) else value
        } + ("revision" to "2")
        assertEquals(WorkspacePresentation.defaults(), AppearanceProfileCodec.decode(revisionTwo)?.workspaces)
        val custom = WorkspacePresentation(showHomeMetrics = false, libraryFirst = true)
        assertEquals(custom, WorkspacePresentation.decode(custom.encode()))
        assertNull(WorkspacePresentation.decode("1011"))
    }

    @Test fun railFallsBackOnNarrowWindowOrLargeFonts() {
        assertEquals(0, WorkspaceNavigationPolicy.railDp(400, 1f, AppearanceNavigation.SIDE))
        assertEquals(154, WorkspaceNavigationPolicy.railDp(1000, 1f, AppearanceNavigation.SIDE))
        assertEquals(0, WorkspaceNavigationPolicy.railDp(1000, 2f, AppearanceNavigation.SIDE))
        assertEquals(0, WorkspaceNavigationPolicy.railDp(1000, 1f, AppearanceNavigation.AUTO))
        assertEquals(154, WorkspaceNavigationPolicy.railDp(1400, 1f, AppearanceNavigation.AUTO))
        assertEquals(0, WorkspaceNavigationPolicy.railDp(1600, 1f, AppearanceNavigation.BOTTOM))
        assertEquals(0, WorkspaceNavigationPolicy.railDp(1400, 1f, AppearanceNavigation.SIDE, 350))
    }
}
