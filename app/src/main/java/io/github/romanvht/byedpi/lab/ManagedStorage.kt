package io.github.romanvht.byedpi.lab

import android.content.Context
import java.io.File

internal enum class StorageGroup { STRATEGIES, LAB, MONITOR, DIAGNOSTICS, CACHE, OTHER }

internal data class StorageSlice(val group: StorageGroup, val bytes: Long)
internal data class CacheEntry(val path: String, val size: Long, val modifiedAt: Long)
internal data class CleanupResult(val removed: Int, val bytes: Long)

internal class ManagedStorage(private val files: File, private val cache: File, private val preferences: File) {
    constructor(context: Context) : this(context.filesDir, context.cacheDir, File(context.applicationInfo.dataDir, "shared_prefs"))

    fun sizes(): List<StorageSlice> = StorageGroup.entries.map { category ->
        val bytes = when (category) {
            StorageGroup.CACHE -> cache.walkTopDown().filter { it.isFile }.sumOf(File::length)
            StorageGroup.STRATEGIES -> preferences.walkTopDown().filter { it.isFile }.sumOf(File::length) +
                files.listFiles().orEmpty().filter { group(it.name) == category }.sumOf(::folderSize)
            else -> files.listFiles().orEmpty().filter { group(it.name) == category }.sumOf(::folderSize)
        }
        StorageSlice(category, bytes)
    }

    private fun group(name: String): StorageGroup = when {
        name == "research_v2" -> StorageGroup.LAB
        name == "r3-monitor" -> StorageGroup.MONITOR
        name.startsWith("r2-dns") || name.startsWith("dns-benchmark") ||
            name.startsWith("netevolve-") || name.startsWith("proxy_test_results") -> StorageGroup.DIAGNOSTICS
        name.startsWith("domain_lists") || name.startsWith("command_history") -> StorageGroup.STRATEGIES
        else -> StorageGroup.OTHER
    }

    fun previewExpiredCache(now: Long): List<CacheEntry> =
        cache.listFiles().orEmpty().filter {
            it.isFile && it.canonicalFile == it.absoluteFile && now - it.lastModified() >= 86_400_000L
        }.map { CacheEntry(it.name, it.length(), it.lastModified()) }

    fun cleanExpiredCache(entries: List<CacheEntry>, now: Long): CleanupResult {
        val eligible = previewExpiredCache(now).toSet()
        var bytes = 0L
        var removed = 0
        for (entry in entries.distinct()) {
            if (entry !in eligible) continue
            if (File(cache, entry.path).delete()) {
                bytes += entry.size
                removed++
            }
        }
        return CleanupResult(removed, bytes)
    }

    private fun folderSize(file: File) = file.walkTopDown().filter { it.isFile }.sumOf(File::length)
}
