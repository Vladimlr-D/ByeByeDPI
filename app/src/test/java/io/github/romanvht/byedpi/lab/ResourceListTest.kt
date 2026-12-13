package io.github.romanvht.byedpi.lab

import io.github.romanvht.byedpi.data.DomainList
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
    @Test fun exactCopiedYoutubeCatalogKeepsRolesWithoutBroadeningCustomTargets() {
        val factory = DomainList("youtube_universal", "YouTube",
            listOf("youtube.com", "i.ytimg.com", "api.aisloplist.com"), isBuiltIn = true).researchResources()
        val copy = DomainList("morphe_copy", "Renamed",
            listOf("https://api.aisloplist.com:443/", "youtube.com", "i.ytimg.com"))
        assertEquals(listOf("morphe-support", "core", "images"),
            copy.researchResourcesWithFactoryYoutube(factory).map { it.category })
        val partial = copy.copy(domains = copy.domains.dropLast(1))
        assertEquals(listOf("morphe_copy", "morphe_copy"),
            partial.researchResourcesWithFactoryYoutube(factory).map { it.category })
        val changed = copy.copy(domains = copy.domains + "private.example")
        assertEquals(List(4) { "morphe_copy" },
            changed.researchResourcesWithFactoryYoutube(factory).map { it.category })
        val query = copy.copy(domains = listOf("api.aisloplist.com/?custom=1", "youtube.com", "i.ytimg.com"))
        assertEquals(List(3) { "morphe_copy" },
            query.researchResourcesWithFactoryYoutube(factory).map { it.category })
    }

    @Test fun modifiedFactoryIdWithExactTargetsRetainsRolesButChangedContentDoesNot() {
        val original = DomainList("youtube_universal", "YouTube",
            listOf("youtube.com", "i.ytimg.com", "rr1---sn-example.googlevideo.com",
                "sponsor.ajay.app", "raw.githubusercontent.com"), isBuiltIn = true)
        val factory = original.researchResources()
        val modified = original.copy(isModified = true)
        assertEquals(List(5) { "youtube_universal" }, modified.researchResources().map { it.category })
        assertEquals(listOf("core", "images", "video", "morphe-extra", "morphe-support"),
            modified.researchResourcesWithFactoryYoutube(factory).map { it.category })
        val changed = modified.copy(domains = modified.domains.dropLast(1) + "other.example")
        assertEquals(List(5) { "youtube_universal" },
            changed.researchResourcesWithFactoryYoutube(factory).map { it.category })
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
