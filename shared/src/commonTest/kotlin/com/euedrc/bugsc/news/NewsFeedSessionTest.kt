package com.euedrc.bugsc.news

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NewsFeedSessionTest {
    @Test fun cachedFirstPageCannotAppendWithoutLivePageInfo(): Unit = runBlocking {
        val pendingInfo = CompletableDeferred<NewsPageInfo>()
        val source = Source(info = { pendingInfo.await() })
        val storage = Cache(saved("cached", 70))
        val session = session(source, storage)
        val firstLoad = assertNotNull(session.start())
        val cached = session.awaitState { it.snapshot?.source == NewsFeedOrigin.CACHED }

        assertEquals(listOf("cached"), cached.snapshot?.items?.map(NewsItem::title))
        assertEquals(70L, cached.snapshot?.updatedAt)
        assertNull(cached.snapshot?.pageInfo)
        assertFalse(cached.canLoadMore)
        assertNull(session.loadMore())

        pendingInfo.complete(NewsPageInfo(2, 2))
        firstLoad.join()
        val live = assertNotNull(session.state.value.snapshot)
        assertEquals(NewsFeedOrigin.LIVE, live.source)
        assertEquals(100L, live.updatedAt)
        assertEquals(1, live.page)
        assertEquals(NewsPageInfo(2, 2), live.pageInfo)
        assertTrue(session.state.value.canLoadMore)
        assertEquals(live.items, NewsFirstPageCacheCodec.decode(assertNotNull(storage.raw))?.items)
    }

    @Test fun failedPageAndFailedPageInfoPreserveCommittedResultsAndRetryExactTarget(): Unit = runBlocking {
        val source = Source()
        val storage = Cache()
        val session = session(source, storage)
        assertNotNull(session.start()).join()
        val initial = assertNotNull(session.state.value.snapshot)
        val originalCache = storage.raw
        val target = NewsFeedRequest("远征", 1, reset = true)

        source.page = { _, _ -> throw IllegalStateException("synthetic page failure") }
        session.editInput("  远征 ")
        assertNotNull(session.search()).join()
        assertEquals(initial, session.state.value.snapshot)
        assertEquals("远征", session.state.value.requestedQuery)
        assertEquals(target, session.state.value.failure?.request)
        assertEquals(NewsFeedFailureKind.PAGE, session.state.value.failure?.kind)
        assertEquals(listOf(""), source.infos)
        assertFalse(session.state.value.canLoadMore)
        assertNull(session.loadMore())

        source.page = { query, _ -> listOf(item(query)) }
        source.info = { throw IllegalStateException("synthetic metadata failure") }
        session.editInput("未提交输入")
        assertNotNull(session.retry()).join()
        assertEquals(initial, session.state.value.snapshot)
        assertEquals(target, session.state.value.failure?.request)
        assertEquals(NewsFeedFailureKind.PAGE_INFO, session.state.value.failure?.kind)
        assertEquals("未提交输入", session.state.value.input)
        assertEquals(originalCache, storage.raw)

        source.info = { NewsPageInfo(1, 1) }
        assertNotNull(session.retry()).join()
        val result = assertNotNull(session.state.value.snapshot)
        assertEquals("远征", result.query)
        assertEquals(NewsPageInfo(1, 1), result.pageInfo)
        assertEquals(1, result.page)
        assertEquals(listOf("" to 1, "远征" to 1, "远征" to 1, "远征" to 1), source.pages)
        assertEquals(listOf("", "远征", "远征"), source.infos)
        assertEquals(originalCache, storage.raw)
        assertNull(session.state.value.failure)
        assertFalse(session.state.value.canLoadMore)
    }

    @Test fun appendsCommittedQueryAndRetriesSamePageWithoutReorderingOrOverwritingCache(): Unit = runBlocking {
        val linkA = "https://Example.test/post?id=1"
        val linkB = "https://Example.test/post?id=2"
        val linkC = "https://example.test/post?id=1"
        val initial = listOf(
            item("first ID", postId = "1"),
            item("first fallback", postId = "", link = linkA),
            item("ID equal to fallback link", postId = linkA),
            item("duplicate ID", postId = "1"),
        )
        val source = Source(page = { _, _ -> initial })
        val storage = Cache()
        val session = session(source, storage)
        assertNotNull(session.start()).join()
        val originalCache = storage.raw
        var failAppend = true
        source.page = { query, page ->
            assertEquals("", query)
            assertEquals(2, page)
            if (failAppend) error("synthetic append failure")
            listOf(
                item("duplicate fallback", postId = "", link = linkA),
                item("second fallback", postId = "", link = linkB),
                item("third fallback", postId = "", link = linkC),
                item("another duplicate ID", postId = "1"),
            )
        }

        session.editInput("尚未提交的搜索")
        assertNotNull(session.loadMore()).join()
        assertEquals(NewsFeedRequest("", 2, reset = false), session.state.value.failure?.request)
        assertEquals(1, session.state.value.snapshot?.page)
        assertNull(session.loadMore())
        failAppend = false
        assertNotNull(session.retry()).join()

        val result = assertNotNull(session.state.value.snapshot)
        assertEquals(
            listOf("first ID", "first fallback", "ID equal to fallback link", "second fallback", "third fallback"),
            result.items.map(NewsItem::title),
        )
        assertEquals(listOf("" to 1, "" to 2, "" to 2), source.pages)
        assertEquals(listOf(""), source.infos)
        assertEquals(2, result.page)
        assertFalse(session.state.value.canLoadMore)
        assertNull(session.loadMore())
        assertEquals(originalCache, storage.raw)
    }

    @Test fun challengeRetryConsumesOnlyTheCurrentInstanceAndKeepsItsAppendTarget(): Unit = runBlocking {
        val source = Source()
        val storage = Cache()
        val session = session(source, storage)
        assertNotNull(session.start()).join()
        val homepage = assertNotNull(session.state.value.snapshot)
        val originalCache = assertNotNull(storage.raw)
        val target = NewsFeedRequest("", 2, reset = false)

        source.page = { _, _ -> throw NewsFetchException(NewsFetchError.Verification) }
        assertNotNull(session.loadMore()).join()
        val firstChallenge = assertNotNull(session.state.value.failure)
        assertEquals(target, firstChallenge.request)
        assertNotNull(session.retry()).join()
        val currentChallenge = assertNotNull(session.state.value.failure)
        assertEquals(firstChallenge, currentChallenge)
        assertNotSame(firstChallenge, currentChallenge)
        session.editInput("尚未提交的搜索")

        val beforeRetry = session.state.value
        assertNull(session.retryIfCurrent(firstChallenge))
        assertSame(beforeRetry, session.state.value)
        assertSame(homepage, session.state.value.snapshot)
        assertEquals(listOf("" to 1, "" to 2, "" to 2), source.pages)
        assertEquals(listOf(""), source.infos)
        assertEquals(originalCache, storage.raw)
        assertEquals(listOf("default"), storage.committed)

        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        source.page = { _, _ ->
            entered.complete(Unit)
            release.await()
            listOf(item("appended"))
        }
        try {
            val retry = assertNotNull(session.retryIfCurrent(currentChallenge))
            assertNull(session.retryIfCurrent(currentChallenge))
            withTimeout(5_000) { entered.await() }
            assertEquals(target, session.state.value.loading)
            assertNull(session.state.value.failure)
            assertSame(homepage, session.state.value.snapshot)

            release.complete(Unit)
            retry.join()
            val result = assertNotNull(session.state.value.snapshot)
            assertEquals("", result.query)
            assertEquals(2, result.page)
            assertEquals(listOf("default", "appended"), result.items.map(NewsItem::title))
            assertEquals("尚未提交的搜索", session.state.value.input)
            assertNull(session.retryIfCurrent(currentChallenge))
            assertEquals(listOf("" to 1, "" to 2, "" to 2, "" to 2), source.pages)
            assertEquals(listOf(""), source.infos)
            assertEquals(originalCache, storage.raw)
            assertEquals(listOf("default"), storage.committed)
        } finally {
            release.complete(Unit)
        }
    }

    @Test fun challengeRetryRepeatsThePageAndPageInfoForTheOriginalSearch(): Unit = runBlocking {
        val source = Source()
        val storage = Cache()
        val session = session(source, storage)
        assertNotNull(session.start()).join()
        val homepage = assertNotNull(session.state.value.snapshot)
        val originalCache = assertNotNull(storage.raw)
        source.page = { _, _ -> listOf(item("discarded")) }
        source.info = { throw NewsFetchException(NewsFetchError.Verification) }
        session.editInput("  远征 ")
        assertNotNull(session.search()).join()
        val failure = assertNotNull(session.state.value.failure)
        assertEquals(NewsFeedRequest("远征", 1, reset = true), failure.request)
        assertEquals(NewsFeedFailureKind.PAGE_INFO, failure.kind)
        assertSame(homepage, session.state.value.snapshot)

        source.page = { _, _ -> listOf(item("confirmed")) }
        source.info = { NewsPageInfo(1, 1) }
        session.editInput("未提交输入")
        assertNotNull(session.retryIfCurrent(failure)).join()
        val result = assertNotNull(session.state.value.snapshot)
        assertEquals("远征", result.query)
        assertEquals(1, result.page)
        assertEquals(NewsPageInfo(1, 1), result.pageInfo)
        assertEquals(listOf("confirmed"), result.items.map(NewsItem::title))
        assertEquals(listOf("" to 1, "远征" to 1, "远征" to 1), source.pages)
        assertEquals(listOf("", "远征", "远征"), source.infos)
        assertEquals("未提交输入", session.state.value.input)
        assertEquals(originalCache, storage.raw)
        assertEquals(listOf("default"), storage.committed)
    }

    @Test fun challengeRetryRejectsOrdinaryFailuresButGenericRetryStillWorks(): Unit = runBlocking {
        for (error in listOf(NewsFetchError.HttpStatus(403), NewsFetchError.Timeout)) {
            val source = Source()
            val storage = Cache()
            val session = session(source, storage)
            assertNotNull(session.start()).join()
            val originalCache = assertNotNull(storage.raw)
            source.page = { _, _ -> throw NewsFetchException(error) }
            assertNotNull(session.loadMore()).join()
            val beforeRetry = session.state.value
            val failure = assertNotNull(beforeRetry.failure)
            assertEquals(error, failure.fetchError)

            assertNull(session.retryIfCurrent(failure))
            assertSame(beforeRetry, session.state.value)
            assertEquals(listOf("" to 1, "" to 2), source.pages)
            assertEquals(listOf(""), source.infos)
            assertEquals(originalCache, storage.raw)
            assertEquals(listOf("default"), storage.committed)

            source.page = { _, _ -> listOf(item("appended")) }
            assertNotNull(session.retry()).join()
            assertEquals(2, session.state.value.snapshot?.page)
            assertNull(session.state.value.failure)
            assertEquals(listOf("" to 1, "" to 2, "" to 2), source.pages)
        }
    }

    @Test fun challengeRetryCannotSubmitAfterItsOwnerIsCancelled(): Unit = runBlocking {
        val owner = CoroutineScope(coroutineContext + SupervisorJob())
        val source = Source()
        val storage = Cache()
        try {
            val session = owner.session(source, storage)
            assertNotNull(session.start()).join()
            val homepage = assertNotNull(session.state.value.snapshot)
            val originalCache = assertNotNull(storage.raw)
            source.page = { _, _ -> throw NewsFetchException(NewsFetchError.Verification) }
            assertNotNull(session.loadMore()).join()
            val beforeCancel = session.state.value
            val failure = assertNotNull(beforeCancel.failure)

            owner.cancel()
            assertNull(session.retryIfCurrent(failure))
            assertSame(beforeCancel, session.state.value)
            assertSame(homepage, session.state.value.snapshot)
            assertEquals(listOf("" to 1, "" to 2), source.pages)
            assertEquals(listOf(""), source.infos)
            assertEquals(originalCache, storage.raw)
            assertEquals(listOf("default"), storage.committed)
        } finally {
            owner.cancel()
        }
    }

    @Test fun validEmptySearchReplacesOldPageInfoAndShowsAnEmptyLiveSnapshot(): Unit = runBlocking {
        val source = Source(
            page = { query, _ -> if (query.isEmpty()) listOf(item("default")) else emptyList() },
            info = { query -> if (query.isEmpty()) NewsPageInfo(9, 3) else NewsPageInfo(0, 0) },
        )
        val session = session(source, Cache())
        assertNotNull(session.start()).join()
        session.editInput("无匹配")
        assertNotNull(session.search()).join()

        val result = assertNotNull(session.state.value.snapshot)
        assertEquals("无匹配", result.query)
        assertEquals(NewsFeedOrigin.LIVE, result.source)
        assertTrue(result.items.isEmpty())
        assertEquals(NewsPageInfo(0, 0), result.pageInfo)
        assertFalse(session.state.value.canLoadMore)
        assertNull(session.loadMore())
    }

    @Test fun inconsistentEmptyMetadataCannotReplaceAValidSnapshot(): Unit = runBlocking {
        val source = Source()
        val session = session(source, Cache())
        assertNotNull(session.start()).join()
        val previous = session.state.value.snapshot
        source.info = { NewsPageInfo(0, 0) }
        assertNotNull(session.refresh()).join()

        assertEquals(previous, session.state.value.snapshot)
        assertEquals(NewsFeedFailureKind.PAGE_INFO, session.state.value.failure?.kind)
    }

    @Test fun rapidQueryChangeCancelsOldWorkAndBlocksItsNextRequestAndCacheWrite(): Unit = runBlocking {
        val stalePageEntered = CompletableDeferred<Unit>()
        val stalePageRelease = CompletableDeferred<Unit>()
        val newInfoEntered = CompletableDeferred<Unit>()
        val newInfoRelease = CompletableDeferred<Unit>()
        val source = Source(
            page = { query, _ ->
                if (query.isEmpty()) withContext(NonCancellable) {
                    stalePageEntered.complete(Unit)
                    stalePageRelease.await()
                }
                listOf(item(query.ifEmpty { "stale default" }))
            },
            info = {
                newInfoEntered.complete(Unit)
                newInfoRelease.await()
                NewsPageInfo(1, 1)
            },
        )
        val storage = Cache()
        val session = session(source, storage)
        val first = assertNotNull(session.start())
        try {
            stalePageEntered.await()
            session.editInput("当前查询")
            val latest = assertNotNull(session.search())
            newInfoEntered.await()
            assertTrue(first.isCancelled)
            stalePageRelease.complete(Unit)
            first.join()
            assertEquals(NewsFeedRequest("当前查询", 1, reset = true), session.state.value.loading)
            assertNull(session.state.value.failure)
            newInfoRelease.complete(Unit)
            latest.join()
            assertEquals(listOf("当前查询"), source.infos)
            assertEquals("当前查询", session.state.value.snapshot?.query)
            assertTrue(storage.committed.isEmpty())
        } finally {
            stalePageRelease.complete(Unit)
            newInfoRelease.complete(Unit)
        }
    }

    @Test fun aLateFailureCannotFinishOrFailTheNewRequestEvenForTheSameQuery(): Unit = runBlocking {
        val staleInfoEntered = CompletableDeferred<Unit>()
        val staleInfoRelease = CompletableDeferred<Unit>()
        val latestPageEntered = CompletableDeferred<Unit>()
        val latestPageRelease = CompletableDeferred<Unit>()
        val source = Source()
        val session = session(source, Cache())
        assertNotNull(session.start()).join()
        session.editInput("同一个词")
        source.info = {
            withContext(NonCancellable) {
                staleInfoEntered.complete(Unit)
                staleInfoRelease.await()
                error("synthetic late failure")
            }
        }
        val first = assertNotNull(session.search())
        try {
            staleInfoEntered.await()
            source.page = { _, _ ->
                latestPageEntered.complete(Unit)
                latestPageRelease.await()
                listOf(item("current"))
            }
            source.info = { NewsPageInfo(1, 1) }
            val latest = assertNotNull(session.search())
            latestPageEntered.await()
            staleInfoRelease.complete(Unit)
            first.join()
            assertTrue(first.isCancelled)
            assertNotNull(session.state.value.loading)
            assertNull(session.state.value.failure)
            latestPageRelease.complete(Unit)
            latest.join()
            assertEquals(listOf("current"), session.state.value.snapshot?.items?.map(NewsItem::title))
            assertNull(session.state.value.loading)
        } finally {
            staleInfoRelease.complete(Unit)
            latestPageRelease.complete(Unit)
        }
    }

    @Test fun latePreparedCacheWriteIsDiscardedBeforeItsPhysicalCommit(): Unit = runBlocking {
        val oldWriteEntered = CompletableDeferred<Unit>()
        val releaseOldWrite = CompletableDeferred<Unit>()
        val source = Source(page = { _, _ -> listOf(item("old response")) })
        val storage = Cache(saved("saved", 80))
        storage.beforePrepare = { page ->
            if (page.items.single().title == "old response") withContext(NonCancellable) {
                oldWriteEntered.complete(Unit)
                releaseOldWrite.await()
            }
        }
        val session = session(source, storage)
        val stale = assertNotNull(session.start())
        try {
            oldWriteEntered.await()
            assertEquals(listOf("saved"), NewsFirstPageCacheCodec.decode(assertNotNull(storage.raw))?.items?.map(NewsItem::title))
            source.page = { _, _ -> listOf(item("new response")) }
            val current = assertNotNull(session.refresh())
            withTimeout(5_000) { current.join() }
            releaseOldWrite.complete(Unit)
            stale.join()

            assertTrue(stale.isCancelled)
            assertEquals(listOf("new response"), storage.committed)
            assertTrue("old response" in storage.discarded)
            assertEquals(listOf("new response"), NewsFirstPageCacheCodec.decode(assertNotNull(storage.raw))?.items?.map(NewsItem::title))
            assertEquals(listOf("new response"), session.state.value.snapshot?.items?.map(NewsItem::title))
        } finally {
            releaseOldWrite.complete(Unit)
        }
    }

    @Test fun cacheCommitFailureRetainsPreviousReadableCacheAndExposesExactRetry(): Unit = runBlocking {
        val previousRaw = saved("previous", 80)
        val storage = Cache(previousRaw).apply { failCommit = true }
        val session = session(Source(), storage)
        assertNotNull(session.start()).join()
        val result = session.awaitState { it.snapshot?.source == NewsFeedOrigin.CACHED }

        assertEquals(previousRaw, storage.raw)
        assertEquals(listOf("previous"), result.snapshot?.items?.map(NewsItem::title))
        assertEquals(NewsFeedFailureKind.CACHE_WRITE, result.failure?.kind)
        assertEquals(NewsFeedRequest("", 1, reset = true), result.failure?.request)
        storage.failCommit = false
        assertNotNull(session.retry()).join()
        assertEquals(NewsFeedOrigin.LIVE, session.state.value.snapshot?.source)
        assertNull(session.state.value.failure)
        assertEquals(listOf("default"), storage.committed)
    }

    @Test fun lateCacheReadCannotReplaceACommittedSearch(): Unit = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val storage = Cache(saved("stale cache", 80)).apply {
            beforeRead = {
                entered.complete(Unit)
                release.await()
            }
        }
        val source = Source(page = { query, _ ->
            if (query.isEmpty()) throw IllegalStateException("synthetic network failure")
            listOf(item(query))
        })
        val session = session(source, storage)
        assertNotNull(session.start()).join()
        try {
            entered.await()
            session.editInput("当前搜索")
            assertNotNull(session.search()).join()
            release.complete(Unit)
            session.awaitState { it.cacheStatus != NewsCacheStatus.READING }

            assertEquals("当前搜索", session.state.value.snapshot?.query)
            assertEquals(NewsFeedOrigin.LIVE, session.state.value.snapshot?.source)
            assertEquals(saved("stale cache", 80), storage.raw)
        } finally {
            release.complete(Unit)
        }
    }

    @Test fun lateCacheReadRemainsUsableAfterReturningFromAFailedSearch(): Unit = runBlocking {
        val reading = CompletableDeferred<Unit>()
        val releaseRead = CompletableDeferred<Unit>()
        val searching = CompletableDeferred<Unit>()
        val releaseSearch = CompletableDeferred<Unit>()
        val previousRaw = saved("saved homepage", 80)
        val storage = Cache(previousRaw).apply {
            beforeRead = {
                reading.complete(Unit)
                releaseRead.await()
            }
        }
        val source = Source(page = { query, _ ->
            if (query.isNotEmpty()) {
                searching.complete(Unit)
                releaseSearch.await()
            }
            error("synthetic offline")
        })
        val session = session(source, storage)
        try {
            assertNotNull(session.start()).join()
            reading.await()
            session.editInput("失败搜索")
            val search = assertNotNull(session.search())
            searching.await()
            releaseRead.complete(Unit)
            val readDuringSearch = session.awaitState { it.cacheStatus == NewsCacheStatus.AVAILABLE }
            assertNull(readDuringSearch.snapshot)
            assertEquals("失败搜索", readDuringSearch.requestedQuery)
            releaseSearch.complete(Unit)
            search.join()
            assertEquals(NewsFeedRequest("失败搜索", 1, reset = true), session.state.value.failure?.request)
            assertNull(session.state.value.snapshot)

            session.editInput("")
            assertNotNull(session.search()).join()
            val returned = session.awaitState { it.snapshot?.source == NewsFeedOrigin.CACHED }
            assertEquals(listOf("saved homepage"), returned.snapshot?.items?.map(NewsItem::title))
            assertEquals(80L, returned.snapshot?.updatedAt)
            assertEquals(NewsFeedRequest("", 1, reset = true), returned.failure?.request)
            assertFalse(returned.canLoadMore)
            assertEquals(previousRaw, storage.raw)
            assertTrue(storage.committed.isEmpty())
        } finally {
            releaseRead.complete(Unit)
            releaseSearch.complete(Unit)
        }
    }

    @Test fun cacheReadFailureIsDistinctRetryableAndDoesNotBlockNetwork(): Unit = runBlocking {
        val storage = Cache(saved("previous", 80)).apply { failRead = true }
        val source = Source(page = { _, _ -> throw IllegalStateException("synthetic network failure") })
        val session = session(source, storage)
        assertNotNull(session.start()).join()
        assertEquals(NewsCacheStatus.READ_FAILED, session.awaitState { it.cacheStatus == NewsCacheStatus.READ_FAILED }.cacheStatus)
        assertEquals(NewsFeedFailureKind.PAGE, session.state.value.failure?.kind)
        storage.failRead = false
        assertNotNull(session.retryCacheRead()).join()
        assertEquals(NewsCacheStatus.AVAILABLE, session.state.value.cacheStatus)
        assertEquals(listOf("previous"), session.state.value.snapshot?.items?.map(NewsItem::title))
        assertEquals(NewsFeedFailureKind.PAGE, session.state.value.failure?.kind)

        val failedReading = Cache().apply { failRead = true }
        val live = session(Source(), failedReading)
        assertNotNull(live.start()).join()
        assertEquals(NewsFeedOrigin.LIVE, live.state.value.snapshot?.source)
        assertNull(live.state.value.failure)
    }

    @Test fun missingAndDamagedCacheStayDistinctAndDoNotRewriteRawOnRead(): Unit = runBlocking {
        val damaged = """{"cachedAt":2,"items":{}}"""
        val source = Source(page = { _, _ -> throw IllegalStateException("synthetic offline") })
        for ((existing, status) in listOf(null to NewsCacheStatus.MISS, damaged to NewsCacheStatus.CORRUPT)) {
            val storage = Cache(existing)
            val session = session(source, storage)
            assertNotNull(session.start()).join()
            session.awaitState { it.cacheStatus == status }
            assertNull(session.state.value.snapshot)
            assertEquals(existing, storage.raw)
            assertTrue(storage.committed.isEmpty())
        }
    }

    @Test fun oversizedLocalRecordIsCorruptAndRemainsOnDisk(): Unit = runBlocking {
        val previousRaw = saved("fixture placeholder", 80)
        val storage = Cache(previousRaw).apply { beforeRead = { throw NewsCacheTooLarge() } }
        val source = Source(page = { _, _ -> error("synthetic offline") })
        val session = session(source, storage)
        assertNotNull(session.start()).join()
        val state = session.awaitState { it.cacheStatus == NewsCacheStatus.CORRUPT }

        assertNull(state.snapshot)
        assertEquals(NewsFeedFailureKind.PAGE, state.failure?.kind)
        assertEquals(previousRaw, storage.raw)
        assertTrue(storage.committed.isEmpty())
    }

    @Test fun oversizedRawSourceRetainsCommittedHomepageAndCache(): Unit = runBlocking {
        val source = Source()
        val storage = Cache()
        val session = session(source, storage)
        assertNotNull(session.start()).join()
        val previous = assertNotNull(session.state.value.snapshot)
        val previousRaw = assertNotNull(storage.raw)
        // Three UTF-8 bytes per character. The in-memory string fits the input character budget.
        val details = "文".repeat(NEWS_FIRST_PAGE_CACHE_MAX_BYTES / 3 + 1)
        source.page = { _, _ -> listOf(item("large").copy(sourceContent = NewsSourceContent("", listOf(details)))) }
        assertNotNull(session.refresh()).join()
        assertEquals(NewsFeedFailureKind.CACHE_WRITE, session.state.value.failure?.kind)
        assertEquals(previous, session.state.value.snapshot)
        assertEquals(previousRaw, storage.raw)
        assertEquals(listOf("default"), storage.committed)
    }

    @Test fun appParentCancellationIsNotAnErrorAndDoesNotCommitStagedWrites(): Unit = runBlocking {
        val parent = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext[Job]))
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val previousRaw = saved("previous", 80)
        val storage = Cache(previousRaw).apply {
            beforePrepare = {
                withContext(NonCancellable) {
                    entered.complete(Unit)
                    release.await()
                }
            }
        }
        try {
            val session = parent.session(Source(), storage)
            val job = assertNotNull(session.start())
            entered.await()
            parent.cancel(CancellationException("host ended"))
            release.complete(Unit)
            job.join()
            assertTrue(job.isCancelled)
            assertNull(session.state.value.failure)
            assertEquals(previousRaw, storage.raw)
            assertTrue(storage.committed.isEmpty())
            assertTrue("default" in storage.discarded)
        } finally {
            release.complete(Unit)
            parent.cancel()
        }
    }

    private fun CoroutineScope.session(source: Source, storage: Cache) =
        NewsFeedSession(this, source, storage) { 100L }

    private suspend fun NewsFeedSession.awaitState(predicate: (NewsFeedState) -> Boolean) =
        withTimeout(5_000) { state.first(predicate) }

    private fun saved(title: String, time: Long) =
        NewsFirstPageCacheCodec.encode(NewsFirstPageCache(time, listOf(item(title))))

    private class Source(
        var page: suspend (query: String, page: Int) -> List<NewsItem> = { _, _ -> listOf(item("default")) },
        var info: suspend (query: String) -> NewsPageInfo = { NewsPageInfo(2, 2) },
    ) : NewsFeedSource {
        val pages = mutableListOf<Pair<String, Int>>()
        val infos = mutableListOf<String>()

        override suspend fun fetchPage(query: String, page: Int): List<NewsItem> {
            pages += query to page
            return this.page(query, page)
        }

        override suspend fun fetchPageInfo(query: String): NewsPageInfo {
            infos += query
            return info(query)
        }
    }

    private class Cache(var raw: String? = null) : NewsCacheStorage {
        var failRead = false
        var failCommit = false
        var beforeRead: suspend () -> Unit = {}
        var beforePrepare: suspend (NewsFirstPageCache) -> Unit = {}
        val committed = mutableListOf<String>()
        val discarded = mutableListOf<String>()

        override suspend fun readCache(): String? {
            if (failRead) error("synthetic cache read failure")
            val observed = raw
            beforeRead()
            return observed
        }

        override suspend fun prepareWrite(raw: String): NewsCacheWrite {
            if (raw.encodeToByteArray().size > NEWS_FIRST_PAGE_CACHE_MAX_BYTES) throw NewsCacheTooLarge()
            val page = assertNotNull(NewsFirstPageCacheCodec.decode(raw))
            val title = page.items.firstOrNull()?.title.orEmpty()
            beforePrepare(page)
            return object : NewsCacheWrite {
                override fun commit() {
                    if (failCommit) error("synthetic cache commit failure")
                    this@Cache.raw = raw
                    committed += title
                }

                override suspend fun discard() {
                    discarded += title
                }
            }
        }
    }

    private companion object {
        fun item(title: String, postId: String = title, link: String = "https://example.test/news") = NewsItem(
            title = title,
            tag = "",
            author = "",
            summary = "",
            imageUrls = emptyList(),
            link = link,
            pubDate = "",
            postId = postId,
        )
    }
}
