package io.github.romanvht.byedpi.ui

import android.content.Context
import androidx.annotation.Keep
import androidx.core.os.ConfigurationCompat
import com.google.gson.Gson
import io.github.romanvht.byedpi.R
import java.util.Locale

@Keep
internal data class GuideText(val title: String, val summary: String, val details: String)

@Keep
internal data class GuideArticle(
    val id: String,
    val category: String,
    val terms: List<String>,
    val related: List<String>,
    val ru: GuideText,
    val en: GuideText,
) {
    fun text(russian: Boolean) = if (russian) ru else en
}

internal class GuideCatalog(val all: List<GuideArticle>) {
    fun find(id: String) = all.firstOrNull { it.id == id }

    fun search(query: String): List<GuideArticle> {
        val key = query.trim().take(160).lowercase(Locale.ROOT)
        if (key.isEmpty()) return all
        val words = key.split(Regex("\\s+")).distinct()
        return all.mapNotNull { article ->
            val terms = (article.terms + article.ru.title + article.en.title + article.id).map { it.lowercase(Locale.ROOT) }
            val prose = "${article.ru.summary} ${article.ru.details} ${article.en.summary} ${article.en.details}"
                .lowercase(Locale.ROOT)
            val score = when {
                key in terms -> 40
                terms.any { it.startsWith(key) } -> 30
                key.startsWith("-") -> 0
                words.all { word -> terms.any { word in it } || word in prose } -> 20
                key.length >= 5 && terms.any { oneEdit(it, key) } -> 10
                else -> 0
            }
            if (score == 0) null else article to score
        }.sortedByDescending { it.second }.map { it.first }
    }

    private fun oneEdit(word: String, key: String): Boolean {
        if (kotlin.math.abs(word.length - key.length) > 1) return false
        val diff = (0 until minOf(word.length, key.length)).firstOrNull { word[it] != key[it] }
            ?: return true
        return when {
            word.length > key.length -> word.substring(diff + 1) == key.substring(diff)
            word.length < key.length -> word.substring(diff) == key.substring(diff + 1)
            else -> word.substring(diff + 1) == key.substring(diff + 1) ||
                diff + 1 < word.length && word[diff + 1] == key[diff] && word[diff] == key[diff + 1] &&
                word.substring(diff + 2) == key.substring(diff + 2)
        }
    }

    companion object {
        fun parse(source: String): GuideCatalog = GuideCatalog(Gson().fromJson(source, Array<GuideArticle>::class.java).toList())

        fun load(context: Context): GuideCatalog = context.resources.openRawResource(R.raw.r4_guide)
            .bufferedReader().use { parse(it.readText()) }

        fun russian(context: Context): Boolean =
            ConfigurationCompat.getLocales(context.resources.configuration)[0]?.language == "ru"
    }
}
