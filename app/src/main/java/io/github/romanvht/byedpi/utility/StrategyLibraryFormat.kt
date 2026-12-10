package io.github.romanvht.byedpi.utility

import com.google.gson.Gson
import io.github.romanvht.byedpi.data.Command
import io.github.romanvht.byedpi.data.StrategyFolder
import io.github.romanvht.byedpi.lab.StrategyArguments
import java.util.UUID

internal data class StrategyLibraryBackup(
    val version: Int,
    val folders: List<StrategyFolder>,
    val strategies: List<Command>,
)

internal enum class ResearchLibrarySave { SAVED, ALREADY_SAVED, CHOOSE_FOLDER }

internal data class ResearchLibraryMutation(val snapshot: StrategyLibraryBackup, val result: ResearchLibrarySave)

internal object StrategyLibraryFormat {
    const val VERSION = 1
    const val MAX_FILE_SIZE = 2 * 1024 * 1024
    private val gson = Gson()

    fun encode(snapshot: StrategyLibraryBackup): String = gson.toJson(snapshot)

    fun decode(text: String): StrategyLibraryBackup {
        val content = text.removePrefix("\uFEFF").trim()
        val snapshot = if (content.startsWith("{")) {
            requireNotNull(gson.fromJson(content, StrategyLibraryBackup::class.java))
        } else {
            val commands = if (content.startsWith("[")) {
                requireNotNull(gson.fromJson(content, Array<Command>::class.java)).toList()
            } else {
                content.lineSequence().map(String::trim).filter(String::isNotEmpty).map {
                    require(it.startsWith("-") || it.substringBefore(' ').substringAfterLast('/') in setOf("ciadpi", "byedpi"))
                    Command(it)
                }.toList()
            }
            StrategyLibraryBackup(VERSION, emptyList(), commands)
        }
        require(snapshot.version == VERSION)
        require(snapshot.folders.size <= 1000 && snapshot.strategies.size <= 5000)
        require(snapshot.folders.all { folder ->
            validName(folder.name) && folder.id.isNotBlank() && folder.id.length <= 128 &&
                (folder.description?.length ?: 0) <= 8192 &&
                (folder.targetPackage == null || validTargetPackage(folder.targetPackage))
        })
        require(snapshot.strategies.all { command ->
            validArguments(command.text) && (command.description?.length ?: 0) <= 8192 &&
                (command.revisions?.size ?: 0) <= 50 &&
                command.revisions.orEmpty().all { validArguments(it.text) }
        })
        return snapshot
    }

    fun normalizeIds(history: List<Command>): List<Command> {
        val used = mutableSetOf<String>()
        return history.map { command ->
            val current = command.id
            if (current != null && current.isNotBlank() && used.add(current)) command
            else command.copy(id = newId().also(used::add))
        }
    }

    fun merge(current: StrategyLibraryBackup, imported: StrategyLibraryBackup): StrategyLibraryBackup {
        val folders = current.folders.toMutableList()
        val destination = mutableMapOf<String, String>()
        val usedFolderIds = folders.mapTo(mutableSetOf(), StrategyFolder::id)
        for (incoming in imported.folders) {
            val sameFolder = folders.firstOrNull { it == incoming ||
                incoming.targetPackage != null && it.targetPackage == incoming.targetPackage }
            val folder = sameFolder ?: incoming.copy(
                id = if (usedFolderIds.add(incoming.id)) incoming.id else newId().also(usedFolderIds::add),
                name = availableFolderName(folders, incoming.name),
            ).also(folders::add)
            destination[incoming.id] = folder.id
        }

        val commands = current.strategies.toMutableList()
        val usedCommandIds = commands.mapNotNullTo(mutableSetOf(), Command::id)
        for (incoming in imported.strategies) {
            val folder = incoming.folderId?.let(destination::get)
            val candidate = incoming.copy(folderId = folder, saved = true)
            if (commands.any { it == candidate }) continue
            val id = candidate.id
            commands.add(candidate.copy(id = if (id != null && id.isNotBlank() && usedCommandIds.add(id)) {
                id
            } else {
                newId().also(usedCommandIds::add)
            }))
        }
        return StrategyLibraryBackup(VERSION, folders, commands)
    }

    fun validTargetPackage(value: String): Boolean =
        value.length <= 255 && value.matches(Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+"))

    fun researchKey(text: String): String =
        runCatching { StrategyArguments.parse(text).key() }.getOrDefault(text)

    /** Called only by the explicit save action, never by the research scheduler. */
    fun saveResearchCandidate(
        current: StrategyLibraryBackup, text: String, targetPackage: String?, appName: String?,
        automatic: Boolean = true, destination: String? = null, now: Long,
    ): ResearchLibraryMutation {
        require(validArguments(text))
        val folders = current.folders.toMutableList()
        val folderId = if (automatic) {
            val packageId = targetPackage?.takeIf(::validTargetPackage)
                ?: return ResearchLibraryMutation(current, ResearchLibrarySave.CHOOSE_FOLDER)
            val linked = folders.firstOrNull { it.targetPackage == packageId }
            if (linked?.routeResearchSaves == false)
                return ResearchLibraryMutation(current, ResearchLibrarySave.CHOOSE_FOLDER)
            (linked ?: StrategyFolder(newId(),
                availableFolderName(folders, appName?.trim()?.take(64)?.takeIf(String::isNotBlank) ?: packageId.take(64)),
                modifiedAtMillis = now, targetPackage = packageId, routeResearchSaves = true).also(folders::add)).id
        } else {
            require(destination == null || folders.any { it.id == destination })
            destination
        }
        val key = researchKey(text)
        if (current.strategies.any { it.isPermanent && it.folderId == folderId && researchKey(it.text) == key })
            return ResearchLibraryMutation(current, ResearchLibrarySave.ALREADY_SAVED)
        val command = Command(text = text, folderId = folderId, id = newId(),
            createdAtMillis = now, modifiedAtMillis = now, saved = true)
        return ResearchLibraryMutation(current.copy(folders = folders, strategies = listOf(command) + current.strategies),
            ResearchLibrarySave.SAVED)
    }

    fun savedResearchKeys(current: StrategyLibraryBackup, targetPackage: String?): Set<String> {
        val linked = current.folders.firstOrNull { targetPackage != null && it.targetPackage == targetPackage }
        if (targetPackage != null && linked == null) return emptySet()
        return current.strategies.asSequence().filter {
            it.isPermanent && (linked == null || linked.routeResearchSaves == false || it.folderId == linked.id)
        }.map { researchKey(it.text) }.toSet()
    }

    fun validName(name: String): Boolean = name.isNotBlank() && name.length <= 64

    fun validArguments(text: String): Boolean = text.isNotBlank() && text.length <= 32768 && '\u0000' !in text

    fun newId(): String = UUID.randomUUID().toString()

    private fun availableFolderName(folders: List<StrategyFolder>, name: String): String {
        if (folders.none { it.name.equals(name, ignoreCase = true) }) return name
        var number = 2
        while (true) {
            val suffix = " ($number)"
            val candidate = name.take(64 - suffix.length) + suffix
            if (folders.none { it.name.equals(candidate, ignoreCase = true) }) return candidate
            number++
        }
    }
}
