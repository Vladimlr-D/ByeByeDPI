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
