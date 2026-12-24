package io.github.romanvht.byedpi.diagnostics

/** Local observations only. These values never participate in network scoring or routing. */
internal enum class ReadinessState { OK, ATTENTION, UNKNOWN }
internal enum class DiagnosticNetwork { WIFI, MOBILE, OTHER, OFFLINE, UNKNOWN }
internal enum class DiagnosticProfile { BASIC, DETAILED }

internal data class DeviceReadiness(
    val network: DiagnosticNetwork,
    val notifications: ReadinessState,
    val background: ReadinessState,
    val vpnConsent: ReadinessState,
    val automaticTime: ReadinessState,
    val telegramInstalled: ReadinessState,
) {
    /** No aggregate PASS: these observations cannot establish service functionality. */
    fun reportLines(): List<String> = listOf(
        "schema=1", "scope=LOCAL_DEVICE_READINESS", "network=${network.name}",
        "notifications=${notifications.name}", "battery_exemption=${background.name}",
        "vpn_consent=${vpnConsent.name}", "automatic_time_setting=${automaticTime.name}",
        "telegram_known_package=${telegramInstalled.name}",
        "telegram_function=NOT_MEASURED", "service_function=NOT_MEASURED",
    )

    companion object {
        /** VPN can obscure the underlying transport; do not guess Wi-Fi or mobile. */
        fun transport(known: Boolean, present: Boolean, vpn: Boolean, wifi: Boolean, mobile: Boolean): DiagnosticNetwork =
            when {
                !known -> DiagnosticNetwork.UNKNOWN
                !present -> DiagnosticNetwork.OFFLINE
                vpn || (wifi && mobile) -> DiagnosticNetwork.UNKNOWN
                wifi -> DiagnosticNetwork.WIFI
                mobile -> DiagnosticNetwork.MOBILE
                else -> DiagnosticNetwork.OTHER
            }
        fun flag(value: Boolean?): ReadinessState = when (value) {
            true -> ReadinessState.OK
            false -> ReadinessState.ATTENTION
            null -> ReadinessState.UNKNOWN
        }
    }
}

internal data class ReadinessProfiles(
    val wifi: DiagnosticProfile = DiagnosticProfile.BASIC,
    val mobile: DiagnosticProfile = DiagnosticProfile.BASIC,
) {
    fun with(network: DiagnosticNetwork, profile: DiagnosticProfile): ReadinessProfiles = when (network) {
        DiagnosticNetwork.WIFI -> copy(wifi = profile)
        DiagnosticNetwork.MOBILE -> copy(mobile = profile)
        else -> this
    }

    fun forNetwork(network: DiagnosticNetwork): DiagnosticProfile? = when (network) {
        DiagnosticNetwork.WIFI -> wifi
        DiagnosticNetwork.MOBILE -> mobile
        else -> null
    }
}
