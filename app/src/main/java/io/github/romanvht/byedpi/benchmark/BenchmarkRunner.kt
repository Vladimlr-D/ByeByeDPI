package io.github.romanvht.byedpi.benchmark

import androidx.annotation.Keep
import io.github.romanvht.byedpi.diagnostics.DiagnosticSnapshot
import com.google.gson.JsonElement
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

internal enum class Verdict { PASS, FAIL, BLOCKED, SKIPPED, ABORTED }
internal enum class BenchmarkState { RUNNING, PAUSED, COMPLETED, ABORTED, ERROR, INTERRUPTED }

@Keep
internal data class EvidenceRef(val path: String, val recordId: String?)

@Keep
internal data class BenchmarkAssertion(
    val testId: String, val testVersion: Int, val status: Verdict, val level: EvidenceLevel,
    val expected: JsonElement, val actual: JsonElement, val reasonCode: String?,
    val evidence: List<EvidenceRef>, val required: Boolean = true,
)

@Keep
internal data class BenchmarkAttempt(
    val attemptId: String, val status: Verdict, val durationMs: Long, val reasonCode: String?,
    val evidence: List<EvidenceRef>, val assertions: List<BenchmarkAssertion>,
)

@Keep
internal data class BenchmarkResult(
    val stepId: String, val action: String, val actionVersion: Int, val status: Verdict, val contextId: String?,
    val reasonCode: String?, val durationMs: Long, val attempts: List<BenchmarkAttempt>, val assertions: List<BenchmarkAssertion>,
)

@Keep
internal data class BenchmarkEvent(
    val runId: String, val seq: Int, val timestampUtc: String, val elapsedMs: Long, val eventType: String,
    val stepId: String? = null, val attemptId: String? = null, val contextId: String? = null,
    val payload: Map<String, String> = emptyMap(),
)

@Keep
internal data class BenchmarkEvidence(
    val recordId: String, val testId: String, val fixture: JsonElement, val metadata: Map<String, Any>,
)

@Keep
internal data class BenchmarkMetric(
    val metricId: String, val value: Number?, val unit: String, val source: String, val scope: String,
    val missingReason: String?,
)

@Keep
internal data class BenchmarkDiagnostic(val stepId: String, val parentStepId: String, val reasonCode: String)

@Keep
internal data class BenchmarkSnapshot(
    val runId: String,
    val state: BenchmarkState,
    val plan: BenchmarkScenario,
    val scenarioHash: String,
    val build: BenchmarkBuild,
    val startedAtUtc: String,
    val endedAtUtc: String? = null,
    val results: List<BenchmarkResult> = emptyList(),
    val raw: List<BenchmarkEvidence> = emptyList(),
    val events: List<BenchmarkEvent> = emptyList(),
    val activeStep: BenchmarkStep? = null,
    val activeAttempt: String? = null,
    val warnings: List<String> = emptyList(),
    val metrics: List<BenchmarkMetric> = emptyList(),
    val selectedStepIds: Set<String>? = null,
    val adaptiveDiagnostics: List<BenchmarkDiagnostic> = emptyList(),
    val capabilitiesJson: String? = null,
    val originalScenarioUtf8: String? = null,
    val device: DiagnosticSnapshot? = null,
    val diagnosticSessionId: String? = null,
) {
    val terminal get() = state !in setOf(BenchmarkState.RUNNING, BenchmarkState.PAUSED)
    fun counts(): Map<String, Int> = mapOf("planned" to plan.steps.size) +
        Verdict.entries.associate { verdict -> verdict.name to results.count { it.status == verdict } }

    fun finish(state: BenchmarkState, reason: String, nowUtc: String, elapsed: Long): BenchmarkSnapshot {
        val active = activeStep?.let { step ->
            val attempt = activeAttempt?.let { BenchmarkAttempt(it, Verdict.ABORTED, 0, reason, emptyList(), emptyList()) }
            step.result(Verdict.ABORTED, reason, attempt = attempt)
        }
        val completed = results + listOfNotNull(active)
        val remaining = plan.steps.filter { step -> completed.none { it.stepId == step.id } }
        return copy(state = state, endedAtUtc = nowUtc, activeStep = null, activeAttempt = null,
            results = completed + remaining.map { it.result(Verdict.SKIPPED, reason) },
            warnings = warnings + reason,
            events = events + BenchmarkEvent(runId, events.size + 1, nowUtc, elapsed, "finalize",
                payload = mapOf("reason" to reason)))
    }
}

internal fun BenchmarkStep.result(
    verdict: Verdict, reason: String?, duration: Long = 0, attempt: BenchmarkAttempt? = null,
): BenchmarkResult = BenchmarkResult(id, action, actionVersion, verdict, null, reason, duration,
    listOfNotNull(attempt), attempt?.assertions.orEmpty())

internal fun benchmarkUtc(milliseconds: Long): String =
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date(milliseconds))

internal class BenchmarkControl {
    private val isPaused = AtomicBoolean()
    private val isStopped = AtomicBoolean()
    val paused get() = isPaused.get()
    val stopped get() = isStopped.get()
    fun pause() { isPaused.set(true) }
    fun resume() { isPaused.set(false) }
    fun stop() { isStopped.set(true) }
}

internal class BenchmarkRunner(
    private val library: BenchmarkTestLibrary,
    private val milliseconds: () -> Long,
    private val wallTime: () -> Long,
    private val checkRuntime: () -> String? = { null },
    private val measureResources: () -> List<BenchmarkMetric> = { emptyList() },
) {
    suspend fun run(
        imported: ImportedBenchmark,
        build: BenchmarkBuild,
        store: BenchmarkDisk,
        control: BenchmarkControl,
        selected: Set<String>? = null,
        includeOriginal: Boolean = false,
        device: DiagnosticSnapshot? = null,
        diagnostic: suspend (BenchmarkSnapshot) -> Unit = {},
        publish: (BenchmarkSnapshot) -> Unit = {},
    ): BenchmarkSnapshot {
        val start = milliseconds()
        fun elapsed() = (milliseconds() - start).coerceIn(0, 28_800_000)
        fun isoTime() = benchmarkUtc(wallTime())
        val preserve = includeOriginal || imported.verifiedPublicContract
        val scenario = imported.effectiveInput(includeOriginal)
        val effectiveBudgets = scenario.budgets.copy(maxReportBytes = minOf(scenario.budgets.maxReportBytes, REPORT_HARD_LIMIT))
        val effective = scenario.copy(budgets = effectiveBudgets)
        val uuid = UUID.randomUUID().toString()
        val activeSelection = selected?.let { requested ->
            val input = imported.scenario.steps
            guard(requested.isNotEmpty() && requested.all { id -> input.any { it.id == id } }, "SELECTION")
            val required = requested.toMutableSet()
            for (step in input.asReversed()) if (step.id in required) required.addAll(step.dependsOn)
            input.zip(effective.steps).filter { (before, _) -> before.id in required }.map { (_, after) -> after.id }.toSet()
        }
        val limit = effective.budgets.maxDurationSeconds * 1000L
        val requestedDiagnostic = effective.steps.firstOrNull {
            effective.profile == "regression" && it.action == BenchmarkCapability.REPORT.id &&
                (activeSelection == null || it.id in activeSelection)
        }
        val minimumReport = requiredReportBytes(effective.steps.size + if (requestedDiagnostic != null) 1 else 0)
        if (effective.budgets.maxReportBytes < minimumReport) throw BenchmarkBlocked("REPORT_BUDGET_TOO_SMALL")
        val sandbox = withContext(NonCancellable) {
            store.create(uuid, imported.original, effective.budgets.maxReportBytes)
        }
        var probeReservation = 0
        var trafficReservation = 0
        var snapshot = BenchmarkSnapshot(uuid, BenchmarkState.RUNNING, effective, imported.hash, build, isoTime(),
            selectedStepIds = activeSelection, capabilitiesJson = BenchmarkRegistry.export(build).decodeToString(),
            originalScenarioUtf8 = imported.original.decodeToString().takeIf { preserve }, device = device,
            diagnosticSessionId = UUID.randomUUID().toString().takeIf { device != null })

        suspend fun checkpoint(next: BenchmarkSnapshot) {
            withContext(NonCancellable) {
                store.write(next)
                snapshot = next
                diagnostic(next)
                publish(next)
            }
        }

        suspend fun event(type: String, step: BenchmarkStep? = null, attempt: String? = null, reason: String? = null,
                          next: BenchmarkSnapshot = snapshot) {
            val payload = if (reason == null) emptyMap() else mapOf("reason" to reason)
            val added = BenchmarkEvent(uuid, next.events.size + 1, isoTime(), elapsed(), type, step?.id, attempt, payload = payload)
            checkpoint(next.copy(events = next.events + added))
        }

        suspend fun stoppedOrDeadline(): String? {
            if (control.stopped) return "USER_STOP"
            checkRuntime()?.let { return it }
            if (elapsed() >= limit) return "SESSION_DEADLINE"
            if (control.paused) {
                event("paused", next = snapshot.copy(state = BenchmarkState.PAUSED))
                while (control.paused && !control.stopped && elapsed() < limit) delay(50)
                if (control.stopped) return "USER_STOP"
                if (elapsed() >= limit) return "SESSION_DEADLINE"
                event("resumed", next = snapshot.copy(state = BenchmarkState.RUNNING))
            }
            return null
        }

        suspend fun maybeQueueDiagnostic(result: BenchmarkResult) {
            val template = requestedDiagnostic ?: return
            if (result.status !in setOf(Verdict.FAIL, Verdict.BLOCKED) || result.action == template.action ||
                snapshot.adaptiveDiagnostics.isNotEmpty() || snapshot.plan.steps.size >= 500 ||
                template.dependsOn.any { id -> snapshot.results.none { it.stepId == id && it.status == Verdict.PASS } }
            ) return
            val ids = snapshot.plan.steps.map(BenchmarkStep::id).toSet()
            val id = (1..501).asSequence().map { "diagnostic-$it" }.first { it !in ids }
            val diagnostic = template.copy(id = id)
            val metadata = BenchmarkDiagnostic(diagnostic.id, result.stepId, result.reasonCode ?: result.status.name)
            event("diagnostic_queued", diagnostic, reason = metadata.reasonCode, next = snapshot.copy(
                plan = snapshot.plan.copy(steps = snapshot.plan.steps + diagnostic),
                selectedStepIds = snapshot.selectedStepIds?.plus(diagnostic.id), adaptiveDiagnostics = listOf(metadata),
            ))
        }

        try {
            event("start")
            event("preflight", reason = "PRIVATE_STORAGE_AVAILABLE")
            var index = 0
            while (index < snapshot.plan.steps.size) {
                val step = snapshot.plan.steps[index++]
                val reason = stoppedOrDeadline()
                if (reason != null) {
                    checkpoint(snapshot.finish(BenchmarkState.ABORTED, reason, isoTime(), elapsed()))
                    return snapshot
                }
                val capability = checkNotNull(BenchmarkRegistry.find(step.action))
                val unavailable = capability.unavailable(step.params)
                val preliminary = when {
                    snapshot.selectedStepIds?.let { step.id !in it } == true -> step.result(Verdict.SKIPPED, "NOT_SELECTED")
                    step.dependsOn.any { id -> snapshot.results.none { it.stepId == id && it.status == Verdict.PASS } } ->
                        step.result(Verdict.BLOCKED, "PREREQUISITE_NOT_PASSED")
                    unavailable != null -> step.result(Verdict.BLOCKED, unavailable)
                    probeReservation + capability.probeLimit > effective.budgets.maxProbes ||
                        trafficReservation + capability.trafficLimit > effective.budgets.maxTrafficBytes ->
                        step.result(Verdict.BLOCKED, "NETWORK_BUDGET_TOO_SMALL")
                    else -> null
                }
                if (preliminary != null) {
                    event("step_skipped_or_blocked", step, reason = preliminary.reasonCode,
                        next = snapshot.copy(results = snapshot.results + preliminary))
                    maybeQueueDiagnostic(preliminary)
                    continue
                }
                probeReservation += capability.probeLimit
                trafficReservation += capability.trafficLimit
                val attemptId = UUID.randomUUID().toString()
                val attemptStarted = elapsed()
                event("attempt_start", step, attemptId, next = snapshot.copy(activeStep = step, activeAttempt = attemptId))
                var evidence: BenchmarkEvidence? = null
                val result = try {
                    val observation = withTimeoutOrNull(minOf(limit - elapsed(), step.timeoutSeconds * 1000L)) {
                        library.execute(capability, step, sandbox, BenchmarkAttemptIdentity(uuid, attemptId, snapshot.scenarioHash, step.id))
                    }
                    val duration = elapsed() - attemptStarted
                    if (observation == null) step.result(Verdict.ABORTED, "STEP_DEADLINE", duration,
                        BenchmarkAttempt(attemptId, Verdict.ABORTED, duration, "STEP_DEADLINE", emptyList(), emptyList()))
                    else {
                        check(observation.testId in capability.testIds)
                        val ref = EvidenceRef("evidence.json", attemptId)
                        evidence = BenchmarkEvidence(attemptId, observation.testId, observation.input, observation.metadata)
                        val verdict = if (observation.expected == observation.actual) Verdict.PASS else Verdict.FAIL
                        val mismatch = "ORACLE_MISMATCH".takeIf { verdict == Verdict.FAIL }
                        val assertion = BenchmarkAssertion(observation.testId, 1, verdict, capability.evidenceLevel,
                            observation.expected, observation.actual, mismatch, listOf(ref))
                        step.result(verdict, mismatch, duration, BenchmarkAttempt(
                            attemptId, verdict, duration, mismatch, listOf(ref), listOf(assertion),
                        )).copy(contextId = if (capability == BenchmarkCapability.LISTENER) "loopback-${step.id}" else null)
                    }
                } catch (blocked: BenchmarkBlocked) {
                    val duration = elapsed() - attemptStarted
                    step.result(Verdict.BLOCKED, blocked.code, duration,
                        BenchmarkAttempt(attemptId, Verdict.BLOCKED, duration, blocked.code, emptyList(), emptyList()))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    val duration = elapsed() - attemptStarted
                    step.result(Verdict.ABORTED, "ACTION_ERROR", duration,
                        BenchmarkAttempt(attemptId, Verdict.ABORTED, duration, "ACTION_ERROR", emptyList(), emptyList()))
                }
                event("attempt_result", step, attemptId, result.reasonCode,
                    snapshot.copy(results = snapshot.results + result, raw = snapshot.raw + listOfNotNull(evidence),
                        activeStep = null, activeAttempt = null))
                maybeQueueDiagnostic(result)
            }
            if (control.stopped || elapsed() >= limit) {
                checkpoint(snapshot.finish(BenchmarkState.ABORTED,
                    if (control.stopped) "USER_STOP" else "SESSION_DEADLINE", isoTime(), elapsed()))
            } else {
                val metrics = if (!effective.report.metrics) emptyList() else listOf(
                    BenchmarkMetric("duration", elapsed(), "ms", "monotonic_clock", "benchmark_session", null),
                ) + measureResources() + networkMetrics(snapshot.raw)
                event("finalize", next = snapshot.copy(state = BenchmarkState.COMPLETED, endedAtUtc = isoTime(), metrics = metrics))
            }
        } catch (_: CancellationException) {
            withContext(NonCancellable) {
                persistPartial(snapshot.finish(BenchmarkState.ABORTED, "USER_STOP", isoTime(), elapsed()), store, diagnostic, publish)
            }.let { snapshot = it }
        } catch (_: Exception) {
            snapshot = persistPartial(snapshot.finish(BenchmarkState.ERROR, "STORAGE_OR_RUNNER_FAILURE", isoTime(), elapsed()), store, diagnostic, publish)
        } finally {
            sandbox.cleanup()
        }
        return snapshot
    }

    private suspend fun persistPartial(
        partial: BenchmarkSnapshot, store: BenchmarkDisk, diagnostic: suspend (BenchmarkSnapshot) -> Unit,
        publish: (BenchmarkSnapshot) -> Unit,
    ): BenchmarkSnapshot {
        val report = try {
            store.write(partial)
            partial
        } catch (_: Exception) {
            partial.copy(warnings = partial.warnings + "PARTIAL_ONLY_IN_MEMORY")
        }
        diagnostic(report)
        publish(report)
        return report
    }

    private fun networkMetrics(raw: List<BenchmarkEvidence>): List<BenchmarkMetric> {
        val loopback = raw.filter { it.testId == "engine.listener.loopback.v1" }
        val catalog = raw.filter { it.testId == "resources.catalog-audit.v1" }
        val samples = catalog.flatMap { record ->
            record.fixture.asJsonObject.getAsJsonArray("targets").flatMap { target ->
                target.asJsonObject.getAsJsonArray("observations").map { it.asJsonObject }
            }
        }
        val catalogMetrics = if (catalog.isEmpty()) emptyList() else listOf(
            BenchmarkMetric("catalog_probe_observations", samples.size.toLong(), "count",
                "catalog_evidence", "benchmark_direct_catalog", null),
            BenchmarkMetric("catalog_http_samples", samples.count { it.get("sampleObserved").asBoolean }.toLong(),
                "count", "catalog_evidence", "benchmark_direct_catalog", null),
            BenchmarkMetric("catalog_http_read_bytes", samples.sumOf { it.get("httpReadBytes").asLong },
                "bytes", "production_http_parser", "benchmark_direct_catalog_application_http", null),
        )
        return listOf("endpointRxBytes" to "loopback_endpoint_rx", "endpointTxBytes" to "loopback_endpoint_tx").map { (field, id) ->
            val values = loopback.map { it.fixture.asJsonObject.get(field)?.takeUnless(JsonElement::isJsonNull)?.asLong }
            val value = values.takeIf { it.isNotEmpty() && it.all { sample -> sample != null } }?.sumOf { it ?: 0L }
            BenchmarkMetric(id, value, "bytes", "local_http_endpoint", "benchmark_loopback_application_payload",
                if (value != null) null else if (loopback.isEmpty()) "NO_LOOPBACK_OBSERVATION" else "COUNTER_UNAVAILABLE")
        } + catalogMetrics + BenchmarkMetric("wire_traffic", null, "bytes", "no_worker_wire_counter", "benchmark_network_only",
            when {
                catalog.isNotEmpty() -> "DIRECT_NETWORK_WIRE_COUNTER_UNAVAILABLE"
                loopback.isEmpty() -> "NO_NETWORK_OBSERVATION"
                else -> "LOOPBACK_WIRE_COUNTER_UNAVAILABLE"
            })
    }

    companion object {
        const val REPORT_HARD_LIMIT = 4 * 1024 * 1024
        fun requiredReportBytes(steps: Int) = 8192 + 4096 * steps
    }
}
