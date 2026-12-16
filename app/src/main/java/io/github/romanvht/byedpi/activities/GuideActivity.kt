package io.github.romanvht.byedpi.activities

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.lab.RESEARCH_CORE_VERSION
import io.github.romanvht.byedpi.lab.StrategyArguments
import io.github.romanvht.byedpi.ui.GuideArticle
import io.github.romanvht.byedpi.ui.GuideCatalog
import io.github.romanvht.byedpi.ui.R2Ui
import io.github.romanvht.byedpi.utility.ClipboardUtils
import io.github.romanvht.byedpi.utility.getPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class GuideActivity : BaseActivity() {
    private val ui by lazy { R2Ui(this) }
    private val prefs by lazy { getPreferences() }
    private lateinit var query: AppCompatEditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lab)
        findViewById<View>(R.id.lab_navigation).visibility = View.GONE
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setTitle(R.string.r4_guide)
        toolbar.setNavigationIcon(R.drawable.ic_close)
        toolbar.setNavigationContentDescription(android.R.string.cancel)
        toolbar.setNavigationOnClickListener { finish() }
        val panel = findViewById<LinearLayout>(R.id.lab_content)
        lifecycleScope.launch {
            val catalog = withContext(Dispatchers.IO) { runCatching { GuideCatalog.load(this@GuideActivity) }.getOrNull() }
            val id = intent.getStringExtra(ARTICLE)
            val article = id?.let { catalog?.find(it) }
            when {
                catalog == null || id != null && article == null ->
                    ui.add(panel, ui.label(getText(R.string.r4_guide_unavailable)))
                article != null -> renderArticle(panel, catalog, article)
                else -> renderSearch(panel, catalog, savedInstanceState?.getString("query").orEmpty())
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::query.isInitialized) outState.putString("query", query.text.toString())
        super.onSaveInstanceState(outState)
    }

    private fun renderSearch(panel: LinearLayout, catalog: GuideCatalog, initial: String) {
        query = AppCompatEditText(this).apply {
            setSingleLine()
            setHint(R.string.r4_guide_search)
            setText(initial)
        }
        ui.add(panel, query)
        val results = ui.column()
        fun render(ids: Set<String>? = null) {
            results.removeAllViews()
            val found = catalog.search(query.text.toString()).filter { ids == null || it.id in ids }
            if (found.isEmpty()) ui.add(results, ui.label(getText(R.string.r4_guide_no_matches)), 6)
            val browsing = query.text.isNullOrBlank() && ids == null
            val previous = mutableSetOf<String>()
            for (article in if (browsing) found.sortedBy { it.category } else found) {
                if (browsing && previous.add(article.category)) {
                    ui.add(results, ui.label(category(article.category), 14, bold = true), 10)
                }
                addArticleLink(results, article)
            }
        }
        ui.add(panel, ui.row().apply {
            ui.equal(this, button(R.string.r4_picker_all) { render() })
            ui.equal(this, button(R.string.r4_guide_favorites) {
                render(prefs.getStringSet(FAVORITES, emptySet()).orEmpty())
            }, 4)
            ui.equal(this, button(R.string.r4_picker_recent) {
                render(prefs.getString(RECENT, "").orEmpty().split(',').toSet())
            }, 4)
        }, 4)
        query.doAfterTextChanged { render() }
        ui.add(panel, button(R.string.r8_language_title) { showLanguageReference() }, 6)
        ui.add(panel, results, 6)
        render()
    }

    private fun showLanguageReference() {
        val options = StrategyArguments.languageOptions()
        val query = AppCompatEditText(this).apply { setSingleLine(); setHint(R.string.r4_guide_search) }
        val rows = android.widget.ListView(this)
        val body = ui.column().apply {
            ui.add(this, ui.label(getString(R.string.r8_language_version, StrategyArguments.LANGUAGE_VERSION, RESEARCH_CORE_VERSION), 12))
            ui.add(this, query)
            addView(rows, LinearLayout.LayoutParams(-1, ui.dp((resources.configuration.screenHeightDp - 260).coerceIn(120, 470))))
        }
        fun display() {
            val filter = query.text.toString().trim()
            val items = options.map { option ->
                val arg = if (option.takesValue) " ${getString(R.string.r8_language_value)}" else ""
                val isolation = if (!option.isolated) " · ${getString(R.string.r8_language_isolated_blocked)}" else ""
                "-${option.flag}, --${option.option}$arg$isolation"
            }.filter { it.contains(filter, ignoreCase = true) }
            rows.adapter = android.widget.ArrayAdapter(this, android.R.layout.simple_list_item_1, items)
        }
        query.doAfterTextChanged { display() }
        display()
        androidx.appcompat.app.AlertDialog.Builder(this).setTitle(R.string.r8_language_title).setView(body)
            .setPositiveButton(android.R.string.ok, null).show()
    }

    private fun renderArticle(panel: LinearLayout, catalog: GuideCatalog, article: GuideArticle) {
        val text = article.text(GuideCatalog.russian(this))
        val recent = prefs.getString(RECENT, "").orEmpty().split(',').filter(String::isNotBlank)
        prefs.edit().putString(RECENT, (listOf(article.id) + recent).distinct().take(12).joinToString(",")).apply()
        val card = ui.panel(padding = 12)
        ui.add(card, ui.label(category(article.category), 12, R.color.lab_accent, bold = true))
        ui.add(card, ui.label(text.title, 20, bold = true), 5)
        ui.add(card, ui.label(text.summary, 15, bold = true), 8)
        ui.add(card, ui.label(text.details, 14), 8)
        ui.add(card, ui.row().apply {
            val favorite = button(R.string.r4_guide_favorites) {}
            fun update() {
                val marked = article.id in prefs.getStringSet(FAVORITES, emptySet()).orEmpty()
                favorite.setText(if (marked) R.string.r4_guide_unstar else R.string.r4_guide_star)
            }
            favorite.setOnClickListener {
                val set = prefs.getStringSet(FAVORITES, emptySet()).orEmpty().toMutableSet()
                if (!set.remove(article.id)) set.add(article.id)
                prefs.edit().putStringSet(FAVORITES, set).apply()
                update()
            }
            update()
            ui.equal(this, favorite)
            ui.equal(this, button(R.string.r2_copy) {
                ClipboardUtils.copy(this@GuideActivity, "${text.title}\n${text.summary}\n${text.details}", text.title)
            }, 6)
        }, 10)
        ui.add(panel, card)
        if (article.related.isNotEmpty()) {
            ui.add(panel, ui.label(getText(R.string.r4_guide_related), 14, bold = true), 12)
            article.related.mapNotNull(catalog::find).forEach { addArticleLink(panel, it) }
        }
    }

    private fun addArticleLink(panel: LinearLayout, article: GuideArticle) {
        val text = article.text(GuideCatalog.russian(this))
        ui.add(panel, ui.actionRow(R.drawable.ic_documentation, text.title, ui.optionalText(text.summary)) {
            startActivity(intent(this, article.id))
        }, 5)
    }

    private fun category(value: String): CharSequence = getText(when (value) {
        "metrics" -> R.string.r4_guide_metrics
        "engine" -> R.string.r4_guide_engine
        "connection" -> R.string.r4_guide_connection
        "tests" -> R.string.r4_guide_tests
        "data" -> R.string.r3_data_title
        else -> R.string.settings
    })

    private fun button(label: Int, click: () -> Unit) = MaterialButton(this).apply {
        ui.styleR3Button(this, primary = false)
        setText(label)
        setOnClickListener { click() }
    }

    internal companion object {
        private const val ARTICLE = "article"
        private const val FAVORITES = "r4_guide_favorites"
        private const val RECENT = "r4_guide_recent"

        fun intent(context: Context, id: String? = null) =
            Intent(context, GuideActivity::class.java).putExtra(ARTICLE, id)
    }
}
