package io.github.romanvht.byedpi.diagnostics

import android.content.Context
import android.os.SystemClock
import android.util.AtomicFile
import io.github.romanvht.byedpi.BuildConfig
import io.github.romanvht.byedpi.R
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.util.Locale
import java.util.UUID
import java.util.zip.CRC32

/** A call to draw the numbered marker. No assertion about a frame or emitted light. */
internal data class OpticalDraw(val series: Long, val index: Int, val begin: Long, val end: Long)

internal data class OpticalSeries(
    val id: Long, val process: Long, val build: Int, val started: Long,
    val finished: Long = 0, val draws: List<OpticalDraw> = emptyList(),
)

internal data class OpticalMarker(
    val seriesCode: String, val index: Int, val digits: String, val phase: String,
    val offsetNs: Long, val drawDurationNs: Long, val intervalNs: Long?, val ageNs: Long?,
)

internal data class OpticalSnapshot(
    val status: String, val reason: String, val freshness: String = "UNKNOWN",
    val seriesCode: String? = null, val captureBuild: Int? = null, val oldestAgeMs: Long? = null,
    val markers: List<OpticalMarker> = emptyList(),
) {
    fun summary(context: Context): String {
        val detail = when (status) {
            "MEASURED" -> {
                val age = when (freshness) {
                    "FRESH" -> context.getString(R.string.optical_age, checkNotNull(oldestAgeMs) / 1000)
                    "STALE" -> context.getString(R.string.optical_stale)
                    else -> context.getString(R.string.optical_unknown)
                }
                context.getString(R.string.optical_result, checkNotNull(seriesCode), markers.size, age)
            }
            "ABSENT" -> context.getString(R.string.optical_absent)
            "INCOMPLETE" -> context.getString(R.string.optical_incomplete)
            else -> context.getString(R.string.optical_invalid)
        }
        return context.getString(R.string.optical_title) + " · " + detail + "\n" +
            context.getString(R.string.optical_limit)
    }

    fun metadata(summary: String) = mapOf("path" to OpticalEvents.PATH, "summary" to summary,
        "seriesCode" to seriesCode, "status" to status, "freshness" to freshness)

    fun payload(summary: String) = metadata(summary) + mapOf(
        "schema" to 1, "reason" to reason, "scope" to "LAST_COMPLETED_ONLY",
        "source" to "FIRST_VIEW_ON_DRAW_PER_MARKER", "clock" to "elapsedRealtimeNanos",
        "captureBuild" to captureBuild, "expectedMarkers" to OpticalEvents.COUNT,
        "oldestAgeMs" to oldestAgeMs, "ttlMs" to OpticalEvents.TTL / 1_000_000,
        "intervalBasis" to "DRAW_START_TO_START", "markers" to markers,
        "framePresented" to "UNKNOWN", "callbackToPhoton" to "UNKNOWN",
        "externalObservation" to "NOT_MEASURED", "cameraTimeScale" to "UNKNOWN",
        "independence" to "UNKNOWN", "absoluteAccuracy" to "UNKNOWN",
    )
}

internal object OpticalEvents {
    const val PATH = "device/optical-events.json"
    const val COUNT = 7
    const val LIMIT_MS = 15_000L
    const val TTL = 300_000_000_000L
    const val FILE = "optical-events-v1.bin"
    private const val MIN_HOLD = 950_000_000L
    private const val MASK = 0xFFFFFFFFFFL
    private val epoch by lazy { UUID.randomUUID().mostSignificantBits }

    fun code(id: Long) = String.format(Locale.ROOT, "%010X", id).chunked(5).joinToString("-")
    fun digits(index: Int) = index.toString().padStart(2, '0')

    fun start(previous: String?): OpticalSeries {
        var id = UUID.randomUUID().leastSignificantBits and MASK
        if (code(id) == previous) id = id xor 1L
        return OpticalSeries(id, epoch, BuildConfig.VERSION_CODE, SystemClock.elapsedRealtimeNanos())
    }

    fun inspect(row: OpticalSeries, now: Long, process: Long): OpticalSnapshot {
        fun bad(reason: String) = OpticalSnapshot("INCONSISTENT", reason)
        if (row.id !in 0L..MASK || row.build <= 0 || row.started < 0 || row.draws.size > COUNT)
            return bad("HEADER")
        val same = process == row.process
        if (row.draws.size < COUNT || row.finished == 0L) return OpticalSnapshot("INCOMPLETE", "PARTIAL")
        if (row.finished < row.started || (same && row.finished > now)) return bad("CLOCK")
        if (row.finished - row.started > LIMIT_MS * 1_000_000)
            return OpticalSnapshot("INCOMPLETE", "TIME_BUDGET")
        val token = code(row.id)
        val first = row.draws.first().begin
        val markers = mutableListOf<OpticalMarker>()
        for ((i, draw) in row.draws.withIndex()) {
            if (draw.index != i || draw.series != row.id) return bad("BINDING")
            val prev = row.draws.getOrNull(i - 1)
            if (draw.begin < row.started || draw.end < draw.begin || draw.end > row.finished ||
                (prev != null && draw.begin - prev.end < MIN_HOLD)) return bad("ORDER")
            val phase = when (i) { 0 -> "START"; COUNT - 1 -> "END"; else -> "STEP" }
            markers += OpticalMarker(token, i, digits(i), phase, draw.begin - first, draw.end - draw.begin,
                prev?.let { draw.begin - it.begin }, if (same) now - draw.begin else null)
        }
        if (row.finished - row.draws.last().end < MIN_HOLD) return bad("FINAL_HOLD")
        val age = markers.first().ageNs
        return OpticalSnapshot("MEASURED", if (same) "COMPLETE" else "PROCESS_CHANGED",
            when {
                age == null -> "UNKNOWN"
                age > TTL -> "STALE"
                else -> "FRESH"
            }, token, row.build, age?.div(1_000_000), markers)
    }

    // One fixed-size, private record. Never export the process nonce or raw clock origin.
    fun encode(row: OpticalSeries): ByteArray {
        require(row.draws.size == COUNT)
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { out ->
            out.writeInt(1)
            out.writeLong(row.id)
            out.writeLong(row.process)
            out.writeInt(row.build)
            out.writeLong(row.started)
            out.writeLong(row.finished)
            for (draw in row.draws) {
                out.writeLong(draw.series)
                out.writeInt(draw.index)
                out.writeLong(draw.begin)
                out.writeLong(draw.end)
            }
            out.writeLong(CRC32().apply { update(buffer.toByteArray()) }.value)
        }
        return buffer.toByteArray()
    }

    fun decode(data: ByteArray): OpticalSeries {
        require(data.size == 40 + COUNT * 28 + 8)
        return DataInputStream(ByteArrayInputStream(data)).use { input ->
            require(input.readInt() == 1)
            val result = OpticalSeries(input.readLong(), input.readLong(), input.readInt(),
                input.readLong(), input.readLong(), List(COUNT) {
                    OpticalDraw(input.readLong(), input.readInt(), input.readLong(), input.readLong())
                })
            require(input.readLong() == CRC32().apply { update(data, 0, data.size - 8) }.value)
            result
        }
    }

    private fun load(file: AtomicFile): OpticalSeries = file.openRead().use { stream ->
        val data = ByteArray(512)
        var size = 0
        while (size < data.size) {
            val count = stream.read(data, size, data.size - size)
            if (count <= 0) break
            size += count
        }
        decode(data.copyOf(size))
    }

    @Synchronized fun read(context: Context): OpticalSnapshot = try {
        val row = load(AtomicFile(File(context.noBackupFilesDir, FILE)))
        inspect(row, SystemClock.elapsedRealtimeNanos(), epoch)
    } catch (_: FileNotFoundException) {
        if (File(context.noBackupFilesDir, FILE).exists()) OpticalSnapshot("INCONSISTENT", "UNREADABLE")
        else OpticalSnapshot("ABSENT", "NO_COMPLETED_SERIES")
    } catch (_: Exception) {
        OpticalSnapshot("INCONSISTENT", "UNREADABLE")
    }

    @Synchronized fun save(context: Context, row: OpticalSeries): OpticalSnapshot {
        if (row.process != epoch || row.build != BuildConfig.VERSION_CODE)
            return OpticalSnapshot("INCONSISTENT", "FOREIGN")
        val now = SystemClock.elapsedRealtimeNanos()
        val snapshot = inspect(row, now, epoch)
        if (snapshot.status != "MEASURED") return snapshot
        if (snapshot.freshness != "FRESH") return OpticalSnapshot("INCOMPLETE", "EXPIRED")
        return try {
            val file = AtomicFile(File(context.noBackupFilesDir, FILE))
            val previous = runCatching { load(file) }.getOrNull()
            if (previous != null && inspect(previous, now, epoch).status == "MEASURED" &&
                (previous.id == row.id || (previous.process == epoch && previous.finished >= row.finished)))
                return OpticalSnapshot("INCONSISTENT", "REPLAY")
            val bytes = encode(row)
            val stream = file.startWrite()
            try {
                stream.write(bytes)
                file.finishWrite(stream)
            } catch (e: Exception) {
                file.failWrite(stream)
                throw e
            }
            check(load(file) == row)
            snapshot
        } catch (_: Exception) {
            OpticalSnapshot("INCOMPLETE", "SAVE_FAILED")
        }
    }
}
