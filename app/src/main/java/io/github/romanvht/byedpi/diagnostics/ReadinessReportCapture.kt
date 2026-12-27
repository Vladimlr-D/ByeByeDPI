package io.github.romanvht.byedpi.diagnostics

import android.content.Context
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.benchmark.benchmarkUtc
import io.github.romanvht.byedpi.ui.ReadinessCopy

/** Only allowlisted observations and localized interpretations. The summary is frozen with the JSON. */
internal data class ReadinessArchiveReport(
    val payload: Map<String, Any?>,
    val summary: String,
) {
    companion object {
        const val PATH = "device/readiness.json"
    }
}

internal object ReadinessReportCapture {
    fun capture(context: Context, textContext: Context = context): ReadinessArchiveReport {
        val current = ReadinessCapture.observe(context)
        return build(textContext, current, ReadinessHistory.read(context))
    }

    /** The screen and report use the same labels, explanations and count calculation. */
    internal fun build(context: Context, current: ReadinessObservation,
                       history: List<ReadinessHistorySlot>): ReadinessArchiveReport {
        fun text(id: Int) = context.getString(id)
        fun network(value: DiagnosticNetwork) = text(ReadinessCopy.networkTitle(value))
        fun counts(state: DeviceReadiness): String {
            val value = state.androidConditionCounts()
            return context.getString(R.string.ne_ready_condition_counts, value.ok, value.attention, value.unknown)
        }
        fun findingLabel(finding: ReadinessFinding): String = context.getString(R.string.ne_ready_result,
            text(ReadinessCopy.title(finding.check)), text(ReadinessCopy.stateTitle(finding.state)))
        fun observation(value: ReadinessObservation): Map<String, Any?> {
            val state = value.state
            val counts = state.androidConditionCounts()
            val findings = state.androidConditions() + ReadinessFinding(ReadinessCheck.TELEGRAM_PACKAGE, state.telegramInstalled)
            return mapOf(
                "observedAtMs" to value.capturedAt,
                "observedAtUtc" to benchmarkUtc(value.capturedAt),
                "network" to state.network.name,
                "networkExplanation" to text(ReadinessCopy.networkDetail(state.network)),
                "androidCounts" to mapOf("ok" to counts.ok, "attention" to counts.attention, "unknown" to counts.unknown),
                "conditions" to state.androidConditions().associate { it.check.name to it.state.name },
                "telegramKnownPackage" to state.telegramInstalled.name,
                "telegramFunction" to "NOT_MEASURED",
                "serviceFunction" to "NOT_MEASURED",
                "explanations" to findings.map { mapOf("check" to it.check.name, "state" to it.state.name,
                    "label" to findingLabel(it), "detail" to text(ReadinessCopy.detail(it))) },
            )
        }
        val state = current.state
        val summary = buildString {
            appendLine(text(R.string.ne_ready_report_heading))
            appendLine(context.getString(R.string.ne_ready_report_fresh, benchmarkUtc(current.capturedAt), network(state.network)))
            appendLine(text(ReadinessCopy.networkDetail(state.network)))
            appendLine(counts(state))
            state.androidConditions().filter { it.state != ReadinessState.OK }.forEach {
                appendLine(findingLabel(it) + " — " + text(ReadinessCopy.detail(it)))
            }
            appendLine(findingLabel(ReadinessFinding(ReadinessCheck.TELEGRAM_PACKAGE, state.telegramInstalled)))
            for (slot in history) {
                val previous = slot.observation
                val value = if (previous == null) text(ReadinessCopy.historyStatus(slot.status))
                    else context.getString(R.string.ne_ready_report_history_recorded_at,
                        benchmarkUtc(previous.capturedAt), counts(previous.state))
                appendLine(context.getString(R.string.ne_ready_report_history_line, network(slot.network), value))
            }
            appendLine(text(R.string.ne_ready_report_history_caution))
            appendLine(text(R.string.ne_ready_condition_limits))
            append(text(R.string.ne_ready_service_unmeasured))
        }
        return ReadinessArchiveReport(
            mapOf("schemaVersion" to 1, "scope" to "LOCAL_DEVICE_READINESS",
                "historyScope" to "LAST_SAVED_PER_KNOWN_TRANSPORT",
                "currentScope" to "FRESH_PASSIVE_EXPORT_OBSERVATION",
                "current" to observation(current),
                "history" to history.map { slot -> mapOf("network" to slot.network.name,
                    "status" to slot.status.name, "scope" to "HISTORICAL_ONLY",
                    "observation" to slot.observation?.let(::observation)) },
                "externalServiceVerified" to false, "rootCauseEstablished" to false,
                "summary" to summary), summary)
    }
}
