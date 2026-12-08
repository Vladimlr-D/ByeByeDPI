package io.github.romanvht.byedpi.utility

import android.content.Context
import android.util.AtomicFile
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import io.github.romanvht.byedpi.data.DomainList
import java.io.File

object DomainListUtils {
    private const val DOMAIN_LISTS_FILE = "domain_lists.json"

    private val gson = Gson()

    val factoryNames = linkedMapOf(
        "youtube_universal" to "YouTube",
        "telegram_universal" to "Telegram",
        "discord_universal" to "Discord",
        "instagram_universal" to "Instagram",
        "speedtest_universal" to "Speedtest",
        "cloudflare_universal" to "Cloudflare",
    )

    private fun factoryId(file: String): String {
        val id = file.removePrefix("proxytest_").removeSuffix(".sites")
        return if (id == "turkiye") "türkiye" else id
    }

    @Synchronized
    fun syncLists(context: Context) {
        val currentLists = readLists(context) ?: return

        val builtInMap = currentLists
            .filter { it.isBuiltIn }
            .associateBy { it.id }

        val assetFiles = context.assets.list("")?.filter {
            it.startsWith("proxytest_") && it.endsWith(".sites")
        } ?: emptyList()

        for (assetFile in assetFiles) {
            val id = factoryId(assetFile)
            val existing = builtInMap[id]
            // Keep legacy assets addressable for old references and imports.
            if (existing != null && id !in factoryNames) continue
            if (currentLists.any { it.id == id && !it.isBuiltIn }) continue

            val domains = context.assets.open(assetFile)
                .bufferedReader()
                .useLines { it.toList() }
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()

            when {
                existing == null -> {
                    currentLists.add(
                        DomainList(
                            id = id,
                            name = factoryNames[id] ?: id.replaceFirstChar { it.uppercase() },
                            domains = domains,
                            isActive = id == "youtube_universal",
                            isBuiltIn = true
                        )
                    )
                }

                existing.isDeleted -> {
                    continue
                }

                existing.isModified -> {
                    continue
                }

                else -> {
                    val index = currentLists.indexOfFirst { it.id == id }

                    currentLists[index] = existing.copy(
                        name = factoryNames[id]?.takeIf { existing.name == "$it Universal" } ?: existing.name,
                        domains = domains
                    )
                }
            }
        }

        saveLists(context, currentLists)
    }

    @Synchronized
    fun getAllLists(context: Context): MutableList<DomainList> = readLists(context) ?: mutableListOf()

    private fun readLists(context: Context): MutableList<DomainList>? {
        val file = File(context.filesDir, DOMAIN_LISTS_FILE)
        if (!file.exists() && !File(file.path + ".bak").exists()) return mutableListOf()
        return runCatching {
            val type = object : TypeToken<List<DomainList>>() {}.type
            AtomicFile(file).openRead().bufferedReader().use { reader ->
                checkNotNull(gson.fromJson<List<DomainList>>(reader, type)).toMutableList()
            }
        }.getOrNull()
    }

    fun getLists(context: Context): List<DomainList> {
        return getAllLists(context).filter { !it.isDeleted }
    }

    fun catalog(lists: List<DomainList>, retainedIds: Set<String> = emptySet()): List<DomainList> =
        lists.filter { !it.isDeleted && (!it.isBuiltIn || it.isModified || it.id in factoryNames || it.id in retainedIds) }
            .sortedWith(compareBy<DomainList> { !it.isBuiltIn || it.isModified }
                .thenBy { factoryNames.keys.indexOf(it.id).takeIf { index -> index >= 0 } ?: Int.MAX_VALUE }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })

    /** Preserve old name references and allow unambiguous references by factory ID. */
    internal fun hostListReferences(lists: List<DomainList>): Map<String, List<String>> = buildMap {
        val active = lists.filterNot(DomainList::isDeleted)
        active.sortedBy { it.isBuiltIn && !it.isModified && it.id in factoryNames }.forEach { list ->
            putIfAbsent(list.name, list.domains)
        }
        active.forEach { list ->
            putIfAbsent(list.id, list.domains)
            val former = factoryNames[list.id]?.takeIf { list.isBuiltIn }?.let { "$it Universal" }
            if (former != null) putIfAbsent(former, list.domains)
        }
    }

    internal fun resolveHostList(references: Map<String, List<String>>, name: String): List<String> =
        references.entries.firstOrNull { it.key.equals(name.trim(), ignoreCase = true) }?.value.orEmpty()

    fun getActiveDomains(context: Context): List<String> {
        return getLists(context).filter { it.isActive }.flatMap { it.domains }.distinct()
    }

    @Synchronized
    fun saveLists(context: Context, lists: List<DomainList>) {
        val file = AtomicFile(File(context.filesDir, DOMAIN_LISTS_FILE))
        val output = file.startWrite()
        try {
            output.write(gson.toJson(lists).toByteArray(Charsets.UTF_8))
            file.finishWrite(output)
        } catch (failure: Exception) {
            file.failWrite(output)
            throw failure
        }
    }

    @Synchronized
    fun addList(context: Context, name: String, domains: List<String>): Boolean {
        val lists = readLists(context) ?: return false
        val id = name.lowercase().replace(" ", "_")

        val existing = lists.find { it.id == id }

        if (existing != null) {
            if (existing.isBuiltIn && existing.isDeleted) {
                val index = lists.indexOf(existing)

                lists[index] = existing.copy(
                    name = name,
                    domains = domains,
                    isDeleted = false,
                    isModified = true,
                    isActive = true
                )

                saveLists(context, lists)
                return true
            }

            return false
        }

        lists.add(
            DomainList(
                id = id,
                name = name,
                domains = domains,
                isActive = true,
                isBuiltIn = false
            )
        )

        saveLists(context, lists)
        return true
    }

    @Synchronized
    fun updateList(context: Context, id: String, name: String, domains: List<String>): Boolean {
        val lists = readLists(context) ?: return false
        val index = lists.indexOfFirst { it.id == id }

        if (index == -1) return false

        val oldList = lists[index]

        lists[index] = oldList.copy(
            name = name,
            domains = domains,
            isModified = oldList.isBuiltIn
        )

        saveLists(context, lists)
        return true
    }

    @Synchronized
    fun toggleListActive(context: Context, id: String): Boolean {
        val lists = readLists(context) ?: return false
        val index = lists.indexOfFirst { it.id == id }

        if (index == -1) return false

        val list = lists[index]
        lists[index] = list.copy(isActive = !list.isActive)

        saveLists(context, lists)
        return true
    }

    @Synchronized
    fun deleteList(context: Context, id: String): Boolean {
        val lists = readLists(context) ?: return false
        val index = lists.indexOfFirst { it.id == id }

        if (index == -1) return false

        val list = lists[index]

        if (list.isBuiltIn) {
            lists[index] = list.copy(
                isDeleted = true,
                isActive = false
            )
        } else {
            lists.removeAt(index)
        }

        saveLists(context, lists)
        return true
    }

    @Synchronized
    fun resetLists(context: Context) {
        val lists = readLists(context) ?: return
        saveLists(context, lists.filterNot { it.isBuiltIn && !it.isModified && it.id in factoryNames })
        syncLists(context)
    }
}
