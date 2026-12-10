package io.github.romanvht.byedpi.benchmark

import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/** This store and every path it constructs are confined to the benchmark namespace. */
internal class BenchmarkDisk(private val directory: File) {
    private val runs = File(directory, "runs")
    private val saved = File(directory, "scenarios")
    private val scenarioLibraryLock = Any()

    suspend fun saveScenario(scenario: ImportedBenchmark) = withContext(Dispatchers.IO) {
        synchronized(scenarioLibraryLock) {
            if (!saved.isDirectory && !saved.mkdirs()) throw ScenarioRejected("FILE_UNAVAILABLE")
            val file = File(saved, "${scenario.hash}.netest")
            if (!file.exists()) {
                if (saved.list().orEmpty().count { it.endsWith(".netest") } >= 32) throw ScenarioRejected("SCENARIO_LIBRARY_FULL")
                writeAtomic(file, scenario.original)
            }
        }
    }

    suspend fun savedScenarios(): List<ImportedBenchmark> = withContext(Dispatchers.IO) {
        saved.listFiles().orEmpty().filter { it.isFile && it.extension == "netest" }.sortedByDescending(File::lastModified)
            .take(32).mapNotNull { file ->
                runCatching { BenchmarkScenarioCodec.decode(file.inputStream()) }.getOrNull()
                    ?.takeIf { it.hash == file.nameWithoutExtension }
            }
    }

    suspend fun create(id: String, original: ByteArray, quota: Int): BenchmarkSandbox = withContext(Dispatchers.IO) {
        if (!runs.exists() && !runs.mkdirs()) throw BenchmarkBlocked("SANDBOX_UNAVAILABLE")
        if (runs.usableSpace < quota.toLong() * 2 + BenchmarkScenarioCodec.MAX_BYTES + 512 * 1024) {
            throw BenchmarkBlocked("LOW_STORAGE")
        }
        if (runs.list()?.size?.let { it >= 64 } == true) throw BenchmarkBlocked("HISTORY_QUOTA")
        val path = runDirectory(id)
        if (!path.mkdir()) throw BenchmarkBlocked("RUN_NAMESPACE_EXISTS")
        try {
            writeAtomic(File(path, "scenario.original"), original)
            BenchmarkSandbox(path)
        } catch (_: Exception) {
            path.deleteRecursively()
            throw BenchmarkBlocked("SANDBOX_UNAVAILABLE")
        }
    }

    suspend fun write(snapshot: BenchmarkSnapshot) = withContext(Dispatchers.IO) {
        val bytes = benchmarkJson.toJson(snapshot).toByteArray()
        check(bytes.size <= snapshot.plan.budgets.maxReportBytes) { "Journal budget exceeded" }
        writeAtomic(File(runDirectory(snapshot.runId), "checkpoint.json"), bytes)
    }

    suspend fun original(runId: String): ImportedBenchmark = withContext(Dispatchers.IO) {
        BenchmarkScenarioCodec.decode(File(runDirectory(runId), "scenario.original").inputStream())
    }

    suspend fun history(reconcile: Boolean = false): List<BenchmarkSnapshot> = withContext(Dispatchers.IO) {
        runs.listFiles().orEmpty().filter { it.isDirectory && isRunId(it.name) }.mapNotNull { dir ->
            val file = File(dir, "checkpoint.json")
            if (!file.isFile || file.length() !in 1..BenchmarkRunner.REPORT_HARD_LIMIT.toLong()) return@mapNotNull null
            val read = runCatching { file.reader(Charsets.UTF_8).use {
                benchmarkJson.fromJson(it, BenchmarkSnapshot::class.java)
            } }.getOrNull()?.takeIf { it.runId == dir.name } ?: return@mapNotNull null
            if (reconcile && !read.terminal) {
                val partial = read.finish(BenchmarkState.INTERRUPTED, "PROCESS_INTERRUPTED", benchmarkUtc(System.currentTimeMillis()),
                    read.events.lastOrNull()?.elapsedMs ?: 0L)
                runCatching { writeAtomic(file, benchmarkJson.toJson(partial).toByteArray()) }
                File(dir, "scratch").deleteRecursively()
                partial
            } else read
        }.sortedByDescending(BenchmarkSnapshot::startedAtUtc)
    }

    /** Run reports and scratch only. Caller owns the idle gate. */
    suspend fun clearHistory(): BenchmarkHistoryCleanup = withContext(Dispatchers.IO) {
        var removed = 0
        var retained = 0
        for (folder in runs.listFiles().orEmpty()) {
            if (!isRunId(folder.name) || !folder.isDirectory ||
                folder.canonicalFile.parentFile != runs.canonicalFile || folder.canonicalFile.name != folder.name) {
                retained++
                continue
            }
            if (folder.deleteRecursively()) removed++ else retained++
        }
        BenchmarkHistoryCleanup(removed, retained)
    }

    suspend fun delete(id: String): Boolean = withContext(Dispatchers.IO) {
        val folder = runDirectory(id)
        if (folder.exists()) folder.deleteRecursively() else false
    }

    private fun runDirectory(id: String): File {
        require(isRunId(id))
        return File(runs, id)
    }

    private fun isRunId(id: String): Boolean = runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)
}

internal data class BenchmarkHistoryCleanup(val removed: Int, val retained: Int)

internal class BenchmarkSandbox(private val run: File) {
    private val scratch = File(run, "scratch")
    private val marker get() = File(scratch, "write-control")

    init { check(scratch.mkdir()) }

    fun memoryFile() = File(scratch, "test-adaptive-memory.db")
    fun crashEvidenceDirectory() = File(scratch, "test-crash-capsules")
    fun researchDirectory() = File(scratch, "test-research-v2")
    fun journalDirectory() = File(scratch, "test-diagnostic-journal-${UUID.randomUUID()}")

    suspend fun verifyIsolation(): Observation = withContext(Dispatchers.IO) {
        val expected = mapOf("inPrivateNamespace" to true, "readback" to "isolated", "deleted" to true)
        val field = marker.canonicalFile
        check(field.parentFile == scratch.canonicalFile && scratch.canonicalFile.parentFile == run.canonicalFile)
        val readback = try {
            writeAtomic(field, "isolated".toByteArray())
            field.readText()
        } finally {
            field.delete()
        }
        val actual = mapOf("inPrivateNamespace" to (field.parentFile == scratch.canonicalFile),
            "readback" to readback, "deleted" to !field.exists())
        Observation("benchmark.isolation.v1", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
            JsonObject().apply { addProperty("pathAlias", "benchmark-v1/runs/<run>/scratch/write-control") })
    }

    fun cleanup() { scratch.deleteRecursively() }
}

internal fun writeAtomic(file: File, bytes: ByteArray) {
    val temp = File(file.parentFile, "${file.name}.pending")
    try {
        FileOutputStream(temp).use { output ->
            output.write(bytes)
            output.fd.sync()
        }
        check(temp.renameTo(file)) { "Atomic rename failed" }
    } finally {
        if (temp.exists()) temp.delete()
    }
}
