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
import java.util.UUID
import java.util.zip.CRC32
import kotlin.math.abs

internal data class TimingPoint(
    val capture: UUID, val index: Int, val before: Long, val nano: Long, val after: Long,
) {
    val width get() = after - before
    val center get() = before + width / 2
}

internal data class TimingSeries(
    val capture: UUID, val process: UUID, val build: Int, val started: Long, val points: List<TimingPoint>,
)

internal data class TimingInterval(
    val index: Int, val bracketNs: Long, val ageNs: Long?,
    val elapsedDeltaNs: Long?, val nanoDeltaNs: Long?, val differenceNs: Long?,
)

internal data class TimingSnapshot(
    val status: String, val reason: String, val freshness: String = "UNKNOWN",
    val captureId: String? = null, val build: Int? = null, val ageMs: Long? = null,
    val events: List<TimingInterval> = emptyList(),
) {
    fun summary(context: Context): String {
        val detail = when (status) {
            "MEASURED" -> context.getString(R.string.local_timing_result, events.size,
                events.mapNotNull { it.elapsedDeltaNs }.maxOrNull()?.div(1000) ?: 0L,
                events.mapNotNull { it.differenceNs }.maxOfOrNull { abs(it) } ?: 0L,
                events.maxOfOrNull { it.bracketNs } ?: 0L)
            "ABSENT" -> context.getString(R.string.local_timing_absent)
            "INCOMPLETE" -> context.getString(R.string.local_timing_incomplete)
            else -> context.getString(R.string.local_timing_invalid)
        }
        val age = when (freshness) {
            "FRESH" -> context.getString(R.string.local_timing_fresh, checkNotNull(ageMs))
            "STALE" -> context.getString(R.string.local_timing_stale, checkNotNull(ageMs))
            else -> context.getString(R.string.local_timing_unknown)
        }
        return context.getString(R.string.local_timing_title) + " · " + detail +
            (if (status == "MEASURED") "\n" + age else "") + "\n" +
            context.getString(R.string.local_timing_limit)
    }

    fun payload(summary: String) = mapOf(
        "schema" to 1, "summary" to summary, "source" to "MAIN_LOOPER_CALLBACK",
        "clocks" to listOf("elapsedRealtimeNanos", "nanoTime"), "independenceEstablished" to false,
        "absoluteAccuracyEstablished" to false, "status" to status, "reason" to reason,
        "freshness" to freshness, "captureId" to captureId, "captureBuild" to build,
        "oldestAgeMs" to ageMs, "ttlMs" to LocalTiming.TTL_NS / 1_000_000,
        "expectedEvents" to LocalTiming.SIZE, "events" to events,
    )
}

/** The reference is a sequence of callbacks, never a requested delay or a wall-clock estimate. */
internal object LocalTiming {
    const val SIZE = 9
    const val LIMIT_NS = 2_000_000_000L
    const val TTL_NS = 300_000_000_000L
    const val PATH = "device/local-timing.json"
    private const val SLOP_NS = 5_000_000L
    private const val FILE = "local-timing-v1.bin"
    private val process by lazy { UUID.randomUUID() }

    fun start() = TimingSeries(UUID.randomUUID(), process, BuildConfig.VERSION_CODE,
        SystemClock.elapsedRealtimeNanos(), emptyList())

    fun observe(capture: UUID, index: Int): TimingPoint {
        val before = SystemClock.elapsedRealtimeNanos()
        val nano = System.nanoTime()
        return TimingPoint(capture, index, before, nano, SystemClock.elapsedRealtimeNanos())
    }

    fun inspect(series: TimingSeries, now: Long, epoch: UUID): TimingSnapshot {
        fun invalid(reason: String) = TimingSnapshot("INCONSISTENT", reason)
        val points = series.points
        if (series.started < 0 || series.build <= 0 || points.size > SIZE) return invalid("HEADER")
        val sameProcess = epoch == series.process
        val events = mutableListOf<TimingInterval>()
        for ((index, p) in points.withIndex()) {
            if (p.capture != series.capture || p.index != index) return invalid("BINDING")
            if (p.before < series.started || p.after < p.before || p.width > SLOP_NS)
                return invalid("BRACKET")
            if (sameProcess && now < p.after) return invalid("CLOCK_REVERSED")
            if (p.after - series.started > LIMIT_NS) return TimingSnapshot("INCOMPLETE", "TIME_BUDGET")
            val prev = points.getOrNull(index - 1)
            val elapsed = prev?.let { p.center - it.center }
            val nano = prev?.let { p.nano - it.nano }
            val diff = if (prev != null && elapsed != null && nano != null) {
                if (p.before < prev.after || elapsed <= 0 || nano !in 1L..LIMIT_NS)
                    return invalid("ORDER")
                val d = elapsed - nano
                if (abs(d) > SLOP_NS + (prev.width + p.width) / 2) return invalid("DIVERGENCE")
                d
            } else null
            events += TimingInterval(index, p.width, if (sameProcess) now - p.center else null, elapsed, nano, diff)
        }
        if (points.size < SIZE) return TimingSnapshot("INCOMPLETE", "MISSING_CALLBACK")
        val age = events.first().ageNs
        return TimingSnapshot("MEASURED", if (sameProcess) "COMPLETE" else "PROCESS_CHANGED",
            when {
                age == null -> "UNKNOWN"
                age > TTL_NS -> "STALE"
                else -> "FRESH"
            }, series.capture.toString(), series.build, age?.div(1_000_000), events)
    }

    // Fixed size, versioned, app-private. The process nonce is never exported.
    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, FILE))

    internal fun encode(series: TimingSeries): ByteArray {
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { out ->
            fun uuid(id: UUID) {
                out.writeLong(id.mostSignificantBits)
                out.writeLong(id.leastSignificantBits)
            }
            out.writeInt(1)
            uuid(series.capture)
            uuid(series.process)
            out.writeInt(series.build)
            out.writeLong(series.started)
            for (p in series.points) {
                uuid(p.capture)
                out.writeInt(p.index)
                out.writeLong(p.before)
                out.writeLong(p.nano)
                out.writeLong(p.after)
            }
            out.writeLong(CRC32().apply { update(buffer.toByteArray()) }.value)
        }
        return buffer.toByteArray()
    }

    internal fun decode(bytes: ByteArray): TimingSeries {
        require(bytes.size == 48 + SIZE * 44 + 8)
        return DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            fun uuid() = UUID(input.readLong(), input.readLong())
            require(input.readInt() == 1)
            val series = TimingSeries(uuid(), uuid(), input.readInt(), input.readLong(),
                List(SIZE) { TimingPoint(uuid(), input.readInt(), input.readLong(), input.readLong(), input.readLong()) })
            require(input.readLong() == CRC32().apply { update(bytes, 0, bytes.size - 8) }.value)
            series
        }
    }

    @Synchronized fun read(context: Context): TimingSnapshot = try {
        val bytes = file(context).openRead().use { input ->
            val data = ByteArray(512)
            var length = 0
            while (length < data.size) {
                val n = input.read(data, length, data.size - length)
                if (n <= 0) break
                length += n
            }
            data.copyOf(length)
        }
        inspect(decode(bytes), SystemClock.elapsedRealtimeNanos(), process)
    } catch (_: FileNotFoundException) {
        if (File(context.noBackupFilesDir, FILE).exists()) TimingSnapshot("INCONSISTENT", "UNREADABLE")
        else TimingSnapshot("ABSENT", "NOT_RECORDED")
    } catch (_: Exception) {
        TimingSnapshot("INCONSISTENT", "UNREADABLE")
    }

    @Synchronized fun save(context: Context, series: TimingSeries): TimingSnapshot {
        if (series.process != process || series.build != BuildConfig.VERSION_CODE)
            return TimingSnapshot("INCONSISTENT", "FOREIGN_CAPTURE")
        val snapshot = inspect(series, SystemClock.elapsedRealtimeNanos(), process)
        if (snapshot.status != "MEASURED" || snapshot.freshness != "FRESH") return snapshot
        return try {
            val target = file(context)
            val stream = target.startWrite()
            try {
                stream.write(encode(series))
                target.finishWrite(stream)
            } catch (e: Exception) {
                target.failWrite(stream)
                throw e
            }
            read(context).also { check(it.captureId == snapshot.captureId) }
        } catch (_: Exception) {
            TimingSnapshot("INCOMPLETE", "SAVE_FAILED")
        }
    }
}
