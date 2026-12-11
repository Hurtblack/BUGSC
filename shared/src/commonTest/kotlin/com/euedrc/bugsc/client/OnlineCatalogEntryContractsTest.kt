package com.euedrc.bugsc.client

import kotlin.test.*

class OnlineCatalogEntryContractsTest {
    @Test fun resourcesAndWikeloCandidatesPreserveAndroidPublicLookupRules() {
        assertEquals("crafts", OnlineCatalogEntryKind.BLUEPRINT.resource)
        assertEquals("mineables", OnlineCatalogEntryKind.MINING.resource)
        assertEquals("missions", OnlineCatalogEntryKind.MISSION.resource)
        assertEquals("missions", OnlineCatalogEntryKind.WIKELO.resource)
        assertEquals(listOf("维克洛怎么换钛", "钛"), OnlineCatalogEntryKind.WIKELO.queryCandidates("  维克洛怎么换钛  "))
        assertEquals(listOf("wikelo兑换", "维克洛"), OnlineCatalogEntryKind.WIKELO.queryCandidates("wikelo兑换"))
        assertEquals(listOf("钛"), OnlineCatalogEntryKind.MINING.queryCandidates(" 钛 "))
        assertEquals(emptyList(), OnlineCatalogEntryKind.WIKELO.queryCandidates("  "))
    }

    @Test fun sourceAndExactIdentityAreRequiredBeforeDocumentCanBecomeOnlineEvidence() {
        val document = CatalogDocument("crafts", "craft-1", "来源蓝图", "供应方目录", facts = listOf(CatalogDocumentFact("制作时间", "30秒")))
        assertTrue(catalogDocumentIsValid(document, "crafts", "craft-1"))
        assertFalse(catalogDocumentIsValid(document, "mineables", "craft-1"))
        assertFalse(catalogDocumentIsValid(document.copy(id = "other"), "crafts", "craft-1"))
        assertFalse(catalogDocumentIsValid(document.copy(sourceLabel = ""), "crafts", "craft-1"))
        assertFalse(catalogDocumentIsValid(document.copy(sections = listOf(CatalogDocumentSection("描述", "x".repeat(131073)))), "crafts", "craft-1"))
        assertTrue(catalogDocumentIsValid(document.copy(resource = "components"), "components", "craft-1"))
    }
}
