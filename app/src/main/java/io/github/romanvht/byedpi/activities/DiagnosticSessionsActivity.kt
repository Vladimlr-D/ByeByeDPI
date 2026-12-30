package io.github.romanvht.byedpi.activities

import android.content.Context
import android.content.res.Configuration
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
import androidx.lifecycle.viewModelScope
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
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DiagnosticSessionsActivity : BaseActivity() {
    companion object {
        const val EXTRA_RELIABILITY_CENTER = "reliability_center"
        const val EXTRA_PREVIEW_FULL = "preview_full_diagnostics"
    }

    private val ui by lazy { R2Ui(this) }
    private val journal by lazy { DiagnosticRuntime.get(this) }
    private lateinit var board: LinearLayout
    private lateinit var feedback: InlineOperationFeedback
    private lateinit var exportState: DiagnosticExportState
    private var refreshJob: Job? = null
    private var previewWaiter: Job? = null
    private var fullPreviewDialog: AlertDialog? = null
    private val output = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip"), ::save)
    private val fullDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { destination ->
        val prepared = exportState.fullArchive.takeIf { exportState.fullDocumentPending }
        exportState.discardFullArchive()
        if (destination != null && prepared != null) work {
            withContext(Dispatchers.IO) {
                checkNotNull(contentResolver.openOutputStream(destination)).use(prepared::writeTo)
            }
            toast(R.string.r2_diag_saved)
        } else if (destination != null) {
            // The process may have died while Android's file picker was open.
            // Never replace a lost, approved snapshot with a newly captured one.
            toast(R.string.diagnostic_preview_expired)
        }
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
        val pending = exportState.fullArchive
        if (pending != null && !exportState.fullDocumentPending) showFullPreview(pending)
        else if (exportState.preparation != null) requestFullPreview()
        else if (savedInstanceState == null && !exportState.fullDocumentPending &&
            intent.getBooleanExtra(EXTRA_PREVIEW_FULL, false)) requestFullPreview()
    }

    override fun onDestroy() {
        fullPreviewDialog?.dismiss()
        fullPreviewDialog = null
        super.onDestroy()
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
        ui.add(this, button(R.string.r8_full_diagnostics) { requestFullPreview() }, 4)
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

    private fun requestFullPreview() {
        if (previewWaiter?.isActive == true || exportState.fullArchive != null || exportState.fullDocumentPending) return
        val task = exportState.prepareOnce(applicationContext, Configuration(resources.configuration))
        previewWaiter = work {
            val prepared = try {
                task.await()
            } catch (cancelled: CancellationException) {
                // Losing this Activity cancels only its waiter. The replacement joins the same capture.
                throw cancelled
            } catch (error: Exception) {
                if (exportState.preparation === task) exportState.discardFullArchive()
                throw error
            }
            if (exportState.preparation === task) {
                exportState.publish(prepared)
                showFullPreview(prepared)
            }
        }
    }

    private fun showFullPreview(prepared: PreparedDiagnosticArchive) {
        fullPreviewDialog?.dismiss()
        val text = buildString {
            if (prepared.evidenceSummary == null) {
                appendLine(getString(R.string.diagnostic_preview_capture, prepared.capturedAtUtc,
                    prepared.sessionCount, prepared.omittedSessions, prepared.eventCount))
            } else appendLine(getString(R.string.diagnostic_evidence_capture_time, prepared.capturedAtUtc))
            appendLine(getString(R.string.diagnostic_preview_file_summary, prepared.files.size, prepared.uncompressedBytes))
            appendLine()
            appendLine(getString(R.string.diagnostic_preview_privacy))
            appendLine()
            prepared.evidenceSummary?.let {
                appendLine(it)
                appendLine()
            }
            prepared.opticalSummary?.let {
                appendLine(it)
                appendLine()
            }
            prepared.timingSummary?.let {
                appendLine(it)
                appendLine()
            }
            prepared.readinessSummary?.let {
                appendLine(it)
                appendLine()
            }
            appendLine(getString(R.string.diagnostic_preview_coverage))
            prepared.sources.forEach { source ->
                val status = when (source.status) {
                    "PARTIAL" -> R.string.diagnostic_preview_partial
                    "UNAVAILABLE" -> R.string.diagnostic_preview_unavailable
                    "INCLUDED" -> R.string.diagnostic_preview_included
                    else -> R.string.diagnostic_preview_unknown
                }
                appendLine(getString(R.string.diagnostic_preview_source, diagnosticSourceTitle(source.name),
                    getString(status), diagnosticSourceReason(source.reason)))
            }
            appendLine()
            appendLine(getString(R.string.diagnostic_preview_files))
            prepared.files.forEach { file ->
                appendLine(getString(R.string.diagnostic_preview_file, file.path, file.sizeBytes))
            }
        }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.diagnostic_preview_title).setMessage(text)
            .setNegativeButton(android.R.string.cancel) { _, _ -> exportState.discardFullArchive() }
            .setOnCancelListener { exportState.discardFullArchive() }
            .setPositiveButton(R.string.diagnostic_preview_save) { _, _ ->
                if (exportState.fullArchive === prepared && !exportState.fullDocumentPending) {
                    exportState.fullDocumentPending = true
                    try {
                        fullDocument.launch("NetEvolve_Full_Diagnostics.zip")
                    } catch (_: Exception) {
                        exportState.discardFullArchive()
                        toast(R.string.ne_export_failed)
                    }
                }
            }.create()
        fullPreviewDialog = dialog
        dialog.setOnDismissListener {
            if (fullPreviewDialog === dialog) fullPreviewDialog = null
        }
        dialog.show()
    }

    private fun diagnosticSourceTitle(name: String): String = getString(when (name) {
        "nae" -> R.string.diagnostic_preview_nae
        "researchStops" -> R.string.diagnostic_preview_stops
        "memory" -> R.string.diagnostic_preview_memory
        "scoring" -> R.string.diagnostic_preview_scoring
        "workers" -> R.string.diagnostic_preview_workers
        "vpnSocks" -> R.string.diagnostic_preview_connection
        "network" -> R.string.diagnostic_preview_network
        "dns" -> R.string.diagnostic_preview_dns
        "allowlist" -> R.string.diagnostic_preview_allowlist
        "benchmark" -> R.string.diagnostic_preview_benchmark
        "reliability" -> R.string.diagnostic_preview_reliability
        "performance" -> R.string.diagnostic_preview_resources
        "storagePermissions" -> R.string.diagnostic_preview_storage
        "deviceReadiness" -> R.string.diagnostic_preview_readiness
        "opticalEvents" -> R.string.optical_title
        "localTiming" -> R.string.local_timing_title
        "uiNavigation" -> R.string.diagnostic_preview_ui
        else -> R.string.diagnostic_preview_other
    })

    private fun diagnosticSourceReason(reason: String): String = getString(when (reason) {
        "LOCAL_DRAW_CALLS_ONLY" -> R.string.optical_limit
        "LOCAL_CALLBACK_TIMING_ONLY" -> R.string.local_timing_hint
        "LIVE_STATE_AND_SESSION_WINDOW" -> R.string.diagnostic_preview_reason_live
        "JOURNAL_BOUNDARIES_NOT_ROOT_CAUSE" -> R.string.diagnostic_preview_reason_stops
        "BOUNDED_SESSION_WINDOW" -> R.string.diagnostic_preview_reason_events
        "NO_EVENTS_IN_CAPTURE_WINDOW" -> R.string.diagnostic_preview_reason_no_events
        "CURRENT_STATE_WITHOUT_VERIFIED_ROUTE" -> R.string.diagnostic_preview_reason_connection
        "REGISTRY_AND_SESSION_WINDOW" -> R.string.diagnostic_preview_reason_registry
        "SESSIONS_CRASH_CAPSULES_AND_AVAILABLE_OS_EXIT_METADATA" -> R.string.diagnostic_preview_reason_reliability
        "JAVA_HEAP_SNAPSHOT_ONLY" -> R.string.diagnostic_preview_reason_heap
        "AVAILABLE_STORAGE_ONLY" -> R.string.diagnostic_preview_reason_storage
        "LOCAL_READINESS_NOT_SERVICE_FUNCTION" -> R.string.diagnostic_preview_reason_readiness
        "LOCAL_READINESS_CAPTURE_UNAVAILABLE" -> R.string.diagnostic_preview_reason_readiness_unavailable
        "BOUNDED_AGGREGATE_WITHOUT_PRIVATE_INPUT" -> R.string.diagnostic_preview_reason_aggregate
        "NO_STORED_DATA", "NO_CURRENT_PROCESS_UI_SAMPLES" -> R.string.diagnostic_preview_reason_no_data
        "SOURCE_UNREADABLE_OR_OVER_BUDGET" -> R.string.diagnostic_preview_reason_unreadable
        "CURRENT_PROCESS_CALLBACK_AND_PRE_DRAW_TIMING_NOT_FRAME_PRESENTATION" -> R.string.diagnostic_preview_reason_ui
        else -> R.string.diagnostic_preview_reason_collector
    })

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
    var fullArchive: PreparedDiagnosticArchive? = null
    var fullDocumentPending = false

    // One in-memory capture per request. Never hold an Activity or persist a pending action.
    var preparation: Deferred<PreparedDiagnosticArchive>? = null
        private set

    fun prepareOnce(app: Context, configuration: Configuration): Deferred<PreparedDiagnosticArchive> =
        preparation ?: viewModelScope.async(Dispatchers.IO) {
            FullDiagnostics.prepare(app, readinessTextContext = app.createConfigurationContext(configuration))
        }.also { preparation = it }

    fun publish(archive: PreparedDiagnosticArchive) {
        preparation = null
        fullArchive = archive
    }

    fun discardFullArchive() {
        preparation?.cancel()
        preparation = null
        fullArchive = null
        fullDocumentPending = false
    }

    override fun onCleared() {
        discardFullArchive()
        super.onCleared()
    }
}
