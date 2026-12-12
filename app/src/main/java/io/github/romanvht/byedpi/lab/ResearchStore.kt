package io.github.romanvht.byedpi.lab

import android.content.Context
import android.util.AtomicFile
import com.google.gson.Gson
import com.google.gson.JsonParseException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID

internal class ResearchStore private constructor(private val directory: File, private val preferences: ResearchPreferences?) {
    constructor(context: Context) : this(File(context.filesDir, "research_v2"), ResearchPreferences(context))
    private val gson = Gson()

    private data class ResetMarker(val through: Long, val discarded: String?)
    data class History(val reports: List<ResearchReport>, val unreadableCount: Int)
    class ResetMarkerUnavailable(val improve: Boolean, cause: Throwable) : IOException(cause)

    suspend fun write(report: ResearchReport) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            check(directory.isDirectory || directory.mkdirs())
            val boundary = if (report.isManual) null else marker(report.plan.improve)
            if (boundary?.discarded == report.id || discardedFile(report.id).exists()) return@synchronized false
            val timestamp = maxOf(System.currentTimeMillis(), (boundary?.through ?: 0L) + 1)
            writeAtomically(AtomicFile(reportFile(report.id)), report.copy(updatedAt = timestamp))
            true
        }
    }

    suspend fun history(
        improve: Boolean?,
        activeId: String? = null,
        manual: Boolean = false,
        currentOnly: Boolean = false,
    ): List<ResearchReport> = readHistory(improve, activeId, manual, currentOnly).reports

    suspend fun readHistory(
        improve: Boolean?, activeId: String? = null, manual: Boolean = false, currentOnly: Boolean = false,
    ): History = withContext(Dispatchers.IO) {
        synchronized(lock) { readHistoryLocked(improve, activeId, manual, currentOnly, pruneExpired = true) }
    }

    /** Caller holds the same store lock used by write/reset. Validation alone must not prune history. */
    private fun readHistoryLocked(
        improve: Boolean?, activeId: String?, manual: Boolean, currentOnly: Boolean, pruneExpired: Boolean,
    ): History {
        val files = directory.listFiles().orEmpty().map { it.name.removeSuffix(".bak") }
            .filter { it.endsWith(".json") }.distinct()
        val now = System.currentTimeMillis()
        val reset = if (manual) emptyMap() else (improve?.let(::listOf) ?: listOf(false, true)).associateWith(::marker)
        var unreadable = 0
        val reports = files.mapNotNull { name ->
            val id = name.removeSuffix(".json")
            if (reportIdPattern.matches(id) && (discardedFile(id).exists() || reset.values.any { it?.discarded == id })) {
                return@mapNotNull null
            }
            val file = AtomicFile(File(directory, name))
            val report = readReport(file, name)
            if (report == null) {
                unreadable++
                return@mapNotNull null
            }
            if (report.isManual != manual || improve != null && report.plan.improve != improve) return@mapNotNull null
            val boundary = reset[report.plan.improve]
            when {
                report.id != activeId && report.isExpired(now, if (manual) 30 else preferences?.retentionDays(report.plan.improve) ?: 0) -> {
                    if (pruneExpired) file.delete()
                    null
                }
                currentOnly && boundary != null && (report.updatedAt ?: report.createdAt) <= boundary.through -> null
                else -> report
            }
        }.sortedByDescending { it.createdAt }
        return History(reports, unreadable)
    }

    private fun readReport(file: AtomicFile, name: String): ResearchReport? = try {
        file.openRead().bufferedReader().use { gson.fromJson(it, ResearchReport::class.java) }
            ?.takeIf { reportIdPattern.matches(name.removeSuffix(".json")) && name == "${it.id}.json" && it.hasReadableCheckpoint() }
            ?.withCompatibleTransportStage()
    } catch (_: IOException) {
        null
    } catch (_: JsonParseException) {
        null
    }

    private fun ResearchReport.withCompatibleTransportStage(): ResearchReport {
        val issue = lastTransportIssue ?: return this
        // Gson represents unrecognized enum values as null, including fields declared non-null in Kotlin.
        val stage: ResearchPathStage? = issue.stage
        return if (stage == null) copy(lastTransportIssue = issue.copy(stage = ResearchPathStage.UNKNOWN, retryable = false)) else this
    }

    /** Completed reports stay in history. A resumable draft is hidden durably before unlinking it. */
    suspend fun resetCurrent(
        report: ResearchReport, now: Long = System.currentTimeMillis(), requireCurrentOnDisk: Boolean = true,
    ): Boolean = withContext(Dispatchers.IO) {
        require(!report.isManual)
        synchronized(lock) {
            check(directory.isDirectory || directory.mkdirs())
            val mode = report.plan.improve
            val priorMarker = marker(mode)
            // An inactive/restored report must still be the current durable checkpoint.
            // A stale dialog must never advance the marker across a newer run.
            val selected = if (requireCurrentOnDisk) {
                val current = readHistoryLocked(mode, null, false, currentOnly = true, pruneExpired = false).reports.firstOrNull()
                if (current?.id != report.id) return@synchronized false
                current
            } else report
            val discard = selected.canResume || selected.outcome == ResearchOutcome.INFRASTRUCTURE
            // Preserve a legacy marker before the next reset can displace it. Old writers only know that marker.
            priorMarker?.discarded?.let { previous ->
                ensureDiscarded(previous)
                val previousFile = reportFile(previous)
                AtomicFile(previousFile).delete()
                check(!previousFile.exists())
            }
            writeAtomically(markerFile(mode), ResetMarker(maxOf(now, priorMarker?.through ?: 0), selected.id.takeIf { discard }))
            if (discard) AtomicFile(reportFile(selected.id)).delete()
            true
        }
    }

    suspend fun delete(report: ResearchReport) = withContext(Dispatchers.IO) {
        synchronized(lock) { AtomicFile(reportFile(report.id)).delete() }
    }

    private fun markerFile(improve: Boolean) = AtomicFile(File(directory, if (improve) "reset-improve" else "reset-create"))

    private fun ensureDiscarded(id: String) {
        val flag = discardedFile(id)
        if (!flag.exists() && !flag.createNewFile()) throw IOException("Could not preserve prior research reset")
    }

    private fun discardedFile(id: String) = File(directory, "${reportFile(id).nameWithoutExtension}.discarded")

    private fun marker(improve: Boolean): ResetMarker? {
        val file = markerFile(improve)
        return try {
            file.openRead().bufferedReader().use { reader ->
                val marker = gson.fromJson(reader, ResetMarker::class.java)
                if (marker == null || marker.through <= 0L ||
                    marker.discarded?.let { !it.matches(reportIdPattern) } == true
                ) throw JsonParseException("Invalid research reset marker")
                marker
            }
        } catch (missing: FileNotFoundException) {
            val base = file.baseFile
            if (base.exists() || File("${base.path}.bak").exists()) throw ResetMarkerUnavailable(improve, missing)
            null
        } catch (failure: JsonParseException) {
            throw ResetMarkerUnavailable(improve, failure)
        } catch (failure: IOException) {
            throw ResetMarkerUnavailable(improve, failure)
        }
    }

    private fun writeAtomically(file: AtomicFile, value: Any) {
        val output = file.startWrite()
        try {
            // Stream JSON into the atomic file, avoiding a full UTF-16 String and
            // another full UTF-8 byte array for every growing research journal.
            val writer = output.bufferedWriter(Charsets.UTF_8)
            gson.toJson(value, writer)
            writer.flush()
            file.finishWrite(output)
        } catch (exception: Exception) {
            file.failWrite(output)
            throw exception
        }
    }

    private fun reportFile(id: String): File {
        require(id.matches(reportIdPattern))
        return File(directory, "$id.json")
    }

    companion object {
        private val lock = Any()
        private val reportIdPattern = Regex("[a-f0-9-]{36}")

        fun benchmark(context: Context, target: File): ResearchStore {
            val directory = target.canonicalFile
            val scratch = requireNotNull(directory.parentFile)
            val run = requireNotNull(scratch.parentFile)
            require(directory.name == "test-research-v2" && scratch.name == "scratch" &&
                run.parentFile == File(context.noBackupFilesDir, "benchmark-v1/runs").canonicalFile &&
                runCatching { UUID.fromString(run.name).toString() == run.name }.getOrDefault(false))
            return ResearchStore(directory, null)
        }
    }
}

// Persisted JSON predates several fields. Validate only the structure and execution parameters used by its readers.
private fun ResearchReport.hasReadableCheckpoint(): Boolean {
    val configuration: ResearchPlan? = plan
    val rows: List<ResearchMeasurement?>? = measurements
    return configuration != null && rows != null &&
        hasValues(configuration.baseline, configuration.networkLabel, configuration.templates, configuration.hostLists,
            configuration.listNames, configuration.sni) &&
        readableResources(configuration.resources) && (configuration.profile?.isReadable() != false) &&
        (configuration.timeLimitSeconds?.let { it >= 0 } != false) &&
        rows.all { it?.isReadable() == true } && (manualPending?.isReadable() != false)
}

private fun ResearchMeasurement.isReadable(): Boolean {
    val runProfile: ResearchProfile? = profile
    val samples: List<ResearchProbe?>? = probes
    return hasValues(command, engine, phase) && runProfile?.isReadable() == true &&
        samples?.all { it != null && hasValues(it.url, it.category) } == true &&
        (expectedResources?.let(::readableResources) != false) && pair?.isValid() != false
}

private fun ResearchProfile.isReadable(): Boolean = hasValues(name, sni) && repeats > 0 && parallelism > 0 && timeoutSeconds > 0

private fun readableResources(rows: List<ResearchResource?>?): Boolean =
    rows?.all { it != null && hasValues(it.url, it.category) } == true

private fun hasValues(vararg fields: Any?): Boolean = fields.none { it == null }


internal fun compatibleResearchLeaders(history: List<ResearchReport>, plan: ResearchPlan): List<String> =
    history.asSequence().filter { report ->
        !report.isManual && report.engineVersion == "ba53229" &&
            report.algorithmVersion == ResearchReport.CURRENT_ALGORITHM &&
            report.plan.networkHandle == plan.networkHandle && report.plan.networkLabel == plan.networkLabel &&
            report.plan.context?.networkProfileId == plan.context?.networkProfileId &&
            report.plan.context?.targetPackage == plan.context?.targetPackage &&
            report.plan.resources == plan.resources && report.plan.profile == plan.profile
    }.take(12).flatMap { report ->
        report.confirmed.asSequence().filter { plan.targetStability == null || it.meetsTarget(plan) }.map { it.command }
    }.distinct().take(6).toList()
