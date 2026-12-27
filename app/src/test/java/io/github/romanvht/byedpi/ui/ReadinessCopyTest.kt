package io.github.romanvht.byedpi.ui

import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.diagnostics.*
import org.junit.Assert.*
import org.junit.Test

class ReadinessCopyTest {
    @Test fun eachAndroidCheckSeparatesAllThreeStates() {
        for (check in ReadinessCheck.entries.filter { it != ReadinessCheck.TELEGRAM_PACKAGE }) {
            assertEquals(3, ReadinessState.entries.map { ReadinessCopy.detail(ReadinessFinding(check, it)) }.distinct().size)
        }
        assertEquals(R.string.ne_ready_vpn_unknown,
            ReadinessCopy.detail(ReadinessFinding(ReadinessCheck.VPN_CONSENT, ReadinessState.UNKNOWN)))
        assertEquals(R.string.ne_ready_notifications_attention,
            ReadinessCopy.detail(ReadinessFinding(ReadinessCheck.NOTIFICATIONS, ReadinessState.ATTENTION)))
    }

    @Test fun transportUnknownAndOfflineAreDifferentAndPackageAbsenceIsUnconfirmed() {
        assertEquals(R.string.ne_ready_transport_unknown, ReadinessCopy.networkDetail(DiagnosticNetwork.UNKNOWN))
        assertEquals(R.string.ne_ready_transport_offline, ReadinessCopy.networkDetail(DiagnosticNetwork.OFFLINE))
        assertEquals(R.string.ne_ready_telegram_unknown,
            ReadinessCopy.detail(ReadinessFinding(ReadinessCheck.TELEGRAM_PACKAGE, ReadinessState.UNKNOWN)))
        assertEquals(R.string.ne_ready_telegram_unknown,
            ReadinessCopy.detail(ReadinessFinding(ReadinessCheck.TELEGRAM_PACKAGE, ReadinessState.ATTENTION)))
    }
}
