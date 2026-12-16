package io.github.romanvht.byedpi.activities

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.Formatter
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.benchmark.BenchmarkApp
import io.github.romanvht.byedpi.benchmark.BenchmarkCapability
import io.github.romanvht.byedpi.benchmark.Verdict
import io.github.romanvht.byedpi.lab.AdaptiveMemoryStore
import io.github.romanvht.byedpi.lab.KnowledgeImportMode
import io.github.romanvht.byedpi.lab.KnowledgeIdentityConflict
import io.github.romanvht.byedpi.lab.KnowledgePackage
import io.github.romanvht.byedpi.lab.KnowledgePackageCodec
import io.github.romanvht.byedpi.lab.PairedVerdict
import io.github.romanvht.byedpi.lab.researchFactorEvidence
import io.github.romanvht.byedpi.services.TestService
import io.github.romanvht.byedpi.ui.R2Ui
import io.github.romanvht.byedpi.ui.InlineOperationFeedback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

class AdaptiveMemoryActivity : BaseActivity() {
    private val ui by lazy { R2Ui(this) }
    private val store by lazy { AdaptiveMemoryStore(this) }
    private lateinit var counts: TextView
    private lateinit var feedback: InlineOperationFeedback
    private var busy = false
    private val createDocument = registerForActivityResult(ActivityResultContracts.CreateDocument(MIME)) { uri ->
        if (uri != null) operation(R.string.r5_memory_export) {
            val content = store.export()
            withContext(Dispatchers.IO) {
                checkNotNull(contentResolver.openOutputStream(uri)).use { it.write(content) }
            }
            toast(R.string.lab_dns_exported)
        }
    }
    private val openDocument = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) operation(R.string.r5_memory_import) {
            val pack = withContext(Dispatchers.IO) {
                checkNotNull(contentResolver.openInputStream(uri)).use(KnowledgePackageCodec::decode)
            }
            preview(pack)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lab)
        findViewById<View>(R.id.lab_navigation).visibility = View.GONE
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            setTitle(R.string.r5_memory)
            setNavigationIcon(R.drawable.ic_close)
            setNavigationContentDescription(android.R.string.cancel)
            setNavigationOnClickListener { finish() }
        }
        val panel = findViewById<LinearLayout>(R.id.lab_content)
        ui.add(panel, ui.panel().apply {
            ui.add(this, ui.label(getText(R.string.r5_memory_protected), 14, bold = true))
            counts = ui.label(getText(R.string.r2_dns_empty), 13, R.color.lab_muted)
            ui.add(this, counts, 6)
            feedback = InlineOperationFeedback(this@AdaptiveMemoryActivity)
            ui.add(this, feedback, 4)
        })
        action(panel, R.drawable.r2_export, R.string.r5_memory_export) { createDocument.launch("NetEvolve-memory.nek") }
        action(panel, R.drawable.r2_export, R.string.r5_memory_share, ::share)
        action(panel, R.drawable.r2_import, R.string.r5_memory_import) { openDocument.launch(arrayOf(MIME, "application/json")) }
        action(panel, R.drawable.ic_documentation, R.string.r5_memory_history, ::history)
        action(panel, R.drawable.r2_database, R.string.r8_memory_contexts, ::contexts)
        action(panel, R.drawable.ic_speed, R.string.r10_paired_history, ::pairedHistory)
        action(panel, R.drawable.r2_latency, R.string.r10_evolution_analytics, ::evolutionHistory)
        action(panel, R.drawable.ic_autorenew, R.string.r5_memory_rollback, ::confirmRollback)
        action(panel, R.drawable.ic_close, R.string.r5_memory_reset, ::confirmReset)
        operation { Unit }
    }

    private fun action(panel: LinearLayout, icon: Int, title: Int, click: () -> Unit) =
        ui.add(panel, ui.actionRow(icon, getText(title), action = click), 8)

    private fun preview(pack: KnowledgePackage) {
        val catalogs = pack.observations.map { it.catalog }.distinct().sorted()
        AlertDialog.Builder(this).setTitle(R.string.r5_memory_import)
            .setMessage(getString(R.string.r5_memory_preview, KnowledgePackageCodec.SCHEMA, pack.observations.size,
                catalogs.joinToString(", ").ifEmpty { "—" }))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.r5_memory_merge) { _, _ -> applyPackage(pack, KnowledgeImportMode.MERGE) }
            .setNeutralButton(R.string.r5_memory_import_options) { _, _ ->
                AlertDialog.Builder(this).setItems(arrayOf(getString(R.string.r5_memory_selected), getString(R.string.r5_memory_replace))) { _, index ->
                    if (index == 0) {
                        val selected = mutableSetOf<String>()
                        AlertDialog.Builder(this).setTitle(R.string.r5_memory_selected)
                            .setMultiChoiceItems(catalogs.toTypedArray(), BooleanArray(catalogs.size)) { _, item, checked ->
                                if (checked) selected.add(catalogs[item]) else selected.remove(catalogs[item])
                            }.setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(R.string.r5_memory_merge) { _, _ ->
                                if (selected.isNotEmpty()) applyPackage(pack, KnowledgeImportMode.MERGE, selected)
                            }.show()
                    } else confirm(R.string.r5_memory_replace_confirm) { applyPackage(pack, KnowledgeImportMode.REPLACE) }
                }.setNegativeButton(android.R.string.cancel, null).show()
            }.show()
    }

    private fun applyPackage(pack: KnowledgePackage, mode: KnowledgeImportMode, catalogs: Set<String>? = null) =
        operation {
            val count = store.importPackage(pack, mode, catalogs)
            Toast.makeText(this, getString(R.string.r5_memory_imported, count), Toast.LENGTH_SHORT).show()
        }

    private fun history() = operation {
        val history = store.importHistory()
        val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        val rows = history.map { (id, time, count) ->
            "${date.format(Date(time))} · ${id.take(12)} · ${getString(R.string.r5_memory_imported, count)}"
        }
        AlertDialog.Builder(this).setTitle(R.string.r5_memory_history)
            .setMessage(rows.joinToString("\n").ifEmpty { getString(R.string.r2_dns_empty) })
            .setPositiveButton(android.R.string.ok, null).show()
    }

    private fun contexts() = operation {
        val rows = store.contextSummary().map { row ->
            getString(R.string.r8_memory_context_row, row.context, row.observations, row.imported)
        }
        AlertDialog.Builder(this).setTitle(R.string.r8_memory_contexts)
            .setMessage(rows.joinToString("\n").ifEmpty { getString(R.string.r2_dns_empty) })
            .setPositiveButton(android.R.string.ok, null).show()
    }

    private fun pairedHistory() = operation {
        val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        val history = store.recentComparisons()
        val factors = researchFactorEvidence(history)
        val observations = factors.parameters.take(5).map { parameter ->
            val change = parameter.change
            val label = getString(if (change.removal && parameter.comparison.verdict == PairedVerdict.PRACTICALLY_EQUIVALENT) {
                R.string.r10_factor_simplification
            } else R.string.r10_factor_measurement, change.flag.toString(), change.position + 1)
            val interval = parameter.comparison.effects.first()
            "$label · #${interval.resourceOrdinal} · ${getString(R.string.r10_paired_interval, interval.lower * 100, interval.upper * 100)}"
        } + factors.interactions.take(5).map { interaction ->
            val interval = interaction.contrasts.first()
            getString(R.string.r10_factor_interaction, interaction.changes[0].flag.toString(),
                interaction.changes[1].flag.toString(), interval.lower * 100, interval.upper * 100) + " · #${interval.resourceOrdinal}"
        }
        val rows = history.map { entry ->
            val label = when (entry.verdict) {
                PairedVerdict.IMPROVED -> R.string.r10_paired_improved
                PairedVerdict.DEGRADED -> R.string.r10_paired_degraded
                PairedVerdict.PRACTICALLY_EQUIVALENT -> R.string.r10_paired_equivalent
                PairedVerdict.INSUFFICIENT_EVIDENCE -> R.string.r10_paired_unknown
            }
            val interval = entry.effects.minByOrNull { it.lower }?.let {
                getString(R.string.r10_paired_interval, it.lower * 100, it.upper * 100)
            }
            listOfNotNull(date.format(Date(entry.capturedAtMs)), getText(label), entry.normalizedCandidate,
                getString(R.string.r10_paired_block_count, entry.observations), interval,
                getString(R.string.r10_paired_context_id, entry.scope.take(12))).joinToString(" · ")
        }
        AlertDialog.Builder(this).setTitle(R.string.r10_paired_history)
            .setMessage((observations + rows).joinToString("\n\n").ifEmpty { getString(R.string.r10_paired_unknown) })
            .setPositiveButton(android.R.string.ok, null).show()
    }

    private fun evolutionHistory() = operation {
        val benchmark = BenchmarkApp.get(application)
        val history = benchmark.evolutionHistory()
        val message = getString(R.string.r10_evolution_unqualified)
        val dialog = AlertDialog.Builder(this).setTitle(R.string.r10_evolution_analytics)
            .setNegativeButton(android.R.string.cancel, null)
        if (history.isEmpty()) {
            dialog.setMessage(listOf(message, getString(R.string.r10_evolution_empty)).joinToString("\n\n"))
        } else {
            val rows = history.map { run ->
                val contracts = run.results.filter { it.action == BenchmarkCapability.EVOLUTION_CONTRACT.id }
                val executions = run.results.filter { it.action in setOf(BenchmarkCapability.EVOLUTION_EXECUTION.id,
                    BenchmarkCapability.EVOLUTION_EXPANDED.id) }
                val title = getString(R.string.r10_evolution_test_row, run.startedAtUtc, run.build.versionCode?.toString() ?: "—",
                    contracts.count { it.status == Verdict.PASS }, contracts.size)
                if (executions.isEmpty()) title else "$title\n" + getString(R.string.r10_evolution_execution_row,
                    executions.count { it.status == Verdict.PASS }, executions.size)
            }
            dialog.setCustomTitle(ui.label(getString(R.string.r10_evolution_analytics) + "\n" + message, 14).apply {
                setPadding(ui.dp(20), ui.dp(18), ui.dp(20), ui.dp(8))
            })
            dialog.setItems(rows.toTypedArray()) { _, index ->
                if (benchmark.state.value.running) {
                    toast(R.string.ne_trial_busy)
                } else {
                    benchmark.showHistory(history[index])
                    startActivity(Intent(this, AppBenchmarkActivity::class.java))
                }
            }
        }
        dialog.show()
    }

    private fun share() = confirm(R.string.r5_memory_share_confirm) {
        operation {
            val content = store.export()
            val uri = withContext(Dispatchers.IO) {
                val directory = File(cacheDir, "knowledge-share").apply { check(isDirectory || mkdirs()) }
                val path = File.createTempFile("NetEvolve-", ".nek", directory)
                path.writeBytes(content)
                FileProvider.getUriForFile(this@AdaptiveMemoryActivity, "$packageName.knowledge-files", path)
            }
            val send = Intent(Intent.ACTION_SEND).setType(MIME).putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .apply { clipData = android.content.ClipData.newRawUri("NetEvolve", uri) }
            startActivity(Intent.createChooser(send, getText(R.string.r5_memory_share)))
        }
    }

    private fun confirmRollback() = confirm(R.string.r5_memory_rollback_confirm) {
        operation {
            if (!store.rollback()) toast(R.string.r5_memory_no_snapshot)
        }
    }

    private fun confirmReset() {
        AlertDialog.Builder(this).setMessage(R.string.r5_memory_reset_first)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.r5_memory_export) { _, _ -> createDocument.launch("NetEvolve-memory.nek") }
            .setPositiveButton(R.string.r5_memory_continue) { _, _ ->
                confirm(R.string.r5_memory_reset_confirm) {
                    if (TestService.isRunning) toast(R.string.r5_memory_busy)
                    else operation {
                        if (TestService.isRunning) toast(R.string.r5_memory_busy)
                        else store.clear()
                    }
                }
            }.show()
    }

    private fun confirm(message: Int, action: () -> Unit) {
        AlertDialog.Builder(this).setMessage(message).setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> action() }.show()
    }

    private fun operation(phase: Int = R.string.r10_feedback_memory, task: suspend () -> Unit) {
        if (busy) return
        busy = true
        lifecycleScope.launch {
            try {
                feedback.during(phase) {
                    task()
                    val evidence = store.evidenceSummary()
                    val pairs = store.pairedSummary()
                    val local = store.localSummary()
                    val info = evidence.totals
                    counts.text = getString(R.string.r5_memory_counts, info.observations, info.strategies, info.contexts,
                        info.imported, Formatter.formatShortFileSize(this@AdaptiveMemoryActivity, info.bytes)) + "\n" +
                        getString(R.string.r9_memory_evidence_counts, evidence.routeVerified, evidence.localWithoutProvenance) + "\n" +
                        getString(R.string.r10_paired_memory_summary, pairs.comparisons, pairs.gains, pairs.regressions, pairs.undecided) + "\n" +
                        getString(R.string.r10_local_memory_summary, local.observations, local.revalidated) + "\n" +
                        getString(R.string.r10_local_memory_export_notice)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: KnowledgeIdentityConflict) {
                toast(R.string.r9_memory_identity_conflict)
            } catch (_: Exception) {
                toast(R.string.r5_memory_failed)
            } finally {
                busy = false
            }
        }
    }

    private fun toast(text: Int) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private companion object {
        const val MIME = "application/octet-stream"
    }
}
