package io.github.romanvht.byedpi.ui

import org.junit.Assert.*
import org.junit.Test

class AppearanceColorsTest {
    @Test fun customAccentsMeetContrastAcrossSupportedPanels() {
        val light = listOf(0xFFEAF2FF.toInt(), 0xFFF8FBFF.toInt(), 0xFFDBF7F3.toInt(), 0xFFFFFFFF.toInt())
        val dark = listOf(0xFF000000.toInt(), 0xFF151E2B.toInt(), 0xFF123D33.toInt(), 0xFF1A2534.toInt())
        for ((isDark, surfaces) in listOf(false to light, true to dark)) {
            for (name in AppearanceProfile.ACCENTS - "classic") {
                val accent = AppearanceColors.accent(name, isDark, 0, surfaces)
                assertNotEquals(0, accent)
                for (surface in surfaces) {
                    assertTrue(AppearanceColors.contrast(accent, surface) >= 4.5)
                    assertTrue(AppearanceColors.contrast(accent, AppearanceColors.blend(surface, surfaces.first(), 90)) >= 4.5)
                }
                assertTrue(AppearanceColors.contrast(accent, AppearanceColors.blend(accent, surfaces[1], 9)) >= 4.5)
            }
        }
    }

    @Test fun classicPreservesOriginalColorAndOpaqueBlendIsBounded() {
        assertEquals(123, AppearanceColors.accent("classic", false, 123, emptyList()))
        assertEquals(0xFF000000.toInt(), AppearanceColors.blend(-1, 0, 0))
        assertEquals(-1, AppearanceColors.blend(-1, 0, 100))
        assertEquals(0xFF808080.toInt(), AppearanceColors.blend(-1, 0, 50))
    }
}
