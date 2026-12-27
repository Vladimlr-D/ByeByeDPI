package io.github.romanvht.byedpi.diagnostics

/** Local observations only. These values never participate in network scoring or routing. */
internal enum class ReadinessState { OK, ATTENTION, UNKNOWN }
internal enum class DiagnosticNetwork { WIFI, MOBILE, OTHER, OFFLINE, UNKNOWN }
internal enum class DiagnosticProfile { BASIC, DETAILED }

/** Presentation-only conditions. UNKNOWN is not a denied permission. */
internal enum class ReadinessCheck { NOTIFICATIONS, BACKGROUND, VPN_CONSENT, AUTOMATIC_TIME, TELEGRAM_PACKAGE }
internal data class ReadinessFinding(val check: ReadinessCheck, val state: ReadinessState)
internal data class LocalConditionCounts(val ok: Int, val attention: Int, val unknown: Int)

internal data class DeviceReadiness(
    val network: DiagnosticNetwork,
    val notifications: ReadinessState,
    val background: ReadinessState,
    val vpnConsent: ReadinessState,
    val automaticTime: ReadinessState,
    val telegramInstalled: ReadinessState,
) {
    fun androidConditions(): List<ReadinessFinding> = listOf(
        ReadinessFinding(ReadinessCheck.NOTIFICATIONS, notifications),
        ReadinessFinding(ReadinessCheck.BACKGROUND, background),
        ReadinessFinding(ReadinessCheck.VPN_CONSENT, vpnConsent),
        ReadinessFinding(ReadinessCheck.AUTOMATIC_TIME, automaticTime),
    )

    fun androidConditionCounts(): LocalConditionCounts {
        val states = androidConditions().map { it.state }
        return LocalConditionCounts(states.count { it == ReadinessState.OK },
            states.count { it == ReadinessState.ATTENTION }, states.count { it == ReadinessState.UNKNOWN })
    }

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


/** One saved observation per known transport. No network identifiers, scores, or service claims. */
internal data class ReadinessObservation(val state: DeviceReadiness, val capturedAt: Long) {
    fun encode(): String? {
        if (state.network !in setOf(DiagnosticNetwork.WIFI, DiagnosticNetwork.MOBILE) || capturedAt <= 0) return null
        return listOf("1", state.network.name, capturedAt.toString(), state.notifications.name,
            state.background.name, state.vpnConsent.name, state.automaticTime.name,
            state.telegramInstalled.name).joinToString("|")
    }

    companion object {
        fun decode(encoded: String?, expected: DiagnosticNetwork): ReadinessObservation? {
            if (expected !in setOf(DiagnosticNetwork.WIFI, DiagnosticNetwork.MOBILE) || encoded == null || encoded.length > 256) return null
            return runCatching {
                val parts = encoded.split('|')
                require(parts.size == 8 && parts[0] == "1" && parts[1] == expected.name)
                val capturedAt = parts[2].toLong().also { require(it > 0) }
                ReadinessObservation(DeviceReadiness(expected, ReadinessState.valueOf(parts[3]),
                    ReadinessState.valueOf(parts[4]), ReadinessState.valueOf(parts[5]),
                    ReadinessState.valueOf(parts[6]), ReadinessState.valueOf(parts[7])), capturedAt)
            }.getOrNull()
        }
    }
}
