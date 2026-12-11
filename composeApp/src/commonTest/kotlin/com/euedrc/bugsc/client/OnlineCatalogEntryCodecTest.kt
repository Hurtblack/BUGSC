package com.euedrc.bugsc.client

import kotlin.test.*

class OnlineCatalogEntryCodecTest {
    private fun snapshot() = OnlineCatalogEntrySnapshot("钛", listOf(OnlineCatalogEntryView(
        CatalogHit("mineables", "titanium", "钛"),
        CatalogDocument("mineables", "titanium", "钛", "受控来源", facts = listOf(CatalogDocumentFact("参考卖价", "1250 aUEC/SCU"))),
        cached = false, savedAt = 100,
    )))

    @Test fun pureDocumentsRoundTripWithCacheLabelAndMissingOptionalFieldsRemainCompatible() {
        val encoded = OnlineCatalogEntryCodec.encode(OnlineCatalogEntryKind.MINING, snapshot())
        val restored = OnlineCatalogEntryCodec.decode(OnlineCatalogEntryKind.MINING, encoded)
        assertEquals(snapshot().entries.single().document, restored.entries.single().document)
        assertTrue(restored.entries.single().cached)
        assertEquals(100L, restored.entries.single().savedAt)
        assertFails { OnlineCatalogEntryCodec.decode(OnlineCatalogEntryKind.MISSION, encoded) }
    }

    @Test fun malformedOrOversizedCacheCannotMasqueradeAsSuccessfulOnlineEvidence() {
        val encoded = OnlineCatalogEntryCodec.encode(OnlineCatalogEntryKind.MINING, snapshot())
        assertFails { OnlineCatalogEntryCodec.decode(OnlineCatalogEntryKind.MINING, encoded.replace("\"sourceLabel\":\"受控来源\"", "\"sourceLabel\":17")) }
        assertFails { OnlineCatalogEntryCodec.decode(OnlineCatalogEntryKind.MINING, encoded.replace("\"schema\":1", "\"schema\":9")) }
        assertFails { OnlineCatalogEntryCodec.decode(OnlineCatalogEntryKind.MINING, "[".repeat(1000)) }
        assertFails { OnlineCatalogEntryCodec.encode(OnlineCatalogEntryKind.MINING, snapshot().copy(query = "x".repeat(513))) }
    }
}
