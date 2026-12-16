package io.github.romanvht.byedpi.utility

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import com.google.gson.Gson
import io.github.romanvht.byedpi.data.Command
import io.github.romanvht.byedpi.data.CommandRevision
import io.github.romanvht.byedpi.data.StrategyFolder

class HistoryUtils(context: Context) {
    private val context = context.applicationContext
    private val preferences: SharedPreferences = context.getPreferences()

    fun addCommand(command: String) {
        if (command.isBlank()) return
        changeHistory { history ->
            if (history.none { it.text == command }) {
                val transient = history.filter { !it.pinned && !it.isPermanent }
                val time = System.currentTimeMillis()
                history.add(0, Command(command, id = StrategyLibraryFormat.newId(), createdAtMillis = time))
                if (history.size > MAX_HISTORY_SIZE) transient.lastOrNull()?.let(history::remove)
            }
        }
    }

    fun updateCommand(id: String, edit: (Command) -> Command) = changeHistory { history ->
        val index = history.indexOfFirst { it.id == id }
        if (index >= 0) history[index] = edit(history[index]).copy(id = id)
    }

    fun removeCommand(id: String) = changeHistory { history ->
        history.removeAll { it.id == id }
        if (preferences.getString(SELECTED_ID, null) == id) preferences.edit { remove(SELECTED_ID) }
    }

    fun storeStrategy(folderId: String?, name: String?, description: String?, text: String, tags: List<String>?) {
        val time = System.currentTimeMillis()
        changeHistory { history ->
            val destination = folderId?.takeIf { id -> readFolders().any { it.id == id } }
            history.add(0, Command(
                text = text,
                name = name,
                folderId = destination,
                id = StrategyLibraryFormat.newId(),
                description = description,
                tags = tags,
                createdAtMillis = time,
                modifiedAtMillis = time,
                saved = true,
            ))
        }
    }

    var autoSaveByOperator: Boolean
        get() = preferences.getBoolean(AUTO_SAVE_OPERATOR, true)
        set(value) { preferences.edit { putBoolean(AUTO_SAVE_OPERATOR, value) } }

    /**
     * Call on IO. Null means use the existing manual picker, not a failed save.
     * The folder and strategy are persisted in the same preference transaction.
     */
    internal fun saveResearchStrategy(operator: String?, text: String): OperatorFolderSave? {
        val result = synchronized(lock) {
            if (!autoSaveByOperator || operator == null) return null
            val saved = StrategyLibraryFormat.saveForOperator(snapshot(), operator, text, System.currentTimeMillis())
            if (!saved.alreadySaved) {
                check(preferences.edit()
                    .putString(FOLDER_KEY, gson.toJson(saved.snapshot.folders))
                    .putString(HISTORY_KEY, gson.toJson(saved.snapshot.strategies))
                    .commit()) { "Strategy library write failed" }
            }
            saved
        }
        if (!result.alreadySaved) updateShortcuts()
        return result
    }

    /** Explicit folder selection, exact-command deduplication and one durable write. */
    internal fun saveResearchBatch(folderId: String?, commands: List<String>): Int {
        require(commands.size in 1..10 && commands.all(StrategyLibraryFormat::validArguments))
        val added = synchronized(lock) {
            check(folderId == null || readFolders().any { it.id == folderId }) { "Selected folder no longer exists" }
            val history = getHistory()
            val existing = history.filter { it.folderId == folderId && it.isPermanent }.mapTo(hashSetOf()) { it.text }
            val now = System.currentTimeMillis()
            val fresh = commands.distinct().filter { existing.add(it) }.map {
                Command(text = it, folderId = folderId, id = StrategyLibraryFormat.newId(),
                    createdAtMillis = now, modifiedAtMillis = now, saved = true)
            }
            if (fresh.isNotEmpty()) check(preferences.edit().putString(HISTORY_KEY, gson.toJson(fresh + history)).commit()) {
                "Strategy library write failed"
            }
            fresh.size
        }
        if (added > 0) updateShortcuts()
        return added
    }

    fun editStrategy(id: String, name: String?, description: String?, text: String, tags: List<String>?) {
        val time = System.currentTimeMillis()
        updateCommand(id) { it.withArguments(text, time).copy(name = name, description = description, tags = tags, saved = true) }
    }

    fun duplicate(command: Command) {
        storeStrategy(command.folderId, command.name, command.description, command.text, command.tags)
    }

    fun select(command: Command) {
        synchronized(lock) {
            val history = getHistory().map {
                if (it.id == command.id) {
                    it.copy(
                        lastSelectedAtMillis = System.currentTimeMillis(),
                        selectionCount = it.selectionCount.coerceIn(0, Int.MAX_VALUE - 1) + 1,
                    )
                } else {
                    it
                }
            }
            preferences.edit {
                putString("byedpi_cmd_args", command.text)
                putBoolean("byedpi_enable_cmd_settings", true)
                putString(SELECTED_ID, command.id)
                putString(HISTORY_KEY, gson.toJson(history))
            }
        }
        updateShortcuts()
    }

    fun selectedCommand(): Command? {
        if (!preferences.getCmdEnable()) return null
        val args = preferences.getCmdArgs()
        val selected = preferences.getString(SELECTED_ID, null)
        val matching = getHistory().filter { it.text == args }
        return matching.firstOrNull { it.id == selected } ?: matching.firstOrNull()
    }

    fun getHistory(): List<Command> = synchronized(lock) {
        val json = preferences.getString(HISTORY_KEY, null) ?: return@synchronized emptyList()
        val raw = gson.fromJson(json, Array<Command>::class.java)?.toList().orEmpty()
        val normalized = StrategyLibraryFormat.normalizeIds(raw)
        if (normalized != raw) writeHistory(normalized)
        normalized
    }

    fun getPinnedHistory(): List<Command> = getHistory().filter { it.pinned }

    fun saveHistory(history: List<Command>) {
        synchronized(lock) { writeHistory(StrategyLibraryFormat.normalizeIds(history)) }
        updateShortcuts()
    }

    fun clearAllHistory() = changeHistory { it.removeAll { command -> !command.isPermanent } }
    fun clearUnpinnedHistory() = changeHistory { it.removeAll { command -> !command.pinned && !command.isPermanent } }

    fun readFolders(): List<StrategyFolder> = synchronized(lock) {
        val json = preferences.getString(FOLDER_KEY, null) ?: return@synchronized emptyList()
        gson.fromJson(json, Array<StrategyFolder>::class.java)?.toList().orEmpty()
    }

    fun saveFolder(previousId: String?, name: String, description: String?): Boolean = synchronized(lock) {
        val folders = readFolders().toMutableList()
        if (folders.any { it.id != previousId && it.name.equals(name, ignoreCase = true) }) return@synchronized false
        val time = System.currentTimeMillis()
        if (previousId == null) {
            folders.add(StrategyFolder(StrategyLibraryFormat.newId(), name, description, modifiedAtMillis = time))
        } else {
            val index = folders.indexOfFirst { it.id == previousId }
            if (index < 0) return@synchronized false
            folders[index] = folders[index].copy(name = name, description = description, modifiedAtMillis = time)
        }
        writeFolders(folders)
        true
    }

    fun toggleFolderPin(id: String) = synchronized(lock) {
        writeFolders(readFolders().map { if (it.id == id) it.copy(pinned = !it.pinned) else it })
    }

    fun reorderFolder(id: String, delta: Int) = synchronized(lock) {
        val folders = readFolders().toMutableList()
        val source = folders.indexOfFirst { it.id == id }
        if (source < 0) return@synchronized
        val indices = folders.indices.filter { folders[it].pinned == folders[source].pinned }
        val destination = indices.getOrNull(indices.indexOf(source) + delta) ?: return@synchronized
        java.util.Collections.swap(folders, source, destination)
        writeFolders(folders)
    }

    fun reorderStrategy(id: String, delta: Int) = changeHistory { history ->
        val source = history.indexOfFirst { it.id == id }
        if (source >= 0) {
            val command = history[source]
            val indices = history.indices.filter {
                history[it].pinned == command.pinned && history[it].folderId == command.folderId
            }
            indices.getOrNull(indices.indexOf(source) + delta)?.let {
                java.util.Collections.swap(history, source, it)
            }
        }
    }

    fun deleteFolder(id: String) {
        synchronized(lock) {
            val folders = readFolders().filter { it.id != id }
            val commands = getHistory().map {
                if (it.folderId == id) it.copy(folderId = null, saved = true) else it
            }
            writeLibrary(folders, commands)
        }
        updateShortcuts()
    }

    fun moveStrategy(id: String, folderId: String?) = updateCommand(id) { command ->
        val destination = folderId?.takeIf { target -> readFolders().any { it.id == target } }
        command.copy(folderId = destination, saved = true)
    }

    internal fun snapshot(): StrategyLibraryBackup = synchronized(lock) {
        StrategyLibraryBackup(StrategyLibraryFormat.VERSION, readFolders(), getHistory())
    }

    internal fun importLibrary(backup: StrategyLibraryBackup) {
        synchronized(lock) {
            val merged = StrategyLibraryFormat.merge(snapshot(), backup)
            writeLibrary(merged.folders, merged.strategies)
        }
        updateShortcuts()
    }

    /** Restore the selected library section, not the active command or unrelated settings. */
    internal fun replaceBackup(snapshot: StrategyLibraryBackup) {
        synchronized(lock) {
            val commands = StrategyLibraryFormat.normalizeIds(snapshot.strategies)
            val selected = preferences.getString(SELECTED_ID, null)
            val editor = preferences.edit()
                .putString(FOLDER_KEY, gson.toJson(snapshot.folders))
                .putString(HISTORY_KEY, gson.toJson(commands))
            if (selected != null && commands.none { it.id == selected }) editor.remove(SELECTED_ID)
            check(editor.commit()) { "Strategy library restore failed" }
        }
        updateShortcuts()
    }

    private fun changeHistory(change: (MutableList<Command>) -> Unit) {
        synchronized(lock) {
            val history = getHistory().toMutableList()
            change(history)
            writeHistory(history)
        }
        updateShortcuts()
    }

    private fun writeHistory(history: List<Command>) {
        preferences.edit { putString(HISTORY_KEY, gson.toJson(history)) }
    }

    private fun writeFolders(folders: List<StrategyFolder>) {
        preferences.edit { putString(FOLDER_KEY, gson.toJson(folders)) }
    }

    private fun writeLibrary(folders: List<StrategyFolder>, strategies: List<Command>) {
        preferences.edit {
            putString(FOLDER_KEY, gson.toJson(folders))
            putString(HISTORY_KEY, gson.toJson(strategies))
        }
    }

    private fun updateShortcuts() {
        runCatching { ShortcutUtils.update(context) }
            .onFailure { Log.w("HistoryUtils", "Failed to update strategy shortcuts", it) }
    }

    private fun Command.withArguments(arguments: String, time: Long): Command = copy(
        text = arguments,
        modifiedAtMillis = time,
        revisions = if (text == arguments) revisions
            else (revisions.orEmpty() + CommandRevision(text, time)).takeLast(50),
    )

    private companion object {
        const val HISTORY_KEY = "byedpi_command_history"
        const val FOLDER_KEY = "netevolve_strategy_folders"
        const val SELECTED_ID = "netevolve_selected_strategy_id"
        const val AUTO_SAVE_OPERATOR = "netevolve_library_auto_save_operator"
        const val MAX_HISTORY_SIZE = 40
        val gson = Gson()
        val lock = Any()
    }
}
