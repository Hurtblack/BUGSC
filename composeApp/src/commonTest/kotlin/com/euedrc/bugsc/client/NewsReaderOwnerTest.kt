package com.euedrc.bugsc.client

import com.euedrc.bugsc.news.NewsContentBlock
import com.euedrc.bugsc.news.NewsContentDocument
import com.euedrc.bugsc.news.NewsContentKind
import com.euedrc.bugsc.news.NewsContentLimit
import com.euedrc.bugsc.news.NewsContentLimitException
import com.euedrc.bugsc.news.NewsItem
import com.euedrc.bugsc.news.NewsSourceContent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NewsReaderOwnerTest {
    private val item = NewsItem("title", "tag", "author", "summary", listOf("cover"),
        "HTTPS://Example.test/%2fA?sig=%2B&a=1&a=2#Original", "date", "42",
        NewsSourceContent(" \n<p> raw &amp; </p> ", listOf("<h2>body</h2>", "<script>x</script>")))

    private fun doc(text: String) = NewsContentDocument(NewsContentKind.DETAILS,
        listOf(NewsContentBlock.Text("p", text)), false)

    @Test fun retryUsesTheFrozenOpeningSnapshotEvenAfterTheSameFeedIdentityChanges() = runBlocking {
        val images = item.imageUrls.toMutableList()
        val details = item.sourceContent!!.detailedDescription.toMutableList()
        val feed = mutableListOf(item.copy(imageUrls = images,
            sourceContent = item.sourceContent!!.copy(detailedDescription = details)))
        var first: NewsItem? = null
        var calls = 0
        val owner = NewsReaderOwner(this) { opened ->
            when (++calls) {
                1 -> {
                    first = opened
                    throw NewsContentLimitException(NewsContentLimit.DEPTH)
                }
                2 -> assertSame(first, opened)
                3 -> {
                    assertNotSame(first, opened)
                    assertEquals("refresh", opened.title)
                    assertEquals("https://example.test/changed", opened.link)
                }
                else -> throw AssertionError("Unexpected projection call $calls")
            }
            doc(opened.title)
        }
        try {
            withTimeout(10_000) {
                val attempt = owner.open(feed.single())
                details.clear()
                images[0] = "other"
                feed[0] = item.copy(title = "refresh", link = "https://example.test/changed")
                attempt.join()
                assertEquals(NewsContentLimit.DEPTH, assertIs<NewsReaderBody.Failed>(owner.body).limit)
                assertEquals(item, owner.article)
                assertEquals(item, first)
                owner.retry()!!.join()
                val ready = assertIs<NewsReaderBody.Ready>(owner.body)
                assertEquals(item.title, assertIs<NewsReaderPiece.Text>(ready.index.pieces.single()).visibleText())
                val anchor = NewsReaderAnchor.Text("p", 2, 17)
                owner.savePosition(ready, anchor)
                assertEquals(anchor, owner.position)
                owner.open(feed.single()).join()
                owner.savePosition(ready, anchor)
                assertNull(owner.position)
                assertEquals("refresh", owner.article!!.title)
                owner.close()
                assertNull(owner.article)
                assertNull(owner.position)
                assertEquals(NewsReaderBody.Closed, owner.body)
                assertNull(owner.retry())
            }
        } finally {
            owner.close()
        }
    }

    @Test fun bodyRetainsDetailsSummaryEmptyAndTheEmbeddedOmissionSignal() = runBlocking {
        val owner = NewsReaderOwner(this)
        try {
            withTimeout(10_000) {
                for ((source, kind) in listOf(item to NewsContentKind.DETAILS,
                    item.copy(sourceContent = null) to NewsContentKind.SUMMARY,
                    item.copy(sourceContent = null, summary = "") to NewsContentKind.EMPTY)) {
                    owner.open(source).join()
                    val ready = assertIs<NewsReaderBody.Ready>(owner.body)
                    assertEquals(kind, ready.document.kind)
                    assertEquals(kind == NewsContentKind.DETAILS, ready.document.omittedEmbeddedContent)
                }
            }
        } finally {
            owner.close()
        }
    }

    @Test fun replacementCannotBeOverwrittenByACancelledSuccessOrFailure() = runBlocking {
        for (fail in listOf(true, false)) {
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val owner = NewsReaderOwner(this) { article ->
                if (article.title == "title") {
                    entered.complete(Unit)
                    withContext(NonCancellable) { release.await() }
                    if (fail) error("old private payload")
                }
                doc(article.title)
            }
            var old: Job? = null
            try {
                withTimeout(10_000) {
                    old = owner.open(item)
                    entered.await()
                    assertEquals(NewsReaderBody.Loading, owner.body)
                    owner.open(item.copy(title = "new")).join()
                    assertTrue(old!!.isCancelled)
                    val ready = assertIs<NewsReaderBody.Ready>(owner.body)
                    release.complete(Unit)
                    old!!.join()
                    assertSame(ready, owner.body)
                    assertEquals("new", owner.article!!.title)
                }
            } finally {
                release.complete(Unit)
                owner.close()
                withTimeout(10_000) { old?.join() }
            }
        }
    }

    @Test fun closeAndParentCancellationSuppressLateProjectionOutcomes() = runBlocking {
        for (close in listOf(true, false)) {
            val parent = Job(currentCoroutineContext()[Job])
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val owner = NewsReaderOwner(CoroutineScope(currentCoroutineContext() + parent)) {
                entered.complete(Unit)
                withContext(NonCancellable) { release.await() }
                error("sensitive source text")
            }
            val attempt = owner.open(item)
            try {
                withTimeout(10_000) {
                    entered.await()
                    if (close) owner.close() else parent.cancel()
                    assertTrue(attempt.isCancelled)
                    release.complete(Unit)
                    attempt.join()
                    if (close) assertEquals(NewsReaderBody.Closed, owner.body)
                    else assertEquals(NewsReaderBody.Loading, owner.body)
                }
            } finally {
                release.complete(Unit)
                parent.cancel()
                owner.close()
                withTimeout(10_000) { attempt.join() }
            }
        }
    }

    @Test fun unexpectedErrorsExposeOnlyTheLocalRetryState() = runBlocking {
        val owner = NewsReaderOwner(this) { error("signed private URL or source body") }
        try {
            withTimeout(10_000) { owner.open(item).join() }
            val failure = assertIs<NewsReaderBody.Failed>(owner.body)
            assertNull(failure.limit)
            assertTrue("signed" !in failure.toString())
        } finally {
            owner.close()
        }
    }
}
