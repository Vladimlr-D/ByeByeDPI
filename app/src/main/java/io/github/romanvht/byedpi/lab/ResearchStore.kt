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

internal class ResearchStore(context: Context) {
    private val directory = File(context.filesDir, "research_v2")
    private val preferences = ResearchPreferences(context)
    private val gson = Gson()

    private data class ResetMarker(val through: Long, val discarded: String?)
    class ResetMarkerUnavailable(val improve: Boolean, cause: Throwable) : IOException(cause)

    suspend fun write(report: ResearchReport) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            check(directory.isDirectory || directory.mkdirs())
            val boundary = if (report.isManual) null else marker(report.plan.improve)
            if (boundary?.discarded != report.id) {
                val timestamp = maxOf(System.currentTimeMillis(), (boundary?.through ?: 0L) + 1)
                writeAtomically(AtomicFile(reportFile(report.id)), report.copy(updatedAt = timestamp))
            }
        }
    }

    suspend fun history(
        improve: Boolean?,
        activeId: String? = null,
        manual: Boolean = false,
        currentOnly: Boolean = false,
    ): List<ResearchReport> = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val files = directory.listFiles().orEmpty().map { it.name.removeSuffix(".bak") }
                .filter { it.endsWith(".json") }.distinct()
            val now = System.currentTimeMillis()
            val reset = if (manual) emptyMap() else (improve?.let(::listOf) ?: listOf(false, true)).associateWith(::marker)
            files.mapNotNull { name ->
                val file = AtomicFile(File(directory, name))
                val report = runCatching {
                    val json = file.openRead().bufferedReader().use { it.readText() }
                    gson.fromJson(json, ResearchReport::class.java)
                        ?.withCompatibleTransportStage()
                        ?.takeIf { it.isManual == manual && (improve == null || it.plan.improve == improve) &&
                            name == "${it.id}.json" }
                }.getOrNull() ?: return@mapNotNull null
                val boundary = reset[report.plan.improve]
                when {
                    boundary?.discarded == report.id -> null
                    report.id != activeId && report.isExpired(now, if (manual) 30 else preferences.retentionDays(report.plan.improve)) -> {
                        file.delete()
                        null
                    }
                    currentOnly && boundary != null && (report.updatedAt ?: report.createdAt) <= boundary.through -> null
                    else -> report
                }
            }.sortedByDescending { it.createdAt }
        }
    }

    private fun ResearchReport.withCompatibleTransportStage(): ResearchReport {
        val issue = lastTransportIssue ?: return this
        // Gson represents unrecognized enum values as null, including fields declared non-null in Kotlin.
        val stage: ResearchPathStage? = issue.stage
        return if (stage == null) copy(lastTransportIssue = issue.copy(stage = ResearchPathStage.UNKNOWN, retryable = false)) else this
    }

    /** Completed reports stay in history. A resumable draft is hidden durably before unlinking it. */
    suspend fun resetCurrent(report: ResearchReport, now: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        require(!report.isManual)
        synchronized(lock) {
            check(directory.isDirectory || directory.mkdirs())
            val mode = report.plan.improve
            val priorMarker = marker(mode)
            priorMarker?.discarded?.let { previous ->
                val previousFile = reportFile(previous)
                AtomicFile(previousFile).delete()
                check(!previousFile.exists())
            }
            val discard = report.canResume || report.outcome == ResearchOutcome.INFRASTRUCTURE
            writeAtomically(markerFile(mode), ResetMarker(maxOf(now, priorMarker?.through ?: 0), report.id.takeIf { discard }))
            if (discard) AtomicFile(reportFile(report.id)).delete()
        }
    }

    suspend fun delete(report: ResearchReport) = withContext(Dispatchers.IO) {
        synchronized(lock) { AtomicFile(reportFile(report.id)).delete() }
    }

    private fun markerFile(improve: Boolean) = AtomicFile(File(directory, if (improve) "reset-improve" else "reset-create"))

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
            output.write(gson.toJson(value).toByteArray(Charsets.UTF_8))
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

    private companion object {
        val lock = Any()
        val reportIdPattern = Regex("[a-f0-9-]{36}")
    }
}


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
