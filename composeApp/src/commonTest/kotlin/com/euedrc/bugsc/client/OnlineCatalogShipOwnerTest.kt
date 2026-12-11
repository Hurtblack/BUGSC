package com.euedrc.bugsc.client

import com.euedrc.bugsc.data.*
import com.euedrc.bugsc.shipfit.ShipCard
import kotlinx.coroutines.*
import kotlin.test.*

class OnlineCatalogShipOwnerTest {
    private class Service : ClientCatalogService {
        override var available = true
        val searches = mutableListOf<Triple<String, String, Int>>()
        val details = mutableListOf<String>()
        var searchResult: CatalogSearchResult = CatalogSearchResult.Success(listOf(CatalogHit("ships", "ship-1", "Online ship")))
        var detailResult: ShipCatalogDetail = ShipCatalogDetail.Success(record())
        override suspend fun search(resource: String, query: String, limit: Int): CatalogSearchResult {
            searches += Triple(resource, query, limit)
            return searchResult
        }
        override suspend fun shipDetail(id: String): ShipCatalogDetail { details += id; return detailResult }
    }
    private class Cache : OnlineCatalogShipCache {
        val entries = mutableMapOf<String, OnlineCatalogCachedShip>()
        var failWrite = false
        var commits = 0
        var discards = 0
        override suspend fun read(id: String) = entries[id]
        override suspend fun prepareWrite(id: String, value: OnlineCatalogCachedShip): OnlineCatalogCacheWrite = object : OnlineCatalogCacheWrite {
            override fun commit() { if (failWrite) error("secret-cache-error"); entries[id] = value; commits++ }
            override suspend fun discard() { discards++ }
        }
    }
    private companion object {
        fun record() = ShipRecord(ShipIdentity("ship-1", "Online ship", manufacturer = "Online maker"),
            commerce = ShipCommerce(storePriceCents = 12345, ccuPurchasable = false, delivered = false),
            dimensions = ShipDimensions(length = 99.0), source = ShipDataSource.ONLINE)
        fun local() = ShipCard("ship-1", "Local ship", null, "https://robertsspaceindustries.com/local.png", null,
            null, "1-2", "5 SCU", 900, null, 0, 0, emptyList(), false, "本地名称", "Local maker", 2, 10.0, 20.0, 30.0)
    }

    @Test fun disabledAndBlankQueriesNeverInvokeProtectedServices() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val service = Service()
            val owner = OnlineCatalogShipOwner(scope, service, Cache())
            assertTrue(service.searches.isEmpty())
            assertNull(owner.search("  "))
            service.available = false
            assertNull(owner.search("ship"))
            assertNull(owner.select(CatalogHit("ships", "ship-1", "ship")))
            assertTrue(service.searches.isEmpty())
            assertTrue(service.details.isEmpty())
        } finally { scope.cancel() }
    }

    @Test fun explicitSearchUsesThePublicResourceAndPreservesLastCommittedQueryOnFailure() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val service = Service()
            val owner = OnlineCatalogShipOwner(scope, service, Cache())
            assertNotNull(owner.search("  Avenger  ")).join()
            assertEquals(listOf(Triple("ships", "Avenger", 12)), service.searches)
            assertEquals("Avenger", owner.searchResult!!.query)
            service.searchResult = CatalogSearchResult.Busy
            assertNotNull(owner.search("different query")).join()
            assertEquals("Avenger", owner.searchResult!!.query)
            assertEquals(ShipDataSource.CACHED_ONLINE, owner.searchResult!!.source)
            assertTrue(owner.searchMessage.orEmpty().contains("服务器正忙"))
        } finally { scope.cancel() }
    }

    @Test fun authoritativeOnlineFieldsSurviveStaticSupplementAndFreshCacheAvoidsAnotherRequest() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val service = Service()
            val cache = Cache()
            val owner = OnlineCatalogShipOwner(scope, service, cache, localShip = { local() }, now = { 100 })
            val hit = CatalogHit("ships", "ship-1", "ship")
            assertNotNull(owner.select(hit)).join()
            val result = owner.detail!!
            assertEquals(ShipDataSource.ONLINE, result.record.source)
            assertEquals("Online maker", result.record.identity.manufacturer)
            assertEquals(false, result.record.commerce!!.ccuPurchasable)
            assertEquals(false, result.record.commerce!!.delivered)
            assertEquals(12345L, result.record.commerce!!.storePriceCents)
            assertEquals(99.0, result.record.dimensions!!.length)
            assertEquals(20.0, result.record.dimensions!!.beam)
            assertEquals("本地名称", result.record.identity.nameCn)
            assertTrue(result.record.localSupplemented)
            assertEquals("ship-1", result.fittingShip!!.id)
            assertEquals(1, cache.commits)
            assertNotNull(owner.select(hit)).join()
            assertEquals(listOf("ship-1"), service.details)
            assertEquals(ShipDataSource.CACHED_ONLINE, owner.detail!!.record.source)
        } finally { scope.cancel() }
    }

    @Test fun expiredOnlineFailureUsesSuccessfulCacheBeforeLocalAndPreservesItsAuthority() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val service = Service().apply { detailResult = ShipCatalogDetail.QuotaExhausted }
            val cache = Cache().apply { entries["ship-1"] = OnlineCatalogCachedShip(record(), 1) }
            val owner = OnlineCatalogShipOwner(scope, service, cache, localShip = { local() }, now = { 1000 })
            assertNotNull(owner.select(CatalogHit("ships", "ship-1", "ship"))).join()
            assertEquals(ShipDataSource.CACHED_ONLINE, owner.detail!!.record.source)
            assertEquals(12345L, owner.detail!!.record.commerce!!.storePriceCents)
            assertTrue(owner.detailMessage.orEmpty().contains("额度"))
            assertEquals(listOf("ship-1"), service.details)
            cache.entries.clear()
            assertNotNull(owner.select(CatalogHit("ships", "ship-1", "ship"), forceRefresh = true)).join()
            assertEquals(ShipDataSource.LOCAL_FALLBACK, owner.detail!!.record.source)
        } finally { scope.cancel() }
    }

    @Test fun failedCacheWriteKeepsPriorEntryAndReportsUnsavedOnlineDataSafely() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val prior = OnlineCatalogCachedShip(record().copy(identity = record().identity.copy(name = "Prior online")), 1)
            val cache = Cache().apply { entries["ship-1"] = prior; failWrite = true }
            val owner = OnlineCatalogShipOwner(scope, Service(), cache, now = { 1000 })
            assertNotNull(owner.select(CatalogHit("ships", "ship-1", "ship"))).join()
            assertEquals(prior, cache.entries["ship-1"])
            assertEquals(ShipDataSource.ONLINE, owner.detail!!.record.source)
            assertTrue(owner.detailMessage.orEmpty().contains("缓存"))
            assertFalse(owner.detailMessage.orEmpty().contains("secret"))
        } finally { scope.cancel() }
    }

    @Test fun foreignHitsAndMismatchedDetailsCannotPoisonTheCache() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val service = Service().apply { searchResult = CatalogSearchResult.Success(listOf(CatalogHit("other", "id", "name"))) }
            val cache = Cache()
            val owner = OnlineCatalogShipOwner(scope, service, cache)
            assertNotNull(owner.search("term")).join()
            assertNull(owner.searchResult)
            assertNotNull(owner.searchMessage)
            service.detailResult = ShipCatalogDetail.Success(record().copy(identity = record().identity.copy(id = "wrong-id")))
            assertNotNull(owner.select(CatalogHit("ships", "ship-1", "ship"))).join()
            assertNull(owner.detail)
            assertTrue(cache.entries.isEmpty())
            assertNotNull(owner.detailMessage)
            Unit
        } finally { scope.cancel() }
    }

    @Test fun cancelledPreparedWriteCannotCommitOrPublishOverANewerSelection() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val prepared = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var commits = 0
        var discards = 0
        val cache = object : OnlineCatalogShipCache {
            override suspend fun read(id: String): OnlineCatalogCachedShip? = null
            override suspend fun prepareWrite(id: String, value: OnlineCatalogCachedShip): OnlineCatalogCacheWrite {
                prepared.complete(Unit)
                withContext(NonCancellable) { release.await() }
                return object : OnlineCatalogCacheWrite {
                    override fun commit() { commits++ }
                    override suspend fun discard() { discards++ }
                }
            }
        }
        try {
            val owner = OnlineCatalogShipOwner(scope, Service(), cache)
            val old = assertNotNull(owner.select(CatalogHit("ships", "ship-1", "ship")))
            prepared.await()
            owner.cancel()
            release.complete(Unit)
            old.join()
            assertEquals(0, commits)
            assertEquals(1, discards)
            assertNull(owner.detail)
            assertFalse(owner.detailLoading)
        } finally { release.complete(Unit); scope.cancel() }
    }
}
