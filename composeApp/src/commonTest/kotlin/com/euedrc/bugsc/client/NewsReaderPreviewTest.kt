package com.euedrc.bugsc.client

import androidx.compose.foundation.lazy.LazyListState
import com.euedrc.bugsc.news.NewsCacheStorage
import com.euedrc.bugsc.news.NewsContentBlock
import com.euedrc.bugsc.news.NewsContentDocument
import com.euedrc.bugsc.news.NewsContentKind
import com.euedrc.bugsc.news.NewsFeedSession
import com.euedrc.bugsc.news.NewsFeedSource
import com.euedrc.bugsc.news.NewsItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame

internal fun unopenedNewsFeedSession(scope: CoroutineScope) = NewsFeedSession(scope,
    object : NewsFeedSource {
        override suspend fun fetchPage(query: String, page: Int): Nothing = error("Unexpected feed request")
        override suspend fun fetchPageInfo(query: String): Nothing = error("Unexpected feed request")
    },
    object : NewsCacheStorage {
        override suspend fun readCache(): Nothing = error("Unexpected cache read")
        override suspend fun prepareWrite(raw: String): Nothing = error("Unexpected cache write")
    },
) { 0L }

class NewsReaderPreviewTest {
    @Test fun ninthOccurrenceOpensEvenForRepeatedUrlAndPreviewCloseRestoresOpeningTextLine() = runBlocking {
        val photos = (0 until 10).map {
            NewsContentBlock.Image("image-$it", "https://example.test/${if (it == 8) 2 else it}.png", "")
        }
        val paragraph = NewsContentBlock.Text("anchor", "text above ninth image")
        val doc = NewsContentDocument(NewsContentKind.DETAILS, photos.take(8) + paragraph + photos.drop(8), false)
        val reader = NewsReaderOwner(this) { doc }
        val session = unopenedNewsFeedSession(this)
        val owner = NewsFeedOwner(session, LazyListState(), NewsImageLoader(), NewsGalleryActivity(),
            reader = reader, original = NewsOriginalLink(this) { error("Unexpected navigation") },
            verification = NewsVerificationOwner(this, session))
        val item = NewsItem("title", "", "", "summary", photos.take(8).map { it.url }, "", "", "fixture")
        val card = owner.gallery.card(item.identity, 8)
        card.manualSelect(2)
        owner.openPreview(item, item.imageUrls, card.index)
        owner.gallery.selectPreview(5)
        owner.closePreview()
        assertEquals(item.identity, assertIs<NewsPreviewOrigin.List>(owner.pendingReturn).articleId)
        assertNull(reader.article)
        owner.restorePreviewOrigin(listOf(item), owner.listState.layoutInfo.viewportSize, 100, 40)

        reader.open(item).join()
        val ready = assertIs<NewsReaderBody.Ready>(reader.body)
        val anchor = NewsReaderAnchor.Text("anchor", 5, 3)
        reader.savePosition(ready, NewsReaderAnchor.Image("image-2", 0))
        owner.openReaderPreview(ready, "image-8", anchor)
        val preview = requireNotNull(owner.gallery.preview)
        assertEquals(photos.map { it.url }, preview.urls)
        assertEquals(8, preview.index)
        owner.gallery.selectPreview(9)
        assertEquals(9, owner.gallery.preview!!.index)
        owner.closePreview()
        assertSame(ready, reader.body)
        assertEquals(anchor, reader.position)
        assertNull(owner.pendingReturn)
        assertEquals(2, card.index)
    }
}
