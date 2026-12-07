package io.github.romanvht.byedpi.fragments

import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import io.github.romanvht.byedpi.lab.ResourceKind
import io.github.romanvht.byedpi.lab.ResourceList
import io.github.romanvht.byedpi.lab.resourceListEditor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.appcompat.app.AlertDialog
import androidx.core.view.MenuProvider
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.adapters.DomainListAdapter
import io.github.romanvht.byedpi.data.DomainList
import io.github.romanvht.byedpi.utility.ClipboardUtils
import io.github.romanvht.byedpi.utility.DomainListUtils

class DomainListsFragment : Fragment() {

    private lateinit var recyclerView: RecyclerView
    private lateinit var adapter: DomainListAdapter
    private var query = ""
    private var pendingExport: String? = null
    private val openList = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        val context = requireContext()
        viewLifecycleOwner.lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                        val buffer = CharArray(65_537)
                        var size = 0
                        while (size < buffer.size) {
                            val count = reader.read(buffer, size, buffer.size - size)
                            if (count < 0) break
                            size += count
                        }
                        if (size == buffer.size) null else String(buffer, 0, size)
                    }
                }.getOrNull()
            }
            if (text == null) Toast.makeText(context, R.string.r3_list_io, Toast.LENGTH_SHORT).show()
            else showEditor(initial = text)
        }
    }

    private val saveList = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val text = pendingExport
        pendingExport = null
        if (uri == null || text == null) return@registerForActivityResult
        val context = requireContext()
        viewLifecycleOwner.lifecycleScope.launch {
            val written = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(text) } != null }
                    .getOrDefault(false)
            }
            if (!written) Toast.makeText(context, R.string.r3_list_io, Toast.LENGTH_SHORT).show()
        }
    }


    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.domain_lists, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        requireActivity().addMenuProvider(object : MenuProvider {
            override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
                menuInflater.inflate(R.menu.menu_domains, menu)
            }

            override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
                return when (menuItem.itemId) {
                    R.id.action_reset_lists -> {
                        AlertDialog.Builder(requireContext()).setMessage(R.string.r3_list_reset_confirm)
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(android.R.string.ok) { _, _ ->
                                DomainListUtils.resetLists(requireContext())
                                refreshLists()
                            }.show()
                        true
                    }
                    R.id.action_r3_import_list -> { openList.launch(arrayOf("text/plain")); true }
                    R.id.action_r3_export_list -> { chooseExport(); true }
                    else -> false
                }
            }
        }, viewLifecycleOwner, Lifecycle.State.RESUMED)

        DomainListUtils.syncLists(requireContext())
        recyclerView = view.findViewById(R.id.domain_lists_recycler)

        view.findViewById<View>(R.id.add_new_list_button).setOnClickListener {
            showEditor()
        }

        adapter = DomainListAdapter(
            onStateChanged = { domainList ->
                DomainListUtils.toggleListActive(requireContext(), domainList.id)
                refreshLists()
            },
            onEdit = { domainList ->
                showEditor(domainList)
            },
            onDelete = { domainList ->
                AlertDialog.Builder(requireContext()).setMessage(R.string.r3_list_delete_confirm)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        DomainListUtils.deleteList(requireContext(), domainList.id)
                        refreshLists()
                    }.show()
            },
            onCopy = { domainList ->
                copyDomainsToClipboard(domainList)
            }
        )

        recyclerView.layoutManager = LinearLayoutManager(requireContext())
        recyclerView.adapter = adapter

        view.findViewById<EditText>(R.id.domain_lists_search).apply {
            setText(query)
            doAfterTextChanged { query = it.toString().trim(); refreshLists() }
        }
        refreshLists()
    }

    private fun refreshLists() {
        val lists = DomainListUtils.catalog(DomainListUtils.getLists(requireContext()))
        val matches = lists.filter { list ->
            list.name.contains(query, ignoreCase = true) || list.domains.any { it.contains(query, ignoreCase = true) }
        }
        var previousSection: Int? = null
        adapter.submitList(matches.map { list ->
            val section = if (list.isBuiltIn && !list.isModified) R.string.r4_domain_factory else R.string.r4_domain_custom
            DomainListAdapter.Row(list, section.takeIf { it != previousSection }).also { previousSection = section }
        })
    }

    private fun copyDomainsToClipboard(domainList: DomainList) {
        val domainsText = domainList.domains.joinToString("\n")
        ClipboardUtils.copy(requireContext(), domainsText, domainList.name, showToast = false)
        Toast.makeText(requireContext(), R.string.toast_copied, Toast.LENGTH_SHORT).show()
    }

    private fun showEditor(list: DomainList? = null, initial: String = "") {
        val context = requireContext()
        val margin = (20 * resources.displayMetrics.density).toInt()
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(margin, 0, margin, 0)
        }
        val name = EditText(context).apply {
            hint = getString(R.string.domain_list_name_hint)
            setSingleLine()
            setText(list?.name.orEmpty())
        }
        val domains = resourceListEditor(context, list?.domains?.joinToString("\n") ?: initial).apply {
            hint = getString(R.string.domain_list_domains_hint)
        }
        layout.addView(name)
        layout.addView(domains)
        val dialog = AlertDialog.Builder(context).setTitle(if (list == null) R.string.domain_list_add_new else R.string.domain_list_edit)
            .setView(layout).setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val title = name.text.toString().trim()
                val parsed = ResourceList.parse(domains.text.toString(), ResourceKind.HTTP)
                when {
                    title.isEmpty() -> name.error = getString(R.string.domain_list_name_empty)
                    parsed.invalidLines.isNotEmpty() -> domains.error = getString(R.string.r2_diag_invalid_lines,
                        parsed.invalidLines.joinToString(", "))
                    parsed.entries.isEmpty() -> domains.error = getString(R.string.domain_list_domains_empty)
                    else -> {
                        val success = if (list == null) DomainListUtils.addList(context, title, parsed.entries)
                            else DomainListUtils.updateList(context, list.id, title, parsed.entries)
                        if (!success) name.error = getString(R.string.domain_list_update_failed)
                        else { refreshLists(); dialog.dismiss() }
                    }
                }
            }
        }
        dialog.show()
    }

    private fun chooseExport() {
        val lists = DomainListUtils.catalog(DomainListUtils.getLists(requireContext()))
        if (lists.isEmpty()) return
        AlertDialog.Builder(requireContext()).setTitle(R.string.r3_list_export)
            .setItems(lists.map { it.name }.toTypedArray()) { _, index ->
                pendingExport = lists[index].domains.joinToString("\n", postfix = "\n")
                saveList.launch("NetEvolve-domains.txt")
            }.setNegativeButton(android.R.string.cancel, null).show()
    }
}
