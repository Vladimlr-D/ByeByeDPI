package io.github.romanvht.byedpi.ui

import android.content.Context
import android.content.res.Configuration
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.os.Bundle
import android.widget.Button
import androidx.appcompat.app.AlertDialog
import androidx.annotation.StringRes
import io.github.romanvht.byedpi.R

internal fun AppearancePreset.titleRes(): Int = when (this) {
    AppearancePreset.CLASSIC -> R.string.nps_preset_classic
    AppearancePreset.MINIMAL -> R.string.nps_preset_minimal
    AppearancePreset.EXPERT -> R.string.nps_preset_expert
    AppearancePreset.AMOLED -> R.string.nps_preset_amoled
}

/** Edit a local immutable draft. No preference write or activity recreation
 * takes place until Apply. Preview is deliberately synthetic, not telemetry. */
internal class AppearanceEditor(
    private val context: Context,
    initial: AppearanceProfile,
    private val onApply: (AppearanceProfile) -> Unit,
    private val restored: Bundle? = null,
    private val onClosed: () -> Unit = {},
) {
    private var draft = initial
    private var editingSlot = WorkspaceSlot.resolve(context.resources.configuration.screenWidthDp,
        initial.preset == AppearancePreset.EXPERT)
    private var dialog: AlertDialog? = null
    private var choiceDialog: AlertDialog? = null
    private var scrollView: ScrollView? = null
    private val ui = R2Ui(context)
    private val body = ui.column().apply {
        val pad = ui.dp(16)
        setPadding(pad, pad, pad, pad)
    }
    private val preview = ui.column()
    private val controls = ui.column()
    private val summaries = mutableListOf<() -> Unit>()

    fun snapshot(): Bundle? {
        if (dialog?.isShowing != true) return null
        return Bundle().apply {
            putString("draft", AppearanceTransfer.encode(NamedAppearance("draft", draft)))
            putString("slot", editingSlot.name)
            putInt("scroll", scrollView?.scrollY ?: 0)
            val window = dialog?.window
            if (window != null) AppearanceFocus.capture(window.decorView, window.currentFocus)?.let { putBundle("focus", it) }
        }
    }

    fun dismiss() {
        choiceDialog?.dismiss()
        dialog?.dismiss()
    }

    fun show() {
        if (dialog?.isShowing == true) return
        restored?.getString("draft")?.let { raw ->
            AppearanceTransfer.decode(raw)?.let { draft = it.profile }
        }
        restored?.getString("slot")?.let { name ->
            WorkspaceSlot.entries.firstOrNull { it.name == name }?.let { editingSlot = it }
        }
        ui.add(body, ui.label(context.getText(R.string.nps_preview_title), 16, bold = true))
        ui.add(body, preview, 8)
        ui.add(body, controls, 12)
        choice(R.string.nps_appearance_title, AppearancePreset.entries,
            { context.getString(it.titleRes()) }, { draft.preset }) {
            draft = draft.choosePreset(it)
            editingSlot = WorkspaceSlot.resolve(context.resources.configuration.screenWidthDp,
                it == AppearancePreset.EXPERT)
        }
        choice(R.string.theme_settings, AppearanceTheme.entries,
            { context.getString(when (it) {
                AppearanceTheme.SYSTEM -> R.string.r5_theme_system
                AppearanceTheme.LIGHT -> R.string.r5_theme_light
                AppearanceTheme.DARK -> R.string.r5_theme_dark
                AppearanceTheme.AMOLED -> R.string.nps_preset_amoled
            }) }, { draft.theme }) { draft = draft.copy(theme = it) }
        choice(R.string.nps_accent, listOf("classic", "blue", "violet", "amber", "rose", "green"),
            { context.getString(when (it) {
                "blue" -> R.string.nps_blue
                "violet" -> R.string.nps_violet
                "amber" -> R.string.nps_amber
                "rose" -> R.string.nps_rose
                "green" -> R.string.nps_green
                else -> R.string.nps_preset_classic
            }) }, { draft.accent }) { draft = draft.copy(accent = it) }
        choice(R.string.nps_density, AppearanceDensity.entries,
            { context.getString(when (it) {
                AppearanceDensity.COMPACT -> R.string.nps_compact
                AppearanceDensity.STANDARD -> R.string.nps_standard
                AppearanceDensity.SPACIOUS -> R.string.nps_spacious
            }) }, { draft.density }) { draft = draft.copy(density = it) }
        choice(R.string.nps_text_scale, (85..130 step 5).toList(), { "$it%" },
            { draft.textPercent }) { draft = draft.copy(textPercent = it) }
        choice(R.string.nps_corners, (0..24).toList(), { context.getString(R.string.nps_dp, it) },
            { draft.cornerDp }) { draft = draft.copy(cornerDp = it) }
        choice(R.string.nps_opacity, (90..100).toList(), { "$it%" },
            { draft.panelOpacityPercent }) { draft = draft.copy(panelOpacityPercent = it) }
        choice(R.string.nps_motion, AppearanceMotion.entries,
            { context.getString(when (it) {
                AppearanceMotion.REDUCED -> R.string.nps_reduced
                AppearanceMotion.STANDARD -> R.string.nps_standard
                AppearanceMotion.SMOOTH -> R.string.nps_smooth
            }) }, { draft.motion }) { draft = draft.copy(motion = it) }
        choice(R.string.nps_optional_details, listOf(false, true),
            { context.getString(if (it) R.string.nps_show else R.string.nps_hide) },
            { draft.showOptionalDetails }) { draft = draft.copy(showOptionalDetails = it) }
        choice(R.string.nps_navigation, AppearanceNavigation.entries,
            { context.getString(when (it) {
                AppearanceNavigation.AUTO -> R.string.nps_nav_auto
                AppearanceNavigation.BOTTOM -> R.string.nps_nav_bottom
                AppearanceNavigation.SIDE -> R.string.nps_nav_side
            }) }, { draft.navigation }) { draft = draft.copy(navigation = it) }
        ui.add(controls, ui.label(context.getText(R.string.nps_workspace_title), 16, bold = true), 16)
        choice(R.string.nps_workspace_slot, WorkspaceSlot.entries, ::slotLabel,
            { editingSlot }) { editingSlot = it }
        choice(R.string.nps_p50, listOf(false, true), ::visibilityLabel,
            { workspace().showP50 }) { setWorkspace(workspace().copy(showP50 = it)) }
        choice(R.string.nps_p95, listOf(false, true), ::visibilityLabel,
            { workspace().showP95 }) { setWorkspace(workspace().copy(showP95 = it)) }
        choice(R.string.nps_leaderboard, listOf(false, true), ::visibilityLabel,
            { workspace().showLeaderboard }) { setWorkspace(workspace().copy(showLeaderboard = it)) }
        choice(R.string.nps_card_order, listOf(false, true),
            { context.getString(if (it) R.string.nps_ranking_first else R.string.nps_status_first) },
            { workspace().leaderboardFirst }) { setWorkspace(workspace().copy(leaderboardFirst = it)) }
        choice(R.string.nps_home_metrics, listOf(false, true), ::visibilityLabel,
            { workspace().showHomeMetrics }) { setWorkspace(workspace().copy(showHomeMetrics = it)) }
        choice(R.string.nps_home_order, listOf(false, true),
            { context.getString(if (it) R.string.nps_library_first else R.string.nps_connection_first) },
            { workspace().libraryFirst }) { setWorkspace(workspace().copy(libraryFirst = it)) }
        val reset = Button(context).apply {
            setText(R.string.nps_reset_draft)
            isAllCaps = false
            minimumHeight = ui.dp(AdaptiveWorkspace.TOUCH_TARGET_DP)
            tag = "nps-reset-draft"
            setOnClickListener {
                draft = AppearanceProfile.builtIn(AppearancePreset.CLASSIC)
                editingSlot = WorkspaceSlot.resolve(context.resources.configuration.screenWidthDp, false)
                refresh()
            }
        }
        ui.add(controls, reset, 12)
        refresh()
        val scroll = ScrollView(context).apply {
            isFillViewport = true
            addView(body)
        }
        scrollView = scroll
        val dialog = AlertDialog.Builder(context)
            .setTitle(R.string.nps_appearance_title)
            .setView(scroll)
            .setNeutralButton(R.string.nps_preview_title, null)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.nps_apply) { _, _ ->
                if (draft.isValid()) onApply(draft)
            }.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                showPreviewDialog()
            }
        }
        this.dialog = dialog
        dialog.setOnDismissListener {
            choiceDialog?.dismiss()
            this.dialog = null
            onClosed()
        }
        dialog.show()
        scroll.post {
            scroll.scrollTo(0, restored?.getInt("scroll")?.coerceAtLeast(0) ?: 0)
            restored?.getBundle("focus")?.let { state ->
                dialog.window?.decorView?.let { AppearanceFocus.restore(it, state) }
            }
        }
    }

    private fun workspace(): WorkspacePresentation = draft.workspaces.getValue(editingSlot)

    private fun setWorkspace(value: WorkspacePresentation) {
        draft = draft.copy(workspaces = draft.workspaces + (editingSlot to value))
    }

    private fun visibilityLabel(value: Boolean): String =
        context.getString(if (value) R.string.nps_show else R.string.nps_hide)

    private fun slotLabel(slot: WorkspaceSlot): String {
        val size = context.getString(when (slot.size) {
            WorkspaceSize.COMPACT -> R.string.nps_window_compact
            WorkspaceSize.MEDIUM -> R.string.nps_window_medium
            WorkspaceSize.EXPANDED -> R.string.nps_window_expanded
        })
        return size + " · " + context.getString(if (slot.expert) R.string.nps_preset_expert else R.string.nps_simple_appearance)
    }

    private fun <T> choice(@StringRes title: Int, options: List<T>, label: (T) -> String,
                           selected: () -> T, change: (T) -> Unit) {
        ui.add(controls, ui.label(context.getText(title), 13, R.color.lab_muted), 8)
        val button = Button(context).apply {
            tag = "nps-choice-$title"
            isAllCaps = false
            minimumHeight = ui.dp(AdaptiveWorkspace.TOUCH_TARGET_DP)
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setOnClickListener {
                choiceDialog = AlertDialog.Builder(context).setTitle(title)
                    .setSingleChoiceItems(options.map(label).toTypedArray(), options.indexOf(selected())) { d, i ->
                        change(options[i])
                        d.dismiss()
                        refresh()
                    }.setNegativeButton(android.R.string.cancel, null).create().also { child ->
                        child.setOnDismissListener { if (choiceDialog === child) choiceDialog = null }
                        child.show()
                    }
            }
        }
        summaries += { button.text = label(selected()); button.contentDescription =
            context.getString(title) + ": " + label(selected()) }
        ui.add(controls, button, 2)
    }

    private fun showPreviewDialog() {
        val content = ui.column()
        renderPreview(content)
        choiceDialog = AlertDialog.Builder(context)
            .setTitle(R.string.nps_preview_title)
            .setView(ScrollView(context).apply { addView(content); isFillViewport = true })
            .setPositiveButton(android.R.string.ok, null).create().also { child ->
                child.setOnDismissListener { if (choiceDialog === child) choiceDialog = null }
                child.show()
            }
    }

    private fun refresh() {
        summaries.forEach { it() }
        renderPreview(preview)
    }

    private fun renderPreview(preview: LinearLayout) {
        val config = Configuration(context.resources.configuration)
        val night = when (draft.theme) {
            AppearanceTheme.SYSTEM -> context.applicationContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            AppearanceTheme.LIGHT -> Configuration.UI_MODE_NIGHT_NO
            AppearanceTheme.DARK, AppearanceTheme.AMOLED -> Configuration.UI_MODE_NIGHT_YES
        }
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        config.fontScale = NativeAppearance.effectiveScale(context.applicationContext.resources.configuration.fontScale, draft.textPercent)
        val previewContext = android.view.ContextThemeWrapper(context.createConfigurationContext(config), R.style.Theme_ByeDPI)
        NativeAppearance.applyTheme(previewContext, draft)
        val tokens = R2Ui(previewContext, appearance = draft)
        preview.removeAllViews()
        preview.setBackgroundColor(tokens.color(R.color.lab_background))
        val pad = tokens.dp(8)
        preview.setPadding(pad, pad, pad, pad)
        val card = tokens.panel(emphasized = true)
        tokens.add(card, tokens.label(context.getText(R.string.nps_preview_sample), 15, bold = true))
        tokens.add(card, tokens.label(context.getText(R.string.nps_preview_accent), 14, R.color.lab_accent), 6)
        tokens.add(card, tokens.label(context.getText(R.string.nps_preview_text), 13, R.color.lab_muted), 4)
        if (draft.showOptionalDetails)
            tokens.add(card, tokens.label(context.getText(R.string.nps_preview_details), 12), 4)
        val sampleButton = com.google.android.material.button.MaterialButton(previewContext).apply {
            setText(R.string.nps_preview_button)
            isAllCaps = false
            tokens.styleR3Button(this, primary = true)
            isClickable = false
            isFocusable = false
        }
        tokens.add(card, sampleButton, 6)
        val options = workspace()
        val ranking = tokens.panel().apply {
            tokens.add(this, tokens.label(context.getText(R.string.r10_table_title), 14, bold = true))
            val columns = listOf(context.getString(R.string.r10_table_status),
                context.getString(R.string.r10_table_evidence)) +
                listOfNotNull("P50".takeIf { options.showP50 }, "P95".takeIf { options.showP95 })
            tokens.add(this, tokens.label(columns.joinToString(" · "), 12), 4)
        }
        if (options.showLeaderboard && options.leaderboardFirst) tokens.add(preview, ranking)
        tokens.add(preview, card, if (options.showLeaderboard && options.leaderboardFirst) 6 else 0)
        if (options.showLeaderboard && !options.leaderboardFirst) tokens.add(preview, ranking, 6)
        tokens.add(preview, tokens.label(context.getText(
            if (options.libraryFirst) R.string.nps_library_first else R.string.nps_connection_first), 12), 4)
        tokens.add(preview, tokens.label(context.getString(R.string.nps_home_metrics) + ": " +
            visibilityLabel(options.showHomeMetrics), 12), 2)
        val previewWidth = when (editingSlot.size) {
            WorkspaceSize.COMPACT -> 360
            WorkspaceSize.MEDIUM -> 960
            WorkspaceSize.EXPANDED -> 1400
        }
        val side = WorkspaceNavigationPolicy.railDp(previewWidth, config.fontScale, draft.navigation, 800) > 0
        val nav = tokens.panel(padding = 6)
        tokens.add(nav, tokens.label(context.getText(if (side) R.string.nps_nav_side else R.string.nps_nav_bottom),
            12, R.color.lab_accent, true))
        val destinations = listOf(R.string.lab_home, R.string.lab_tools, R.string.ne_dns_tab,
            R.string.ne_allowlist, R.string.ne_tools)
        val items = if (side) tokens.column() else tokens.row()
        destinations.forEach { id ->
            val item = tokens.label(context.getText(id), 10, R.color.lab_muted)
            if (side) tokens.add(items, item, 2) else tokens.equal(items, item, 2)
        }
        tokens.add(nav, items, 3)
        tokens.add(preview, nav, 4)
        tokens.add(preview, tokens.label(slotLabel(editingSlot), 12, R.color.lab_muted), 4)
    }
}
