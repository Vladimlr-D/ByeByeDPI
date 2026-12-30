package io.github.romanvht.byedpi.diagnostics

import android.content.Context
import android.app.ActivityManager
import android.os.Build
import android.os.Process
import androidx.annotation.RequiresApi
import io.github.romanvht.byedpi.benchmark.BenchmarkCapability
import io.github.romanvht.byedpi.benchmark.BenchmarkRegistry
import io.github.romanvht.byedpi.benchmark.benchmarkHash
import io.github.romanvht.byedpi.benchmark.benchmarkJson
import io.github.romanvht.byedpi.benchmark.benchmarkUtc
import io.github.romanvht.byedpi.lab.ResearchStatus
import io.github.romanvht.byedpi.lab.probeAccounting
import io.github.romanvht.byedpi.lab.StrategyArguments
import io.github.romanvht.byedpi.lab.AdaptiveMemoryStore
import io.github.romanvht.byedpi.lab.DNS_BENCHMARK_HISTORY_FILE
import io.github.romanvht.byedpi.lab.DiagnosticRun
import io.github.romanvht.byedpi.lab.DnsBenchmarkRun
import io.github.romanvht.byedpi.lab.DnsSummary
import io.github.romanvht.byedpi.lab.DnsRunEvidence
import io.github.romanvht.byedpi.lab.DnsRunStatus
import io.github.romanvht.byedpi.lab.LAST_ALLOWLIST_FILE
import io.github.romanvht.byedpi.lab.classifyAllowlist
import io.github.romanvht.byedpi.services.TestService
import io.github.romanvht.byedpi.utility.DiagnosticExport
import java.io.OutputStream
import java.io.File
import java.util.UUID

internal object FullDiagnostics {
    internal const val SESSION_BYTES = 4L * 1024 * 1024
    private const val SOURCE_FILE_LIMIT = 4L * 1024 * 1024
    internal data class Source(val status: String, val reason: String, val path: String, val data: Any? = null)

    fun write(context: Context, target: OutputStream, baseline: DiagnosticArchiveBaseline? = null, runId: String? = null) =
        prepare(context, baseline, runId).writeTo(target)

    /** Capture once in memory. Preview metadata and export always describe the same entries. */
    fun prepare(context: Context, baseline: DiagnosticArchiveBaseline? = null, runId: String? = null,
                readinessTextContext: Context = context): PreparedDiagnosticArchive {
        require(runId == null || baseline == null)
        val (sessions, omittedSessions, journalStatus, writer, excludedEvents) =
            DiagnosticRuntime.get(context).recentForExport(byteLimit = SESSION_BYTES, runId = runId)
        val runtime = Runtime.getRuntime()
        if (runId != null) require(sessions.isNotEmpty()) { "Requested run has no readable diagnostic sessions" }
        val state = TestService.research.value.let { if (runId == null || it.report?.id == runId) it else ResearchStatus() }
        val crashSnapshot = if (runId == null) ReliabilityRuntime.evidence(context).capture() else null
        val optical = if (runId == null && baseline == null) OpticalEvents.read(context) else null
        val timing = if (runId == null && baseline == null) LocalTiming.read(context) else null
        return prepare(DiagnosticRuntime.build(), DiagnosticRuntime.snapshot(context), state,
            sessions, omittedSessions.size, System.currentTimeMillis(), Process.myPid(), runtime.totalMemory() - runtime.freeMemory(),
            context.filesDir.usableSpace, if (runId == null) DiagnosticExport.journal() else "",
            if (runId == null) systemExits(context) else null,
            if (runId == null) readSources(context) else emptyMap(),
            crashSnapshot?.capsules.orEmpty(),
            omittedSessions, baseline, RecoveryMode.enabled(context), journalStatus, writer, runId, excludedEvents,
            if (runId == null && baseline == null) runCatching { ReadinessReportCapture.capture(context, readinessTextContext) }.getOrNull() else null,
            readinessRequested = runId == null && baseline == null, coverageTextContext = readinessTextContext,
            crashStoreCoverage = crashSnapshot?.coverage,
            localTiming = timing?.let { it to it.summary(readinessTextContext) },
            opticalEvents = optical?.let { it to it.summary(readinessTextContext) })
    }

    fun write(target: OutputStream, build: DiagnosticBuild, device: DiagnosticSnapshot, state: ResearchStatus,
              sessions: List<DiagnosticSession>, omittedSessions: Int, capturedAt: Long, pid: Int,
              javaHeapBytes: Long, usableSpace: Long, safeLegacyJournal: String = "", osExits: Map<String, Any>? = null,
              capturedSources: Map<String, Source> = emptyMap(), crashes: List<CrashCapsule> = emptyList(),
              omittedDetails: List<OmittedDiagnosticSession> = emptyList(), baseline: DiagnosticArchiveBaseline? = null,
              safeStartup: Boolean? = null, journalStatus: String? = null, writer: DiagnosticWriterStatus? = null,
              scopedRunId: String? = null, excludedEvents: Map<String, Int> = emptyMap()) =
        prepare(build, device, state, sessions, omittedSessions, capturedAt, pid, javaHeapBytes, usableSpace,
            safeLegacyJournal, osExits, capturedSources, crashes, omittedDetails, baseline, safeStartup,
            journalStatus, writer, scopedRunId, excludedEvents).writeTo(target)

    internal fun prepare(build: DiagnosticBuild, device: DiagnosticSnapshot, state: ResearchStatus,
              sessions: List<DiagnosticSession>, omittedSessions: Int, capturedAt: Long, pid: Int,
              javaHeapBytes: Long, usableSpace: Long, safeLegacyJournal: String = "", osExits: Map<String, Any>? = null,
              capturedSources: Map<String, Source> = emptyMap(), crashes: List<CrashCapsule> = emptyList(),
              omittedDetails: List<OmittedDiagnosticSession> = emptyList(), baseline: DiagnosticArchiveBaseline? = null,
              safeStartup: Boolean? = null, journalStatus: String? = null, writer: DiagnosticWriterStatus? = null,
              scopedRunId: String? = null, excludedEvents: Map<String, Int> = emptyMap(),
              readiness: ReadinessArchiveReport? = null, readinessRequested: Boolean = readiness != null,
              coverageTextContext: Context? = null,
              crashStoreCoverage: CrashStoreCoverage? = null,
              localTiming: Pair<TimingSnapshot, String>? = null,
              opticalEvents: Pair<OpticalSnapshot, String>? = null): PreparedDiagnosticArchive {
        val reportId = UUID.randomUUID().toString()
        val captured = benchmarkUtc(capturedAt)
        val entries = linkedMapOf<String, ByteArray>()
        fun json(path: String, data: Any) { entries[path] = benchmarkJson.toJson(data).toByteArray(Charsets.UTF_8) }
        json("build.json", build)
        json("language/registry.json", mapOf("version" to StrategyArguments.LANGUAGE_VERSION, "core" to build.core,
            "scope" to "PARSER_SYNTAX", "options" to StrategyArguments.languageOptions()))
        json("device.json", device)
        val sessionEvents = sessions.flatMap { session -> session.events.map { session.sessionId to it } }
        val timeline = sessionEvents.sortedWith(compareBy({ it.second.timestampUtc }, { it.first }, { it.second.seq }))
        val exportedEvents = timeline.filterNot { (id, event) -> baseline?.containsEvent(id, event) == true }
        val exportedCrashes = crashes.filterNot { baseline?.containsCrash(it) == true }
        entries["timeline.jsonl"] = exportedEvents.joinToString("\n", postfix = if (exportedEvents.isEmpty()) "" else "\n") { (id, event) ->
            benchmarkJson.toJson(mapOf("sessionId" to id, "event" to event))
        }.toByteArray(Charsets.UTF_8)
        json("reliability/sessions.json", sessions.map { it.copy(events = emptyList()) })
        json("reliability/journal-coverage.json", mapOf(
            "storeStatus" to journalStatus,
            "capturedAtUtc" to captured,
            "scope" to if (scopedRunId == null) "SELECTED_SESSION_FILES" else "SELECTED_RUN_ID",
            "sessionFileBudgetBytes" to SESSION_BYTES,
            "writer" to writer?.let { mapOf("scope" to "CURRENT_PROCESS", "segmentId" to it.segmentId,
                "writeFailuresByReason" to it.failures, "lastFailureUtc" to it.lastFailureUtc) },
            "readableSessions" to sessions.size,
            "indexedSessions" to sessions.size + omittedSessions,
            "omittedSessions" to omittedSessions,
            "omittedByReason" to omittedDetails.groupingBy(OmittedDiagnosticSession::reason).eachCount(),
            "sessions" to sessions.map { session ->
                val excluded = excludedEvents[session.sessionId] ?: 0
                val absent = (session.nextSeq - 1 - session.events.size - excluded).coerceAtLeast(0)
                val cleared = session.events.filter { it.kind == DiagnosticKind.CLEARED }
                    .sumOf { (it.details.completed ?: 0).coerceAtLeast(0).toLong() }
                mapOf("sessionId" to session.sessionId, "eventsRetained" to session.events.size,
                    "missingSequenceSlots" to absent, "retentionOmissions" to session.omittedEvents,
                    "excludedByRunScope" to excluded,
                    "byteLimitOmissions" to session.byteLimitOmissions,
                    "userClearsInRetainedEvents" to cleared,
                    "unattributedSequenceSlots" to (absent - session.omittedEvents - cleared).coerceAtLeast(0L),
                    "lastRetainedUtc" to session.events.lastOrNull()?.timestampUtc)
            }))
        if (osExits != null) json("reliability/process-exits.json", osExits)
        json("reliability/crash-capsules.json", exportedCrashes)
        json("reliability/recovery.json", mapOf("safeStartup" to safeStartup))
        if (safeLegacyJournal.isNotEmpty()) entries["reliability/legacy-journal.txt"] =
            ("status=UNATTRIBUTED_HISTORICAL_BUFFER\n" + safeLegacyJournal).toByteArray(Charsets.UTF_8)
        val report = state.report
        val inProcess = mapOf("running" to state.running, "stopping" to state.stopping,
            "resetting" to state.resetting, "pausing" to state.pausing, "preflighting" to state.preflighting,
            "recovering" to state.recovering, "runId" to report?.id?.takeIf(::isUuid), "phase" to state.phase,
            "outcome" to report?.outcome, "workerPid" to state.workerPid, "activeWorkers" to state.activeWorkers,
            "admittedWorkers" to state.admittedWorkers, "readyWorkers" to state.readyWorkers, "busyWorkers" to state.busyWorkers,
            "workerAdmissionReason" to state.workerAdmissionReason,
            "generation" to state.generation,
            "candidatesChecked" to report?.candidatesChecked, "completedMeasuredProbes" to report?.probesUsed,
            "reservedProbes" to report?.reservedProbes, "stopConfirmed" to state.stopConfirmed,
            "probeAccounting" to report?.probeAccounting(state.liveProgress),
            "liveProgress" to state.liveProgress?.let { live -> mapOf(
                "preparing" to live.preparing, "measuring" to live.measuring, "closing" to live.closing,
                "activeCompleted" to live.activeCompleted, "activePlanned" to live.activePlanned,
                "observedSinceStart" to live.observedSinceStart) },
            "pairedFutilityShadow" to report?.pairedFutilityShadow)
        // The sequence is authoritative within a journal. Wall time can
        // move backwards; only compare UTC across the latest rows of separate journals.
        val terminal = sessions.mapNotNull { session ->
            session.events.asSequence()
                .filter { it.kind == DiagnosticKind.CHECKPOINT && it.details.runId != null && it.details.decision != null }
                .maxByOrNull { it.seq }?.let { session.sessionId to it }
        }.maxWithOrNull(compareBy({ it.second.timestampUtc }, { it.first }, { it.second.seq }))
        val recordedReason = checkpointDiagnosticCode(terminal?.second?.details?.reason)
        val outcomeSource = terminal?.second?.details?.takeIf { it.decision == "INFRASTRUCTURE" }?.let { details ->
            CheckpointOutcomeSource.entries.firstOrNull { it.name == details.stage }?.name
        }
        val finalBatch = terminal?.second?.details?.takeIf {
            outcomeSource == CheckpointOutcomeSource.CAUGHT_EXCEPTION.name && it.faultPlanned != null
        }
        val finalReplyCount = finalBatch?.replyCodes?.values?.sumOf(Int::toLong)
        val caught = terminal?.second?.details?.takeIf {
            outcomeSource == CheckpointOutcomeSource.CAUGHT_EXCEPTION.name && it.exceptionType != null
        }
        // This is where the recorded exception originated, not why a response was missing.
        val appFrame = caught?.causes?.firstOrNull()?.frames?.firstOrNull {
            it.symbol.startsWith("io.github.romanvht.byedpi.")
        }
        // Use the checkpoint's own observation. A previous sibling may have
        // failed for the same reason but must never supply the final evidence.
        val finalLocalControl = terminal?.second?.details?.takeIf {
            it.decision == "INFRASTRUCTURE" && it.reason == "LOCAL_CONTROL_FAILED"
        }?.localControl?.takeUnless { it.matched }
        val finalStandardControl = caught?.standardControl
        // A preceding attempt is context, not evidence that it caused the stop.
        // Count only rows visible in this ZIP, including differential exports.
        val precedingRejectedProbeDetails = terminal?.takeIf {
            finalBatch != null && recordedReason != null
        }?.let { (sessionId, checkpoint) ->
            exportedEvents.asSequence()
                .filter { (id, event) ->
                    id == sessionId && event.seq < checkpoint.seq &&
                        event.details.runId == checkpoint.details.runId &&
                        event.kind == DiagnosticKind.TERMINAL &&
                        event.details.decision == "ATTEMPT_REJECTED" &&
                        event.details.reason == recordedReason
                }
                .flatMap { (_, event) -> event.details.probes.orEmpty().asSequence() }
                .groupingBy { probe ->
                    when (probe.transportDetail) {
                        "PROBE_DEADLINE" -> "PROBE_DEADLINE"
                        "SOCKET_TIMEOUT" -> "SOCKET_TIMEOUT"
                        "UNEXPECTED_EOF" -> "UNEXPECTED_EOF"
                        "IO_ERROR" -> "IO_ERROR"
                        null -> "NOT_RECORDED"
                        else -> "OTHER"
                    }
                }.eachCount().toSortedMap().takeIf { it.isNotEmpty() }
        }
        json("nae/snapshot.json", mapOf("capturedAtUtc" to captured,
            "active" to inProcess.takeIf { state.running },
            "restored" to inProcess.takeIf { !state.running && state.restoredFromDisk },
            "lastInProcessResult" to inProcess.takeIf { !state.running && !state.restoredFromDisk && report != null },
            "lastTerminalInSelectedSessions" to terminal?.let { (sessionId, event) ->
                mapOf("sessionId" to sessionId, "eventId" to event.eventId, "build" to event.build,
                    "capturedAtUtc" to event.timestampUtc, "runId" to event.details.runId, "outcome" to event.details.decision,
                    "measuredProbes" to event.details.completed, "checkpointSaved" to event.details.checkpointSaved,
                    "probeAccounting" to event.details.probeAccounting,
                    "workerStopped" to event.details.workerStopped, "recordedReason" to recordedReason,
                    "outcomeSource" to outcomeSource,
                    "caughtException" to caught?.let {
                        mapOf("type" to it.exceptionType, "firstAppFrame" to appFrame,
                            "caughtRunElapsedMs" to it.boundaryElapsedMs)
                    },
                    "finalBatch" to finalBatch?.let { fault ->
                        mapOf("planned" to fault.faultPlanned, "completed" to fault.faultCompleted,
                            "invalid" to fault.faultInvalid, "stageCounts" to fault.stageCounts,
                            "protocolReplyCount" to finalReplyCount, "recordedStage" to fault.faultStage)
                    },
                    "finalLocalControl" to finalLocalControl,
                    "finalStandardControl" to finalStandardControl,
                    "precedingRejectedProbeDetails" to precedingRejectedProbeDetails)
            }))
        val stopAnalysis = StopAnalysis.project(sessions, exportedEvents)
        val stopEvidence = ResearchStopEvidence.project(sessions, writer) + ("stopAnalysis" to stopAnalysis)
        json("nae/stop-evidence.json", stopEvidence)
        val qualityExperiment = try {
            LocalQualityExperiment.run().also { json(LocalQualityExperiment.PATH, it) }
        } catch (_: Exception) {
            null // An optional self-test must never prevent exporting the journal.
        }
        val scaleIncluded = try {
            json(LocalFunctionalScaleExperiment.PATH, LocalFunctionalScaleExperiment.run())
            true
        } catch (_: Exception) {
            false // The optional demonstration must not block export.
        }
        json("benchmark/registry.json", mapOf("version" to BenchmarkRegistry.VERSION,
            "actions" to BenchmarkCapability.entries.map(BenchmarkCapability::exported)))
        json("device/resources.json", mapOf("capturePid" to pid, "javaHeapUsedBytes" to javaHeapBytes,
            "appStorageUsableBytes" to usableSpace, "scope" to "CAPTURE_PROCESS"))
        fun source(status: String, reason: String, path: String? = null) = mapOf(
            "status" to status, "reason" to reason, "path" to path, "capturedAtUtc" to captured)
        fun events(category: DiagnosticCategory) = if (timeline.any { it.second.category == category }) {
            source("PARTIAL", "BOUNDED_SESSION_WINDOW", "timeline.jsonl")
        } else source("UNAVAILABLE", "NO_EVENTS_IN_CAPTURE_WINDOW")
        val sources = linkedMapOf(
            "nae" to source("PARTIAL", "LIVE_STATE_AND_SESSION_WINDOW", "nae/snapshot.json"),
            "researchStops" to source("PARTIAL", "JOURNAL_BOUNDARIES_NOT_ROOT_CAUSE", "nae/stop-evidence.json"),
            "memory" to source("UNAVAILABLE", "READ_ONLY_MEMORY_COLLECTOR_UNAVAILABLE"),
            "scoring" to events(DiagnosticCategory.SCORING),
            "workers" to events(DiagnosticCategory.ENGINE),
            "vpnSocks" to source("PARTIAL", "CURRENT_STATE_WITHOUT_VERIFIED_ROUTE", "device.json"),
            "network" to events(DiagnosticCategory.NETWORK),
            "dns" to source("UNAVAILABLE", "DNS_COLLECTOR_UNAVAILABLE"),
            "allowlist" to source("UNAVAILABLE", "ALLOWLIST_COLLECTOR_UNAVAILABLE"),
            "benchmark" to source("PARTIAL", "REGISTRY_AND_SESSION_WINDOW", "benchmark/registry.json"),
            "reliability" to source("PARTIAL", "SESSIONS_CRASH_CAPSULES_AND_AVAILABLE_OS_EXIT_METADATA", "reliability/crash-capsules.json"),
            "performance" to source("PARTIAL", "JAVA_HEAP_SNAPSHOT_ONLY", "device/resources.json"),
            "storagePermissions" to source("PARTIAL", "AVAILABLE_STORAGE_ONLY", "device/resources.json"),
        )
        for ((key, capture) in capturedSources) {
            capture.data?.let { json(capture.path, it) }
            sources[key] = source(capture.status, capture.reason, capture.path.takeIf { capture.data != null })
        }
        // A fresh device observation is not evidence for a historical RUN or delta.
        val localReadiness = readiness.takeIf { scopedRunId == null && baseline == null }
        if (scopedRunId == null && baseline == null && readinessRequested) {
            if (localReadiness != null) {
                json(ReadinessArchiveReport.PATH, localReadiness.payload)
                sources["deviceReadiness"] = source("PARTIAL", "LOCAL_READINESS_NOT_SERVICE_FUNCTION", ReadinessArchiveReport.PATH)
            } else sources["deviceReadiness"] = source("UNAVAILABLE", "LOCAL_READINESS_CAPTURE_UNAVAILABLE")
        }
        val timing = localTiming.takeIf { scopedRunId == null && baseline == null }
        if (timing != null) {
            val (snapshot, summary) = timing
            json(LocalTiming.PATH, snapshot.payload(summary))
            sources["localTiming"] = source(if (snapshot.status == "MEASURED") "PARTIAL" else "UNAVAILABLE",
                "LOCAL_CALLBACK_TIMING_ONLY", LocalTiming.PATH)
        }
        val optical = opticalEvents.takeIf { scopedRunId == null && baseline == null }
        if (optical != null) {
            val (snapshot, summary) = optical
            json(OpticalEvents.PATH, snapshot.payload(summary))
            sources["opticalEvents"] = source(if (snapshot.status == "MEASURED") "PARTIAL" else "UNAVAILABLE",
                "LOCAL_DRAW_CALLS_ONLY", OpticalEvents.PATH)
        }
        val previewSources = sources.map { (name, value) ->
            DiagnosticPreviewSource(name, value.getValue("status").orEmpty(),
                value.getValue("reason").orEmpty(), value["path"])
        }
        // Scope this new summary to FULL, not a historical RUN or a differential window.
        val coverage = if (scopedRunId == null && baseline == null) DiagnosticEvidenceCoverage.capture(
            sessions, omittedSessions, exportedEvents.size,
            exportedEvents.count { (_, event) -> event.kind == DiagnosticKind.CHECKPOINT &&
                event.details.runId != null && event.details.decision != null },
            exportedCrashes.size, state.running, journalStatus, writer, previewSources, crashStoreCoverage) else null
        val coverageSummary = coverage?.summary(coverageTextContext)
        val omissions = omittedDetails.groupingBy(OmittedDiagnosticSession::reason).eachCount()
        entries["ANALYSIS.md"] = buildString {
            appendLine("# NetEvolve diagnostics")
            appendLine()
            appendLine("Report $reportId · $captured · Build ${build.versionCode}")
            timing?.let {
                appendLine()
                appendLine(it.second)
            }
            optical?.let {
                appendLine()
                appendLine(it.second)
            }
            if (coverageSummary != null) {
                appendLine()
                appendLine(coverageSummary)
                appendLine()
            }
            appendLine("Exported ${exportedEvents.size} events from ${sessions.size} sessions. Sessions omitted or unreadable: $omittedSessions.")
            if (omissions.isNotEmpty()) appendLine("Omissions by reason: $omissions. For byte-budget omissions, open Diagnostic Sessions and export the selected session or its linked run.")
            if (scopedRunId != null) appendLine("Scoped to run $scopedRunId. Unreadable files may belong to other runs.")
            if (baseline != null) appendLine("Compared event and crash identities with full report ${baseline.reportId}. Other source snapshots are current.")
            if (stopAnalysis != null) appendLine(StopAnalysis.markdown(stopAnalysis))
            appendLine("Event loss reported by selected sessions: ${sessions.sumOf { it.omittedEvents }}.")
            appendLine("Exported Java/Kotlin fatal events: ${exportedCrashes.size}. See reliability/crash-capsules.json.")
            appendLine("Route attestation: ${device.routeUnknownReason ?: "SEE_DEVICE_SNAPSHOT"}.")
            val lastCheckpoint = terminal?.second?.details
            if (lastCheckpoint == null) {
                appendLine("Run outcome: no checkpoint recorded in selected sessions.")
            } else {
                appendLine("Run outcome at last checkpoint: " +
                    (checkpointDiagnosticCode(lastCheckpoint.decision) ?: "unavailable") + ".")
                val progress = when (lastCheckpoint.checkpointSaved) {
                    true -> "saved"
                    false -> "not saved"
                    null -> "not recorded"
                }
                appendLine("Progress at last checkpoint: $progress.")
                if (outcomeSource != null) appendLine("Outcome source: $outcomeSource (not a root cause).")
                if (caught != null) {
                    appendLine("Caught exception type: ${caught.exceptionType}.")
                    if (appFrame != null) appendLine("First app frame: ${appFrame.symbol}${appFrame.line?.let { ":$it" }.orEmpty()}.")
                    caught.boundaryElapsedMs?.let { appendLine("Exception caught at ${it} ms since run start.") }
                }
                if (finalLocalControl != null) {
                    appendLine("Final local control: ${checkpointDiagnosticCode(finalLocalControl.endpointState) ?: "unknown"}; " +
                        "request shape ${checkpointDiagnosticCode(finalLocalControl.requestShape) ?: "not recorded"}; " +
                        "endpoint received ${finalLocalControl.endpointRxBytes?.toString() ?: "unknown"} bytes; " +
                        "client received ${finalLocalControl.clientRxBytes} bytes.")
                    finalLocalControl.receivedStartLine?.let { received ->
                        appendLine("Loopback start line: write returned " +
                            "${finalLocalControl.writtenStartLine?.name ?: "not recorded"}; receiver $received. " +
                            "Categories only; origin of the difference not inferred.")
                    }
                    finalLocalControl.builtinTemplate?.let { template ->
                        appendLine("Rejected loopback native sample: $template; write returned " +
                            "${finalLocalControl.writtenStartLine?.name ?: "not recorded"}. Origin not inferred.")
                    }
                    finalLocalControl.readOrder?.let { order ->
                        appendLine("Loopback complete-read order: ${order.name}. This does not identify a socket or sender.")
                    }
                    if (finalLocalControl.mismatchWitness != null && finalLocalControl.mismatchTarget != null) {
                        appendLine("Rejected loopback envelope: witness ${finalLocalControl.mismatchWitness.name}; " +
                            "target marker ${finalLocalControl.mismatchTarget.name}. This does not identify a cause.")
                    }
                }
                finalStandardControl?.let { control ->
                    fun render(attempt: DiagnosticControlAttempt): String =
                        "${attempt.pathStage ?: "unknown stage"}, " +
                            "last direct step ${attempt.lastDirectStep?.name ?: "not recorded"}, " +
                            "${attempt.elapsedMs ?: "unknown"} / ${attempt.deadlineMs ?: "unknown"} ms, " +
                            "${attempt.reason ?: attempt.failure ?: "unknown reason"}"
                    appendLine("Final standard control: ${control.phase ?: "unknown phase"} / " +
                        "${control.boundary} / ${control.path} / ${control.endpoint}.")
                    appendLine("Initial: ${render(control.initial)}.")
                    control.retry?.let { appendLine("Retry: ${render(it)}.") }
                    control.retryWithoutProbeReason?.let { appendLine("Retry had no measured probe ($it).") }
                    appendLine("Last direct step is an application observation, not a root cause.")
                }
                if (finalStandardControl == null && recordedReason?.startsWith("STANDARD_CONTROL_") == true) {
                    appendLine("Final standard control detail: not recorded at the checkpoint.")
                }
                if (finalBatch != null) {
                    appendLine("Final failed batch: ${finalBatch.faultInvalid ?: "unknown"} invalid / " +
                        "${finalBatch.faultCompleted ?: "unknown"} completed; ${finalBatch.faultPlanned} planned.")
                    finalBatch.faultStage?.let { appendLine("Final fault stage: $it.") }
                    appendLine("Protocol replies recorded for final batch: ${finalReplyCount ?: "not recorded"}.")
                    if (precedingRejectedProbeDetails != null) {
                        val counts = precedingRejectedProbeDetails.entries.joinToString(", ") { (code, count) -> "$code=$count" }
                        appendLine("Earlier rejected probe rows in this export (context only): $counts.")
                    }
                }
            }
            appendLine(if (recordedReason == null) "Root cause: unknown."
                else "Reason recorded at last checkpoint: $recordedReason. Root cause not inferred.")
            appendLine("Run interruptions and evidence gaps: nae/stop-evidence.json. " +
                "A missing close or a changed writer does not prove a crash.")
            if (localReadiness != null && readinessRequested) {
                appendLine()
                appendLine(localReadiness.summary)
                appendLine("See " + ReadinessArchiveReport.PATH + " for the corresponding observations.")
            } else if (scopedRunId == null && baseline == null && readinessRequested) {
                appendLine("Local readiness: capture unavailable; no settings or service outcome inferred.")
            }
            appendLine(LocalQualityExperiment.summary(qualityExperiment))
            if (scaleIncluded) appendLine("Шкала 0–100%: только локальные примеры, реальные замеры не оценены. " +
                LocalFunctionalScaleExperiment.PATH)
            appendLine("See timeline.jsonl for events and manifest.json for source coverage.")
        }.toByteArray(Charsets.UTF_8)
        val files = entries.map { (path, data) -> mapOf("path" to path, "sizeBytes" to data.size, "sha256" to data.benchmarkHash()) }
        json("manifest.json", mapOf("schemaVersion" to 3, "reportId" to reportId, "capturedAtUtc" to captured,
            "mode" to when {
                scopedRunId != null -> "RUN"
                baseline == null -> "FULL"
                else -> "DIFFERENTIAL"
            }, "scopedRunId" to scopedRunId, "baseReportId" to baseline?.reportId,
            "baseMatch" to if (baseline == null) null else "EXACT_EVENT_ID_AND_PAYLOAD",
            "matchingEventsOmitted" to (timeline.size - exportedEvents.size),
            "matchingCrashesOmitted" to (crashes.size - exportedCrashes.size),
            "build" to build, "capture" to "READ_ONLY_BOUNDED_WINDOW", "omittedSessions" to omittedSessions,
            "omittedSessionDetails" to omittedDetails.take(128), "omittedSessionDetailsTruncated" to (omittedDetails.size > 128),
            "sources" to sources, "files" to files) +
            (if (coverage != null && coverageSummary != null) mapOf("evidenceCoverage" to coverage.payload(coverageSummary))
                else emptyMap()) +
            (if (timing != null) mapOf("localTiming" to mapOf("summary" to timing.second,
                "status" to timing.first.status, "freshness" to timing.first.freshness,
                "captureId" to timing.first.captureId, "path" to LocalTiming.PATH))
                else emptyMap()) +
            (if (optical != null) mapOf("opticalEvents" to optical.first.metadata(optical.second))
                else emptyMap()))
        entries["SHA256SUMS.txt"] = entries.entries.joinToString("\n", postfix = "\n") { (name, data) ->
            "${data.benchmarkHash()}  $name"
        }.toByteArray(Charsets.UTF_8)
        return PreparedDiagnosticArchive(entries, captured, sessions.size, omittedSessions, exportedEvents.size,
            previewSources, localReadiness?.summary.takeIf { readinessRequested }, coverageSummary, timing?.second, optical?.second)
    }


    private fun isUuid(id: String) = runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)

    private fun readSources(context: Context): Map<String, Source> {
        val memory = capture("memory/summary.json") { AdaptiveMemoryStore(context).readExistingEvidenceSummary() }
        val dns = capture("dns/summary.json") {
            val current = DnsRunEvidence.current
            val stored = readJson(context, DNS_BENCHMARK_HISTORY_FILE, Array<DnsBenchmarkRun>::class.java)?.take(3)?.map { run ->
                val summary = DnsSummary.measured(run.observations)
                val execution = if (run.status == DnsRunStatus.RUNNING) {
                    if (current?.startedAtMs == run.timestamp) current.execution.name else "UNCLOSED_CHECKPOINT_UNKNOWN"
                } else run.status.name
                mapOf("timestampUtc" to benchmarkUtc(run.timestamp), "recordedExecution" to run.status, "execution" to execution,
                    "measured" to summary.measurements.size, "responses" to summary.protocolResponses,
                    "addressResponses" to summary.addresses.size, "latency" to summary.latency)
            }
            if (current == null && stored == null) null else mapOf("inProcess" to current, "persisted" to stored)
        }
        val allowlist = capture("allowlist/summary.json") {
            readJson(context, LAST_ALLOWLIST_FILE, DiagnosticRun::class.java)?.let { run ->
                mapOf("startedAtUtc" to benchmarkUtc(run.startedAt), "execution" to run.exit,
                    "verdict" to classifyAllowlist(run), "classifierVersion" to run.classifierVersion,
                    "presetVersion" to run.presetVersion, "expected" to run.expectedCount,
                    "observed" to run.samples.size, "transport" to run.route.transport)
            }
        }
        val uiSamples = DashboardTiming.snapshot()
        val ui = if (uiSamples.isEmpty()) Source("UNAVAILABLE", "NO_CURRENT_PROCESS_UI_SAMPLES", "ui/navigation.json")
        else Source("PARTIAL", "CURRENT_PROCESS_CALLBACK_AND_PRE_DRAW_TIMING_NOT_FRAME_PRESENTATION",
            "ui/navigation.json", mapOf("scope" to "CURRENT_PROCESS", "samples" to uiSamples,
                "limit" to DashboardTiming.LIMIT))
        return mapOf("memory" to memory, "dns" to dns, "allowlist" to allowlist, "uiNavigation" to ui)
    }

    private fun capture(path: String, read: () -> Any?): Source = try {
        read()?.let { Source("PARTIAL", "BOUNDED_AGGREGATE_WITHOUT_PRIVATE_INPUT", path, it) }
            ?: Source("UNAVAILABLE", "NO_STORED_DATA", path)
    } catch (_: Exception) {
        Source("UNAVAILABLE", "SOURCE_UNREADABLE_OR_OVER_BUDGET", path)
    }

    private fun <T> readJson(context: Context, name: String, type: Class<T>): T? {
        val file = File(context.filesDir, name)
        if (!file.isFile) return null
        check(file.length() in 1..SOURCE_FILE_LIMIT)
        return file.bufferedReader(Charsets.UTF_8).use { benchmarkJson.fromJson(it, type) }
    }

    private fun systemExits(context: Context): Map<String, Any> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return mapOf("status" to "ANDROID_API_BELOW_30")
        return try {
            mapOf("status" to "ANDROID_HISTORY", "buildAttribution" to "PER_RECORD_IF_PROCESS_SUMMARY_AVAILABLE", "records" to readSystemExits(context))
        } catch (_: RuntimeException) {
            mapOf("status" to "ANDROID_HISTORY_UNAVAILABLE")
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun readSystemExits(context: Context): List<Map<String, Any?>> =
        context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(context.packageName, 0, 20)
            .map { exit -> mapOf("pid" to exit.pid, "reasonCode" to exit.reason, "statusCode" to exit.status,
                "timestampUtc" to benchmarkUtc(exit.timestamp), "pssKiB" to exit.pss.takeIf { it > 0L },
                "processRole" to ReliabilityRuntime.processRole(context.packageName, exit.processName),
                "processSummary" to ReliabilityRuntime.decodeProcessSummary(exit.processStateSummary)) }
}

private val checkpointDiagnosticPattern = Regex("[A-Z][A-Z0-9_]{0,63}")

internal fun checkpointDiagnosticCode(value: String?): String? =
    value?.takeIf(checkpointDiagnosticPattern::matches)


internal enum class CheckpointOutcomeSource {
    REPORTED_OUTCOME,
    NO_REPORTED_OUTCOME,
    CAUGHT_EXCEPTION,
}
