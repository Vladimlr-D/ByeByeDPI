package io.github.romanvht.byedpi.ui

import org.junit.Assert.*
import org.junit.Test

class AppearanceProfileTest {
    @Test fun allFourPresetsAreDistinctAndRoundTrip() {
        val profiles = AppearancePreset.entries.map { AppearanceProfile.builtIn(it) }
        assertEquals(4, profiles.distinct().size)
        for (profile in profiles) {
            assertTrue(profile.isValid())
            assertEquals(profile, AppearanceProfileCodec.decode(AppearanceProfileCodec.encode(profile)))
        }
        val expert = AppearanceProfile.builtIn(AppearancePreset.EXPERT)
        assertEquals(AppearanceDensity.COMPACT, expert.density)
        assertTrue(expert.showOptionalDetails)
        assertFalse(AppearanceProfile.builtIn(AppearancePreset.MINIMAL).showOptionalDetails)
        assertEquals(AppearanceTheme.AMOLED, AppearanceProfile.builtIn(AppearancePreset.AMOLED).theme)
    }

    @Test fun profileSnapshotRejectsUnknownSchemaOrUnboundedValues() {
        val defaults = AppearanceProfileCodec.encode(AppearanceProfile.builtIn(AppearancePreset.CLASSIC))
        for ((key, value) in listOf("revision" to "999", "density" to "invalid",
            "textPercent" to "1000", "cornerDp" to "-1", "panelOpacityPercent" to "0",
            "accent" to "#ffffff", "showOptionalDetails" to "yes")) {
            assertNull(AppearanceProfileCodec.decode(defaults + (key to value)))
        }
        assertNull(AppearanceProfileCodec.decode(defaults - "theme"))
        assertNull(AppearanceProfileCodec.decode(defaults + ("network" to "changed")))
        assertNull(AppearanceProfileCodec.decode(defaults + ("textPercent" to 100)))
    }

    @Test fun presetSpacingAndLegacyThemeAreDeterministic() {
        val classic = AppearanceProfile.builtIn(AppearancePreset.CLASSIC).copy(theme = AppearanceTheme.DARK)
        val expert = classic.choosePreset(AppearancePreset.EXPERT)
        assertEquals(AppearanceTheme.DARK, expert.theme)
        assertEquals(6, expert.spacing(8))
        assertEquals(8, classic.spacing(8))
        assertEquals(10, classic.choosePreset(AppearancePreset.MINIMAL).spacing(8))
        assertEquals(0, expert.spacing(0))
        val amoled = classic.choosePreset(AppearancePreset.AMOLED)
        assertEquals(AppearanceTheme.AMOLED, amoled.theme)
        assertEquals(AppearanceTheme.SYSTEM, amoled.choosePreset(AppearancePreset.CLASSIC).theme)
        assertEquals(AppearanceTheme.AMOLED, AppearanceTheme.fromLegacy("amoled"))
        assertEquals(AppearanceTheme.SYSTEM, AppearanceTheme.fromLegacy("invalid"))
    }

    @Test fun customizedProfileIsNotLockedToPresetDefaults() {
        val profile = AppearanceProfile.builtIn(AppearancePreset.EXPERT).copy(
            theme = AppearanceTheme.LIGHT, textPercent = 120, navigation = AppearanceNavigation.BOTTOM,
            accent = "blue")
        assertEquals(profile, AppearanceProfileCodec.decode(AppearanceProfileCodec.encode(profile)))
    }
}
