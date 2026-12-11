package com.euedrc.bugsc.client

import kotlinx.coroutines.*
import kotlin.test.*

class OnlineCatalogSupplementTest {
    @Test fun attachingPreviouslyLoadedDocumentMakesNoRequestAndStaleAccessCannotAttachNewHostsData() = runBlocking {
        val document = CatalogDocument("mineables", "online-ti", "来源钛", "受控矿物来源", facts = listOf(CatalogDocumentFact("参考卖价", "1250")))
        var searches = 0
        var details = 0
        val service = object : ClientCatalogService {
            override val available = true
            override suspend fun search(resource: String, query: String, limit: Int): CatalogSearchResult {
                searches++; return CatalogSearchResult.Success(listOf(CatalogHit("mineables", "online-ti", "来源钛", nameEn = "Titanium")))
            }
            override suspend fun shipDetail(id: String) = ShipCatalogDetail.Unavailable
            override suspend fun catalogDetail(resource: String, id: String): CatalogDocumentResult { details++; return CatalogDocumentResult.Success(document) }
        }
        val cache = object : OnlineCatalogEntryCache {
            override suspend fun read(kind: OnlineCatalogEntryKind): OnlineCatalogEntrySnapshot? = null
            override suspend fun prepareWrite(kind: OnlineCatalogEntryKind, value: OnlineCatalogEntrySnapshot): OnlineCatalogCacheWrite = object : OnlineCatalogCacheWrite {
                override fun commit() = Unit
                override suspend fun discard() = Unit
            }
        }
        val owner = OnlineCatalogEntryOwner(this, service, OnlineCatalogEntryKind.MINING, cache)
        val access = OnlineCatalogEntryAccess(owner)
        access.enter()
        try {
            access.search("钛")?.join()
            val local = CatalogLocalIdentity("mineables", "local-ti", names = listOf("Titanium", "钛"))
            val attached = assertNotNull(onlineCatalogSupplement(access, local, listOf(local)))
            assertEquals("受控矿物来源", attached.document!!.sourceLabel)
            assertEquals("1250", attached.document!!.facts.single().value)
            assertEquals(1, searches); assertEquals(1, details)
            val replacement = OnlineCatalogEntryAccess(owner)
            replacement.enter()
            assertNull(onlineCatalogSupplement(access, local, listOf(local)))
            assertEquals(1, searches); assertEquals(1, details)
            replacement.close()
        } finally { access.close() }
    }
}
