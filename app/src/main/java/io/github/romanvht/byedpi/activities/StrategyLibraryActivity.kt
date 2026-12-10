package io.github.romanvht.byedpi.activities

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.net.VpnService
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.Menu
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.PopupMenu
import androidx.appcompat.widget.SearchView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.data.AppStatus
import io.github.romanvht.byedpi.data.Command
import io.github.romanvht.byedpi.data.Mode
import io.github.romanvht.byedpi.data.StrategyFolder
import io.github.romanvht.byedpi.services.ServiceManager
import io.github.romanvht.byedpi.ui.ApplicationPicker
import io.github.romanvht.byedpi.services.TestService
import io.github.romanvht.byedpi.services.appStatus
import io.github.romanvht.byedpi.utility.ClipboardUtils
import io.github.romanvht.byedpi.utility.HistoryUtils
import io.github.romanvht.byedpi.utility.StrategyLibraryFormat
import io.github.romanvht.byedpi.utility.getPreferences
import io.github.romanvht.byedpi.utility.mode
import java.io.ByteArrayOutputStream
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class StrategyLibraryActivity : BaseActivity() {
    private enum class Sort { MANUAL, NAME, CREATED, CHANGED, USAGE }
    private enum class Filter { ALL, PINNED, SELECTED, TAGGED }
    private val catalog by lazy { HistoryUtils(this) }
    private lateinit var panel: LinearLayout
    private lateinit var toolbar: MaterialToolbar
    private lateinit var search: SearchView
    private var folderId: String? = null
    private val expanded = mutableSetOf<String>()
    private var sort = Sort.MANUAL
    private var filter = Filter.ALL
    private val sortLabels = intArrayOf(
        R.string.r2_library_manual, R.string.r2_library_by_name, R.string.r2_library_created,
        R.string.r2_library_modified, R.string.r2_library_usage,
    )
    private val filterLabels = intArrayOf(
        R.string.r2_library_show_all, R.string.r2_library_pinned_only, R.string.r2_library_selected_only,
        R.string.r2_library_with_tags,
    )
    private val importDocument = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = contentResolver.openInputStream(uri)?.use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        var size = 0
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            size += count
                            require(size <= StrategyLibraryFormat.MAX_FILE_SIZE)
                            output.write(buffer, 0, count)
                        }
                        output.toString("UTF-8")
                    } ?: error("No strategy input")
                    catalog.importLibrary(StrategyLibraryFormat.decode(text))
                }
            }
            toast(if (result.isSuccess) R.string.r2_library_imported else R.string.r2_library_file_error)
            render()
        }
    }
    private val exportDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = StrategyLibraryFormat.encode(catalog.snapshot())
                    require(text.toByteArray(Charsets.UTF_8).size <= StrategyLibraryFormat.MAX_FILE_SIZE)
                    checkNotNull(contentResolver.openOutputStream(uri)).bufferedWriter(Charsets.UTF_8).use {
                        it.write(text)
                    }
                }
            }
            toast(if (result.isSuccess) R.string.r2_library_exported else R.string.r2_library_file_error)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_strategy_library)
        panel = findViewById(R.id.strategy_library_panel)
        toolbar = findViewById(R.id.strategy_library_toolbar)
        search = findViewById(R.id.strategy_library_search)
        val width = resources.configuration.screenWidthDp
        if (width > 760) {
            val body = findViewById<View>(R.id.strategy_library_body)
            body.layoutParams = body.layoutParams.apply { this.width = dp(760) }
        }
        folderId = if (savedInstanceState == null) intent.getStringExtra(EXTRA_FOLDER) else savedInstanceState.getString(EXTRA_FOLDER)
        savedInstanceState?.getStringArrayList("expanded")?.let(expanded::addAll)
        sort = Sort.entries[savedInstanceState?.getInt("sort") ?: 0]
        filter = Filter.entries[savedInstanceState?.getInt("filter") ?: 0]
        search.setQuery(savedInstanceState?.getString("query").orEmpty(), false)
        search.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean {
                search.clearFocus()
                return true
            }

            override fun onQueryTextChange(newText: String?): Boolean {
                render()
                return true
            }
        })
        toolbar.setNavigationContentDescription(R.string.r2_library_back)
        toolbar.setNavigationOnClickListener { navigateBack() }
        toolbar.menu.add(getString(R.string.r2_library_import)).setOnMenuItemClickListener {
            importDocument.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
            true
        }
        toolbar.menu.add(getString(R.string.r2_library_export)).setOnMenuItemClickListener {
            exportDocument.launch("netevolve-strategies.json")
            true
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = navigateBack()
        })
        if (savedInstanceState == null) {
            when {
                intent.getBooleanExtra(EXTRA_CREATE, false) -> editFolder(null)
                intent.getBooleanExtra(EXTRA_SEARCH, false) -> search.requestFocus()
                else -> intent.getStringExtra(EXTRA_ARGUMENTS)?.let { arguments ->
                    chooseFolder(R.string.r2_library_save_in_folder) { destination ->
                        editStrategy(null, destination, arguments)
                    }
                }
            }
        }
        ServiceManager.refresh(this)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(EXTRA_FOLDER, folderId)
        outState.putStringArrayList("expanded", ArrayList(expanded))
        outState.putString("query", search.query.toString())
        outState.putInt("sort", sort.ordinal)
        outState.putInt("filter", filter.ordinal)
        super.onSaveInstanceState(outState)
    }

    private fun navigateBack() {
        if (folderId == null) finish() else openFolder(null)
    }

    private fun openFolder(id: String?) {
        folderId = id
        search.clearFocus()
        render()
        findViewById<androidx.core.widget.NestedScrollView>(R.id.strategy_library_scroll).scrollTo(0, 0)
    }

    private fun render() {
        val folders = catalog.readFolders()
        val commands = catalog.getHistory()
        val current = folders.firstOrNull { it.id == folderId }
        val selection = catalog.selectedCommand()?.id
        val query = search.query.toString().trim()
        val matching = matching(commands, selection, query)
        panel.removeAllViews()
        toolbar.title = if (current == null) getString(R.string.ne_folders) else getString(R.string.r2_library_folder)
        if (current != null) {
            folderCard(current, commands.count { it.folderId == current.id }, details = true)
        }
        val controls = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val addLabel = if (current == null) R.string.r2_library_add else R.string.r2_library_add_strategy
        controls.addView(button(addLabel) { if (current == null) chooseAdd() else editStrategy(null, current.id) }, part())
        controls.addView(button(R.string.r2_library_sort) { chooseSort() }, part())
        controls.addView(button(R.string.r2_library_filter) { chooseFilter() }, part())
        panel.addView(controls)

        if (current != null) {
            val visible = matching.filter { it.folderId == current.id }
            visible.forEach { strategyCard(it, selection) }
            if (visible.isEmpty()) emptyText()
            return
        }

        for (folder in folders.sortedByDescending(StrategyFolder::pinned)) {
            val children = matching.filter { it.folderId == folder.id }
            if (query.isNotBlank() &&
                !folder.name.contains(query, ignoreCase = true) &&
                folder.description?.contains(query, ignoreCase = true) != true &&
                children.isEmpty()
            ) continue
            folderCard(folder, commands.count { it.folderId == folder.id }, details = false)
            if (folder.id in expanded || query.isNotBlank()) {
                children.forEach { strategyCard(it, selection, dp(16)) }
                if (children.isEmpty()) emptyText(inset = dp(16))
            }
        }
        val folderIds = folders.mapTo(mutableSetOf(), StrategyFolder::id)
        val unfiled = matching.filter { it.folderId !in folderIds }
        if (unfiled.isNotEmpty()) {
            panel.addView(label(getString(R.string.ne_unfiled), 15, R.color.lab_muted, true).apply {
                setPadding(dp(4), dp(12), 0, dp(6))
            })
            unfiled.forEach { strategyCard(it, selection) }
        } else if (folders.isEmpty() || query.isNotBlank() && panel.childCount == 1) {
            emptyText()
        }
    }

    private fun matching(commands: List<Command>, selected: String?, query: String): List<Command> {
        val filtered = commands.filter { command ->
            val passesFilter = when (filter) {
                Filter.ALL -> true
                Filter.PINNED -> command.pinned
                Filter.SELECTED -> selected != null && command.id == selected
                Filter.TAGGED -> !command.tags.isNullOrEmpty()
            }
            passesFilter && (query.isBlank() ||
                listOfNotNull(command.name, command.description, command.text)
                    .any { it.contains(query, ignoreCase = true) } ||
                command.tags.orEmpty().any { it.contains(query, ignoreCase = true) })
        }
        val ordered = when (sort) {
            Sort.MANUAL -> filtered
            Sort.NAME -> filtered.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { displayName(it) })
            Sort.CREATED -> filtered.sortedByDescending { it.createdAtMillis }
            Sort.CHANGED -> filtered.sortedByDescending { it.modifiedAtMillis }
            Sort.USAGE -> filtered.sortedByDescending { it.selectionCount }
        }
        return ordered.sortedByDescending(Command::pinned)
    }

    private fun folderCard(folder: StrategyFolder, count: Int, details: Boolean) {
        val (card, content) = card()
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(icon(R.drawable.ic_folder, tinted = R.color.lab_accent), LinearLayout.LayoutParams(dp(40), dp(40)))
        val titles = column()
        titles.addView(label(folder.name, 16, R.color.lab_text, true))
        val flags = buildList {
            add(resources.getQuantityString(R.plurals.r2_library_strategy_count, count, count))
            if (folder.pinned) add(getString(R.string.r2_library_pinned))
            folder.targetPackage?.let { packageId ->
                val app = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageId, 0)).toString() }
                    .getOrDefault(packageId)
                add(getString(if (folder.routeResearchSaves == false) R.string.r10_folder_routing_off
                    else R.string.r10_folder_routing_on, app))
            }
            if (details) folder.modifiedAtMillis?.let { add(getString(R.string.r2_library_updated_on, formatDate(it))) }
        }
        titles.addView(label(flags.joinToString(" · "), 12, R.color.lab_muted))
        header.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        if (!details) {
            val expand = iconButton(R.drawable.ic_r2_library_expand,
                if (folder.id in expanded) R.string.r2_library_collapse else R.string.r2_library_expand) {
                if (!expanded.add(folder.id)) expanded.remove(folder.id)
                render()
            }
            expand.rotation = if (folder.id in expanded) 180f else 0f
            header.addView(expand, actionSize())
            titles.setOnClickListener { openFolder(folder.id) }
            titles.contentDescription = getString(R.string.r2_library_open_folder, folder.name)
        }
        header.addView(menuButton { anchor -> folderMenu(anchor, folder) }, actionSize())
        content.addView(header)
        folder.description?.takeIf(String::isNotBlank)?.let {
            content.addView(label(it, 13, R.color.lab_muted).apply {
                setPadding(dp(8), dp(6), dp(8), dp(4))
            })
        }
        attach(card)
    }

    private fun strategyCard(command: Command, selected: String?, inset: Int = 0) {
        val active = selected != null && command.id == selected
        val (card, content) = card(active)
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val mark = if (command.pinned) R.drawable.ic_pinned else R.drawable.ne_flask
        header.addView(icon(mark, R.color.lab_accent), LinearLayout.LayoutParams(dp(36), dp(36)))
        val fields = column()
        fields.addView(label(displayName(command), 15, R.color.lab_text, true))
        val args = label(command.text, 12, R.color.lab_muted).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(3), 0, 0)
        }
        fields.addView(args)
        val status = if (active) {
            getString(R.string.r2_library_selected_status) + " · " + getString(R.string.r2_library_no_measurements)
        } else {
            getString(R.string.r2_library_no_measurements)
        }
        fields.addView(label(status, 12, if (active) R.color.lab_success else R.color.lab_muted).apply {
            setPadding(0, dp(5), 0, 0)
        })
        fields.setOnClickListener { showDetails(command) }
        header.addView(fields, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(menuButton { anchor -> strategyMenu(anchor, command) }, actionSize())
        content.addView(header)
        command.description?.takeIf(String::isNotBlank)?.let {
            content.addView(label(it, 13, R.color.lab_muted).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(8), dp(6), dp(8), dp(4))
            })
        }
        attach(card, inset)
    }

    private fun folderMenu(anchor: View, folder: StrategyFolder) {
        PopupMenu(this, anchor).apply {
            entry(R.string.r2_library_open) { openFolder(folder.id) }
            entry(R.string.r2_library_add_strategy) { editStrategy(null, folder.id) }
            entry(if (folder.pinned) R.string.cmd_history_unpin else R.string.cmd_history_pin) {
                catalog.toggleFolderPin(folder.id)
                render()
            }
            entry(R.string.r2_library_edit_folder) { editFolder(folder) }
            entry(R.string.r10_folder_link_app) { linkResearchApplication(folder) }
            if (folder.targetPackage != null) {
                entry(if (folder.routeResearchSaves == false) R.string.r10_folder_enable_routing
                    else R.string.r10_folder_disable_routing) {
                    if (!catalog.configureResearchRouting(folder.id, folder.targetPackage, folder.routeResearchSaves == false))
                        toast(R.string.r10_folder_routing_error)
                    render()
                }
            }
            entry(R.string.r2_library_move_up) { catalog.reorderFolder(folder.id, -1); render() }
            entry(R.string.r2_library_move_down) { catalog.reorderFolder(folder.id, 1); render() }
            entry(R.string.r2_library_delete_folder) {
                AlertDialog.Builder(this@StrategyLibraryActivity)
                    .setTitle(R.string.r2_library_delete_folder)
                    .setMessage(getString(R.string.r2_library_delete_folder_message, folder.name))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.cmd_history_delete) { _, _ ->
                        catalog.deleteFolder(folder.id)
                        expanded.remove(folder.id)
                        if (folderId == folder.id) openFolder(null) else render()
                    }.show()
            }
        }.show()
    }

    private fun strategyMenu(anchor: View, command: Command) {
        val id = command.id ?: return
        PopupMenu(this, anchor).apply {
            entry(R.string.cmd_history_apply) { applyStrategy(command) }
            entry(if (command.pinned) R.string.cmd_history_unpin else R.string.cmd_history_pin) {
                catalog.updateCommand(id) { it.copy(pinned = !it.pinned) }
                render()
            }
            entry(R.string.cmd_history_rename) { rename(command, id) }
            entry(R.string.cmd_history_edit) { editStrategy(command, command.folderId) }
            entry(R.string.cmd_history_copy) { ClipboardUtils.copy(this@StrategyLibraryActivity, command.text) }
            entry(R.string.r2_library_duplicate) { catalog.duplicate(command); render() }
            entry(R.string.ne_move_strategy) {
                chooseFolder(R.string.ne_move_strategy) { catalog.moveStrategy(id, it); render() }
            }
            entry(R.string.r2_library_improve) {
                startActivity(Intent(this@StrategyLibraryActivity, LabResearchActivity::class.java)
                    .putExtra("improve", true).putExtra("command", command.text))
            }
            entry(R.string.r2_library_move_up) { catalog.reorderStrategy(id, -1); render() }
            entry(R.string.r2_library_move_down) { catalog.reorderStrategy(id, 1); render() }
            entry(R.string.cmd_history_delete) {
                AlertDialog.Builder(this@StrategyLibraryActivity)
                    .setTitle(R.string.cmd_history_delete)
                    .setMessage(getString(R.string.r2_library_delete_strategy_message, displayName(command)))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.cmd_history_delete) { _, _ ->
                        catalog.removeCommand(id)
                        render()
                    }.show()
            }
        }.show()
    }

    private fun PopupMenu.entry(title: Int, action: () -> Unit) {
        menu.add(Menu.NONE, View.generateViewId(), Menu.NONE, title).setOnMenuItemClickListener { action(); true }
    }

    private fun applyStrategy(command: Command) {
        if (TestService.isRunning) {
            toast(R.string.r2_library_apply_busy)
            return
        }
        val running = appStatus.first == AppStatus.Running
        if (!running) {
            catalog.select(command)
            toast(R.string.r2_library_selected_notice)
            render()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.cmd_history_apply)
            .setMessage(R.string.r2_library_apply_restart)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.cmd_history_apply) { _, _ ->
                if (TestService.isRunning) {
                    toast(R.string.r2_library_apply_busy)
                } else {
                    val mode = getPreferences().mode()
                    if (mode == Mode.VPN && VpnService.prepare(this) != null) {
                        toast(R.string.r2_library_vpn_permission)
                        return@setPositiveButton
                    }
                    catalog.select(command)
                    ServiceManager.restart(this, mode)
                    toast(R.string.service_restart)
                    render()
                }
            }.show()
    }

    private fun showDetails(command: Command) {
        val content = column().apply { setPadding(dp(20), dp(10), dp(20), dp(12)) }
        fun detail(value: String) {
            content.addView(label(value, 14, R.color.lab_text).apply {
                setTextIsSelectable(true)
                setPadding(0, dp(6), 0, dp(6))
            })
        }
        command.description?.takeIf(String::isNotBlank)?.let { detail(it) }
        detail(command.text)
        if (!command.tags.isNullOrEmpty()) detail(command.tags.joinToString(" · "))
        command.createdAtMillis?.let { detail(getString(R.string.r2_library_created_on, formatDate(it))) }
        command.modifiedAtMillis?.let { detail(getString(R.string.r2_library_updated_on, formatDate(it))) }
        detail(getString(R.string.r2_library_no_measurements))
        for (revision in command.revisions.orEmpty().asReversed()) {
            detail(getString(R.string.r2_library_revision, formatDate(revision.savedAtMillis), revision.text))
        }
        AlertDialog.Builder(this).setTitle(displayName(command))
            .setView(ScrollView(this).apply { addView(content) })
            .setNeutralButton(R.string.cmd_history_copy) { _, _ -> ClipboardUtils.copy(this, command.text) }
            .setPositiveButton(android.R.string.ok, null).show()
    }

    private fun chooseAdd() {
        AlertDialog.Builder(this)
            .setItems(arrayOf(getString(R.string.ne_add_folder), getString(R.string.r2_library_add_strategy))) { _, index ->
                if (index == 0) editFolder(null) else editStrategy(null, null)
            }.show()
    }

    private fun chooseSort() {
        AlertDialog.Builder(this).setTitle(R.string.r2_library_sort)
            .setSingleChoiceItems(sortLabels.map { getString(it) }.toTypedArray(), sort.ordinal) { dialog, index ->
                sort = Sort.entries[index]
                dialog.dismiss()
                render()
            }.show()
    }

    private fun chooseFilter() {
        AlertDialog.Builder(this).setTitle(R.string.r2_library_filter)
            .setSingleChoiceItems(filterLabels.map { getString(it) }.toTypedArray(), filter.ordinal) { dialog, index ->
                filter = Filter.entries[index]
                dialog.dismiss()
                render()
            }.show()
    }

    private fun chooseFolder(title: Int, onChoice: (String?) -> Unit) {
        val folders = catalog.readFolders().sortedByDescending(StrategyFolder::pinned)
        val names = listOf(getString(R.string.ne_unfiled)) + folders.map(StrategyFolder::name)
        AlertDialog.Builder(this).setTitle(title).setItems(names.toTypedArray()) { _, index ->
            onChoice(folders.getOrNull(index - 1)?.id)
        }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun linkResearchApplication(folder: StrategyFolder) {
        val dialog = AlertDialog.Builder(this).setTitle(R.string.r10_folder_link_app)
            .setNegativeButton(android.R.string.cancel, null).create()
        val picker = ApplicationPicker(this, lifecycleScope, setOfNotNull(folder.targetPackage), multiple = false) { chosen ->
            val packageId = chosen.singleOrNull()
            if (catalog.configureResearchRouting(folder.id, packageId,
                    packageId != null && (packageId != folder.targetPackage || folder.routeResearchSaves != false))) {
                dialog.dismiss()
                render()
            } else toast(R.string.r10_folder_routing_error)
        }
        dialog.setView(picker.view(dp((resources.configuration.screenHeightDp - 292).coerceIn(56, 440))))
        dialog.show()
    }

    private fun editFolder(current: StrategyFolder?) {
        val name = input(R.string.r2_library_name, current?.name, 1)
        val description = input(R.string.r2_library_description, current?.description, 3)
        editor(if (current == null) R.string.ne_add_folder else R.string.r2_library_edit_folder, listOf(name, description)) {
            val title = name.text.toString().trim()
            val notes = description.text.toString().trim().ifEmpty { null }
            if (!StrategyLibraryFormat.validName(title)) {
                name.error = getString(R.string.ne_folder_name)
                return@editor false
            }
            if ((notes?.length ?: 0) > 8192) {
                description.error = getString(R.string.r2_library_text_length)
                return@editor false
            }
            if (!catalog.saveFolder(current?.id, title, notes)) {
                name.error = getString(R.string.ne_folder_name)
                return@editor false
            }
            if (current == null) {
                val created = catalog.readFolders().firstOrNull { it.name == title }
                if (created != null) expanded.add(created.id)
            }
            render()
            true
        }
    }

    private fun rename(command: Command, id: String) {
        val edit = input(R.string.r2_library_name, command.name, 1)
        editor(R.string.cmd_history_rename, listOf(edit)) {
            val name = edit.text.toString().trim()
            if (name.length > 64) {
                edit.error = getString(R.string.r2_library_name_length)
                return@editor false
            }
            catalog.updateCommand(id) { it.copy(name = name.ifEmpty { null }, modifiedAtMillis = System.currentTimeMillis(), saved = true) }
            render()
            true
        }
    }

    private fun editStrategy(current: Command?, destination: String?, initialArguments: String? = null) {
        val name = input(R.string.r2_library_name, current?.name, 1)
        val description = input(R.string.r2_library_description, current?.description, 2)
        val args = input(R.string.r2_library_arguments, current?.text ?: initialArguments, 4)
        args.typeface = Typeface.MONOSPACE
        val tags = input(R.string.r2_library_tags, current?.tags?.joinToString(", "), 1)
        editor(if (current == null) R.string.r2_library_add_strategy else R.string.cmd_history_edit,
            listOf(name, description, args, tags)) {
            val title = name.text.toString().trim().ifEmpty { null }
            val notes = description.text.toString().trim().ifEmpty { null }
            val raw = args.text.toString()
            val keywords = tags.text.toString().split(',').map(String::trim).filter(String::isNotEmpty).distinct()
            if ((title?.length ?: 0) > 64) {
                name.error = getString(R.string.r2_library_name_length)
                return@editor false
            }
            if ((notes?.length ?: 0) > 8192 || keywords.size > 20 || keywords.any { it.length > 64 }) {
                val invalid = if ((notes?.length ?: 0) > 8192) description else tags
                invalid.error = getString(R.string.r2_library_text_length)
                return@editor false
            }
            if (!StrategyLibraryFormat.validArguments(raw)) {
                args.error = getString(R.string.r2_library_invalid_arguments)
                return@editor false
            }
            if (current?.id == null) catalog.storeStrategy(destination, title, notes, raw, keywords.ifEmpty { null })
            else catalog.editStrategy(current.id, title, notes, raw, keywords.ifEmpty { null })
            destination?.let(expanded::add)
            render()
            true
        }
    }

    private fun editor(title: Int, inputs: List<EditText>, save: () -> Boolean) {
        val fields = column().apply {
            setPadding(dp(20), dp(8), dp(20), dp(12))
            for (input in inputs) addView(input, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
        val dialog = AlertDialog.Builder(this).setTitle(title)
            .setView(ScrollView(this).apply { addView(fields) })
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { if (save()) dialog.dismiss() }
        }
        dialog.show()
    }

    private fun input(label: Int, text: String?, lines: Int) = EditText(this).apply {
        hint = getString(label)
        inputType = if (lines == 1) InputType.TYPE_CLASS_TEXT
            else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        minLines = lines
        gravity = Gravity.TOP or Gravity.START
        setText(text)
        if (lines == 1) isSingleLine = true
    }

    private fun displayName(command: Command): String =
        command.name?.takeIf(String::isNotBlank) ?: getString(R.string.r2_library_untitled)

    private fun formatDate(time: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(time))
    private fun toast(title: Int) = Toast.makeText(this, title, Toast.LENGTH_SHORT).show()
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun color(id: Int) = ContextCompat.getColor(this, id)
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun actionSize() = LinearLayout.LayoutParams(dp(48), dp(48))
    private fun part() = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(5) }
    private fun button(title: Int, onClick: () -> Unit) = MaterialButton(this).apply {
        setText(title)
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        textSize = 12f
        setOnClickListener { onClick() }
    }

    private fun label(text: String, size: Int, tint: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text
        textSize = size.toFloat()
        setTextColor(color(tint))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun icon(insetIcon: Int, tinted: Int) = ImageView(this).apply {
        setImageResource(insetIcon)
        imageTintList = ColorStateList.valueOf(color(tinted))
        setPadding(dp(8), dp(8), dp(8), dp(8))
        scaleType = ImageView.ScaleType.CENTER_INSIDE
    }

    private fun iconButton(icon: Int, description: Int, click: (View) -> Unit) = ImageButton(this).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(color(R.color.lab_muted))
        contentDescription = getString(description)
        val backgroundValue = android.util.TypedValue()
        if (theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, backgroundValue, true)) {
            setBackgroundResource(backgroundValue.resourceId)
        }
        setOnClickListener(click)
    }

    private fun menuButton(click: (View) -> Unit) =
        iconButton(R.drawable.ic_r2_library_more, R.string.r2_library_actions, click)

    private fun card(selected: Boolean = false): Pair<MaterialCardView, LinearLayout> {
        val card = MaterialCardView(this).apply {
            radius = dp(15).toFloat()
            setCardBackgroundColor(color(R.color.lab_surface))
            strokeColor = color(if (selected) R.color.lab_accent else R.color.lab_border)
            strokeWidth = dp(if (selected) 2 else 1)
            cardElevation = 0f
        }
        val body = column().apply { setPadding(dp(9), dp(8), dp(5), dp(8)) }
        card.addView(body, LinearLayout.LayoutParams(-1, -2))
        return card to body
    }

    private fun attach(card: View, inset: Int = 0) {
        panel.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
            marginStart = inset
            bottomMargin = dp(8)
        })
    }

    private fun emptyText(inset: Int = 0) {
        attach(label(getString(R.string.r2_library_empty), 13, R.color.lab_muted).apply {
            setPadding(dp(6), dp(8), 0, dp(6))
        }, inset)
    }

    companion object {
        private const val EXTRA_FOLDER = "library_folder_id"
        private const val EXTRA_ARGUMENTS = "library_arguments"
        private const val EXTRA_CREATE = "library_create_folder"
        private const val EXTRA_SEARCH = "library_search"

        fun folderIntent(context: Context, folderId: String): Intent =
            Intent(context, StrategyLibraryActivity::class.java).putExtra(EXTRA_FOLDER, folderId)

        fun createFolderIntent(context: Context): Intent =
            Intent(context, StrategyLibraryActivity::class.java).putExtra(EXTRA_CREATE, true)

        fun searchIntent(context: Context): Intent =
            Intent(context, StrategyLibraryActivity::class.java).putExtra(EXTRA_SEARCH, true)

        fun saveIntent(context: Context, rawArguments: String): Intent =
            Intent(context, StrategyLibraryActivity::class.java).putExtra(EXTRA_ARGUMENTS, rawArguments)
    }
}
