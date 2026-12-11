package com.euedrc.bugsc.wb

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class WbSessionTest {
    private fun catalog(version: Long = 1) = WbCatalog(version, "date", listOf(WbItem("Ship", warbondPrice = 100.25)))
    private class MemoryStorage(var bundle: String, var cache: String? = null) : WbStorage {
        var failWrite = false
        override suspend fun readCache() = cache
        override suspend fun readBundle() = bundle
        override suspend fun readAliases() = """{"ships":{"Ship":"飞船"}}"""
        override suspend fun writeCacheAtomically(text: String) { check(!failWrite); cache = text }
    }
    @Test fun optionalFieldsAndCentsRemainNullable() {
        val item = WbCatalogCodec.decode("""{"items":[{"nameEn":"Ship","warbondPrice":100.25,"standardPrice":null,"currency":null}]}""").items.single()
        assertEquals("USD", item.currency)
        assertEquals("USD 100.25", item.warbondPrice.wbMoney("USD"))
        assertNull(item.standardPrice)
        assertNull(item.savings)
        assertEquals("价格暂无", item.standardPrice.wbMoney("USD"))
    }
    @Test fun selectsNewestValidVersionAndEnrichesAlias() = runBlocking {
        val storage = MemoryStorage(WbCatalogCodec.encode(catalog(3)), WbCatalogCodec.encode(catalog(2)))
        val session = WbSession(storage)
        assertEquals(WbSource.PACKAGED, session.load().source)
        storage.cache = WbCatalogCodec.encode(catalog(4))
        val loaded = session.load()
        assertEquals(WbSource.CACHED, loaded.source)
        assertEquals("飞船", loaded.catalog.items.single().nameZh)
        storage.cache = "broken"
        assertEquals(3L, session.load().catalog.version)
        assertEquals("broken", storage.cache)
    }
    @Test fun failedWritePreservesPublishedAndRestartState() = runBlocking {
        val storage = MemoryStorage(WbCatalogCodec.encode(catalog()))
        val session = WbSession(storage)
        val previous = session.load()
        storage.failWrite = true
        assertFailsWith<IllegalStateException> { session.refresh { catalog(2) } }
        assertEquals(previous, session.current)
        assertNull(storage.cache)
        storage.failWrite = false
        session.refresh { catalog(2) }
        assertEquals(2L, WbSession(storage).load().catalog.version)
    }
    @Test fun olderRefreshDoesNotReplaceCurrent() = runBlocking {
        val storage = MemoryStorage(WbCatalogCodec.encode(catalog(3)))
        val session = WbSession(storage)
        session.load()
        session.refresh { catalog(2) }
        assertEquals(3L, session.current!!.catalog.version)
        assertNull(storage.cache)
    }
    @Test fun cancellationIsNotConvertedIntoFallbackOrWritten() = runBlocking {
        val storage = MemoryStorage(WbCatalogCodec.encode(catalog()))
        val session = WbSession(storage)
        session.load()
        assertFailsWith<CancellationException> { session.refresh { throw CancellationException() } }
        assertNull(storage.cache)
    }
    @Test fun remoteRefreshRecoversWhenNoLocalSnapshotCanLoad() = runBlocking {
        val storage = MemoryStorage("broken", "also broken")
        val session = WbSession(storage)
        assertFailsWith<IllegalStateException> { session.load() }
        assertNull(session.current)
        assertEquals(WbSource.LIVE, session.refresh { catalog(2) }.snapshot.source)
        assertEquals(2L, WbSession(storage).load().catalog.version)
    }
    @Test fun staleResponseAfterLiveRefreshIsReportedAsUnchanged() = runBlocking {
        val storage = MemoryStorage(WbCatalogCodec.encode(catalog()))
        val session = WbSession(storage)
        session.load()
        session.refresh { catalog(5) }
        val result = session.refresh { catalog(4) }
        assertFalse(result.updated)
        assertEquals(WbSource.LIVE, result.snapshot.source)
        assertEquals(5L, result.snapshot.catalog.version)
    }
    @Test fun discountsUseExactCentsAndNegativeSavingsFormatCorrectly() {
        assertEquals(10, WbItem("Ship", warbondPrice = 17.91, standardPrice = 19.90).discountPercent)
        assertEquals("USD -0.50", (-0.5).wbMoney("USD"))
        assertEquals("USD -1.99", (-1.99).wbMoney("USD"))
    }
    @Test fun failedNetworkRefreshRemainsRetryTargetWhenLocalLoadAlsoFailed() = runBlocking {
        val session = WbSession(MemoryStorage("broken"))
        assertFails { session.load() }
        assertEquals(WbOperation.LOCAL_LOAD, session.lastOperation)
        assertFails { session.refresh { error("network unavailable") } }
        assertNull(session.current)
        assertEquals(WbOperation.REMOTE_REFRESH, session.lastOperation)
    }
    @Test fun invalidPricesRejected() {
        assertFails { WbCatalogCodec.decode("""{"items":[{"nameEn":"Ship","warbondPrice":-1}]}""") }
    }
}
