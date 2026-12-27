package io.github.romanvht.byedpi.diagnostics

import android.content.Context

internal enum class ReadinessHistoryStatus { RECORDED, NOT_RECORDED, INVALID, UNREADABLE }

internal data class ReadinessHistorySlot internal constructor(
    val network: DiagnosticNetwork, val status: ReadinessHistoryStatus, val observation: ReadinessObservation?
)

/** Fixed two slots; unrelated preference values are never exported. No write on report capture. */
internal object ReadinessHistory {
    const val PREFERENCES = "readiness_observations_v1"
    fun slots(values: Map<String, *>?): List<ReadinessHistorySlot> =
        listOf(DiagnosticNetwork.WIFI, DiagnosticNetwork.MOBILE).map { network ->
            if (values == null) ReadinessHistorySlot(network, ReadinessHistoryStatus.UNREADABLE, null)
            else if (!values.containsKey(network.name)) ReadinessHistorySlot(network, ReadinessHistoryStatus.NOT_RECORDED, null)
            else {
                val observation = ReadinessObservation.decode(values[network.name] as? String, network)
                ReadinessHistorySlot(network,
                    if (observation == null) ReadinessHistoryStatus.INVALID else ReadinessHistoryStatus.RECORDED, observation)
            }
        }

    fun read(context: Context): List<ReadinessHistorySlot> = slots(runCatching {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).all
    }.getOrNull())
}
