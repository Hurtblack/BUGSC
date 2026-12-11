package com.euedrc.bugsc.client

import androidx.compose.foundation.lazy.LazyListState
import com.euedrc.bugsc.news.NewsCacheStorage
import com.euedrc.bugsc.news.NewsCacheWrite
import com.euedrc.bugsc.news.NewsFeedFailure
import com.euedrc.bugsc.news.NewsFeedFailureKind
import com.euedrc.bugsc.news.NewsFeedRequest
import com.euedrc.bugsc.news.NewsFeedSession
import com.euedrc.bugsc.news.NewsFeedSource
import com.euedrc.bugsc.news.NewsFetchError
import com.euedrc.bugsc.news.NewsFetchException
import com.euedrc.bugsc.news.NewsItem
import com.euedrc.bugsc.news.NewsPageInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NewsVerificationOwnerTest {
    @Test fun remountReusesOneSurfaceAndStaleTicketsNeverAllocate(): Unit = runBlocking {
        val session = session(Source().apply { pageResult = { _, _ -> challenge() } })
        val owner = NewsVerificationOwner(this, session)
        val failure = session.failSearch("资讯")
        val first = assertNotNull(owner.open(failure))
        var firstCloses = 0
        val surface = assertNotNull(owner.acquireSurface(first) {
            NewsVerificationSurface {
                firstCloses++
                assertFalse(owner.isCurrent(first))
                owner.updateStatus(first, NewsVerificationStatus.Failed)
                owner.cancel(first)
            }
        })
        assertSame(surface, owner.acquireSurface(first) { error("Second allocation during one opening") })
        val next = assertNotNull(owner.open(failure))
        assertEquals(1, firstCloses)
        assertEquals(NewsVerificationStatus.Loading, owner.status)
        assertNull(owner.acquireSurface(first) { error("Stale allocation") })

        var nextCloses = 0
        owner.acquireSurface(next) { NewsVerificationSurface { nextCloses++ } }
        owner.cancel(first)
        assertEquals(0, nextCloses)
        owner.cancel(next)
        owner.invalidate()
        assertEquals(1, nextCloses)
        assertNull(owner.acquireSurface(next) { error("Allocation after cancel") })
    }

    @Test fun retryClosesSurfaceBeforeCallingOriginalSourceAndIgnoresLateCallbacks(): Unit = runBlocking {
        val source = Source().apply { pageResult = { _, _ -> challenge() } }
        val session = session(source)
        val owner = NewsVerificationOwner(this, session)
        val failure = session.failSearch("资讯")
        val ticket = assertNotNull(owner.open(failure))
        var closes = 0
        owner.acquireSurface(ticket) {
            NewsVerificationSurface {
                closes++
                assertSame(failure, session.state.value.failure)
                assertNull(owner.attempt)
                assertNull(owner.retry(ticket))
            }
        }
        assertNotNull(owner.retry(ticket)).join()
        owner.updateStatus(ticket, NewsVerificationStatus.Loaded)
        owner.invalidate()
        assertEquals(1, closes)
        assertNull(owner.status)
        assertNotSame(failure, session.state.value.failure)
        assertEquals(List(2) { "资讯" to 1 }, source.pages)
    }

    @Test fun cancellingTheHostScopeReleasesItsSurfaceExactlyOnce(): Unit = runBlocking {
        val session = session(Source().apply { pageResult = { _, _ -> challenge() } })
        val hostJob = Job(coroutineContext[Job])
        val owner = NewsVerificationOwner(CoroutineScope(coroutineContext + hostJob), session)
        val ticket = assertNotNull(owner.open(session.failSearch("资讯")))
        var closes = 0
        try {
            owner.acquireSurface(ticket) { NewsVerificationSurface { closes++ } }
        } finally {
            hostJob.cancel()
        }
        hostJob.join()
        assertEquals(1, closes)
        assertNull(owner.attempt)
        owner.invalidate()
        assertEquals(1, closes)
        assertNull(owner.acquireSurface(ticket) { error("Disposed host allocation") })
    }

    @Test fun feedCommandsReleaseVerificationBeforeSubmittingEvenWhenTheNextFailureIsEqual(): Unit = runBlocking {
        val session = session(Source().apply { pageResult = { _, _ -> challenge() } })
        val verification = NewsVerificationOwner(this, session)
        val feed = NewsFeedOwner(session, LazyListState(), NewsImageLoader(), NewsGalleryActivity(),
            reader = NewsReaderOwner(this), original = NewsOriginalLink(this), verification = verification)
        session.failSearch("资讯")
        for (command in listOf(feed::search, feed::refresh, feed::retry, feed::loadMore)) {
            val failure = assertNotNull(session.state.value.failure)
            val ticket = assertNotNull(verification.open(failure))
            var closes = 0
            verification.acquireSurface(ticket) {
                NewsVerificationSurface {
                    closes++
                    assertSame(failure, session.state.value.failure)
                    assertNull(verification.attempt)
                }
            }
            val submitted = command()
            assertEquals(1, closes)
            assertNull(verification.attempt)
            submitted?.join()
            assertEquals(failure, session.state.value.failure)
            if (submitted != null) assertNotSame(failure, session.state.value.failure)
            assertNull(verification.retry(ticket))
        }
    }

    @Test fun openingLoadingAndCancellingArePassive(): Unit = runBlocking {
        val source = Source().apply { pageResult = { _, _ -> challenge() } }
        val session = session(source)
        val owner = NewsVerificationOwner(this, session)
        val failure = session.failSearch("资讯")
        val beforeOpen = session.state.value

        val ticket = assertNotNull(owner.open(failure))
        assertSame(ticket, owner.attempt)
        assertEquals(NewsVerificationStatus.Loading, owner.status)
        owner.updateStatus(ticket, NewsVerificationStatus.Loaded)
        assertEquals(NewsVerificationStatus.Loaded, owner.status)
        owner.updateStatus(ticket, NewsVerificationStatus.Failed)
        assertEquals(NewsVerificationStatus.Failed, owner.status)
        owner.updateStatus(ticket, NewsVerificationStatus.Blocked)
        assertEquals(NewsVerificationStatus.Blocked, owner.status)

        owner.cancel(ticket)
        assertNull(owner.attempt)
        assertNull(owner.status)
        assertFalse(owner.isCurrent(ticket))
        assertNull(owner.retry(ticket))
        assertSame(beforeOpen, session.state.value)
        assertEquals(listOf("资讯" to 1), source.pages)
        assertTrue(source.infos.isEmpty())
    }

    @Test fun displayedEqualFailureBindsToTheCurrentInstanceOnExplicitOpen(): Unit = runBlocking {
        val source = Source().apply { pageResult = { _, _ -> challenge() } }
        val session = session(source)
        val owner = NewsVerificationOwner(this, session)
        val displayed = session.failSearch("同一查询")
        val staleTicket = assertNotNull(owner.open(displayed))
        val current = session.failSearch("同一查询")
        assertEquals(displayed, current)
        assertNotSame(displayed, current)

        assertFalse(owner.isCurrent(staleTicket))
        owner.updateStatus(staleTicket, NewsVerificationStatus.Loaded)
        assertEquals(NewsVerificationStatus.Loading, owner.status)
        assertNull(owner.retry(staleTicket))
        assertEquals(2, source.pages.size)

        val currentTicket = assertNotNull(owner.open(displayed))
        assertTrue(owner.isCurrent(currentTicket))
        assertNotNull(owner.retry(currentTicket)).join()
        assertEquals(List(3) { "同一查询" to 1 }, source.pages)
        assertNull(owner.attempt)
        assertEquals(NewsFetchError.Verification, session.state.value.failure?.fetchError)
    }

    @Test fun openingRequiresACurrentMatchingVerificationFailure(): Unit = runBlocking {
        val source = Source().apply { pageResult = { _, _ -> challenge() } }
        val session = session(source)
        val owner = NewsVerificationOwner(this, session)
        val previous = session.failSearch("旧查询")
        val current = session.failSearch("当前查询")
        val currentTicket = assertNotNull(owner.open(current))

        assertNull(owner.open(previous))
        assertNull(owner.open(current.copy(kind = NewsFeedFailureKind.PAGE_INFO)))
        assertNull(owner.open(current.copy(fetchError = NewsFetchError.Timeout)))
        assertSame(currentTicket, owner.attempt)

        source.pageResult = { _, _ -> throw NewsFetchException(NewsFetchError.HttpStatus(403)) }
        val ordinaryFailure = session.failSearch("当前查询")
        assertNull(owner.open(ordinaryFailure))
        assertNull(owner.retry(currentTicket))
        assertEquals(listOf("旧查询" to 1, "当前查询" to 1, "当前查询" to 1), source.pages)
    }

    @Test fun reopeningAndInvalidatingRejectObsoleteCallbacks(): Unit = runBlocking {
        val source = Source().apply { pageResult = { _, _ -> challenge() } }
        val session = session(source)
        val owner = NewsVerificationOwner(this, session)
        val failure = session.failSearch("资讯")
        val previous = assertNotNull(owner.open(failure))
        owner.updateStatus(previous, NewsVerificationStatus.Failed)
        val current = assertNotNull(owner.open(failure))
        assertNotSame(previous, current)

        owner.updateStatus(previous, NewsVerificationStatus.Blocked)
        owner.cancel(previous)
        assertNull(owner.retry(previous))
        assertSame(current, owner.attempt)
        assertEquals(NewsVerificationStatus.Loading, owner.status)

        owner.invalidate()
        owner.updateStatus(current, NewsVerificationStatus.Loaded)
        owner.cancel(current)
        assertNull(owner.retry(current))
        assertNull(owner.attempt)
        assertNull(owner.status)
        assertEquals(listOf("资讯" to 1), source.pages)
    }

    @Test fun retryConsumesTheTicketBeforeReplayingTheExactAppendRequest(): Unit = runBlocking {
        val source = Source()
        val session = session(source)
        val owner = NewsVerificationOwner(this, session)
        session.editInput("  原查询  ")
        assertNotNull(session.search()).join()
        val previous = assertNotNull(session.state.value.snapshot)
        source.pageResult = { _, _ -> challenge() }
        assertNotNull(session.loadMore()).join()
        val failure = assertNotNull(session.state.value.failure)
        assertEquals(NewsFeedRequest("原查询", 2, reset = false), failure.request)
        val ticket = assertNotNull(owner.open(failure))
        session.editInput("新草稿")

        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        source.pageResult = { _, page ->
            entered.complete(Unit)
            release.await()
            listOf(item("page $page"))
        }
        val retry = assertNotNull(owner.retry(ticket))
        try {
            assertNull(owner.attempt)
            assertNull(owner.retry(ticket))
            withTimeout(5_000) { entered.await() }
            assertEquals(failure.request, session.state.value.loading)
            assertSame(previous, session.state.value.snapshot)
            assertEquals("新草稿", session.state.value.input)
            assertEquals(listOf("原查询" to 1, "原查询" to 2, "原查询" to 2), source.pages)
            assertEquals(listOf("原查询"), source.infos)
        } finally {
            release.complete(Unit)
        }
        retry.join()
        assertNull(session.state.value.failure)
        assertEquals(listOf("page 1", "page 2"), session.state.value.snapshot?.items?.map(NewsItem::title))
        assertNull(owner.retry(ticket))
    }

    @Test fun newerSubmissionBecomesAuthoritativeWhileItIsStillLoading(): Unit = runBlocking {
        val source = Source().apply { pageResult = { _, _ -> challenge() } }
        val session = session(source)
        val owner = NewsVerificationOwner(this, session)
        val failure = session.failSearch("旧查询")
        val ticket = assertNotNull(owner.open(failure))
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        source.pageResult = { query, _ ->
            entered.complete(Unit)
            release.await()
            listOf(item(query))
        }
        session.editInput("新查询")
        val newRequest = assertNotNull(session.search())
        try {
            withTimeout(5_000) { entered.await() }
            assertNull(owner.open(failure))
            assertFalse(owner.isCurrent(ticket))
            assertNull(owner.retry(ticket))
            assertEquals(NewsFeedRequest("新查询", 1, reset = true), session.state.value.loading)
            assertEquals(listOf("旧查询" to 1, "新查询" to 1), source.pages)
        } finally {
            release.complete(Unit)
        }
        newRequest.join()
        assertEquals("新查询", session.state.value.snapshot?.query)
    }

    @Test fun cancelledOwnerScopeRejectsOpenStatusAndRetry(): Unit = runBlocking {
        val source = Source().apply { pageResult = { _, _ -> challenge() } }
        val session = session(source)
        val scope = CoroutineScope(coroutineContext + Job(coroutineContext[Job]))
        val owner = NewsVerificationOwner(scope, session)
        try {
            val failure = session.failSearch("资讯")
            val ticket = assertNotNull(owner.open(failure))
            scope.cancel()

            assertNull(owner.open(failure))
            assertFalse(owner.isCurrent(ticket))
            owner.updateStatus(ticket, NewsVerificationStatus.Loaded)
            assertEquals(NewsVerificationStatus.Loading, owner.status)
            assertNull(owner.retry(ticket))
            assertSame(failure, session.state.value.failure)
            assertEquals(listOf("资讯" to 1), source.pages)
        } finally {
            scope.cancel()
        }
    }

    private fun CoroutineScope.session(source: Source) = NewsFeedSession(this, source, unusedCache) { 100L }

    private suspend fun NewsFeedSession.failSearch(query: String): NewsFeedFailure {
        editInput(query)
        assertNotNull(search()).join()
        return assertNotNull(state.value.failure)
    }

    private class Source : NewsFeedSource {
        var pageResult: suspend (String, Int) -> List<NewsItem> = { _, page -> listOf(item("page $page")) }
        val pages = mutableListOf<Pair<String, Int>>()
        val infos = mutableListOf<String>()

        override suspend fun fetchPage(query: String, page: Int): List<NewsItem> {
            pages += query to page
            return pageResult(query, page)
        }

        override suspend fun fetchPageInfo(query: String): NewsPageInfo {
            infos += query
            return NewsPageInfo(2, 2)
        }
    }

    private companion object {
        val unusedCache = object : NewsCacheStorage {
            override suspend fun readCache(): String? = null
            override suspend fun prepareWrite(raw: String): NewsCacheWrite = error("Unexpected cache write")
        }

        fun challenge(): Nothing = throw NewsFetchException(NewsFetchError.Verification)

        fun item(title: String) = NewsItem(
            title = title,
            tag = "",
            author = "",
            summary = "",
            imageUrls = emptyList(),
            link = "https://example.test/news",
            pubDate = "",
            postId = title,
        )
    }
}
