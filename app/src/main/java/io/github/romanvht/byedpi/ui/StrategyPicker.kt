package io.github.romanvht.byedpi.ui

import android.content.Context
import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableString
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.view.View
import android.view.ViewGroup
import android.widget.CheckedTextView
import android.widget.ArrayAdapter
import android.widget.ListView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SearchView
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.data.Command
import io.github.romanvht.byedpi.utility.HistoryUtils

/** Read-only view of the existing strategy library. */
internal fun showStrategyPicker(context: Context, multiple: Boolean, apply: (List<String>, Boolean) -> Unit) {
    val ui = R2Ui(context)
    val library = HistoryUtils(context).snapshot()
    val folders = library.folders.associateBy { it.id }
    val entries = library.strategies.filter { !multiple || it.text.none { char -> char == '\n' || char == '\r' } }
        .sortedWith(compareByDescending<Command> { it.pinned || folders[it.folderId]?.pinned == true }
            .thenByDescending { it.lastSelectedAtMillis ?: it.modifiedAtMillis ?: 0L })
    val labels = entries.map { command ->
        val title = listOfNotNull(folders[command.folderId]?.name,
            command.name?.takeIf(String::isNotBlank) ?: context.getString(R.string.r11_picker_unnamed),
            context.getString(R.string.r2_library_pinned).takeIf { command.pinned }).joinToString(" · ")
        SpannableString("$title\n${command.text}").apply {
            setSpan(StyleSpan(Typeface.BOLD), 0, title.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (command.text.isNotEmpty()) {
                setSpan(TypefaceSpan("monospace"), title.length + 1, length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }
    val selected = linkedSetOf<Int>()
    var visible = labels.indices.toList()
    val list = ListView(context).apply {
        choiceMode = if (multiple) ListView.CHOICE_MODE_MULTIPLE else ListView.CHOICE_MODE_SINGLE
    }
    val empty = ui.label(context.getText(R.string.r8_picker_empty), 13, R.color.lab_muted)
    val search = SearchView(context).apply {
        isIconified = false
        queryHint = context.getString(R.string.r8_picker_search)
    }
    val height = ui.dp((context.resources.configuration.screenHeightDp - 260).coerceIn(100, 440))
    val content = ui.column().apply {
        ui.add(this, search)
        ui.add(this, empty)
        addView(list, android.widget.LinearLayout.LayoutParams(-1, height))
    }
    val dialog = AlertDialog.Builder(context).setTitle(R.string.r8_picker_title).setView(content)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(if (multiple) R.string.r8_picker_add else android.R.string.ok) { _, _ ->
            apply(selected.map { entries[it].text }, !multiple)
        }.apply {
            if (multiple) setNeutralButton(R.string.r8_picker_replace) { _, _ ->
                apply(selected.map { entries[it].text }, true)
            }
        }.create()
    fun updateActions() {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = selected.isNotEmpty()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.isEnabled = selected.isNotEmpty()
    }
    fun render(query: String) {
        visible = labels.indices.filter { labels[it].contains(query.trim(), ignoreCase = true) }
        val layout = if (multiple) android.R.layout.simple_list_item_multiple_choice else android.R.layout.simple_list_item_single_choice
        list.adapter = object : ArrayAdapter<CharSequence>(context, layout, visible.map(labels::get)) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                return (super.getView(position, convertView, parent) as CheckedTextView).apply {
                    // Preserve native checked/radio semantics; long commands may wrap rather than be truncated.
                    setSingleLine(false)
                    maxLines = Int.MAX_VALUE
                    ellipsize = null
                    setHorizontallyScrolling(false)
                    text = getItem(position)
                    minimumHeight = ui.dp(48)
                    setPaddingRelative(paddingStart, ui.dp(8), paddingEnd, ui.dp(8))
                }
            }
        }
        list.clearChoices()
        visible.forEachIndexed { index, entry -> if (entry in selected) list.setItemChecked(index, true) }
        empty.visibility = if (visible.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
    }
    list.setOnItemClickListener { _, _, position, _ ->
        val entry = visible[position]
        if (!multiple) selected.clear()
        if (!selected.add(entry) && multiple) selected.remove(entry)
        updateActions()
    }
    search.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
        override fun onQueryTextSubmit(query: String): Boolean = true
        override fun onQueryTextChange(newText: String): Boolean {
            render(newText)
            return true
        }
    })
    dialog.setOnShowListener { updateActions() }
    render("")
    dialog.show()
}

internal fun mergeStrategyDraft(draft: String, chosen: List<String>, replace: Boolean): String {
    val existing = if (replace) "" else draft
    val lines = existing.lineSequence().toHashSet()
    val additions = chosen.filter(lines::add).joinToString("\n")
    if (additions.isEmpty()) return existing
    val separator = if (existing.isEmpty() || existing.endsWith('\n') || existing.endsWith('\r')) "" else "\n"
    return existing + separator + additions
}
