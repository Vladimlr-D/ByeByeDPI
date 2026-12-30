package io.github.romanvht.byedpi.diagnostics

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The UI sees captured coverage, file sizes and an allowlisted local-readiness summary, never raw payloads. */
internal data class DiagnosticPreviewSource(val name: String, val status: String, val reason: String, val path: String?)
internal data class DiagnosticPreviewFile(val path: String, val sizeBytes: Int)

internal class PreparedDiagnosticArchive(
    entries: Map<String, ByteArray>,
    val capturedAtUtc: String,
    val sessionCount: Int,
    val omittedSessions: Int,
    val eventCount: Int,
    val sources: List<DiagnosticPreviewSource>,
    val readinessSummary: String? = null,
    val evidenceSummary: String? = null,
    val timingSummary: String? = null,
    val opticalSummary: String? = null,
) {
    private val entries = entries.toMap()
    val files: List<DiagnosticPreviewFile> = this.entries.map { (path, data) -> DiagnosticPreviewFile(path, data.size) }
    val uncompressedBytes: Long = files.sumOf { it.sizeBytes.toLong() }

    /** Serialize the same in-memory entries. No recapture, new data, or on-disk preview. */
    fun writeTo(target: OutputStream) {
        ZipOutputStream(target).use { zip ->
            for ((path, bytes) in entries) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }
}
