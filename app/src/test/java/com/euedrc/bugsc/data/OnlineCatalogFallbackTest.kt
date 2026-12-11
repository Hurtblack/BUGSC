package com.euedrc.bugsc.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 在线查询失败时，页面拿到的提示文案与可回退的空结果。 */
class OnlineCatalogFallbackTest {

    private class StatusSource(
        private val searchResult: OnlineQueryResult<List<OnlineCatalogSearchResult>>,
    ) : ShipOnlineDataSource {
        var searchCalls = 0
        override suspend fun searchCatalogResult(
            resource: String,
            query: String,
            limit: Int,
        ): OnlineQueryResult<List<OnlineCatalogSearchResult>> {
            searchCalls++
            return searchResult
        }
        override suspend fun getCatalogDetailResult(
            resource: String,
            id: String,
        ): OnlineQueryResult<OnlineCatalogDetail> = OnlineQueryResult.NotFound
    }

    @Test
    fun rateLimitedSearchReportsOnceAndYieldsNoOnlineCards() = runBlocking {
        val source = StatusSource(OnlineQueryResult.RateLimited(300L))

        val outcome = OnlineCatalogLookup.search(source, OnlineCatalogKind.MINING, "石英")

        assertEquals(OnlineQueryMessages.RATE_LIMITED_ANONYMOUS, outcome.message)
        // 没有线上卡片，页面继续展示本地矿物列表。
        assertTrue(outcome.results.isEmpty())
    }

    @Test
    fun serverBusySearchReportsBusyMessage() = runBlocking {
        val source = StatusSource(OnlineQueryResult.ServerBusy(300L))

        val outcome = OnlineCatalogLookup.search(source, OnlineCatalogKind.MISSION, "运输")

        assertEquals(OnlineQueryMessages.SERVER_BUSY, outcome.message)
        assertTrue(outcome.results.isEmpty())
    }

    @Test
    fun disabledIntegrationFallsBackSilently() = runBlocking {
        val source = StatusSource(OnlineQueryResult.Disabled)

        val outcome = OnlineCatalogLookup.search(source, OnlineCatalogKind.MINING, "石英")

        assertNull(outcome.message)
        assertTrue(outcome.results.isEmpty())
    }

    @Test
    fun emptyResultIsNotReportedAsAnError() = runBlocking {
        val source = StatusSource(OnlineQueryResult.NotFound)

        val outcome = OnlineCatalogLookup.search(source, OnlineCatalogKind.MINING, "不存在的矿")

        assertNull(outcome.message)
        assertTrue(outcome.results.isEmpty())
    }

    @Test
    fun failedSearchDoesNotRetryAlternateQueryCandidates() = runBlocking {
        // WIKELO 会派生第二个查询词；被限流时重试只会白白多消耗一次配额。
        val source = StatusSource(OnlineQueryResult.RateLimited(300L))

        OnlineCatalogLookup.search(source, OnlineCatalogKind.WIKELO, "维克洛 阿斯加德怎么换")

        assertEquals(1, source.searchCalls)
    }

    @Test
    fun blueprintSearchSurfacesStatusToo() = runBlocking {
        val source = StatusSource(OnlineQueryResult.ServerBusy(120L))

        val outcome = OnlineCatalogLookup.search(source, OnlineCatalogKind.BLUEPRINT, "量子矿")

        assertEquals(OnlineQueryMessages.SERVER_BUSY, outcome.message)
        assertTrue(outcome.results.isEmpty())
    }
}
