package io.github.romanvht.byedpi.services

import io.github.romanvht.byedpi.data.AppStatus
import io.github.romanvht.byedpi.data.Mode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

private val mutableAppStatus = MutableStateFlow(AppStatus.Halted to Mode.VPN)
val appStatusState = mutableAppStatus.asStateFlow()
val appStatus: Pair<AppStatus, Mode> get() = appStatusState.value

fun setStatus(status: AppStatus, mode: Mode) {
    mutableAppStatus.value = status to mode
}
