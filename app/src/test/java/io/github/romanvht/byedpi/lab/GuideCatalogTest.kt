package io.github.romanvht.byedpi.lab

import io.github.romanvht.byedpi.ui.GuideCatalog
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class GuideCatalogTest {
    private val source = listOf(File("src/main"), File("app/src/main")).first(File::isDirectory)
    private val catalog = GuideCatalog.parse(File(source, "res/raw/r4_guide.json").readText())

    @Test fun everyEntryHasBothLocalesAndResolvedLinks() {
        val ids = catalog.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        for (article in catalog.all) {
            assertTrue(article.id.matches(Regex("[a-z_]+")))
            assertTrue(article.category in setOf("metrics", "engine", "connection", "tests", "data", "settings"))
            assertTrue(article.terms.isNotEmpty())
            for (text in listOf(article.ru, article.en)) {
                assertTrue(text.title.isNotBlank())
                assertTrue(text.summary.isNotBlank())
                assertTrue(text.details.isNotBlank())
            }
            assertTrue(article.related.all { catalog.find(it) != null })
        }
        val contextIds = File(source, "java").walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
            Regex("""(?:guideHelp|GuideActivity\.intent)\([^\r\n]*?,\s*"([a-z_]+)"\)""").findAll(file.readText())
                .map { it.groupValues[1] }
        }.toSet()
        assertTrue(contextIds.size >= 5)
        assertTrue("research_controls" in contextIds)
        assertTrue(contextIds.all { catalog.find(it) != null })
    }

    @Test fun searchesBothLanguagesTyposDescriptionsFlagsAndErrorsOffline() {
        val queries = mapOf("стабильность" to "stability", "stability" to "stability", "стабилность" to "stability",
            "P95" to "latency", "эволюция" to "targets", "прокси" to "socks", "DoH" to "dns",
            "-s" to "arguments", "NetworkOnMainThreadException" to "diagnostics")
        for ((query, id) in queries) assertEquals(query, id, catalog.search(query).first().id)
        assertTrue(catalog.search("selected resolvers").any { it.id == "dns" })
        for (query in listOf("Лимит проб", "HTTP-порог", "research profile", "PROBE_EXECUTION_DEADLINE_OVERRUN")) {
            assertEquals(query, "research_controls", catalog.search(query).first().id)
        }
        assertEquals(catalog.all, catalog.search(""))
        assertTrue(catalog.search("unmatchedzzzzzz").isEmpty())
    }
}
