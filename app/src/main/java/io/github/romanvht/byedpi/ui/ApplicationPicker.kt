package io.github.romanvht.byedpi.ui

import android.content.Context
import android.content.pm.ApplicationInfo
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.gson.Gson
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.lab.ResearchPreferences
import io.github.romanvht.byedpi.utility.DomainListUtils
import io.github.romanvht.byedpi.utility.getPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator

internal class ApplicationPicker(
    private val context: Context,
    private val scope: CoroutineScope,
    initial: Set<String>,
    private val multiple: Boolean,
    private val confirm: (Set<String>) -> Unit,
) {
    private val ui = R2Ui(context)
    private val manager = context.packageManager
    private val prefs = context.getPreferences()
    private val gson = Gson()
    private val used = runCatching {
        gson.fromJson(prefs.getString(KEY, "[]"), Array<Usage>::class.java).orEmpty().associateBy(Usage::id)
    }.getOrDefault(emptyMap()).toMutableMap()
    private val selected = initial.toMutableSet()
    private var installed = emptyList<Entry>()
    private var query = ""
    private var showSystem = false
    private var byFrequency = false
    private var filter = Filter.ALL
    private val adapter = Rows(::pick)
    private val summary = ui.label("", 13, R.color.lab_muted)

    fun selection(): Set<String> = selected.toSet()

    fun view(maxHeight: Int? = null): View = ui.column().apply {
        setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(12))
        ui.add(this, AppCompatEditText(context).apply {
            setSingleLine()
            setHint(R.string.r4_picker_search)
            doAfterTextChanged { query = it.toString().trim(); render() }
        })
        val filters = arrayOf(R.string.r4_picker_all, R.string.r4_picker_recent, R.string.r4_picker_bound)
        ui.add(this, ui.row().apply {
            filters.forEachIndexed { index, label ->
                ui.equal(this, MaterialButton(context).apply {
                    ui.styleR3Button(this, primary = index == 0)
                    setText(label)
                    setOnClickListener {
                        filter = Filter.entries[index]
                        for (child in 0 until childCount) {
                            ui.styleR3Button(getChildAt(child) as MaterialButton, primary = child == index)
                        }
                        render()
                    }
                }, if (index == 0) 0 else 4)
            }
        }, 4)
        ui.add(this, CheckBox(context).apply {
            setText(R.string.r4_picker_system)
            setOnCheckedChangeListener { _, checked -> showSystem = checked; render() }
        })
        ui.add(this, CheckBox(context).apply {
            setText(R.string.r4_picker_frequency)
            setOnCheckedChangeListener { _, checked -> byFrequency = checked; render() }
        })
        if (!multiple) ui.add(this, ui.actionRow(R.drawable.ic_folder, context.getText(R.string.audit_target_none),
            context.getText(R.string.r4_picker_domains_only), trailing = "") { pick(null) }, 4)
        val results = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = this@ApplicationPicker.adapter
        }
        addView(results, LinearLayout.LayoutParams(-1, maxHeight ?: 0, if (maxHeight == null) 1f else 0f))
        ui.add(this, summary, 5)
        ui.add(this, MaterialButton(context).apply {
            ui.styleR3Button(this, primary = true)
            setText(R.string.r4_picker_confirm)
            setOnClickListener {
                for (id in selected) {
                    used[id] = Usage(id, (used[id]?.count ?: 0) + 1, System.currentTimeMillis())
                }
                prefs.edit().putString(KEY, gson.toJson(used.values.sortedByDescending(Usage::at).take(100))).apply()
                confirm(selected.toSet())
            }
        }, 4)
        render()
        scope.launch {
            installed = withContext(Dispatchers.IO) {
                val research = ResearchPreferences(context)
                val names = DomainListUtils.getLists(context).associate { it.id to it.name }
                manager.getInstalledApplications(0).asSequence()
                    .filter { it.packageName != context.packageName }
                    .map { app ->
                        val id = app.packageName
                        val label = runCatching { manager.getApplicationLabel(app).toString() }.getOrDefault(id)
                        val catalogs = research.listsFor(id).mapNotNull { names[it] ?: DomainListUtils.universalNames[it] }
                        Entry(id, label, catalogs.joinToString(", "), app.flags and ApplicationInfo.FLAG_SYSTEM != 0)
                    }.distinctBy(Entry::id).toList()
            }
            render()
        }
    }

    private fun pick(id: String?) {
        if (!multiple) {
            selected.clear()
            if (id != null) selected.add(id)
        } else if (id != null && !selected.remove(id)) {
            selected.add(id)
        }
        render()
    }

    private fun render() {
        val recent = used.values.sortedByDescending(Usage::at).take(8).mapTo(hashSetOf(), Usage::id)
        val alphabetic = compareBy<Entry, String>(Collator.getInstance()) { it.name }.thenBy(Entry::id)
        val order = compareBy<Entry> { it.id !in recent }.then(
            if (byFrequency) compareByDescending<Entry> { used[it.id]?.count ?: 0 }.then(alphabetic) else alphabetic,
        )
        val matches = installed.filter { entry ->
            (showSystem || !entry.system || entry.id in selected) &&
                (filter != Filter.RECENT || entry.id in recent) &&
                (filter != Filter.BOUND || entry.catalogs.isNotBlank()) &&
                (query.isBlank() || entry.name.contains(query, true) || entry.id.contains(query, true))
        }.sortedWith(order)
        adapter.submitList(matches.mapIndexed { index, entry ->
            val startsRecent = index == 0 && entry.id in recent && filter != Filter.RECENT
            val startsAll = index > 0 && matches[index - 1].id in recent && entry.id !in recent
            Row(entry, entry.id in selected, when {
                startsRecent -> context.getString(R.string.r4_picker_recent)
                startsAll -> context.getString(R.string.r4_picker_other)
                else -> ""
            })
        })
        val description = if (multiple) context.getString(R.string.r4_picker_count, selected.size)
        else selected.firstOrNull()?.let { id -> installed.firstOrNull { it.id == id }?.name ?: id }
            ?: context.getString(R.string.audit_target_none)
        summary.text = if (matches.isEmpty() && installed.isNotEmpty())
            "$description\n${context.getString(R.string.r4_picker_empty)}" else description
    }

    private inner class Rows(private val click: (String) -> Unit) :
        ListAdapter<Row, AppHolder>(object : DiffUtil.ItemCallback<Row>() {
            override fun areItemsTheSame(old: Row, new: Row) = old.entry.id == new.entry.id
            override fun areContentsTheSame(old: Row, new: Row) = old == new
        }) {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppHolder {
            val root = ui.column()
            val heading = ui.label("", 12, R.color.lab_muted, bold = true)
            ui.add(root, heading, 8)
            val item = LayoutInflater.from(parent.context).inflate(R.layout.app_selection_item, root, false)
            ui.add(root, item)
            return AppHolder(root, item, heading)
        }

        override fun onBindViewHolder(holder: AppHolder, position: Int) {
            val row = getItem(position)
            holder.heading.isVisible = row.heading.isNotEmpty()
            holder.heading.text = row.heading
            val item = holder.item
            item.findViewById<TextView>(R.id.appName).text = row.entry.name
            item.findViewById<TextView>(R.id.appPackageName).text = row.entry.id + "\n" +
                row.entry.catalogs.ifEmpty { context.getString(R.string.r4_picker_unbound) }
            item.findViewById<CheckBox>(R.id.appCheckBox).isChecked = row.selected
            item.background = ui.surface(emphasized = row.selected)
            item.setOnClickListener { click(row.entry.id) }
            val icon = item.findViewById<ImageView>(R.id.appIcon)
            icon.setImageDrawable(manager.defaultActivityIcon)
            holder.loading?.cancel()
            holder.loading = scope.launch {
                val appIcon = withContext(Dispatchers.IO) {
                    runCatching { manager.getApplicationIcon(row.entry.id) }.getOrNull()
                }
                if (appIcon != null) icon.setImageDrawable(appIcon)
            }
        }

        override fun onViewRecycled(holder: AppHolder) {
            holder.loading?.cancel()
        }
    }

    private class AppHolder(root: View, val item: View, val heading: TextView) : RecyclerView.ViewHolder(root) {
        var loading: Job? = null
    }

    private data class Entry(val id: String, val name: String, val catalogs: String, val system: Boolean)
    private data class Row(val entry: Entry, val selected: Boolean, val heading: String)
    private data class Usage(val id: String, val count: Int, val at: Long)
    private enum class Filter { ALL, RECENT, BOUND }

    private companion object {
        const val KEY = "r4_picker_usage"
    }
}
