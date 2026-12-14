package io.github.romanvht.byedpi.adapters

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.data.DomainList

class DomainListAdapter(
    private val onStateChanged: (DomainList) -> Unit,
    private val onEdit: (DomainList) -> Unit,
    private val onDelete: (DomainList) -> Unit,
    private val onCopy: (DomainList) -> Unit,
) : ListAdapter<DomainListAdapter.Row, DomainListAdapter.DomainListViewHolder>(DiffCallback()) {
    data class Row(val list: DomainList, val section: Int?)
    private val expanded = mutableSetOf<String>()


    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DomainListViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_domain_list, parent, false)
        val holder = DomainListViewHolder(view)

        holder.checkbox.setOnClickListener {
            val position = holder.bindingAdapterPosition
            if (position != RecyclerView.NO_POSITION) {
                onStateChanged(getItem(position).list)
            }
        }

        holder.contentLayout.setOnClickListener {
            val position = holder.bindingAdapterPosition
            if (position != RecyclerView.NO_POSITION) {
                val list = getItem(position).list
                if (!expanded.remove(list.id)) expanded.add(list.id)
                notifyItemChanged(position)
            }
        }

        holder.contentLayout.setOnLongClickListener {
            val position = holder.bindingAdapterPosition
            if (position == RecyclerView.NO_POSITION) false else {
                holder.showActionDialog(getItem(position).list, onEdit, onCopy, onDelete)
                true
            }
        }
        holder.menu.setOnClickListener {
            val position = holder.bindingAdapterPosition
            if (position != RecyclerView.NO_POSITION) {
                holder.showActionDialog(getItem(position).list, onEdit, onCopy, onDelete)
            }
        }
        return holder
    }

    override fun onBindViewHolder(holder: DomainListViewHolder, position: Int) {
        val row = getItem(position)
        holder.bind(row, row.list.id in expanded)
    }

    class DomainListViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val nameText: TextView = itemView.findViewById(R.id.list_name)
        private val countText: TextView = itemView.findViewById(R.id.list_count)
        val checkbox: CheckBox = itemView.findViewById(R.id.list_checkbox)
        val contentLayout: LinearLayout = itemView.findViewById(R.id.list_content)

        private val sectionText: TextView = itemView.findViewById(R.id.list_section)
        private val preview: TextView = itemView.findViewById(R.id.list_preview)
        val menu: TextView = itemView.findViewById(R.id.list_menu)

        fun bind(row: Row, expanded: Boolean) {
            val list = row.list
            val context = itemView.context
            sectionText.isVisible = row.section != null
            row.section?.let(sectionText::setText)
            nameText.text = list.name
            countText.text = context.getString(R.string.r4_domain_count, list.domains.size)
            checkbox.isVisible = false
            checkbox.isChecked = list.isActive
            checkbox.contentDescription = list.name
            menu.contentDescription = context.getString(R.string.r4_domain_actions, list.name)
            preview.isVisible = expanded
            if (expanded) {
                val categories = if (list.id == "youtube_universal" && list.isBuiltIn && !list.isModified)
                    context.getString(R.string.r8_youtube_categories) + "\n" else ""
                preview.text = categories + list.domains.joinToString("\n")
            } else {
                preview.text = ""
            }
        }

        fun showActionDialog(
            domainList: DomainList,
            onEdit: (DomainList) -> Unit,
            onCopy: (DomainList) -> Unit,
            onDelete: (DomainList) -> Unit
        ) {
            val context = itemView.context
            val options = arrayOf(
                context.getString(R.string.domain_list_edit),
                context.getString(R.string.cmd_history_copy),
                context.getString(R.string.domain_list_delete)
            )

            AlertDialog.Builder(context, R.style.CustomAlertDialog)
                .setTitle(domainList.name)
                .setItems(options) { _, which ->
                    when (which) {
                        0 -> onEdit(domainList)
                        1 -> onCopy(domainList)
                        2 -> onDelete(domainList)
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private class DiffCallback : DiffUtil.ItemCallback<Row>() {
        override fun areItemsTheSame(oldItem: Row, newItem: Row): Boolean {
            return oldItem.list.id == newItem.list.id
        }

        override fun areContentsTheSame(oldItem: Row, newItem: Row): Boolean {
            return oldItem == newItem
        }
    }
}
