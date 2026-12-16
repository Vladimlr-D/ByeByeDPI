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
import io.github.romanvht.byedpi.BuildConfig
import io.github.romanvht.byedpi.benchmark.benchmarkJson
import io.github.romanvht.byedpi.benchmark.benchmarkUtc
import io.github.romanvht.byedpi.diagnostics.*
import io.github.romanvht.byedpi.ui.R2Ui
import io.github.romanvht.byedpi.ui.InlineOperationFeedback
import io.github.romanvht.byedpi.ui.AdaptivePaneGroup
import io.github.romanvht.byedpi.utility.DiagnosticExport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DiagnosticSessionsActivity : BaseActivity() {
    companion object {
        const val EXTRA_RELIABILITY_CENTER = "reliability_center"
    }

    private val ui by lazy { R2Ui(this) }
    private val journal by lazy { DiagnosticRuntime.get(this) }
    private lateinit var board: LinearLayout
    private lateinit var feedback: InlineOperationFeedback
    private lateinit var exportState: DiagnosticExportState
    private var refreshJob: Job? = null
    private val output = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip"), ::save)
    private val fullDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { destination ->
        if (destination != null) saveDiagnostics(destination, baseline = null)
    }
    private val runDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { destination ->
        val runId = exportState.runId
        exportState.runId = null
        if (destination != null && runId != null) saveDiagnostics(destination, baseline = null, runId = runId)
    }
    private val deltaDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { destination ->
        val baseline = exportState.baseline
        exportState.baseline = null
        if (destination != null && baseline != null) saveDiagnostics(destination, baseline)
        if (destination != null && baseline == null) toast(R.string.r9_delta_invalid)
    }
    private val chooseBaseline = registerForActivityResult(ActivityResultContracts.OpenDocument()) { source ->
        if (source != null) work {
            val baseline = try {
                withContext(Dispatchers.IO) {
                    checkNotNull(contentResolver.openInputStream(source)).use(DiagnosticArchiveBaseline::read)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                toast(R.string.r9_delta_invalid)
                return@work
            }
            exportState.baseline = baseline
            deltaDocument.launch("NetEvolve_Diagnostics_Changes.zip")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        exportState = ViewModelProvider(this)[DiagnosticExportState::class.java]
        val root = ui.column().apply { setBackgroundColor(ui.color(R.color.lab_background)) }
        root.addView(MaterialToolbar(this).apply {
            title = getText(if (intent.getBooleanExtra(EXTRA_RELIABILITY_CENTER, false)) R.string.r9_reliability_center
                else R.string.diagnostics)
            logo = getDrawable(R.drawable.netevolve_dns_mark)
            setTitleTextColor(ui.color(R.color.lab_text))
            setNavigationIconTint(ui.color(R.color.lab_accent))
            setNavigationIcon(R.drawable.ic_r2_library_back)
            navigationContentDescription = getText(android.R.string.cancel)
            setNavigationOnClickListener { finish() }
        }, LinearLayout.LayoutParams(-1, ui.dp(56)))
        feedback = InlineOperationFeedback(this).apply { setPadding(ui.dp(12), 0, ui.dp(12), 0) }
        ui.add(root, feedback)
        board = ui.column().apply { setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(18)) }
        root.addView(ScrollView(this).apply { addView(board); isFillViewport = true })
        setContentView(root)
        refresh()
    }

    private fun refresh() {
        refreshJob?.cancel()
        refreshJob = work { renderSessions() }
    }

    private suspend fun renderSessions() {
        val capsules = withContext(Dispatchers.IO) { ReliabilityRuntime.evidence(this@DiagnosticSessionsActivity).snapshot() }
        board.removeAllViews()
        ui.add(board, recoveryPanel(capsules))
        val (current, history) = withContext(Dispatchers.IO) { journal.current() to journal.history() }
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
                            toast(R.string.r9_session_started)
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
        ui.add(right, button(R.string.r10_clear_history) { confirmClearHistory() }, 6)
        val archived = history.filter { it.sessionId != current.sessionId }
        if (archived.isEmpty()) ui.add(right, ui.label(getText(R.string.r7_diagnostic_archive_empty), 13, R.color.lab_muted), 4)
        archived.forEach { session ->
            ui.add(right, ui.actionRow(R.drawable.ic_description, localOrigin(session.origin), describe(session)) { inspect(session) }, 6)
        }
        ui.add(board, AdaptivePaneGroup(this, left, right, startPercent = 45, horizontalGapDp = 10), 8)
    }

    private fun confirmClearHistory() {
        AlertDialog.Builder(this).setTitle(R.string.r10_clear_history)
            .setMessage(R.string.r10_clear_diagnostic_history_confirm)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.r10_clear_history) { _, _ ->
                work {
                    val benchmark = io.github.romanvht.byedpi.benchmark.BenchmarkApp.get(application)
                    if (benchmark.state.value.running || io.github.romanvht.byedpi.services.TestService.isRunning) {
                        toast(R.string.r10_clear_history_busy)
                    } else {
                        val result = withContext(Dispatchers.IO) { journal.clearHistory() }
                        if (result.blocked) toast(R.string.r10_clear_history_busy)
                        else {
                            exportState.session = null
                            exportState.categories = emptySet()
                            exportState.baseline = null
                            exportState.runId = null
                            Toast.makeText(this@DiagnosticSessionsActivity,
                                getString(R.string.r10_clear_history_result, result.removed, result.retained), Toast.LENGTH_LONG).show()
                            refresh()
                        }
                    }
                }
            }.show()
    }

    private fun recoveryPanel(capsules: List<CrashCapsule>) = ui.panel().apply {
        val safe = RecoveryMode.enabled(this@DiagnosticSessionsActivity)
        ui.add(this, ui.label(getText(R.string.r9_recovery_center), 16, bold = true))
        ui.add(this, ui.label(getString(R.string.r9_fatal_count, capsules.size), 13, R.color.lab_muted), 4)
        if (!safe && RecoveryMode.hasRecentLoop(capsules, BuildConfig.VERSION_CODE, System.currentTimeMillis())) {
            ui.add(this, ui.label(getText(R.string.r9_recovery_suggested), 13, R.color.r2_danger), 5)
        }
        ui.add(this, ui.label(getText(if (safe) R.string.r9_safe_active else R.string.r9_safe_inactive), 13, R.color.lab_muted), 4)
        ui.add(this, button(if (safe) R.string.r9_safe_disable else R.string.r9_safe_enable) {
            AlertDialog.Builder(this@DiagnosticSessionsActivity).setMessage(if (safe) R.string.r9_safe_disable_hint else R.string.r9_safe_enable_hint)
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok) { _, _ ->
                    work {
                        val saved = withContext(Dispatchers.IO) { RecoveryMode.set(this@DiagnosticSessionsActivity, !safe) }
                        if (saved) refresh() else toast(R.string.r9_safe_write_failed)
                    }
                }.show()
        }, 4)
        if (capsules.isNotEmpty()) ui.add(this, button(R.string.r9_fatal_list) {
            AlertDialog.Builder(this@DiagnosticSessionsActivity).setTitle(R.string.r9_fatal_list)
                .setItems(capsules.map { "${benchmarkUtc(it.timestampMs)} · ${it.build.versionCode} · ${it.errors.firstOrNull()?.type ?: "—"}" }
                    .toTypedArray()) { _, index -> showCrash(capsules[index]) }
                .setNegativeButton(android.R.string.cancel, null).show()
        }, 4)
        ui.add(this, button(R.string.r8_full_diagnostics) { fullDocument.launch("NetEvolve_Full_Diagnostics.zip") }, 4)
        ui.add(this, button(R.string.r9_delta_export) { chooseBaseline.launch(arrayOf("application/zip", "application/octet-stream")) }, 4)
        ui.add(this, button(R.string.r9_verify_worker_isolation) {
            startActivity(android.content.Intent(this@DiagnosticSessionsActivity, AppBenchmarkActivity::class.java)
                .putExtra(AppBenchmarkActivity.EXTRA_BT14, true))
        }, 4)
        // Both entry paths expose the same diagnostics; the old Tools shortcut
        // is removed, but the network summary remains available here.
        ui.add(this, button(R.string.r9_reliability_network) {
            startActivity(android.content.Intent(this@DiagnosticSessionsActivity, ToolsDetailsActivity::class.java))
        }, 4)
    }

    private fun saveDiagnostics(destination: Uri, baseline: DiagnosticArchiveBaseline?, runId: String? = null) = work {
        withContext(Dispatchers.IO) {
            checkNotNull(contentResolver.openOutputStream(destination)).use {
                FullDiagnostics.write(this@DiagnosticSessionsActivity, it, baseline, runId)
            }
        }
        toast(R.string.r2_diag_saved)
    }

    private fun showCrash(capsule: CrashCapsule) {
        val summary = buildString {
            appendLine("${capsule.eventId} · ${capsule.build.versionCode} · PID ${capsule.pid} · ${capsule.role}")
            for (step in capsule.breadcrumbs) appendLine("${step.elapsedMs} ms · ${step.route} · ${step.stage}")
            for (error in capsule.errors) {
                appendLine("${error.relation} · ${error.type} · ${error.messageCode}")
                for (frame in error.frames) appendLine("  ${frame.symbol}:${frame.line ?: "?"}")
                if (error.omittedFrames > 0) appendLine(getString(R.string.r9_omitted_frames, error.omittedFrames))
            }
        }
        AlertDialog.Builder(this).setTitle(R.string.r9_fatal_list).setMessage(summary)
            .setPositiveButton(android.R.string.ok, null).setNeutralButton(R.string.r2_copy) { _, _ ->
                io.github.romanvht.byedpi.utility.ClipboardUtils.copy(this, summary, getString(R.string.r9_fatal_list))
            }.show()
    }

    private fun inspect(session: DiagnosticSession) {
        val menu = mutableListOf(R.string.r7_diagnostic_view_events, R.string.r7_diagnostic_full, R.string.r7_diagnostic_select_export)
        if (session.relatedRunId != null) menu.add(R.string.r9_run_diagnostics_export)
        if (!session.protected) menu.add(R.string.r7_diagnostic_clear)
        if (session.canDeleteArchive) menu.add(R.string.r9_delete_archive)
        val title = if (session.protected) getString(R.string.r7_diagnostic_protected) else describe(session)
        AlertDialog.Builder(this).setTitle(title).setItems(menu.map(::getText).toTypedArray()) { _, index ->
            when (menu[index]) {
                R.string.r7_diagnostic_view_events -> showEvents(session)
                R.string.r7_diagnostic_full -> prepare(session, DiagnosticCategory.entries.toSet())
                R.string.r7_diagnostic_select_export -> chooseCategories(false, session)
                R.string.r9_run_diagnostics_export -> {
                    val runId = requireNotNull(session.relatedRunId)
                    exportState.runId = runId
                    runDocument.launch("NetEvolve-run-$runId.zip")
                }
                R.string.r7_diagnostic_clear -> chooseCategories(true, session)
                R.string.r9_delete_archive -> confirmArchiveDeletion(session)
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

    private fun confirmClear(session: DiagnosticSession, selected: Set<DiagnosticCategory>) = work {
        val preview = withContext(Dispatchers.IO) { journal.preview(session, selected) }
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

    private fun confirmArchiveDeletion(session: DiagnosticSession) = work {
        val preview = withContext(Dispatchers.IO) { journal.previewArchiveDeletion(session.sessionId) }
        if (preview == null) {
            toast(R.string.r7_diagnostic_changed)
            return@work
        }
        AlertDialog.Builder(this).setTitle(R.string.r9_delete_archive)
            .setMessage(getString(R.string.r9_delete_archive_preview, preview.size))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.r9_delete_archive) { _, _ ->
                work {
                    val removed = withContext(Dispatchers.IO) { journal.deleteArchive(preview) }
                    toast(if (removed) R.string.r9_archive_deleted else R.string.r7_diagnostic_changed)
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
            feedback.during(R.string.r10_feedback_diagnostics, block)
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
    var baseline: DiagnosticArchiveBaseline? = null
    var runId: String? = null
}
