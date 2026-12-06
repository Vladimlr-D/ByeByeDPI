package io.github.romanvht.byedpi.activities

import android.os.Bundle
import android.widget.EditText
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.gson.Gson
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.data.Command
import io.github.romanvht.byedpi.utility.HistoryUtils
import io.github.romanvht.byedpi.utility.getPreferences
import java.util.UUID

class StrategyLibraryActivity : BaseActivity() {
    private data class Folder(val id: String, val name: String)
    private lateinit var panel: LinearLayout
    private lateinit var toolbar: MaterialToolbar
    private val history by lazy { HistoryUtils(this) }
    private var folderId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lab)
        findViewById<android.view.View>(R.id.lab_navigation).isVisible = false
        panel = findViewById(R.id.lab_content)
        toolbar = findViewById(R.id.toolbar)
        toolbar.setNavigationIcon(R.drawable.ic_close)
        toolbar.setNavigationContentDescription(android.R.string.cancel)
        toolbar.setNavigationOnClickListener {
            if (folderId == null) finish() else {
                folderId = null
                render()
            }
        }
        folderId = savedInstanceState?.getString("folder")
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("folder", folderId)
        super.onSaveInstanceState(outState)
    }

    private fun folders(): List<Folder> = runCatching {
        Gson().fromJson(getPreferences().getString(FOLDER_KEY, "[]"), Array<Folder>::class.java).toList()
    }.getOrDefault(emptyList())

    private fun render() {
        panel.removeAllViews()
        val folders = folders()
        val opened = folders.firstOrNull { it.id == folderId }
        val commands = history.getHistory()
        toolbar.title = opened?.name ?: getString(R.string.ne_folders)
        if (opened == null) {
            button(getString(R.string.ne_add_folder)) { editFolder(null) }
            for (folder in folders) {
                button(getString(R.string.ne_folder_count, folder.name, commands.count { it.folderId == folder.id })) {
                    folderId = folder.id
                    render()
                }
            }
        } else {
            button(getString(R.string.ne_rename_folder)) { editFolder(opened) }
        }
        val visible = if (opened == null) commands.filter { cmd -> folders.none { it.id == cmd.folderId } }
        else commands.filter { it.folderId == opened.id }
        for (command in visible) {
            button(listOfNotNull(command.name, command.text).joinToString("\n")) { move(command, folders) }
        }
    }

    private fun editFolder(current: Folder?) {
        val input = EditText(this).apply {
            isSingleLine = true
            setText(current?.name)
        }
        val dialog = AlertDialog.Builder(this).setTitle(if (current == null) R.string.ne_add_folder else R.string.ne_rename_folder)
            .setView(input).setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = input.text.toString().trim()
                if (name.length !in 1..64 || folders().any { it.id != current?.id && it.name.equals(name, true) }) {
                    input.error = getString(R.string.ne_folder_name)
                    return@setOnClickListener
                }
                val all = folders().toMutableList()
                if (current == null) all.add(Folder(UUID.randomUUID().toString(), name))
                else all.indexOfFirst { it.id == current.id }.takeIf { it >= 0 }?.let { all[it] = current.copy(name = name) }
                getPreferences().edit().putString(FOLDER_KEY, Gson().toJson(all)).apply()
                dialog.dismiss()
                render()
            }
        }
        dialog.show()
    }

    private fun move(command: Command, folders: List<Folder>) {
        val names = listOf(getString(R.string.ne_unfiled)) + folders.map(Folder::name)
        AlertDialog.Builder(this).setTitle(R.string.ne_move_strategy)
            .setItems(names.toTypedArray()) { _, index ->
                val target = folders.getOrNull(index - 1)?.id
                history.saveHistory(history.getHistory().map {
                    if (it.text == command.text) it.copy(folderId = target) else it
                })
                render()
            }.show()
    }

    private fun button(label: String, onClick: () -> Unit) {
        panel.addView(MaterialButton(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { onClick() }
        }, LinearLayout.LayoutParams(-1, -2))
    }

    private companion object {
        const val FOLDER_KEY = "netevolve_strategy_folders"
    }
}
