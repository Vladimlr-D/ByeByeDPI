package io.github.romanvht.byedpi.diagnostics

import org.junit.Assert.*
import org.junit.Test

class DeviceReadinessTest {
    @Test fun unknownTransportNeverGuessesUnderlyingNetwork() {
        assertEquals(DiagnosticNetwork.UNKNOWN, DeviceReadiness.transport(false, true, false, true, false))
        assertEquals(DiagnosticNetwork.UNKNOWN, DeviceReadiness.transport(true, true, true, true, false))
        assertEquals(DiagnosticNetwork.UNKNOWN, DeviceReadiness.transport(true, true, false, true, true))
        assertEquals(DiagnosticNetwork.OFFLINE, DeviceReadiness.transport(true, false, false, false, false))
        assertEquals(DiagnosticNetwork.WIFI, DeviceReadiness.transport(true, true, false, true, false))
        assertEquals(DiagnosticNetwork.MOBILE, DeviceReadiness.transport(true, true, false, false, true))
    }
    @Test fun separateProfilesAndUnknownNetwork() {
        val changed = ReadinessProfiles().with(DiagnosticNetwork.WIFI, DiagnosticProfile.DETAILED)
        assertEquals(DiagnosticProfile.DETAILED, changed.wifi)
        assertEquals(DiagnosticProfile.BASIC, changed.mobile)
        assertEquals(changed, changed.with(DiagnosticNetwork.UNKNOWN, DiagnosticProfile.BASIC))
        assertNull(changed.forNetwork(DiagnosticNetwork.OFFLINE))
    }
    @Test fun observationsRoundTripAndCannotBeAssignedAcrossNetworks() {
        val state = DeviceReadiness(DiagnosticNetwork.WIFI, ReadinessState.OK, ReadinessState.ATTENTION,
            ReadinessState.UNKNOWN, ReadinessState.OK, ReadinessState.UNKNOWN)
        val value = ReadinessObservation(state, 123L)
        val encoded = checkNotNull(value.encode())
        assertEquals(value, ReadinessObservation.decode(encoded, DiagnosticNetwork.WIFI))
        assertNull(ReadinessObservation.decode(encoded, DiagnosticNetwork.MOBILE))
        assertNull(ReadinessObservation.decode(encoded.replace("|123|", "|0|"), DiagnosticNetwork.WIFI))
        assertNull(ReadinessObservation.decode(encoded + "|extra", DiagnosticNetwork.WIFI))
        assertNull(ReadinessObservation.decode(encoded.replace("ATTENTION", "MISSING"), DiagnosticNetwork.WIFI))
        assertNull(ReadinessObservation(state.copy(network = DiagnosticNetwork.UNKNOWN), 123L).encode())
        assertNull(ReadinessObservation(state.copy(network = DiagnosticNetwork.OFFLINE), 123L).encode())
        assertNull(ReadinessObservation(state, -1L).encode())
    }
    @Test fun localConditionCountsDoNotAbsorbTelegramOrUnknowns() {
        val state = DeviceReadiness(DiagnosticNetwork.WIFI, ReadinessState.OK, ReadinessState.ATTENTION,
            ReadinessState.UNKNOWN, ReadinessState.OK, ReadinessState.OK)
        assertEquals(LocalConditionCounts(2, 1, 1), state.androidConditionCounts())
        assertEquals(state.androidConditionCounts(), state.copy(telegramInstalled = ReadinessState.UNKNOWN).androidConditionCounts())
        assertEquals(ReadinessCheck.entries.filter { it != ReadinessCheck.TELEGRAM_PACKAGE }, state.androidConditions().map { it.check })
        val allUnknown = state.copy(notifications = ReadinessState.UNKNOWN, background = ReadinessState.UNKNOWN,
            vpnConsent = ReadinessState.UNKNOWN, automaticTime = ReadinessState.UNKNOWN)
        assertEquals(LocalConditionCounts(0, 0, 4), allUnknown.androidConditionCounts())
        assertTrue(allUnknown.reportLines().contains("service_function=NOT_MEASURED"))
    }

    @Test fun reportDoesNotClaimServiceSuccessOrConvertUnknown() {
        val report = DeviceReadiness(DiagnosticNetwork.UNKNOWN, ReadinessState.OK, ReadinessState.ATTENTION,
            ReadinessState.UNKNOWN, ReadinessState.OK, ReadinessState.OK).reportLines()
        assertTrue(report.contains("telegram_function=NOT_MEASURED"))
        assertTrue(report.contains("service_function=NOT_MEASURED"))
        assertTrue(report.contains("vpn_consent=UNKNOWN"))
        assertEquals(ReadinessState.UNKNOWN, DeviceReadiness.flag(null))
        assertEquals(ReadinessState.ATTENTION, DeviceReadiness.flag(false))
    }
}
