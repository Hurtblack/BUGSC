package com.euedrc.bugsc.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineQueryResultTest {

    @Test
    fun onlyRecoverableFailuresProduceUserMessages() {
        assertEquals(
            OnlineQueryMessages.RATE_LIMITED_ANONYMOUS,
            OnlineQueryResult.RateLimited(60L).userMessageOrNull(signedIn = false),
        )
        assertEquals(OnlineQueryMessages.SERVER_BUSY, OnlineQueryResult.ServerBusy(30L).userMessageOrNull())
        assertEquals(OnlineQueryMessages.SERVER_BUSY, OnlineQueryResult.Unavailable.userMessageOrNull())
    }

    @Test
    fun signedInRateLimitDropsTheLoginPrompt() {
        assertEquals(
            OnlineQueryMessages.RATE_LIMITED_SIGNED_IN,
            OnlineQueryResult.RateLimited(60L).userMessageOrNull(signedIn = true),
        )
    }

    @Test
    fun successNotFoundAndDisabledStayQuiet() {
        assertNull(OnlineQueryResult.Success(listOf("x")).userMessageOrNull())
        assertNull(OnlineQueryResult.NotFound.userMessageOrNull())
        assertNull(OnlineQueryResult.Disabled.userMessageOrNull())
    }

    @Test
    fun notFoundIsNotTreatedAsFailure() {
        assertFalse(OnlineQueryResult.NotFound.isFailure)
        assertFalse(OnlineQueryResult.Success(1).isFailure)
        assertTrue(OnlineQueryResult.Unavailable.isFailure)
        assertTrue(OnlineQueryResult.RateLimited().isFailure)
    }

    @Test
    fun reporterEmitsOneMessagePerRound() {
        val reporter = OnlineQueryStatusReporter(signedIn = { false })
        reporter.begin()

        assertEquals(
            OnlineQueryMessages.RATE_LIMITED_ANONYMOUS,
            reporter.consume(OnlineQueryResult.RateLimited()),
        )
        // 同一轮里的详情请求继续失败，不再重复提示。
        assertNull(reporter.consume(OnlineQueryResult.RateLimited()))
        assertNull(reporter.consume(OnlineQueryResult.ServerBusy()))

        reporter.begin()
        assertEquals(OnlineQueryMessages.SERVER_BUSY, reporter.consume(OnlineQueryResult.ServerBusy()))
    }

    @Test
    fun mapPreservesFailureStates() {
        val limited: OnlineQueryResult<List<String>> = OnlineQueryResult.RateLimited(90L)

        assertEquals(OnlineQueryResult.RateLimited(90L), limited.map { it.size })
        assertEquals(OnlineQueryResult.Success(1), OnlineQueryResult.Success(listOf("a")).map { it.size })
    }

    @Test
    fun disabledSourceReportsUnavailableWithoutPretendingSuccess() = runBlocking {
        val source: ShipOnlineDataSource = DisabledShipOnlineDataSource

        assertEquals(OnlineQueryResult.Disabled, source.searchCatalogResult("ships", "北极星", 5))
        assertEquals(OnlineQueryResult.Disabled, source.getShipDetailResult("rsi-polaris"))
        assertEquals(OnlineQueryResult.Disabled, source.getComponentDetailResult("Missile", "x"))
        assertEquals(OnlineQueryResult.Disabled, source.getCatalogDetailResult("ships", "rsi-polaris"))
    }

    /** 只覆写历史签名的实现（既有测试替身、旧适配器）必须继续可用。 */
    @Test
    fun legacyOnlyImplementationsStillDeriveResultStates() = runBlocking {
        val legacy = object : ShipOnlineDataSource {
            override suspend fun searchCatalog(
                resource: String,
                query: String,
                limit: Int,
            ): List<OnlineCatalogSearchResult> =
                if (query == "hit") listOf(OnlineCatalogSearchResult(resource, "id", "t", null, null)) else emptyList()
        }

        assertTrue(legacy.searchCatalogResult("ships", "hit", 5) is OnlineQueryResult.Success)
        assertEquals(OnlineQueryResult.NotFound, legacy.searchCatalogResult("ships", "miss", 5))
    }
}
