package io.github.romanvht.byedpi.activities

import android.os.Bundle
import android.net.Uri
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.benchmark.benchmarkJson
import io.github.romanvht.byedpi.diagnostics.*
import io.github.romanvht.byedpi.ui.R2Ui
import io.github.romanvht.byedpi.utility.DiagnosticExport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DiagnosticSessionsActivity : BaseActivity() {
    private val ui by lazy { R2Ui(this) }
    private val journal by lazy { DiagnosticRuntime.get(this) }
    private lateinit var board: LinearLayout
    private lateinit var exportState: DiagnosticExportState
    private val output = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip"), ::save)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        exportState = ViewModelProvider(this)[DiagnosticExportState::class.java]
        val root = ui.column().apply { setBackgroundColor(ui.color(R.color.lab_background)) }
        root.addView(MaterialToolbar(this).apply {
            title = getText(R.string.r7_diagnostic_sessions)
            logo = getDrawable(R.drawable.netevolve_dns_mark)
            setTitleTextColor(ui.color(R.color.lab_text))
            setNavigationIconTint(ui.color(R.color.lab_accent))
            setNavigationIcon(R.drawable.ic_r2_library_back)
            navigationContentDescription = getText(android.R.string.cancel)
            setNavigationOnClickListener { finish() }
        }, LinearLayout.LayoutParams(-1, ui.dp(56)))
        board = ui.column().apply { setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(18)) }
        root.addView(ScrollView(this).apply { addView(board); isFillViewport = true })
        setContentView(root)
        refresh()
    }

    private fun refresh(): Job = work {
        val (current, history) = withContext(Dispatchers.IO) { journal.current() to journal.history() }
        board.removeAllViews()
        val left = ui.column()
        val right = ui.column()
        ui.add(left, ui.panel(emphasized = true).apply {
            ui.add(this, ui.label(getText(R.string.r7_diagnostic_current), 16, bold = true))
            ui.add(this, ui.label(describe(current), 13, R.color.lab_muted), 5)
            ui.add(this, button(R.string.r7_diagnostic_new) {
                val levels = DiagnosticLevel.entries
                AlertDialog.Builder(this@DiagnosticSessionsActivity).setTitle(R.string.r7_diagnostic_new)
                    .setItems(levels.map { localLevel(it) }.toTypedArray()) { _, index ->
                        work {
                            withContext(Dispatchers.IO) { journal.openNew(levels[index]) }
                            refresh()
                        }
                    }.setNegativeButton(android.R.string.cancel, null).show()
            }, 5)
            ui.add(this, button(R.string.r7_diagnostic_marker) {
                work {
                    withContext(Dispatchers.IO) {
                        journal.append(current.sessionId, DiagnosticCategory.GENERAL, DiagnosticKind.USER_MARKER,
                            DiagnosticDetails(reason = "USER_OBSERVATION_MARKER"))
                    }
                    refresh()
                }
            })
            ui.add(this, button(R.string.r7_diagnostic_full) { prepare(current, DiagnosticCategory.entries.toSet()) })
            ui.add(this, button(R.string.r7_diagnostic_details) { inspect(current) })
        })
        ui.add(right, ui.label(getText(R.string.r7_diagnostic_archive), 16, bold = true), 10)
        val archived = history.filter { it.sessionId != current.sessionId }
        if (archived.isEmpty()) ui.add(right, ui.label(getText(R.string.r7_diagnostic_archive_empty), 13, R.color.lab_muted), 4)
        archived.forEach { session ->
            ui.add(right, ui.actionRow(R.drawable.ic_description, localOrigin(session.origin), describe(session)) { inspect(session) }, 6)
        }
        if (resources.configuration.screenWidthDp >= 720) {
            ui.add(board, ui.row().apply {
                gravity = android.view.Gravity.TOP
                addView(left, LinearLayout.LayoutParams(0, -2, 45f))
                addView(right, LinearLayout.LayoutParams(0, -2, 55f).apply { marginStart = ui.dp(10) })
            })
        } else {
            ui.add(board, left)
            ui.add(board, right, 8)
        }
    }

    private fun inspect(session: DiagnosticSession) {
        val menu = mutableListOf(R.string.r7_diagnostic_view_events, R.string.r7_diagnostic_full, R.string.r7_diagnostic_select_export)
        if (!session.protected) menu.add(R.string.r7_diagnostic_clear)
        val title = if (session.protected) getString(R.string.r7_diagnostic_protected) else describe(session)
        AlertDialog.Builder(this).setTitle(title).setItems(menu.map(::getText).toTypedArray()) { _, index ->
            when (menu[index]) {
                R.string.r7_diagnostic_view_events -> showEvents(session)
                R.string.r7_diagnostic_full -> prepare(session, DiagnosticCategory.entries.toSet())
                R.string.r7_diagnostic_select_export -> chooseCategories(false, session)
                R.string.r7_diagnostic_clear -> chooseCategories(true, session)
            }
        }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun showEvents(session: DiagnosticSession) {
        val text = session.events.takeLast(30).joinToString("\n\n") { event ->
            "${event.seq} · ${event.timestampUtc} · ${event.kind}\n" +
                benchmarkJson.toJson(event.details)
        }
        AlertDialog.Builder(this).setTitle(R.string.r7_diagnostic_view_events)
            .setMessage(text.ifEmpty { getString(R.string.r7_diagnostic_archive_empty) })
            .setPositiveButton(android.R.string.ok, null).show()
    }

    private fun chooseCategories(clear: Boolean, session: DiagnosticSession) {
        val items = DiagnosticCategory.entries
        val chosen = BooleanArray(items.size)
        AlertDialog.Builder(this).setTitle(if (clear) R.string.r7_diagnostic_clear else R.string.r7_diagnostic_select_export)
            .setMultiChoiceItems(items.map { category ->
                getString(R.string.r7_diagnostic_category_count, localCategory(category), session.events.count { it.category == category })
            }.toTypedArray(), chosen) { _, index, value -> chosen[index] = value }
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val selected = items.filterIndexed { index, _ -> chosen[index] }.toSet()
                if (selected.isNotEmpty()) {
                    if (clear) confirmClear(session, selected) else prepare(session, selected)
                }
            }.show()
    }

    private fun confirmClear(session: DiagnosticSession, selected: Set<DiagnosticCategory>) {
        val preview = journal.preview(session, selected)
        val details = getString(R.string.r7_diagnostic_clear_preview, preview.events, preview.bytes,
            preview.fromUtc ?: "—", preview.toUtc ?: "—")
        AlertDialog.Builder(this).setTitle(R.string.r7_diagnostic_clear).setMessage(details)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.r7_diagnostic_clear) { _, _ ->
                work {
                    val changed = withContext(Dispatchers.IO) { journal.clear(session.sessionId, selected, session.nextSeq) }
                    if (!changed) toast(R.string.r7_diagnostic_changed)
                    refresh()
                }
            }.show()
    }

    private fun prepare(session: DiagnosticSession, categories: Set<DiagnosticCategory>) {
        exportState.session = session.copy(events = session.events.filter { it.category in categories })
        exportState.categories = categories
        output.launch("NetEvolve-session-${session.sessionId}.zip")
    }

    private fun save(destination: Uri?) {
        val session = exportState.session
        val categories = exportState.categories
        exportState.session = null
        if (destination == null || session == null) return
        work {
            withContext(Dispatchers.IO) {
                val summary = "session_id=${session.sessionId}\norigin=${session.origin}\n" +
                    "version_code=${session.build.versionCode}\ncommit=${session.build.commit ?: "unknown"}\n" +
                    "selected_categories=${categories.joinToString()}\n"
                checkNotNull(contentResolver.openOutputStream(destination)).use { outputStream ->
                    DiagnosticExport.writeZip(outputStream, summary, "historical_log=not_included\n", listOf(session))
                }
            }
            toast(R.string.r2_diag_saved)
        }
    }

    private fun describe(session: DiagnosticSession) =
        getString(R.string.r7_diagnostic_row, session.build.versionCode, session.openedAt, session.events.size,
            session.events.count { it.kind == DiagnosticKind.TERMINAL || it.category == DiagnosticCategory.EXCEPTION },
            session.omittedEvents) + if (journal.interrupted(session)) "\n${getString(R.string.r7_diagnostic_interrupted)}" else ""

    private fun localOrigin(origin: DiagnosticOrigin) = getString(when (origin) {
        DiagnosticOrigin.APP -> R.string.r7_diagnostic_app
        DiagnosticOrigin.RESEARCH -> R.string.r7_diagnostic_engine
        DiagnosticOrigin.BENCHMARK -> R.string.r6_benchmark
    })

    private fun localLevel(level: DiagnosticLevel) = getText(when (level) {
        DiagnosticLevel.NORMAL -> R.string.r7_diagnostic_level_normal
        DiagnosticLevel.DETAILED -> R.string.r7_diagnostic_level_detail
        DiagnosticLevel.RESEARCH -> R.string.r7_diagnostic_level_research
    })

    private fun localCategory(category: DiagnosticCategory) =
        resources.getStringArray(R.array.r7_diagnostic_categories)[category.ordinal]

    private fun button(title: Int, click: () -> Unit) = MaterialButton(this).apply {
        setText(title)
        isAllCaps = false
        ui.styleR3Button(this, false)
        setOnClickListener { click() }
    }

    private fun work(block: suspend () -> Unit): Job = lifecycleScope.launch {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            toast(R.string.ne_export_failed)
        }
    }

    private fun toast(id: Int) = Toast.makeText(this, id, Toast.LENGTH_SHORT).show()
}

internal class DiagnosticExportState : ViewModel() {
    var session: DiagnosticSession? = null
    var categories: Set<DiagnosticCategory> = emptySet()
}
