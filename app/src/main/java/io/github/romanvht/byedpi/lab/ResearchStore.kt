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

    suspend fun history(improve: Boolean?, activeId: String? = null): List<ResearchReport> = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val files = directory.listFiles().orEmpty().map { it.name.removeSuffix(".bak") }
                .filter { it.endsWith(".json") }.distinct()
            val now = System.currentTimeMillis()
            files.mapNotNull { name ->
                val file = AtomicFile(File(directory, name))
                val report = runCatching {
                    val json = file.openRead().bufferedReader().use { it.readText() }
                    gson.fromJson(json, ResearchReport::class.java)
                        ?.takeIf { (improve == null || it.plan.improve == improve) && name == "${it.id}.json" }
                }.getOrNull()
                if (report != null && report.id != activeId && report.isExpired(now, preferences.retentionDays(report.plan.improve))) {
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
