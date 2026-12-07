package io.github.romanvht.byedpi.lab

import org.junit.Assert.assertEquals
import org.junit.Test

class ResourceListTest {
    @Test
    fun acceptsFullListsAndRetainsInvalidLineNumbers() {
        val original = (1..22).map { "domain$it.example" }
        val text = "  ${original.first()}\r\n" + original.joinToString("\r\n") + "\r\n\r\nhttps://bad.example/"
        val result = ResourceList.parse(text, ResourceKind.HOST)
        assertEquals(original, result.entries)
        assertEquals(listOf(25), result.invalidLines)
    }

    @Test
    fun retainsHttpPathAndQueryDuringLegacyMigration() {
        val result = ResourceList.parse("Yandex.ru/maps, https://пример.рф/новости?q=%2F", ResourceKind.HTTP, true)
        assertEquals(listOf("yandex.ru/maps", "https://xn--e1afmkfd.xn--p1ai/%D0%BD%D0%BE%D0%B2%D0%BE%D1%81%D1%82%D0%B8?q=%2F"), result.entries)
        assertEquals(emptyList<Int>(), result.invalidLines)
    }
    @Test fun getTargetsDeduplicateEquivalentRootsButPreserveDistinctMethodsBySchemeAndPaths() {
        val selected = listOf(
            ResearchResource("https://example.org", "generic"),
            ResearchResource("https://example.org:443/", "core"),
            ResearchResource("https://example.org/manifest", "video"),
            ResearchResource("https://example.org/manifest?v=2", "video"),
            ResearchResource("http://example.org/", "core"),
        )
        val distinct = selected.uniqueGetTargets()
        org.junit.Assert.assertEquals(selected.drop(1), distinct)
    }
}
