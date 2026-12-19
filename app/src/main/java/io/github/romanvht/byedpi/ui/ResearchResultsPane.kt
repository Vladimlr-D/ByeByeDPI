package io.github.romanvht.byedpi.ui

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton
import io.github.romanvht.byedpi.R
import java.text.NumberFormat
import java.util.Locale

/** Projection of existing presentation rows. No scoring, qualification or I/O here. */
internal data class ResultsItem(
    val key: String, val rank: Int, val confirmed: Boolean, val localVerified: Boolean,
    val command: String, val stability: String, val coverage: String,
    val details: String, val probes: String,
    val rating: String = "—", val ratingTitle: Int = R.string.r10_table_rating,
)

/** Existing scores are already scaled to 0..100. Formatting only. */
internal fun displayExistingRating(value: Double?, locale: Locale = Locale.getDefault()): String {
    if (value == null || !value.isFinite() || value !in 0.0..100.0) return "—"
    val formatter = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 }
    return when {
        value > 0.0 && value < 0.1 -> "<${formatter.format(0.1)}%"
        value < 100.0 && value > 99.9 -> ">${formatter.format(99.9)}%"
        else -> "${formatter.format(if (value == 0.0) 0.0 else value)}%"
    }
}

internal enum class ResultsState { EMPTY, RUNNING, RESULTS, UNAVAILABLE, BLOCKED }

internal fun resultsState(running: Boolean, hasReport: Boolean, blocked: Boolean, hasRows: Boolean): ResultsState = when {
    blocked && !running -> ResultsState.BLOCKED
    running -> ResultsState.RUNNING
    hasRows -> ResultsState.RESULTS
    hasReport -> ResultsState.UNAVAILABLE
    else -> ResultsState.EMPTY
}

internal fun resultsFocus(items: List<ResultsItem>, requested: String?): ResultsItem? =
    items.firstOrNull { it.key == requested } ?: items.firstOrNull { it.confirmed } ?: items.firstOrNull()

internal fun resultsColumns(widthDp: Int, fontScale: Float): Boolean =
    widthDp >= 780 && fontScale <= 1.15f

internal class ResearchResultsPane(
    private val context: Context,
    private val ui: R2Ui,
    private val changeMode: (Boolean) -> Unit,
    private val select: (String) -> Unit,
    private val showDetails: (String) -> Unit,
    private val save: (ResultsItem) -> Unit,
    private val copy: (ResultsItem) -> Unit,
    private val recheck: (ResultsItem) -> Unit,
    private val baseline: (ResultsItem) -> Unit,
) {
    val root = ui.column().apply { tag = "lab-results-pane" }

    private data class RenderKey(
        val items: List<ResultsItem>, val expert: Boolean, val focus: String?,
        val state: ResultsState, val columns: Boolean, val compact: Boolean, val showFullTable: Boolean,
    )
    private var previous: RenderKey? = null

    fun render(items: List<ResultsItem>, expert: Boolean, focus: String?, state: ResultsState,
               columns: Boolean, compact: Boolean, showFullTable: Boolean) {
        val key = RenderKey(items, expert, focus, state, columns, compact, showFullTable)
        if (key == previous) return
        previous = key
        val focusedTag = root.findFocus()?.tag
        root.removeAllViews()
        ui.add(root, heading(R.string.r11_results_title, 25))
        val simple = button(R.string.r11_results_simple, "lab-results-simple", !expert) { changeMode(false) }.apply {
            isSelected = !expert
        }
        val advanced = button(R.string.r11_results_expert, "lab-results-expert", expert) { changeMode(true) }.apply {
            isSelected = expert
        }
        // Both short labels fit side by side even when other controls need reflow.
        ui.add(root, actions(false, simple, advanced), 6)
        if (state != ResultsState.RESULTS) {
            val (title, explain) = when (state) {
                ResultsState.RUNNING -> R.string.r11_results_running to R.string.r11_results_running_hint
                ResultsState.BLOCKED -> R.string.r11_results_blocked to R.string.r11_results_blocked_hint
                ResultsState.UNAVAILABLE -> R.string.r11_results_blocked to R.string.r11_results_no_comparison
                else -> R.string.r11_results_empty to R.string.r10_table_no_results
            }
            ui.add(root, ui.panel(padding = 16, danger = state == ResultsState.BLOCKED).apply {
                ui.add(this, heading(title, 19))
                ui.add(this, ui.label(context.getText(explain), 15, R.color.lab_muted), 6)
            }, 10)
        }
        if (items.isNotEmpty() && !showFullTable) {
            val left = ui.column()
            val right = ui.column()
            if (expert) {
                val focused = resultsFocus(items, focus)
                expertRows(left, items, focused?.key, compact)
                if (columns && focused != null) ui.add(right, details(focused, compact = false))
            } else {
                simpleCards(left, right, items, compact)
            }
            if (columns && right.childCount > 0) {
                ui.add(root, ui.row().apply {
                    gravity = Gravity.TOP
                    addView(left, LinearLayout.LayoutParams(0, -2, 1.6f))
                    addView(right, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
                }, 12)
            } else {
                ui.add(root, left, 10)
                if (right.childCount > 0) ui.add(root, right, 8)
            }
        }
        if (focusedTag != null) root.findViewWithTag<View>(focusedTag)?.requestFocus()
    }

    private fun simpleCards(left: LinearLayout, right: LinearLayout, items: List<ResultsItem>, compact: Boolean) {
        val leader = items.firstOrNull { it.confirmed }
        if (leader != null) ui.add(left, ui.panel(padding = 18, emphasized = true).apply {
            ui.add(this, heading(R.string.r11_results_confirmed_lead, 16))
            ui.add(this, itemHeading(leader), 6)
            val score = ui.column().apply {
                ui.add(this, ui.label(leader.rating, 32, R.color.lab_accent, bold = true))
                ui.add(this, ui.label(context.getText(leader.ratingTitle), 14, R.color.lab_muted))
                ui.add(this, ui.label(context.getText(R.string.r10_rank_stability).toString() + " · " + leader.stability, 14, R.color.lab_muted), 2)
            }
            val coverage = ui.column().apply {
                ui.add(this, ui.label(leader.coverage, 16, bold = true))
                ui.add(this, ui.label(context.getText(R.string.r10_table_coverage), 14, R.color.lab_muted))
            }
            ui.add(this, actions(compact, score, coverage), 10)
            ui.add(this, evidence(leader), 8)
            ui.add(this, actions(compact,
                button(R.string.r11_results_details, "lab-results-leader-details", true) { showDetails(leader.key) },
                button(R.string.r2_save_strategy, "lab-results-leader-save") { save(leader) }), 10)
        }) else ui.add(left, ui.panel(padding = 16).apply {
            ui.add(this, heading(R.string.r2_no_confirmed, 19))
            ui.add(this, ui.label(context.getText(R.string.r11_results_not_failed), 15, R.color.lab_muted), 6)
        })
        val other = items.filter { it.key != leader?.key }
        if (other.isNotEmpty()) ui.add(right, ui.panel(padding = 14).apply {
            ui.add(this, heading(R.string.r11_results_other, 18))
            listOf(true, false).forEach { confirmed ->
                val candidates = other.filter { it.confirmed == confirmed }
                if (candidates.isEmpty()) return@forEach
                ui.add(this, heading(if (confirmed) R.string.r10_table_confirmed_plural else R.string.r10_table_preliminary_plural, 14), 8)
                for (item in candidates.take(2)) {
                    val content = row(item, false, compact = true)
                    ui.clickable(content) { showDetails(item.key) }
                    ui.add(this, content, 4)
                }
                if (candidates.size > 2) ui.add(this, ui.label(
                    context.getString(R.string.r11_results_plus, candidates.size - 2), 14, R.color.lab_muted), 4)
            }
        })
    }

    private fun expertRows(parent: LinearLayout, items: List<ResultsItem>, focus: String?, compact: Boolean) {
        val cohorts = listOf(true, false)
        for (confirmed in cohorts) {
            val candidates = items.filter { it.confirmed == confirmed }
            if (candidates.isEmpty()) continue
            val title = if (confirmed) R.string.r10_table_confirmed_plural else R.string.r10_table_preliminary_plural
            ui.add(parent, ui.label(context.getString(R.string.r11_results_count, context.getText(title), candidates.size),
                18, if (confirmed) R.color.lab_text else R.color.r2_diag_warning, bold = true).apply {
                ViewCompat.setAccessibilityHeading(this, true)
            }, if (confirmed) 0 else 10)
            if (!compact) ui.add(parent, ui.row().apply {
                ui.equal(this, ui.label(context.getText(R.string.r11_results_candidate), 13, R.color.lab_muted, true))
                ui.equal(this, ui.label(context.getText(candidates.first().ratingTitle), 13, R.color.lab_muted, true), 6)
                ui.equal(this, ui.label(context.getText(R.string.r10_table_coverage), 13, R.color.lab_muted, true), 6)
                ui.equal(this, ui.label(context.getText(R.string.r10_table_status), 13, R.color.lab_muted, true), 6)
            }, 4)
            for (item in candidates) {
                val view = row(item, item.key == focus, compact)
                ui.clickable(view) { select(item.key) }
                ui.add(parent, view, 4)
            }
        }
    }

    fun openDetails(item: ResultsItem) {
        val wrap = ScrollView(context).apply {
            isFillViewport = true
            addView(details(item, compact = true))
        }
        AlertDialog.Builder(context).setTitle(context.getText(R.string.r11_results_details))
            .setView(wrap).setPositiveButton(android.R.string.ok, null).show()
    }

    private fun row(item: ResultsItem, selected: Boolean, compact: Boolean): LinearLayout {
        val row = if (compact) ui.column() else ui.row().apply { gravity = Gravity.CENTER_VERTICAL }
        val rating = if (compact) context.getText(item.ratingTitle).toString() + " · " + item.rating else item.rating
        val labels = listOf(itemHeading(item), ui.label(rating, 15,
            if (item.confirmed) R.color.lab_accent else R.color.r2_diag_warning, bold = true),
            ui.label(item.coverage, 14), evidence(item))
        row.apply {
            tag = "lab-results-row-${item.rank}"
            minimumHeight = dp(48)
            isSelected = selected
            background = ui.surface(emphasized = selected)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        labels.forEachIndexed { index, label ->
            if (compact) ui.add(row, label, if (index == 0) 0 else 2)
            else ui.equal(row, label, if (index == 0) 0 else 6)
        }
        return row
    }

    private fun details(item: ResultsItem, compact: Boolean): LinearLayout = ui.panel(padding = 16).apply {
        tag = "lab-results-details"
        ui.add(this, heading(R.string.r11_results_details, 16))
        ui.add(this, itemHeading(item), 5)
        ui.add(this, ui.label(context.getText(item.ratingTitle).toString() + " · " + item.rating, 16, bold = true), 5)
        ui.add(this, ui.label(item.coverage, 15, bold = true), 6)
        ui.add(this, evidence(item), 5)
        ui.add(this, ui.label(item.details, 14, R.color.lab_muted), 6)
        ui.add(this, ui.label(item.probes, 14, R.color.lab_muted), 4)
        ui.add(this, ui.label(item.command, 14).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }, 8)
        ui.add(this, actions(compact,
            button(R.string.r2_copy, "lab-results-copy") { copy(item) },
            button(R.string.r10_candidate_recheck, "lab-results-recheck") { recheck(item) }), 8)
        ui.add(this, actions(compact,
            button(R.string.r2_save_strategy, "lab-results-save") { save(item) },
            button(R.string.r10_baseline_use, "lab-results-baseline") { baseline(item) }), 6)
    }

    private fun itemHeading(item: ResultsItem) =
        ui.label(context.getString(R.string.r11_results_rank, item.rank), 16, bold = true)
    private fun evidence(item: ResultsItem) = ui.label(context.getText(when {
        !item.confirmed -> R.string.r10_table_preliminary
        item.localVerified -> R.string.r10_local_confirmed_candidate
        else -> R.string.r10_table_confirmed
    }), 14, if (item.confirmed) R.color.lab_success else R.color.r2_diag_warning, bold = true)

    private fun heading(id: Int, size: Int) = ui.label(context.getText(id), size, bold = true).also {
        ViewCompat.setAccessibilityHeading(it, true)
    }
    private fun button(id: Int, key: String, primary: Boolean = false, callback: () -> Unit) =
        MaterialButton(context).apply {
            tag = key
            setText(id)
            isAllCaps = false
            ui.styleR3Button(this, primary)
            setOnClickListener { callback() }
        }
    private fun actions(compact: Boolean, vararg views: View): LinearLayout =
        (if (compact) ui.column() else ui.row().apply {
            gravity = Gravity.TOP
            // A wrapped button must not shift down to match its neighbour's text baseline.
            isBaselineAligned = false
        }).apply {
            val equalButtonHeights = !compact && views.all { it is MaterialButton }
            views.forEachIndexed { index, view ->
                if (compact) ui.add(this, view, if (index == 0) 0 else 5)
                else {
                    ui.equal(this, view, if (index == 0) 0 else 6)
                    // The wrap-content row measures its tallest button, then fills both cells.
                    if (equalButtonHeights) view.layoutParams = (view.layoutParams as LinearLayout.LayoutParams).apply {
                        height = android.view.ViewGroup.LayoutParams.MATCH_PARENT
                    }
                }
            }
        }
    private fun dp(value: Int) = (value * context.resources.displayMetrics.density + 0.5f).toInt()
}
