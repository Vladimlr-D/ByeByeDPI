package io.github.romanvht.byedpi.activities

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.LinearLayout
import com.google.android.material.appbar.MaterialToolbar
import io.github.romanvht.byedpi.ui.R2Ui
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.data.AppSettings
import io.github.romanvht.byedpi.fragments.AppSelectionFragment
import io.github.romanvht.byedpi.fragments.ByeDpiCMDSettingsFragment
import io.github.romanvht.byedpi.fragments.ByeDpiUISettingsFragment
import io.github.romanvht.byedpi.fragments.MainSettingsFragment
import io.github.romanvht.byedpi.fragments.MovedSettingsFragment
import io.github.romanvht.byedpi.utility.SettingsUtils
import io.github.romanvht.byedpi.utility.SettingsUtils.Section
import kotlinx.coroutines.launch
import java.io.File

class SettingsActivity : BaseActivity() {
    private var exportSections = Section.entries.toSet()
    private val backupAction by lazy { intent.getStringExtra("backup_action")?.takeIf { it in setOf("import", "export", "reset", "center") } }

    private fun closeBackup() {
        if (backupAction != null && backupAction != "center") finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        exportSections = savedInstanceState
            ?.getStringArrayList("export_sections")
            ?.map(Section::valueOf)
            ?.toSet()
            ?: Section.entries.toSet()

        if (backupAction == "center") {
            showBackupCenter()
            return
        }
        setContentView(R.layout.activity_settings)
        setupToolbar()

        if (savedInstanceState == null && backupAction == null) {
            val openFragment = intent.getStringExtra("open_fragment")

            when (openFragment) {
                "routing", "strategies" -> {
                    val fragment = MovedSettingsFragment().apply {
                        arguments = Bundle().apply { putBoolean("routing", openFragment == "routing") }
                    }
                    supportFragmentManager.beginTransaction().replace(R.id.settings, fragment).commit()
                }
                "apps" -> {
                    supportFragmentManager
                        .beginTransaction()
                        .replace(R.id.settings, AppSelectionFragment())
                        .commit()
                }
                "cmd" -> {
                    supportFragmentManager
                        .beginTransaction()
                        .replace(R.id.settings, ByeDpiCMDSettingsFragment())
                        .commit()
                }
                "ui" -> {
                    supportFragmentManager
                        .beginTransaction()
                        .replace(R.id.settings, ByeDpiUISettingsFragment())
                        .commit()
                }
                else -> {
                    supportFragmentManager
                        .beginTransaction()
                        .replace(R.id.settings, MainSettingsFragment())
                        .commit()
                }
            }
        }

        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        if (intent.getStringExtra("open_fragment") == "apps") {
            supportActionBar?.setTitle(R.string.lab_apps)
        }
        if (savedInstanceState == null && backupAction != null) {
            lifecycleScope.launch {
                lifecycle.withStarted {
                    when (backupAction) {
                        "import" -> openFile(FileActivity.MODE_OPEN)
                        "export" -> showExportDialog()
                        "reset" -> showResetDialog()
                    }
                }
            }
        }
    }

    private fun showBackupCenter() {
        setContentView(R.layout.activity_lab)
        findViewById<View>(R.id.lab_navigation).visibility = View.GONE
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            setTitle(R.string.lab_backup_title)
            setNavigationIcon(R.drawable.ic_close)
            setNavigationContentDescription(android.R.string.cancel)
            setNavigationOnClickListener { finish() }
        }
        val panel = findViewById<LinearLayout>(R.id.lab_content)
        val ui = R2Ui(this)
        ui.add(panel, ui.actionRow(R.drawable.r2_export, getText(R.string.export_settings)) { showExportDialog() })
        ui.add(panel, ui.actionRow(R.drawable.r2_import, getText(R.string.import_settings)) {
            openFile(FileActivity.MODE_OPEN)
        }, 8)
        ui.add(panel, ui.actionRow(R.drawable.r2_database, getText(R.string.ne_folders)) {
            startActivity(Intent(this, StrategyLibraryActivity::class.java))
        }, 8)
        ui.add(panel, ui.actionRow(R.drawable.r2_database, getText(R.string.r5_memory)) {
            startActivity(Intent(this, AdaptiveMemoryActivity::class.java))
        }, 8)
        ui.add(panel, ui.actionRow(R.drawable.ic_documentation, getText(R.string.r7_diagnostic_sessions)) {
            startActivity(Intent(this, DiagnosticSessionsActivity::class.java))
        }, 8)
        ui.add(panel, ui.actionRow(R.drawable.ic_close, getText(R.string.r2_reset), danger = true) {
            showResetDialog()
        }, 16)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(
            "export_sections",
            ArrayList(exportSections.map { it.name })
        )
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        return false
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        android.R.id.home -> {
            onBackPressedDispatcher.onBackPressed()
            true
        }

        R.id.action_reset_settings -> {
            showResetDialog()
            true
        }

        R.id.action_export_settings -> {
            showExportDialog()
            true
        }

        R.id.action_import_settings -> {
            openFile(FileActivity.MODE_OPEN)
            true
        }

        else -> super.onOptionsItemSelected(item)
    }

    private val fileLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
        ::handleFileResult
    )

    private fun handleFileResult(result: ActivityResult) {
        if (result.resultCode != RESULT_OK || result.data == null) {
            closeBackup()
            return
        }
        val data = checkNotNull(result.data)
        val mode = data.getStringExtra(FileActivity.EXTRA_MODE)
        val uri = data.data
        val path = data.getStringExtra(FileActivity.EXTRA_PATH)
        val file = if (path == null) null else File(path)

        when (mode) {
            FileActivity.MODE_OPEN -> {
                val settings = when {
                    uri != null -> SettingsUtils.readSettings(this, uri)
                    file != null -> SettingsUtils.readSettings(this, file)
                    else -> null
                } ?: run {
                    closeBackup()
                    return
                }
                val availableSections = SettingsUtils.getAvailableSections(settings)
                if (availableSections.isNotEmpty()) {
                    showImportDialog(settings, availableSections)
                } else closeBackup()
            }

            FileActivity.MODE_CREATE -> {
                when {
                    uri != null -> SettingsUtils.exportSettings(this, uri, exportSections)
                    file != null -> SettingsUtils.exportSettings(this, file, exportSections)
                }
                closeBackup()
            }

            else -> closeBackup()
        }
    }

    private fun canChangeBackupData(): Boolean {
        if (!io.github.romanvht.byedpi.services.TestService.isRunning &&
            io.github.romanvht.byedpi.services.NativeEngine.running(this) == null) return true
        android.widget.Toast.makeText(this, R.string.settings_unavailable, android.widget.Toast.LENGTH_SHORT).show()
        return false
    }

    private fun showResetDialog() {
        if (!canChangeBackupData()) { closeBackup(); return }
        showSectionSelectionDialog(R.string.r2_reset, Section.entries.toSet(), initiallyChecked = false) { sections ->
            val selected = Section.entries.filter { it in sections }.joinToString("\n") { getString(it.label) }
            AlertDialog.Builder(this).setTitle(R.string.r2_reset)
                .setMessage(getString(R.string.r11_reset_sections_confirm, selected))
                .setNeutralButton(R.string.export_settings) { _, _ -> showExportDialog() }
                .setNegativeButton(android.R.string.cancel) { _, _ -> closeBackup() }
                .setOnCancelListener { closeBackup() }
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    if (canChangeBackupData()) {
                        SettingsUtils.resetSettings(this, sections) {
                            if (backupAction == null || backupAction == "center") recreate() else finish()
                        }
                    } else closeBackup()
                }.show()
        }
    }

    private fun showExportDialog() {
        showSectionSelectionDialog(R.string.export_settings, Section.entries.toSet()) { sections ->
            exportSections = sections
            openFile(FileActivity.MODE_CREATE)
        }
    }

    private fun openFile(mode: String) {
        val intent = Intent(this, FileActivity::class.java)
        intent.putExtra(FileActivity.EXTRA_MODE, mode)
        intent.putExtra(FileActivity.EXTRA_TYPE, FileActivity.TYPE_SETTINGS)
        if (backupAction != null) intent.putExtra(FileActivity.EXTRA_PREFER_SYSTEM, true)
        fileLauncher.launch(intent)
    }

    private fun showImportDialog(settings: AppSettings, availableSections: Set<Section>) {
        showSectionSelectionDialog(
            title = R.string.import_settings,
            availableSections = availableSections
        ) { sections ->
            val selected = Section.entries.filter { it in sections }.joinToString("\n") { getString(it.label) }
            val legacyNotice = if (Section.HISTORY in sections && settings.folders == null)
                "\n\n" + getString(R.string.r11_legacy_library_restore) else ""
            AlertDialog.Builder(this).setTitle(R.string.import_settings)
                .setMessage(getString(R.string.r11_import_sections_confirm, selected) + legacyNotice)
                .setNegativeButton(android.R.string.cancel) { _, _ -> closeBackup() }
                .setOnCancelListener { closeBackup() }
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    if (canChangeBackupData()) {
                        SettingsUtils.importSettings(this, settings, sections) {
                            if (backupAction == null || backupAction == "center") recreate() else finish()
                        }
                    } else closeBackup()
                }.show()
        }
    }

    private fun showSectionSelectionDialog(
        @StringRes title: Int,
        availableSections: Set<Section>,
        initiallyChecked: Boolean = true,
        onConfirmed: (Set<Section>) -> Unit
    ) {
        val sections = Section.entries.filter { it in availableSections }
        val checkedItems = BooleanArray(sections.size) { initiallyChecked }
        val labels = sections.map { getString(it.label) }.toTypedArray()

        lateinit var dialog: AlertDialog
        dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setMultiChoiceItems(labels, checkedItems) { _, which, isChecked ->
                checkedItems[which] = isChecked
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = checkedItems.any { it }
            }
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel) { _, _ -> closeBackup() }
            .setOnCancelListener { closeBackup() }
            .create()

        dialog.setOnShowListener {
            val positiveButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE)

            positiveButton.setOnClickListener {
                val selected = sections
                    .filterIndexed { index, _ -> checkedItems[index] }
                    .toSet()

                if (selected.isNotEmpty()) {
                    dialog.dismiss()
                    onConfirmed(selected)
                }
            }

            positiveButton.isEnabled = checkedItems.any { it }
        }

        dialog.show()
    }

    @get:StringRes
    private val Section.label: Int
        get() = when (this) {
            Section.SETTINGS -> R.string.backup_settings
            Section.HISTORY -> R.string.r11_backup_library
            Section.APPS -> R.string.backup_selected_apps
            Section.DOMAIN_LISTS -> R.string.backup_domain_lists
        }

}
