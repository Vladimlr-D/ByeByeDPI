package io.github.romanvht.byedpi.lab

import android.content.Context
import android.util.AtomicFile
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal class ResearchStore(context: Context) {
    private val directory = File(context.filesDir, "research_v2")
    private val preferences = ResearchPreferences(context)
    private val gson = Gson()

    suspend fun write(report: ResearchReport) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            check(directory.isDirectory || directory.mkdirs())
            val file = AtomicFile(reportFile(report.id))
            val output = file.startWrite()
            try {
                output.write(gson.toJson(report.copy(updatedAt = System.currentTimeMillis())).toByteArray(Charsets.UTF_8))
                file.finishWrite(output)
            } catch (exception: Exception) {
                file.failWrite(output)
                throw exception
            }
        }
    }

    suspend fun history(improve: Boolean?, activeId: String? = null, manual: Boolean = false): List<ResearchReport> = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val files = directory.listFiles().orEmpty().map { it.name.removeSuffix(".bak") }
                .filter { it.endsWith(".json") }.distinct()
            val now = System.currentTimeMillis()
            files.mapNotNull { name ->
                val file = AtomicFile(File(directory, name))
                val report = runCatching {
                    val json = file.openRead().bufferedReader().use { it.readText() }
                    gson.fromJson(json, ResearchReport::class.java)
                        ?.takeIf { it.isManual == manual && (improve == null || it.plan.improve == improve) &&
                            name == "${it.id}.json" }
                }.getOrNull()
                if (report != null && report.id != activeId && report.isExpired(now, if (manual) 30 else preferences.retentionDays(report.plan.improve))) {
                    file.delete()
                    null
                } else report
            }.sortedByDescending { it.createdAt }
        }
    }

    suspend fun delete(report: ResearchReport) = withContext(Dispatchers.IO) {
        synchronized(lock) { AtomicFile(reportFile(report.id)).delete() }
    }

    private fun reportFile(id: String): File {
        require(id.matches(Regex("[a-f0-9-]{36}")))
        return File(directory, "$id.json")
    }

    private companion object {
        val lock = Any()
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
