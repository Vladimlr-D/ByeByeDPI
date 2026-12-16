package io.github.romanvht.byedpi.diagnostics

import android.content.Context
import android.os.Build
import android.util.Log
import io.github.romanvht.byedpi.BuildConfig
import java.io.File
import java.io.IOException

/** An explicitly armed debug build may signal a locally configured Perfetto
 * stop trigger. It cannot start tracing, record raw data or send a trace. */
internal object TimerFaultTraceCapture {
    internal const val ARM_FILE = "timer-fault-trace.arm"
    private const val FAULT = "PROBE_EXECUTION_DEADLINE_OVERRUN"
    private const val MAX_AGE_MS = 900_000L
    private val tokenPattern = Regex("netevolve_timer_[0-9a-f]{32}")

    // Called after the app journal append on the existing IO dispatcher.
    // The trigger utility output is discarded and never enters the ZIP.
    fun onRecorded(context: Context, kind: DiagnosticKind, reason: String?) {
        if (!BuildConfig.DEBUG || Build.VERSION.SDK_INT < 29 ||
            kind != DiagnosticKind.TERMINAL || reason != FAULT) return
        try {
            val token = consume(File(context.filesDir, ARM_FILE), System.currentTimeMillis()) ?: return
            val bin = File("/system/bin/trigger_perfetto")
            if (!bin.canExecute()) {
                Log.w("TimerFaultCapture", "Perfetto trigger unavailable")
                return
            }
            ProcessBuilder(bin.absolutePath, token)
                .redirectErrorStream(true)
                .redirectOutput(File("/dev/null"))
                .start()
        } catch (_: IOException) {
            Log.w("TimerFaultCapture", "Could not signal Perfetto")
        } catch (_: RuntimeException) {
            Log.w("TimerFaultCapture", "Could not signal Perfetto")
        }
    }

    @Synchronized
    internal fun consume(file: File, nowMs: Long): String? {
        if (!file.isFile) return null
        val line = try {
            if (file.length() !in 1L..128L) null else file.inputStream().use { input ->
                val data = ByteArray(129)
                var n = 0
                while (n < data.size) {
                    val count = input.read(data, n, data.size - n)
                    if (count < 0) break
                    n += count
                }
                if (n > 128) null else data.decodeToString(0, n).trimEnd('\n')
            }
        } finally {
            // Validate and consume once. If removal failed, never trigger.
            if (!file.delete()) return null
        }
        val fields = line?.split(' ') ?: return null
        if (fields.size != 2 || !tokenPattern.matches(fields[1])) return null
        val issued = fields[0].toLongOrNull() ?: return null
        if (issued <= 0L || nowMs < issued || nowMs - issued >= MAX_AGE_MS) return null
        return fields[1]
    }
}
