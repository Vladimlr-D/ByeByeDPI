package io.github.romanvht.byedpi.ui

import org.junit.Assert.*
import org.junit.Test

class AppearanceTransferTest {
    private val sample = NamedAppearance("My Expert", AppearanceProfile.builtIn(AppearancePreset.EXPERT))

    @Test fun versionedTransferContainsOnlyAppearanceAndRoundTrips() {
        val raw = AppearanceTransfer.encode(sample)
        assertEquals(sample, AppearanceTransfer.decode(raw))
        assertFalse(raw.contains("dns_ip"))
        assertFalse(raw.contains("byedpi"))
        assertEquals(listOf(sample), AppearanceTransfer.decodeLibrary(AppearanceTransfer.encodeLibrary(listOf(sample))))
    }

    @Test fun malformedOversizedDuplicateAndNetworkFieldsAreRejected() {
        val raw = AppearanceTransfer.encode(sample)
        assertNull(AppearanceTransfer.decode(raw + "{}"))
        assertNull(AppearanceTransfer.decode(" ".repeat(AppearanceTransfer.MAX_BYTES + 1)))
        assertNull(AppearanceTransfer.decode(raw.replace("\"name\":", "\"dns_ip\":")))
        assertNull(AppearanceTransfer.decode(raw.replace("\"name\":", "\"name\":\"Duplicate\",\"name\":")))
        assertNull(AppearanceTransfer.decode(raw.replace("\"revision\":\"1\"", "\"revision\":1")))
        assertNull(AppearanceTransfer.decode(raw.replace("netevolve-appearance", "netevolve-network")))
        assertFalse(sample.copy(name = " ").isValid())
        assertFalse(sample.copy(name = "x".repeat(49)).isValid())
        assertFalse(sample.copy(name = "line\nfeed").isValid())
    }

    @Test fun libraryRejectsCorruptAndDuplicateNamesRatherThanSilentlyDropping() {
        val raw = com.google.gson.Gson().toJson(listOf(
            AppearanceTransfer.encode(sample), AppearanceTransfer.encode(sample.copy(name = "MY EXPERT"))))
        assertNull(AppearanceTransfer.decodeLibrary(raw))
        assertNull(AppearanceTransfer.decodeLibrary("[\"invalid\"]"))
        assertEquals(emptyList<NamedAppearance>(), AppearanceTransfer.decodeLibrary(null))
    }
}
