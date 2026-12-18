package io.github.romanvht.byedpi.diagnostics

import androidx.annotation.Keep
import io.github.romanvht.byedpi.lab.ResearchSocketTiming
import io.github.romanvht.byedpi.lab.ResearchProbeAccounting
import io.github.romanvht.byedpi.benchmark.benchmarkJson
import io.github.romanvht.byedpi.benchmark.benchmarkHash
import io.github.romanvht.byedpi.benchmark.benchmarkUtc
import io.github.romanvht.byedpi.benchmark.writeAtomic
import java.io.File
import java.io.IOException
import java.util.UUID

internal enum class DiagnosticOrigin { APP, RESEARCH, BENCHMARK }
internal enum class DiagnosticCategory { GENERAL, EXCEPTION, NETWORK, ENGINE, SCORING, MEMORY, PERFORMANCE, VPN }
internal enum class DiagnosticLevel { NORMAL, DETAILED, RESEARCH }
internal enum class DiagnosticKind {
    OPENED, CLOSED, USER_MARKER, CLEARED, RUN_STATE, ATTEMPT, WORKER_READY, PREFLIGHT, BATCH, RECOVERY,
    TERMINAL, CLEANUP, CHECKPOINT, DEPENDENCY_UNAVAILABLE,
}

@Keep
internal data class DiagnosticBuild(val versionName: String, val versionCode: Int, val commit: String?,
    val core: String, val scoring: Int, val memory: Int, val language: Int? = null,
    val debug: Boolean? = null)

@Keep
internal data class DiagnosticSnapshot(val network: String, val mode: String?, val connected: Boolean?,
    val researchRunning: Boolean, val model: String? = null, val api: Int? = null, val abi: String? = null,
    val routeVerified: Boolean = false, val routeUnknownReason: String? = "NO_ROUTE_ATTESTATION")

@Keep
internal data class DiagnosticProbe(val probeId: String, val stage: String?, val socksCode: Int?,
    val elapsedMs: Long?, val responseCode: Int?, val outcome: String, val resourceId: String? = null,
    val plannedOrdinal: Int? = null, val completionOrdinal: Int? = null, val repeatOrdinal: Int? = null,
    val deadlineMs: Int? = null, val transportDetail: String? = null,
    val resourceOrdinal: Int? = null, val executionTiming: ResearchSocketTiming? = null,
    val contentContractId: String? = null, val contentOutcome: String? = null, val contentCheck: String? = null)

/** Local loopback control metadata only; never export the request, nonce,
 * endpoint address, response body or candidate command. */
@Keep
internal data class DiagnosticLocalControl(
    val endpointState: String, val matched: Boolean, val endpointRxBytes: Int?,
    val endpointTxBytes: Int?, val endpointError: String?, val clientRxBytes: Int,
    val retryEligible: Boolean,
    val requestShape: String? = null,
    val mismatchWitness: io.github.romanvht.byedpi.lab.LocalControlWitnessEvidence? = null,
    val mismatchTarget: io.github.romanvht.byedpi.lab.LocalControlTargetEvidence? = null,
    val writtenStartLine: io.github.romanvht.byedpi.lab.LocalControlStartLine? = null,
    val receivedStartLine: io.github.romanvht.byedpi.lab.LocalControlStartLine? = null,
    val builtinTemplate: io.github.romanvht.byedpi.lab.LocalControlTemplateEvidence? = null,
    val readOrder: io.github.romanvht.byedpi.lab.LocalControlReadOrder? = null,
)

/** Only fixed transport categories and bounded numeric evidence; no endpoint content. */
@Keep
internal data class DiagnosticControlAttempt(
    val pathStage: String?, val lastDirectStep: io.github.romanvht.byedpi.lab.DirectControlStep?,
    val elapsedMs: Long?, val deadlineMs: Int?, val failure: String?, val reason: String?,
    val statusCode: Int?, val receivedBytes: Int?, val timing: ResearchSocketTiming?,
)

@Keep
internal data class DiagnosticStandardControl(
    val boundary: String, val path: String, val endpoint: String, val phase: String?,
    val initial: DiagnosticControlAttempt, val retry: DiagnosticControlAttempt? = null,
    val retryWithoutProbeReason: String? = null,
)

@Keep
internal data class DiagnosticFrame(val symbol: String, val line: Int?)

@Keep
internal data class DiagnosticCause(val type: String, val frames: List<DiagnosticFrame>, val omittedFrames: Int)

internal fun Throwable.diagnosticCauses(): List<DiagnosticCause> = generateSequence(this) { it.cause }
    .take(4).map { cause ->
        val frames = cause.stackTrace
        DiagnosticCause(cause.javaClass.name, frames.take(24).map {
            DiagnosticFrame("${it.className}.${it.methodName}", it.lineNumber.takeIf { number -> number > 0 })
        }, (frames.size - 24).coerceAtLeast(0))
    }.toList()

@Keep
internal data class DiagnosticDetails(
    val runId: String? = null, val contextId: String? = null, val stepId: String? = null,
    val candidateId: String? = null, val attemptId: String? = null, val workerId: String? = null,
    val pid: Int? = null, val phase: String? = null, val stage: String? = null, val decision: String? = null,
    val reason: String? = null, val planned: Int? = null, val completed: Int? = null,
    val valid: Int? = null, val successful: Int? = null, val invalid: Int? = null, val retry: Int? = null,
    val stageCounts: Map<String, Int>? = null, val replyCodes: Map<Int, Int>? = null,
    val httpCodes: Map<Int, Int>? = null,
    val checkpointSaved: Boolean? = null, val workerStopped: Boolean? = null,
    val exceptionType: String? = null, val exceptionData: String? = null,
    val probes: List<DiagnosticProbe>? = null, val omittedProbeRecords: Int? = null,
    val causes: List<DiagnosticCause>? = null,
    // Input to cumulative research totals, not stored in every timeline event.
    val resourceCounts: List<DiagnosticResourceCounts>? = null,
    // elapsedRealtime minus uptime delta, system-wide deep-sleep duration
    // during the current research only; absent in historical journals.
    val cpuSuspendSinceRunStartMs: Long? = null,
    val localControl: DiagnosticLocalControl? = null,
    // Terminal counts describe target observations. Preserve the original
    // fault scope separately, e.g. one failed local control with zero targets.
    val faultPlanned: Int? = null, val faultCompleted: Int? = null, val faultInvalid: Int? = null,
    // Actual run-relative boundary before journal IO; event elapsedMs is append time.
    val boundaryElapsedMs: Long? = null,
    val probeAccounting: ResearchProbeAccounting? = null,
    val faultStage: String? = null,
    val standardControl: DiagnosticStandardControl? = null,
    val batchTiming: DiagnosticBatchTiming? = null,
)

@Keep
internal data class DiagnosticEvent(
    val eventId: String, val seq: Int, val timestampUtc: String, val elapsedMs: Long,
    val category: DiagnosticCategory, val kind: DiagnosticKind, val details: DiagnosticDetails,
    val build: DiagnosticBuild? = null, val segmentId: String? = null,
)

@Keep
internal data class DiagnosticSession(
    val schemaVersion: Int, val sessionId: String, val origin: DiagnosticOrigin, val ownerSegment: String,
    val build: DiagnosticBuild, val relatedRunId: String?, val openedAt: String, val elapsedStart: Long,
    val startSnapshot: DiagnosticSnapshot, val level: DiagnosticLevel,
    val closedAt: String? = null, val endSnapshot: DiagnosticSnapshot? = null,
    val events: List<DiagnosticEvent> = emptyList(), val nextSeq: Int = 1, val omittedEvents: Int = 0,
    val protected: Boolean = origin != DiagnosticOrigin.APP,
    val byteLimitOmissions: Int = 0,
    val stagedAppSession: Boolean = false,
    // Null for historical journals: never reconstruct full-run totals from a retained window.
    val researchTotals: DiagnosticResearchTotals? = null,
    val ownerPid: Int? = null,
)

internal data class DiagnosticSelection(val categories: Set<DiagnosticCategory>, val events: Int, val bytes: Int,
    val fromUtc: String?, val toUtc: String?, val protected: Boolean)

internal data class DiagnosticArchiveDeletion(val sessionId: String, val size: Int, val sha256: String)
internal data class DiagnosticHistoryCleanup(val removed: Int, val retained: Int, val blocked: Boolean)

internal val DiagnosticSession.canDeleteArchive: Boolean
    get() = origin == DiagnosticOrigin.APP && closedAt != null && !stagedAppSession && !protected &&
        events.none { it.category == DiagnosticCategory.EXCEPTION || it.kind == DiagnosticKind.DEPENDENCY_UNAVAILABLE }

@Keep internal data class OmittedDiagnosticSession(val sessionId: String?, val reason: String)

internal data class DiagnosticSessionWindow(
    val rows: List<DiagnosticSession>, val omitted: List<OmittedDiagnosticSession>, val storeStatus: String,
    val writer: DiagnosticWriterStatus,
    val excludedEvents: Map<String, Int> = emptyMap(),
)

internal data class DiagnosticWriterStatus(
    val segmentId: String, val failures: Map<String, Long>, val lastFailureUtc: String?,
)

/** One writer process, immutable operation IDs and an atomic checkpoint per session. */
internal class DiagnosticSessions(
    private val directory: File,
    private val build: DiagnosticBuild,
    private val wall: () -> Long,
    private val monotonic: () -> Long,
    private val operationState: () -> DiagnosticSnapshot,
    private val owner: String = UUID.randomUUID().toString(),
) {
    private val writeFailures = mutableMapOf<String, Long>()
    private var lastWriteFailureUtc: String? = null
    private val appPointer get() = File(directory, "active-app")

    @Keep
    private data class AppPointer(val currentId: String, val previousId: String, val reason: String)

    @Synchronized fun current(): DiagnosticSession {
        val pointer = readPointer()
        val existing = if (pointer == null) history().firstOrNull { it.origin == DiagnosticOrigin.APP && it.closedAt == null }
            else readRaw(pointer.currentId)?.takeIf { it.origin == DiagnosticOrigin.APP && it.closedAt == null }
                ?: throw IOException("Current diagnostic session unavailable")
        if (existing != null && existing.build == build && existing.ownerSegment == owner) return existing
        if (existing != null) {
            val reason = if (existing.build != build) "BUILD_CHANGED" else "PROCESS_RESTARTED"
            return rotateApp(existing, existing.level, reason)
        }
        return begin(DiagnosticOrigin.APP)
    }

    @Synchronized fun openNew(level: DiagnosticLevel = DiagnosticLevel.NORMAL): DiagnosticSession {
        return rotateApp(current(), level, "ROLLOVER")
    }

    private fun rotateApp(previous: DiagnosticSession, level: DiagnosticLevel, reason: String): DiagnosticSession {
        // Finish a deferred archive before replacing the sole durable pointer that records it.
        readPointer()?.let(::archivePreviousAppSession)
        val next = save(initial(DiagnosticOrigin.APP, null, level, UUID.randomUUID().toString()).copy(stagedAppSession = true))
        val pointer = AppPointer(next.sessionId, previous.sessionId, reason)
        try {
            writeAtomic(appPointer, benchmarkJson.toJson(pointer).toByteArray())
        } catch (error: Exception) {
            recordWriteFailure("APP_ROTATION_COMMIT_FAILED")
            File(directory, "${next.sessionId}.json").delete()
            throw error
        }
        // The pointer commits the switch even if materializing the archive fails.
        runCatching { archivePreviousAppSession(pointer) }
        return next
    }

    private fun archivePreviousAppSession(pointer: AppPointer) {
        val previous = readRaw(pointer.previousId) ?: return
        if (previous.closedAt != null && !previous.stagedAppSession) return
        val successor = readRaw(pointer.currentId) ?: throw IOException("Diagnostic rollover successor unavailable")
        val archived = previous.copy(closedAt = successor.openedAt,
            endSnapshot = successor.startSnapshot.takeIf { previous.ownerSegment == successor.ownerSegment },
            stagedAppSession = false)
        save(archived.add(DiagnosticCategory.GENERAL, DiagnosticKind.CLOSED, DiagnosticDetails(reason = pointer.reason),
            monotonicSegmentValid = previous.ownerSegment == owner))
    }

    private fun readPointer(): AppPointer? {
        if (!appPointer.exists()) return null
        if (appPointer.length() !in 1..512) throw IOException("Invalid diagnostic session pointer")
        return runCatching { benchmarkJson.fromJson(appPointer.readText(), AppPointer::class.java) }.getOrNull()
            ?.takeIf { isId(it.currentId) && isId(it.previousId) && it.previousId != it.currentId &&
                it.reason in setOf("ROLLOVER", "BUILD_CHANGED", "PROCESS_RESTARTED") }
            ?: throw IOException("Invalid diagnostic session pointer")
    }

    @Synchronized fun begin(origin: DiagnosticOrigin, relatedRunId: String? = null,
                            level: DiagnosticLevel = DiagnosticLevel.NORMAL,
                            sessionId: String = UUID.randomUUID().toString(),
                            ownerPid: Int? = null): DiagnosticSession {
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            recordWriteFailure("DIRECTORY_UNAVAILABLE")
            throw IOException("Diagnostic journal directory unavailable")
        }
        require(isId(sessionId) && !File(directory, "$sessionId.json").exists())
        return save(initial(origin, relatedRunId, level, sessionId).copy(ownerPid = ownerPid?.takeIf { it > 0 }))
    }

    private fun initial(origin: DiagnosticOrigin, relatedRunId: String?, level: DiagnosticLevel, sessionId: String) =
        DiagnosticSession(1, sessionId, origin, owner, build, safe(relatedRunId),
            benchmarkUtc(wall()), monotonic(), operationState(), level,
            researchTotals = DiagnosticResearchTotals().takeIf { origin == DiagnosticOrigin.RESEARCH })
            .add(DiagnosticCategory.GENERAL, DiagnosticKind.OPENED, DiagnosticDetails(runId = safe(relatedRunId)))

    @Synchronized fun close(id: String, reason: String = "FINISHED", endResearchRunning: Boolean? = null): DiagnosticSession? {
        val session = read(id) ?: return null
        if (session.closedAt != null || session.ownerSegment != owner) return session
        val end = operationState().let { if (endResearchRunning == null) it else it.copy(researchRunning = endResearchRunning) }
        val updated = session.copy(closedAt = benchmarkUtc(wall()), endSnapshot = end, stagedAppSession = false)
            .add(DiagnosticCategory.GENERAL, DiagnosticKind.CLOSED, DiagnosticDetails(reason = safe(reason)))
        return save(updated)
    }

    @Synchronized fun append(id: String, category: DiagnosticCategory, kind: DiagnosticKind, details: DiagnosticDetails): Boolean {
        val session = read(id) ?: return false
        if (session.closedAt != null || session.ownerSegment != owner) return false
        fun safeAttempt(attempt: DiagnosticControlAttempt) = attempt.copy(
            pathStage = safe(attempt.pathStage), elapsedMs = attempt.elapsedMs?.takeIf { it >= 0 },
            deadlineMs = attempt.deadlineMs?.takeIf { it in 1..60_000 },
            failure = safe(attempt.failure), reason = safe(attempt.reason),
            statusCode = attempt.statusCode?.takeIf { it in 100..599 },
            receivedBytes = attempt.receivedBytes?.takeIf { it >= 0 })
        val sanitized = details.copy(
            standardControl = details.standardControl?.let { control ->
                control.copy(boundary = safe(control.boundary) ?: "UNKNOWN",
                    path = safe(control.path) ?: "UNKNOWN", endpoint = safe(control.endpoint) ?: "UNKNOWN",
                    phase = safe(control.phase), initial = safeAttempt(control.initial),
                    retry = control.retry?.let(::safeAttempt),
                    retryWithoutProbeReason = safe(control.retryWithoutProbeReason))
            },
            runId = safe(details.runId), contextId = safe(details.contextId), stepId = safe(details.stepId),
            candidateId = safe(details.candidateId), attemptId = safe(details.attemptId), workerId = safe(details.workerId),
            phase = safe(details.phase), stage = safe(details.stage), decision = safe(details.decision), reason = safe(details.reason),
            stageCounts = details.stageCounts?.filterKeys { safe(it) != null }?.entries?.take(24)?.associate { it.toPair() },
            replyCodes = details.replyCodes?.filterKeys { it in 0..255 }?.entries?.take(32)?.associate { it.toPair() },
            httpCodes = details.httpCodes?.filterKeys { it in 100..599 }?.entries?.take(32)?.associate { it.toPair() },
            exceptionType = safe(details.exceptionType), exceptionData = safe(details.exceptionData),
            faultStage = safe(details.faultStage),
            cpuSuspendSinceRunStartMs = details.cpuSuspendSinceRunStartMs?.takeIf { it >= 0 },
            boundaryElapsedMs = details.boundaryElapsedMs?.takeIf { it >= 0 },
            localControl = details.localControl?.let { control ->
                control.copy(endpointState = safe(control.endpointState) ?: "UNKNOWN",
                    endpointRxBytes = control.endpointRxBytes?.takeIf { it in 0..2048 },
                    endpointTxBytes = control.endpointTxBytes?.takeIf { it in 0..65536 },
                    endpointError = safe(control.endpointError),
                    clientRxBytes = control.clientRxBytes.coerceIn(0, 65536),
                    requestShape = safe(control.requestShape))
            },
            causes = details.causes?.take(4)?.mapNotNull { cause ->
                val type = cause.type.takeIf(::safeSymbol) ?: return@mapNotNull null
                val frames = cause.frames.take(24).filter { safeSymbol(it.symbol) }
                cause.copy(type = type, frames = frames, omittedFrames = cause.omittedFrames + cause.frames.size - frames.size)
            },
            probes = details.probes?.take(24)?.mapNotNull { probe ->
                val probeId = safe(probe.probeId) ?: return@mapNotNull null
                probe.copy(probeId = probeId, stage = safe(probe.stage),
                    outcome = safe(probe.outcome) ?: "UNKNOWN", resourceId = safe(probe.resourceId),
                    transportDetail = safe(probe.transportDetail),
                    contentContractId = safe(probe.contentContractId), contentOutcome = safe(probe.contentOutcome),
                    contentCheck = safe(probe.contentCheck),
                    resourceOrdinal = probe.resourceOrdinal?.takeIf { it in 1..DIAGNOSTIC_RESOURCE_LIMIT })
            },
        )
        save(session.add(category, kind, sanitized))
        return true
    }

    @Synchronized fun history(): List<DiagnosticSession> =
        directory.listFiles().orEmpty().filter { it.extension == "json" }.mapNotNull { read(it.nameWithoutExtension) }
            .sortedByDescending(DiagnosticSession::openedAt)

    @Synchronized fun recentForExport(limit: Int = Int.MAX_VALUE, byteLimit: Long, runId: String? = null): DiagnosticSessionWindow {
        require(runId == null || isId(runId))
        val listed = try { directory.listFiles() } catch (_: SecurityException) { return unavailableWindow("UNREADABLE") }
        if (listed == null) return unavailableWindow(if (directory.exists()) "UNREADABLE" else "NOT_PRESENT")
        val files = listed.filter { it.extension == "json" }.sortedByDescending(File::lastModified)
        var remaining = byteLimit
        val omitted = mutableListOf<OmittedDiagnosticSession>()
        val rows = mutableListOf<DiagnosticSession>()
        val excluded = mutableMapOf<String, Int>()
        for (file in files) {
            val id = file.nameWithoutExtension.takeIf(::isId)
            val bytes = file.length()
            val scoped = if (runId != null && id != null && bytes in 1..FILE_LIMIT.toLong()) read(id) else null
            // Unreadable files remain visible as omissions because their run membership is unknown.
            if (scoped != null && scoped.relatedRunId != runId && scoped.events.none { it.details.runId == runId }) continue
            val reason = when {
                id == null || bytes !in 1..FILE_LIMIT.toLong() || runId != null && scoped == null -> "UNREADABLE_OR_INVALID"
                rows.size >= limit -> "SESSION_COUNT_LIMIT"
                bytes > remaining -> "SESSION_BYTE_LIMIT"
                else -> {
                    val session = scoped ?: read(id)
                    if (session != null) {
                        remaining -= bytes
                        if (runId == null) rows.add(session) else {
                            val ownSession = session.relatedRunId == runId
                            val events = session.events.filter {
                                it.details.runId == runId || ownSession && it.details.runId == null
                            }
                            if (ownSession && events.size == session.events.size) rows.add(session)
                            else {
                                excluded[session.sessionId] = session.events.size - events.size
                                // No attribution of cumulative whole-session counters to a filtered run.
                                rows.add(session.copy(events = events, researchTotals = null))
                            }
                        }
                        continue
                    }
                    "UNREADABLE_OR_INVALID"
                }
            }
            omitted.add(OmittedDiagnosticSession(id, reason))
        }
        return DiagnosticSessionWindow(rows, omitted, "READABLE", writerStatus(), excluded)
    }

    private fun unavailableWindow(status: String) = DiagnosticSessionWindow(emptyList(), emptyList(), status, writerStatus())

    private fun writerStatus() = DiagnosticWriterStatus(owner, writeFailures.toMap(), lastWriteFailureUtc)

    @Synchronized fun read(id: String): DiagnosticSession? {
        val raw = readRaw(id) ?: return null
        if (raw.origin != DiagnosticOrigin.APP || raw.closedAt != null && !raw.stagedAppSession) return raw
        val pointer = try { readPointer() } catch (_: IOException) { return null }
        if (pointer?.previousId == id) {
            val successor = readRaw(pointer.currentId) ?: return null
            return raw.copy(closedAt = successor.openedAt,
                endSnapshot = successor.startSnapshot.takeIf { raw.ownerSegment == successor.ownerSegment })
        }
        return raw.takeIf { !it.stagedAppSession || pointer?.currentId == id }
    }

    private fun readRaw(id: String): DiagnosticSession? {
        if (!isId(id)) return null
        val file = File(directory, "$id.json")
        if (file.length() !in 1..FILE_LIMIT.toLong()) return null
        return runCatching { file.reader(Charsets.UTF_8).use {
            benchmarkJson.fromJson(it, DiagnosticSession::class.java)
        } }.getOrNull()?.takeIf { it.sessionId == id && it.schemaVersion == 1 && it.isReadable() }
    }

    private fun DiagnosticSession.isReadable(): Boolean {
        val records: List<DiagnosticEvent?>? = events
        if (listOf(origin, ownerSegment, build, openedAt, startSnapshot, level).any { it == null } ||
            records.isNullOrEmpty() || nextSeq <= 1 || omittedEvents !in 0..(nextSeq - 1 - records.size) ||
            byteLimitOmissions !in 0..omittedEvents) return false
        var previous = 0
        return records.all { event ->
            if (event == null || event.seq !in previous + 1 until nextSeq || event.eventId != "$sessionId-${event.seq}" ||
                listOf(event.timestampUtc, event.category, event.kind, event.details).any { it == null }) return@all false
            previous = event.seq
            true
        }
    }

    fun interrupted(session: DiagnosticSession): Boolean = session.closedAt == null && session.ownerSegment != owner

    fun preview(session: DiagnosticSession, categories: Set<DiagnosticCategory>): DiagnosticSelection {
        val subset = session.events.filter { it.category in categories }
        return DiagnosticSelection(categories, subset.size, benchmarkJson.toJson(subset).toByteArray().size,
            subset.firstOrNull()?.timestampUtc, subset.lastOrNull()?.timestampUtc, session.protected)
    }

    /** Explicit bulk reset, separate from protected individual archive deletion. */
    @Synchronized fun clearHistory(): DiagnosticHistoryCleanup {
        val existing = history()
        if (operationState().researchRunning || existing.any {
                it.origin != DiagnosticOrigin.APP && it.closedAt == null && it.ownerSegment == owner
            }) return DiagnosticHistoryCleanup(0, existing.size, true)
        val next = openNew(current().level)
        var removed = 0
        var retained = 0
        for (file in directory.listFiles().orEmpty()) {
            if (file.extension != "json" || !isId(file.nameWithoutExtension) || file.nameWithoutExtension == next.sessionId) continue
            val row = read(file.nameWithoutExtension)
            if (row == null || row.closedAt == null && row.ownerSegment == owner || !file.isFile) retained++
            else if (file.delete()) removed++ else retained++
        }
        return DiagnosticHistoryCleanup(removed, retained, false)
    }

    @Synchronized fun previewArchiveDeletion(id: String): DiagnosticArchiveDeletion? {
        val session = read(id)?.takeIf(DiagnosticSession::canDeleteArchive) ?: return null
        val bytes = File(directory, "${session.sessionId}.json").readBytes()
        return DiagnosticArchiveDeletion(id, bytes.size, bytes.benchmarkHash())
    }

    @Synchronized fun deleteArchive(previous: DiagnosticArchiveDeletion): Boolean {
        if (previewArchiveDeletion(previous.sessionId) != previous) return false
        return File(directory, "${previous.sessionId}.json").delete()
    }

    @Synchronized fun clear(id: String, categories: Set<DiagnosticCategory>, expectedNextSeq: Int): Boolean {
        val session = read(id) ?: return false
        if (session.protected || session.nextSeq != expectedNextSeq || categories.isEmpty()) return false
        val kept = session.events.filterNot { it.category in categories && it.kind !in boundaryEvents }
        val count = session.events.size - kept.size
        val updated = session.copy(events = kept).add(DiagnosticCategory.GENERAL, DiagnosticKind.CLEARED,
            DiagnosticDetails(reason = "USER_CLEARED", completed = count,
                stageCounts = categories.associate { it.name to session.events.count { row -> row.category == it &&
                    row.kind !in boundaryEvents } }), monotonicSegmentValid = session.ownerSegment == owner)
        save(updated)
        return true
    }

    private fun DiagnosticSession.add(category: DiagnosticCategory, kind: DiagnosticKind, details: DiagnosticDetails,
                                      monotonicSegmentValid: Boolean = true): DiagnosticSession {
        val elapsed = if (monotonicSegmentValid) (monotonic() - elapsedStart).coerceAtLeast(0) else
            events.lastOrNull()?.elapsedMs ?: 0L
        val next = DiagnosticEvent("$sessionId-$nextSeq", nextSeq, benchmarkUtc(wall()), elapsed, category, kind, details,
            build = this@DiagnosticSessions.build, segmentId = owner)
        val updated = copy(events = events + next.copy(details = details.copy(resourceCounts = null)), nextSeq = nextSeq + 1,
            researchTotals = researchTotals?.record(next))
        val overflow = updated.events.size - EVENT_LIMIT
        return if (overflow > 0) updated.withoutEvents(updated.evictionOrder().take(overflow).toSet()) else updated
    }

    private fun DiagnosticSession.evictionOrder(): List<Int> =
        diagnosticEvictionOrder(events, boundaryEvents)

    private fun DiagnosticSession.withoutEvents(indices: Set<Int>, byteLimit: Boolean = false): DiagnosticSession {
        if (indices.isEmpty()) return this
        return copy(events = events.filterIndexed { index, _ -> index !in indices },
            omittedEvents = omittedEvents + indices.size,
            byteLimitOmissions = byteLimitOmissions + if (byteLimit) indices.size else 0)
    }

    private fun save(session: DiagnosticSession): DiagnosticSession {
        var stored = session
        var bytes = benchmarkJson.toJson(stored).toByteArray()
        if (bytes.size > FILE_LIMIT) {
            // Each removed event frees its JSON bytes and a comma. Leave room for both counters to grow.
            var excess = bytes.size - FILE_LIMIT + 20
            val removed = mutableSetOf<Int>()
            for (index in session.evictionOrder()) {
                removed.add(index)
                excess -= benchmarkJson.toJson(session.events[index]).toByteArray().size + 1
                if (excess <= 0) break
            }
            stored = session.withoutEvents(removed, byteLimit = true)
            bytes = benchmarkJson.toJson(stored).toByteArray()
        }
        if (bytes.size > FILE_LIMIT) {
            recordWriteFailure("SESSION_BYTE_LIMIT")
            throw IOException("Diagnostic session exceeds byte limit")
        }
        try {
            writeAtomic(File(directory, "${session.sessionId}.json"), bytes)
        } catch (error: Exception) {
            recordWriteFailure("ATOMIC_WRITE_FAILED")
            throw error
        }
        return stored
    }

    private fun recordWriteFailure(reason: String) {
        writeFailures[reason] = (writeFailures[reason] ?: 0L) + 1
        lastWriteFailureUtc = benchmarkUtc(wall())
    }

    private fun isId(id: String?) = runCatching { id != null && UUID.fromString(id).toString() == id }.getOrDefault(false)
    private fun safe(value: String?) = value?.takeIf { it.length in 1..128 && code.matches(it) }
    private fun safeSymbol(value: String) = value.length in 1..240 && symbol.matches(value)

    companion object {
        private const val EVENT_LIMIT = 400
        private const val FILE_LIMIT = 2 * 1024 * 1024
        private val boundaryEvents = setOf(DiagnosticKind.OPENED, DiagnosticKind.CLOSED, DiagnosticKind.TERMINAL,
            DiagnosticKind.CHECKPOINT, DiagnosticKind.CLEARED, DiagnosticKind.DEPENDENCY_UNAVAILABLE)
        private val code = Regex("[A-Za-z0-9][A-Za-z0-9_-]*")
        private val symbol = Regex("[A-Za-z0-9_.$<>-]+")
    }
}
