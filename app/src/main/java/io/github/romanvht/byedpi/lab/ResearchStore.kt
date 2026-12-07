package io.github.romanvht.byedpi.lab

import android.content.Context
import android.util.AtomicFile
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal class ResearchStore(context: Context) {
    private val directory = File(context.filesDir, "research_v2")
    private val gson = Gson()

    suspend fun write(report: ResearchReport) = withContext(Dispatchers.IO) {
        check(directory.exists() || directory.mkdirs())
        val file = AtomicFile(File(directory, "${report.id}.json"))
        val output = file.startWrite()
        try {
            output.write(gson.toJson(report).toByteArray(Charsets.UTF_8))
            file.finishWrite(output)
        } catch (exception: Exception) {
            file.failWrite(output)
            throw exception
        }
    }

    suspend fun history(improve: Boolean): List<ResearchReport> = withContext(Dispatchers.IO) {
        val files = directory.listFiles().orEmpty().filter { it.extension == "json" }
        files.mapNotNull { file ->
            runCatching {
                val json = AtomicFile(file).openRead().bufferedReader().use { it.readText() }
                gson.fromJson(json, ResearchReport::class.java)
            }.getOrNull()
        }.filter { it.plan.improve == improve }.sortedByDescending { it.createdAt }
    }

    suspend fun delete(report: ResearchReport) = withContext(Dispatchers.IO) {
        require(report.id.matches(Regex("[a-f0-9-]{36}")))
        AtomicFile(File(directory, "${report.id}.json")).delete()
    }
}
