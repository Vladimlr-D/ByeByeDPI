package io.github.romanvht.byedpi.ui

import androidx.annotation.StringRes
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.diagnostics.DiagnosticNetwork
import io.github.romanvht.byedpi.diagnostics.ReadinessCheck
import io.github.romanvht.byedpi.diagnostics.ReadinessFinding
import io.github.romanvht.byedpi.diagnostics.ReadinessState
import io.github.romanvht.byedpi.diagnostics.ReadinessHistoryStatus

/** Localized explanation of recorded facts. No network probe or configuration action. */
internal object ReadinessCopy {
    @StringRes fun networkTitle(network: DiagnosticNetwork): Int = when (network) {
        DiagnosticNetwork.WIFI -> R.string.ne_ready_wifi
        DiagnosticNetwork.MOBILE -> R.string.ne_ready_mobile
        DiagnosticNetwork.OTHER -> R.string.ne_ready_other
        DiagnosticNetwork.OFFLINE -> R.string.ne_ready_offline
        DiagnosticNetwork.UNKNOWN -> R.string.ne_ready_unknown
    }
    @StringRes fun stateTitle(state: ReadinessState): Int = when (state) {
        ReadinessState.OK -> R.string.ne_ready_yes
        ReadinessState.ATTENTION -> R.string.ne_ready_attention
        ReadinessState.UNKNOWN -> R.string.ne_ready_unknown
    }

    @StringRes fun historyStatus(status: ReadinessHistoryStatus): Int = when (status) {
        ReadinessHistoryStatus.RECORDED -> R.string.ne_ready_report_history_recorded
        ReadinessHistoryStatus.NOT_RECORDED -> R.string.ne_ready_no_observation
        ReadinessHistoryStatus.INVALID -> R.string.ne_ready_report_history_invalid
        ReadinessHistoryStatus.UNREADABLE -> R.string.ne_ready_report_history_unreadable
    }
    @StringRes fun title(check: ReadinessCheck): Int = when (check) {
        ReadinessCheck.NOTIFICATIONS -> R.string.ne_ready_notifications
        ReadinessCheck.BACKGROUND -> R.string.ne_ready_background
        ReadinessCheck.VPN_CONSENT -> R.string.ne_ready_vpn
        ReadinessCheck.AUTOMATIC_TIME -> R.string.ne_ready_time
        ReadinessCheck.TELEGRAM_PACKAGE -> R.string.ne_ready_telegram_known
    }

    @StringRes fun detail(finding: ReadinessFinding): Int = when (finding.check) {
        ReadinessCheck.NOTIFICATIONS -> when (finding.state) {
            ReadinessState.OK -> R.string.ne_ready_notifications_ok
            ReadinessState.ATTENTION -> R.string.ne_ready_notifications_attention
            ReadinessState.UNKNOWN -> R.string.ne_ready_notifications_unknown
        }
        ReadinessCheck.BACKGROUND -> when (finding.state) {
            ReadinessState.OK -> R.string.ne_ready_background_ok
            ReadinessState.ATTENTION -> R.string.ne_ready_background_attention
            ReadinessState.UNKNOWN -> R.string.ne_ready_background_unknown
        }
        ReadinessCheck.VPN_CONSENT -> when (finding.state) {
            ReadinessState.OK -> R.string.ne_ready_vpn_ok
            ReadinessState.ATTENTION -> R.string.ne_ready_vpn_attention
            ReadinessState.UNKNOWN -> R.string.ne_ready_vpn_unknown
        }
        ReadinessCheck.AUTOMATIC_TIME -> when (finding.state) {
            ReadinessState.OK -> R.string.ne_ready_time_ok
            ReadinessState.ATTENTION -> R.string.ne_ready_time_attention
            ReadinessState.UNKNOWN -> R.string.ne_ready_time_unknown
        }
        ReadinessCheck.TELEGRAM_PACKAGE -> when (finding.state) {
            ReadinessState.OK -> R.string.ne_ready_telegram_ok
            // A known client not found is not proof of absence.
            ReadinessState.ATTENTION, ReadinessState.UNKNOWN -> R.string.ne_ready_telegram_unknown
        }
    }

    @StringRes fun networkDetail(network: DiagnosticNetwork): Int = when (network) {
        DiagnosticNetwork.WIFI, DiagnosticNetwork.MOBILE -> R.string.ne_ready_transport_known
        DiagnosticNetwork.OTHER -> R.string.ne_ready_transport_other
        DiagnosticNetwork.OFFLINE -> R.string.ne_ready_transport_offline
        DiagnosticNetwork.UNKNOWN -> R.string.ne_ready_transport_unknown
    }
}
