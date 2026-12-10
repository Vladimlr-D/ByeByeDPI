package io.github.romanvht.byedpi.utility

import com.google.gson.Gson
import io.github.romanvht.byedpi.data.Command
import io.github.romanvht.byedpi.data.StrategyFolder
import java.util.UUID

internal data class StrategyLibraryBackup(
    val version: Int,
    val folders: List<StrategyFolder>,
    val strategies: List<Command>,
)

internal data class OperatorFolderSave(
    val snapshot: StrategyLibraryBackup,
    val folderName: String,
    val alreadySaved: Boolean,
)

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
                (folder.description?.length ?: 0) <= 8192
        })
        require(snapshot.strategies.all { command ->
            validArguments(command.text) && (command.description?.length ?: 0) <= 8192 &&
                (command.revisions?.size ?: 0) <= 50 &&
                command.revisions.orEmpty().all { validArguments(it.text) }
        })
        return snapshot
    }

    /** A single library update, reusing a matching folder and exact strategy. */
    fun saveForOperator(snapshot: StrategyLibraryBackup, folderName: String, text: String, now: Long): OperatorFolderSave {
        require(validName(folderName) && folderName.none(Char::isISOControl) && validArguments(text))
        val existing = snapshot.folders.firstOrNull { it.name.trim().equals(folderName, ignoreCase = true) }
        val folder = existing ?: StrategyFolder(newId(), folderName, modifiedAtMillis = now)
        val duplicate = snapshot.strategies.any { it.folderId == folder.id && it.text == text }
        if (duplicate) return OperatorFolderSave(snapshot, folder.name, true)
        val command = Command(text = text, folderId = folder.id, id = newId(),
            createdAtMillis = now, modifiedAtMillis = now, saved = true)
        val next = snapshot.copy(
            folders = if (existing == null) snapshot.folders + folder else snapshot.folders,
            strategies = listOf(command) + snapshot.strategies,
        )
        return OperatorFolderSave(next, folder.name, false)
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
            val sameFolder = folders.firstOrNull { it == incoming }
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
