package io.github.romanvht.byedpi.diagnostics

import androidx.annotation.Keep
import io.github.romanvht.byedpi.benchmark.benchmarkJson
import java.io.File
import java.io.IOException
import java.util.UUID

@Keep internal enum class ResearchEntry { CREATE, IMPROVE, REPORT, DIRECT }
@Keep internal enum class EntryMilestone { REQUESTED, ACTIVITY_CREATE, FORM_BOUND, REPORT_BIND, FIRST_DRAW, LOAD_FINISHED, EXIT }

@Keep internal data class EntryBreadcrumb(val operationId: String, val route: ResearchEntry, val stage: EntryMilestone,
    val elapsedMs: Long)

@Keep internal data class CrashTrace(val type: String, val messageCode: String, val relation: String,
    val frames: List<DiagnosticFrame>, val omittedFrames: Int)

@Keep internal data class CrashCapsule(val schemaVersion: Int, val eventId: String, val build: DiagnosticBuild,
    val processSegment: String, val pid: Int, val role: String, val timestampMs: Long, val elapsedMs: Long,
    val mainThread: Boolean, val breadcrumbs: List<EntryBreadcrumb>, val errors: List<CrashTrace>)

internal class CrashEvidence(private val directory: File) {
    fun prepare() {
        if (!directory.isDirectory && !directory.mkdirs()) return
        files().sortedByDescending(File::lastModified).drop(MAX_CAPSULES).forEach(File::delete)
    }

    /** One small synchronous write without journal locks, binder calls, fsync, or reads on the fatal path. */
    fun record(capsule: CrashCapsule): Boolean {
        if (!directory.isDirectory || !isCrashId(capsule.eventId)) return false
        val data = benchmarkJson.toJson(capsule).toByteArray(Charsets.UTF_8)
        if (data.size > MAX_BYTES) return false
        val partial = File(directory, "${capsule.eventId}.pending")
        return try {
            partial.writeBytes(data)
            partial.renameTo(File(directory, "${capsule.eventId}.json"))
        } finally {
            if (partial.exists()) partial.delete()
        }
    }

    /** Called only on explicit user request, outside the fatal writer path. */
    fun clearHistory() {
        if (!directory.exists()) return
        val entries = directory.listFiles() ?: throw IOException("Crash history unavailable")
        for (file in entries) {
            if ((file.extension == "json" || file.extension == "pending") && isCrashId(file.nameWithoutExtension)) {
                if (!file.delete() && file.exists()) throw IOException("Crash history deletion incomplete")
            }
        }
    }

    fun snapshot(): List<CrashCapsule> = files().sortedByDescending(File::lastModified).take(MAX_CAPSULES).mapNotNull { file ->
        if (file.length() !in 1..MAX_BYTES.toLong()) return@mapNotNull null
        try {
            file.bufferedReader(Charsets.UTF_8).use { benchmarkJson.fromJson(it, CrashCapsule::class.java) }
                ?.takeIf { it.eventId == file.nameWithoutExtension && it.readable() }
        } catch (_: IOException) {
            null
        } catch (_: com.google.gson.JsonParseException) {
            null
        }
    }

    private fun files() = directory.listFiles().orEmpty().filter { it.extension == "json" && isCrashId(it.nameWithoutExtension) }

    private fun CrashCapsule.readable(): Boolean {
        val trace: List<CrashTrace?>? = errors
        val steps: List<EntryBreadcrumb?>? = breadcrumbs
        return schemaVersion == 1 && listOf(build, role, processSegment).none { it == null } &&
            trace?.all { it != null && listOf(it.type, it.frames, it.relation, it.messageCode).none { field -> field == null } } == true &&
            steps?.all { it != null && listOf(it.route, it.stage, it.operationId).none { field -> field == null } } == true
    }

    companion object {
        private const val MAX_CAPSULES = 24
        private const val MAX_BYTES = 64 * 1024
    }
}

internal fun isCrashId(id: String) = runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)

internal fun Throwable.crashTrace(): List<CrashTrace> {
    val chain = generateSequence(this) { it.cause }.take(5).toList()
    val related = chain.mapIndexed { index, error -> error to if (index == 0) "THROWN" else "CAUSE" } +
        chain.flatMap { it.suppressed.asList() }.take(3).map { it to "SUPPRESSED" }
    return related.map { (error, relation) ->
        val frames = error.stackTrace
        val retained = frames.take(36).mapNotNull { frame ->
            val symbol = safeCrashSymbol("${frame.className}.${frame.methodName}") ?: return@mapNotNull null
            DiagnosticFrame(symbol, frame.lineNumber.takeIf { it > 0 })
        }
        val message = error.message.orEmpty()
        val messageCode = when {
            message.isEmpty() -> "NO_MESSAGE"
            message.startsWith("Expected a long but was BEGIN_ARRAY") -> "EXPECTED_LONG_GOT_ARRAY"
            message.startsWith("Can not perform this action after onSaveInstanceState") -> "FRAGMENT_STATE_ALREADY_SAVED"
            message.startsWith("ViewTreeLifecycleOwner not found") -> "VIEW_LIFECYCLE_OWNER_MISSING"
            message.startsWith("The specified child already has a parent") -> "VIEW_ALREADY_ATTACHED"
            else -> "MESSAGE_REDACTED_UNSTRUCTURED"
        }
        CrashTrace(safeCrashSymbol(error.javaClass.name) ?: "UNKNOWN", messageCode, relation, retained,
            frames.size - retained.size)
    }
}

private val crashSymbol = Regex("[A-Za-z0-9_.$<>-]{1,240}")
private fun safeCrashSymbol(value: String): String? = value.takeIf(crashSymbol::matches)
