package io.github.romanvht.byedpi.utility

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal object DiagnosticExport {
    private val logLine = Regex("""^(\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3})\s+\d+\s+\d+\s+([VDIWEF])\s+([\w-]+)\s*:\s*(.*)$""")
    private val tags = setOf("AndroidRuntime", "TestService", "ServiceManager", "NativeSession", "NativeEngine",
        "ByeDpiVpnService", "ConnectionMonitor", "NetEvolve", "ciadpi", "libc", "DEBUG")
    private val events = listOf("Failed to start proxy tests", "Failed to show proxy test notification",
        "Failed to run proxy tests", "Failed to save proxy test results", "Checkpoint save failed",
        "Proxy test engine failed", "Failed to stop proxy test engine", "Service command failed",
        "Native service failed", "Could not confirm native process exit", "Failed to stop engine gracefully",
        "Failed to start engine", "Native engine did not stop in time", "Could not request native engine stop",
        "Control measurements unavailable", "Could not save diagnostic run",
        "ss: request too small", "ss: bad request", "FATAL EXCEPTION", "Fatal signal")
    private val exceptionType = Regex(
        """^(?:(?:Caused by: )?(?:[a-z][a-z0-9_]*\.)+)?([A-Z][A-Za-z0-9]{0,80}(?:Exception|Error))(?=[:\s]|$)""",
    )

    private val errorSeverities = setOf("W", "E", "F")
    private val exceptions = setOf("NetworkOnMainThreadException", "IllegalFormatConversionException",
        "IllegalStateException", "IllegalArgumentException", "NullPointerException", "SecurityException",
        "SocketException", "SocketTimeoutException", "SSLException", "SSLHandshakeException",
        "SSLPeerUnverifiedException", "UnknownHostException", "IOException", "EOFException",
        "RemoteException", "DeadObjectException", "OutOfMemoryError", "UnsatisfiedLinkError")

    /** Only timestamps and structured event identifiers leave the app. */
    fun safeJournal(lines: Sequence<String>): String = buildString {
        appendLine("NetEvolve diagnostic events")
        var count = 0
        lines.take(8_000).forEach { line ->
            val (time, severity, tag, body) = logLine.matchEntire(line)?.destructured ?: return@forEach
            if (tag !in tags) return@forEach
            val event = events.firstOrNull(body::startsWith)
            val exception = exceptionType.find(body)?.groupValues?.get(1)?.takeIf(exceptions::contains)
            val detail = event ?: exception ?: if (severity in errorSeverities && !body.startsWith("at ")) "event" else null
            if (detail != null) {
                appendLine("$time $severity $tag $detail")
                count++
            }
        }
        appendLine("events=$count")
    }

    fun journal(): String = runCatching {
        val log = ProcessBuilder("logcat", "-d", "-t", "2000", "-v", "threadtime").redirectErrorStream(true).start()
        try {
            log.inputStream.bufferedReader().useLines(::safeJournal)
        } finally {
            log.destroy()
        }
    }.getOrElse { "NetEvolve diagnostic events\nstatus=unavailable\n" }

    fun writeZip(target: OutputStream, summary: String, journal: String) {
        ZipOutputStream(target).use { zip ->
            for ((name, value) in listOf("summary.txt" to summary, "journal.txt" to journal)) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(value.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
    }
}
