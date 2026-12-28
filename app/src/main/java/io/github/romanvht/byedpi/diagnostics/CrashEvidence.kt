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

/** Counts refer to this bounded scan, not all crashes that ever occurred.
 * Null counts mean files could not be enumerated (or no scan was performed).
 */
internal data class CrashStoreCoverage(
    val status: String,
    val indexedCapsuleFiles: Int? = null,
    val inspectedCapsuleFiles: Int? = null,
    val invalidOrUnreadableFiles: Int? = null,
    val omittedReadableCapsules: Int? = null,
    val uninspectedCapsuleFiles: Int? = null,
    val pendingCapsuleFiles: Int? = null,
) {
    fun payload(): Map<String, Any?> = mapOf(
        "status" to status,
        "scope" to "BOUNDED_STORE_SCAN",
        "indexedCapsuleFiles" to indexedCapsuleFiles,
        "inspectedCapsuleFiles" to inspectedCapsuleFiles,
        "invalidOrUnreadableFiles" to invalidOrUnreadableFiles,
        "omittedReadableCapsules" to omittedReadableCapsules,
        "uninspectedCapsuleFiles" to uninspectedCapsuleFiles,
        "pendingCapsuleFiles" to pendingCapsuleFiles,
    )
}

internal data class CrashCapsuleSnapshot(
    val capsules: List<CrashCapsule>,
    val coverage: CrashStoreCoverage,
)

internal class CrashEvidence(private val directory: File) {
    fun prepare() {
        // Startup runs in several processes. Avoid reading capsule payloads when the
        // number of published filenames is already within the retention quota.
        val count = try {
            if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) return
            directory.listFiles()?.count { it.extension == "json" && isCrashId(it.nameWithoutExtension) } ?: return
        } catch (_: SecurityException) {
            return
        }
        if (count <= MAX_CAPSULES) return
        // Delete only readable files below the 24 retained readable capsules in retention order.
        // Neither malformed files nor the uninspected tail may justify deleting evidence.
        scan().excessReadableFiles.forEach { file -> runCatching { file.delete() } }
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

    fun snapshot(): List<CrashCapsule> = capture().capsules

    /** Read-only snapshot for diagnostic export. Payload and coverage share the same scan. */
    fun capture(): CrashCapsuleSnapshot = scan().snapshot

    private data class Scan(
        val snapshot: CrashCapsuleSnapshot,
        val excessReadableFiles: List<File> = emptyList(),
    )

    private fun unavailable(status: String) = Scan(CrashCapsuleSnapshot(emptyList(), CrashStoreCoverage(status)))

    private fun scan(): Scan {
        val listed = try {
            directory.listFiles() ?: return unavailable(if (directory.exists()) "UNREADABLE" else "NOT_PRESENT")
        } catch (_: SecurityException) {
            return unavailable("UNREADABLE")
        }
        // Capture the modification times once for deterministic ordering even if another
        // process publishes a capsule while a scan is in progress.
        val indexed = try {
            listed.filter { it.extension == "json" && isCrashId(it.nameWithoutExtension) }
                .map { it to it.lastModified() }
                .sortedWith(compareByDescending<Pair<File, Long>> { it.second }.thenByDescending { it.first.name })
        } catch (_: SecurityException) {
            return unavailable("UNREADABLE")
        }
        val pending = listed.count { it.extension == "pending" && isCrashId(it.nameWithoutExtension) }
        val inspected = indexed.take(MAX_INSPECTED_FILES)
        val capsules = mutableListOf<CrashCapsule>()
        val excess = mutableListOf<File>()
        var invalid = 0
        for ((file, _) in inspected) {
            val parsed = readCapsule(file)
            if (parsed == null) invalid++
            else if (capsules.size < MAX_CAPSULES) capsules.add(parsed)
            else excess.add(file)
        }
        return Scan(CrashCapsuleSnapshot(capsules.toList(), CrashStoreCoverage(
            "READABLE", indexed.size, inspected.size, invalid, excess.size,
            indexed.size - inspected.size, pending)), excess)
    }

    private fun readCapsule(file: File): CrashCapsule? = try {
        if (file.length() !in 1..MAX_BYTES.toLong()) null
        else file.inputStream().use { input ->
            // The file length may change between listing and opening it. Bound the
            // actual read as well, so corrupt files cannot make a scan unbounded.
            val bytes = ByteArray(MAX_BYTES + 1)
            var size = 0
            while (size < bytes.size) {
                val count = input.read(bytes, size, bytes.size - size)
                if (count <= 0) break
                size += count
            }
            if (size !in 1..MAX_BYTES) null
            else benchmarkJson.fromJson(String(bytes, 0, size, Charsets.UTF_8), CrashCapsule::class.java)
                ?.takeIf { it.eventId == file.nameWithoutExtension && it.readable() }
        }
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        null
    }

    private fun CrashCapsule.readable(): Boolean {
        val capsuleBuild: DiagnosticBuild? = build
        val segment: String? = processSegment
        val trace: List<CrashTrace?>? = errors
        val steps: List<EntryBreadcrumb?>? = breadcrumbs
        // Gson can construct Kotlin non-null fields with null values. A syntactically
        // valid but incomplete document must not consume a readable retention slot.
        if (schemaVersion != 1 || capsuleBuild == null ||
            listOf(capsuleBuild.versionName, capsuleBuild.core, role).any { it.isNullOrBlank() } ||
            segment == null || !isCrashId(segment) || elapsedMs < 0 ||
            trace.isNullOrEmpty() || trace.first()?.relation != "THROWN" || steps == null) return false
        // The existing controlled BT16 crash-capsule fixture is intentionally not a
        // real process or build. It uses both zero fields in its isolated BENCHMARK
        // store. Preserve this schema-1 round trip without accepting zero PID/build
        // as a real application/process capsule.
        val syntheticBenchmark = role == "BENCHMARK" && capsuleBuild.versionCode == 0 && pid == 0
        if (!syntheticBenchmark && (capsuleBuild.versionCode <= 0 || pid <= 0)) return false
        return trace.all { error ->
            val frames: List<DiagnosticFrame?>? = error?.frames
            error != null && listOf(error.type, error.relation, error.messageCode).none { it.isNullOrBlank() } &&
                error.omittedFrames >= 0 && frames?.all { frame ->
                    val symbol: String? = frame?.symbol
                    symbol != null && safeCrashSymbol(symbol) != null
                } == true
        } && steps.all { it != null && listOf(it.route, it.stage, it.operationId).none { field -> field == null } }
    }

    companion object {
        private const val MAX_CAPSULES = 24
        private const val MAX_BYTES = 64 * 1024
        // At most 128 × (64 KiB + 1 byte) of payload reads, outside the fatal path.
        private const val MAX_INSPECTED_FILES = 128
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
