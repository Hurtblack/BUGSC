package com.euedrc.bugsc.client

import kotlin.test.*

class OnlineCatalogIdentityTest {
    private fun doc(id: String, cn: String? = null, en: String? = null, resource: String = "missions") =
        CatalogDocument(resource, id, cn ?: en ?: id, "受控来源", nameCn = cn, nameEn = en)

    @Test fun exactResourceAndStableEntityIdentityBeatAnOverlappingName() {
        val exact = CatalogLocalIdentity("missions", "mission-a", listOf("Mission.Alpha"), listOf("共同名称"))
        val other = CatalogLocalIdentity("missions", "mission-b", listOf("Mission.Beta"), listOf("共同名称"))
        val document = doc("alpha", cn = "共同名称")
        assertEquals(document, matchCatalogDocument(exact, listOf(exact, other), listOf(document)))
        assertNull(matchCatalogDocument(other, listOf(exact, other), listOf(document)))
        assertNull(matchCatalogDocument(exact, listOf(exact), listOf(document.copy(resource = "crafts"))))
    }

    @Test fun canonicalChineseAndEnglishNamesMatchWithoutSubstringOrCalculatedData() {
        val local = CatalogLocalIdentity("mineables", "ti", listOf("local-ti"), listOf("钛", "Titanium Ore"))
        val document = doc("online-ti", en = "TITANIUM-ORE", resource = "mineables")
        assertEquals(document, matchCatalogDocument(local, listOf(local), listOf(document)))
        assertEquals(document.copy(nameEn = null, nameCn = " 钛 "), matchCatalogDocument(local, listOf(local), listOf(document.copy(nameEn = null, nameCn = " 钛 "))))
        assertNull(matchCatalogDocument(local, listOf(local), listOf(document.copy(nameEn = "Titanium"))))
        assertNull(matchCatalogDocument(local, listOf(local), listOf(document.copy(nameEn = null, title = "Titanium Ore"))))
    }

    @Test fun oneDocumentCannotAttachToAmbiguousLocalNamesOrStableSuffixes() {
        val first = CatalogLocalIdentity("missions", "one", listOf("Mission.One"), listOf("同名任务"))
        val second = CatalogLocalIdentity("missions", "two", listOf("Mission.Two"), listOf("同名任务"))
        val document = doc("external", cn = "同名任务")
        assertNull(matchCatalogDocument(first, listOf(first, second), listOf(document)))
        assertNull(matchCatalogDocument(second, listOf(first, second), listOf(document)))
        val suffixCollision = second.copy(stableIds = listOf("Alternate.One"))
        assertNull(matchCatalogDocument(first, listOf(first, suffixCollision), listOf(doc("one"))))
    }

    @Test fun conflictingOnlineDocumentsDoNotChooseAnArbitrarySameNamedItem() {
        val local = CatalogLocalIdentity("missions", "one", names = listOf("同名任务"))
        assertNull(matchCatalogDocument(local, listOf(local), listOf(doc("a", cn = "同名任务"), doc("b", cn = "同名任务"))))
        val stable = local.copy(stableIds = listOf("a"))
        assertEquals("a", matchCatalogDocument(stable, listOf(stable), listOf(doc("a", cn = "同名任务"), doc("b", cn = "同名任务")))?.id)
    }

    @Test fun placeholdersMalformedSourcesAndAbsentTargetIdentityNeverAttach() {
        val local = CatalogLocalIdentity("crafts", "one", names = listOf("UNINITIALIZED", "---", "战甲"))
        assertNull(matchCatalogDocument(local, listOf(local), listOf(doc("a", en = "UNINITIALIZED", resource = "crafts"))))
        assertNull(matchCatalogDocument(local, listOf(local), listOf(doc("a", cn = "战甲", resource = "crafts").copy(sourceLabel = ""))))
        assertNull(matchCatalogDocument(local, emptyList(), listOf(doc("a", cn = "战甲", resource = "crafts"))))
    }
}
