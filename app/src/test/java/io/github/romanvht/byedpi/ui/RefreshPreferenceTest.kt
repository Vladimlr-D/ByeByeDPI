package io.github.romanvht.byedpi.ui

import org.junit.Assert.*
import org.junit.Test

class RefreshPreferenceTest {
    @Test fun invalidOrMissingPreferenceDelegatesToSystem() {
        for (value in listOf(null, "auto", "-1", "75", "1440", "NaN")) {
            assertEquals(0, RefreshPreference.parse(value))
        }
        for (rate in RefreshPreference.options) assertEquals(rate, RefreshPreference.parse(rate.toString()))
        assertNull(RefreshPreference.request(0, listOf(60f, 120f), true))
    }

    @Test fun legacySelectsOnlySupportedRatesWithoutExceedingPreference() {
        assertEquals(120f, RefreshPreference.request(144, listOf(60f, 120f), false) ?: Float.NaN, 0.001f)
        assertEquals(59.94f, RefreshPreference.request(60, listOf(59.94f, 90f), false) ?: Float.NaN, 0.001f)
        assertNull(RefreshPreference.request(30, listOf(60f, 120f), false))
        assertEquals(90f, RefreshPreference.request(120, listOf(Float.NaN, -1f, 90f), false) ?: Float.NaN, 0.001f)
    }

    @Test fun modernAndroidRequestsPreferenceWithoutClaimingActualRate() {
        for (rate in RefreshPreference.options.filter { it > 0 }) {
            assertEquals(rate.toFloat(), RefreshPreference.request(rate, listOf(60f), true) ?: Float.NaN, 0.001f)
        }
        assertNull(RefreshPreference.request(75, listOf(60f), true))
    }
}
