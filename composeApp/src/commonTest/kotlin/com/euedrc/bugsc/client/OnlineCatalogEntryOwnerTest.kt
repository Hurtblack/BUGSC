package com.euedrc.bugsc.client

import kotlinx.coroutines.*
import kotlin.test.*

class OnlineCatalogEntryOwnerTest {
    private class Cache : OnlineCatalogEntryCache {
        var saved: OnlineCatalogEntrySnapshot? = null
        var failWrite = false
        override suspend fun read(kind: OnlineCatalogEntryKind) = saved
        override suspend fun prepareWrite(kind: OnlineCatalogEntryKind, value: OnlineCatalogEntrySnapshot): OnlineCatalogCacheWrite = object : OnlineCatalogCacheWrite {
            override fun commit() { if (failWrite) error("private-storage-path"); saved = value }
            override suspend fun discard() = Unit
        }
    }
    private class Service : ClientCatalogService {
        override var available = true
        val searches = mutableListOf<Triple<String, String, Int>>()
        val details = mutableListOf<Pair<String, String>>()
        var result: CatalogSearchResult = CatalogSearchResult.Success(listOf(CatalogHit("crafts", "craft-1", "蓝图")))
        var detail: CatalogDocumentResult = CatalogDocumentResult.Success(document())
        var onSearch: (suspend (String) -> CatalogSearchResult)? = null
        override suspend fun search(resource: String, query: String, limit: Int): CatalogSearchResult {
            searches += Triple(resource, query, limit)
            return onSearch?.invoke(query) ?: result
        }
        override suspend fun shipDetail(id: String) = ShipCatalogDetail.Unavailable
        override suspend fun catalogDetail(resource: String, id: String): CatalogDocumentResult { details += resource to id; return detail }
    }
    private companion object {
        fun document() = CatalogDocument("crafts", "craft-1", "完整线上蓝图", "受控目录夹具", version = "4.0", facts = listOf(CatalogDocumentFact("配方", "钛×2")))
    }

    @Test fun unavailableAndBlankNeverRequestAndExplicitSubmitUsesThreeHitBudget() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val service = Service()
            val owner = OnlineCatalogEntryOwner(scope, service, OnlineCatalogEntryKind.BLUEPRINT, Cache())
            assertNull(owner.search("  "))
            service.available = false
            assertNull(owner.search("test"))
            assertTrue(service.searches.isEmpty())
            service.available = true
            assertNotNull(owner.search("  钛  ")).join()
            assertEquals(listOf(Triple("crafts", "钛", 3)), service.searches)
            assertEquals(listOf("crafts" to "craft-1"), service.details)
            assertEquals("钛", owner.snapshot!!.query)
            assertEquals("钛×2", owner.snapshot!!.entries.single().document!!.facts.single().value)
        } finally { scope.cancel() }
    }

    @Test fun cachedDetailAvoidsRequestsAndFailureRetainsCachedEvidenceAndLocalFallbackMessage() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val service = Service()
            var time = 100L
            val owner = OnlineCatalogEntryOwner(scope, service, OnlineCatalogEntryKind.BLUEPRINT, Cache(), now = { time })
            assertNotNull(owner.search("钛")).join()
            assertNotNull(owner.search("钛")).join()
            assertEquals(1, service.details.size)
            assertTrue(owner.snapshot!!.entries.single().cached)
            time += 301
            service.detail = CatalogDocumentResult.Busy
            assertNotNull(owner.search("钛")).join()
            assertEquals(2, service.details.size)
            assertTrue(owner.snapshot!!.entries.single().cached)
            assertEquals("受控目录夹具", owner.snapshot!!.entries.single().document!!.sourceLabel)
            assertTrue(owner.message.orEmpty().contains("服务器正忙"))
            service.result = CatalogSearchResult.QuotaExhausted
            assertNotNull(owner.search("另一项")).join()
            assertEquals("钛", owner.snapshot!!.query)
            assertTrue(owner.message.orEmpty().contains("30 分钟"))
        } finally { scope.cancel() }
    }

    @Test fun unavailableDefaultDetailIsAnExplicitSearchOnlyResultAndMismatchedDetailNeverBecomesEvidence() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val service = Service().apply { detail = CatalogDocumentResult.Unavailable }
            val owner = OnlineCatalogEntryOwner(scope, service, OnlineCatalogEntryKind.BLUEPRINT, Cache())
            assertNotNull(owner.search("钛")).join()
            assertNull(owner.snapshot!!.entries.single().document)
            assertTrue(owner.message.orEmpty().contains("未提供"))
            service.detail = CatalogDocumentResult.Success(document().copy(id = "wrong"))
            assertNotNull(owner.search("钛")).join()
            assertNull(owner.snapshot!!.entries.single().document)
            assertTrue(owner.message.orEmpty().contains("服务器正忙"))
        } finally { scope.cancel() }
    }

    @Test fun wikeloTriesCleanedCandidateOnlyAfterEmptySuccessAndStopsOnQuota() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val service = Service().apply {
                onSearch = { query -> if (query == "维克洛怎么换钛") CatalogSearchResult.Success(emptyList()) else CatalogSearchResult.QuotaExhausted }
            }
            val owner = OnlineCatalogEntryOwner(scope, service, OnlineCatalogEntryKind.WIKELO, Cache())
            assertNotNull(owner.search("维克洛怎么换钛")).join()
            assertEquals(listOf(Triple("missions", "维克洛怎么换钛", 3), Triple("missions", "钛", 3)), service.searches)
            assertTrue(service.details.isEmpty())
            assertNull(owner.snapshot)
            service.searches.clear()
            service.onSearch = { CatalogSearchResult.Busy }
            assertNotNull(owner.search("维克洛怎么换钛")).join()
            assertEquals(1, service.searches.size)
        } finally { scope.cancel() }
    }

    @Test fun leavingOrReplacingQueryRejectsLateNonCancellableProviderResults() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var old: Job? = null
        try {
            val service = Service().apply {
                onSearch = { query ->
                    if (query == "old") withContext(NonCancellable) { entered.complete(Unit); release.await(); result }
                    else CatalogSearchResult.Success(emptyList())
                }
            }
            val owner = OnlineCatalogEntryOwner(scope, service, OnlineCatalogEntryKind.BLUEPRINT, Cache())
            old = assertNotNull(owner.search("old"))
            withTimeout(5000) { entered.await() }
            assertNotNull(owner.search("new")).join()
            owner.cancel()
            release.complete(Unit)
            withTimeout(5000) { old.join() }
            assertEquals("new", owner.snapshot!!.query)
            assertTrue(owner.snapshot!!.entries.isEmpty())
            assertTrue(service.details.isEmpty())
            assertFalse(owner.loading)
        } finally { release.complete(Unit); withTimeout(5000) { old?.join() }; scope.cancel() }
    }

    @Test fun successfulDocumentsRestoreAcrossOwnerRecreationWithoutAnyProtectedRequest() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val service = Service()
            val cache = Cache()
            val first = OnlineCatalogEntryOwner(scope, service, OnlineCatalogEntryKind.BLUEPRINT, cache)
            assertNotNull(first.search("钛")).join()
            assertNotNull(cache.saved)
            first.cancel()
            val restored = OnlineCatalogEntryOwner(scope, service, OnlineCatalogEntryKind.BLUEPRINT, cache)
            assertNotNull(restored.restore()).join()
            assertEquals(1, service.searches.size)
            assertEquals("钛", restored.snapshot!!.query)
            assertTrue(restored.snapshot!!.entries.single().cached)
            assertEquals(document(), restored.snapshot!!.entries.single().document)
            cache.failWrite = true
            assertNotNull(restored.search("新查询")).join()
            assertEquals("新查询", restored.snapshot!!.query)
            assertTrue(restored.message.orEmpty().contains("缓存"))
            assertEquals("钛", cache.saved!!.query)
        } finally { scope.cancel() }
    }

    @Test fun staleHostDisposalQueryChangeAndSubmitCannotCancelOrReplaceTheNewHostSearch() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var searching: Job? = null
        try {
            val service = Service().apply {
                onSearch = { entered.complete(Unit); release.await(); result }
            }
            val owner = OnlineCatalogEntryOwner(scope, service, OnlineCatalogEntryKind.BLUEPRINT, Cache())
            val oldHost = OnlineCatalogEntryAccess(owner)
            oldHost.enter()
            val newHost = OnlineCatalogEntryAccess(owner)
            newHost.enter()
            val activeSearch = assertNotNull(newHost.search("new host"))
            searching = activeSearch
            var remainedActive = false
            var staleSubmit: Job? = null
            var staleRetry: Job? = null
            try {
                withTimeout(5000) { entered.await() }
                oldHost.cancel() // delayed old query-change effect
                staleSubmit = oldHost.search("obsolete host")
                staleRetry = oldHost.retry()
                oldHost.close() // delayed old host disposal
                remainedActive = activeSearch.isActive
            } finally {
                release.complete(Unit)
                withTimeout(5000) { activeSearch.join(); staleSubmit?.join(); staleRetry?.join() }
            }
            assertTrue(remainedActive)
            assertNull(staleSubmit)
            assertNull(staleRetry)
            assertEquals(listOf(Triple("crafts", "new host", 3)), service.searches)
            assertEquals("new host", owner.snapshot!!.query)
            newHost.close()
        } finally { release.complete(Unit); withTimeout(5000) { searching?.join() }; scope.cancel() }
    }
}
