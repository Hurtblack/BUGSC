package com.euedrc.bugsc.client

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NewsGalleryTest {
    private var now = 0L

    @Test fun slowArticleImagesDoNotLoseTheirPageBeforeTheyCanBeDisplayed() {
        val card = NewsCarousel(2) { now }
        card.setVisible(true)
        repeat(2) { page ->
            val requestStarted = now
            // The fixture returns this page's image after six seconds of simulated time.
            now = requestStarted + 4_001
            card.tick()
            assertEquals(page, card.index, "Changing pages here cancels the still-loading image")
            now = requestStarted + 6_000
            card.showResult(page, Any())
            assertEquals(now + 4_000, card.deadlineMillis)
            assertEquals(page, card.index)
            now += 4_000
            card.tick()
        }
    }

    @Test fun failedImageHasAFullRetryWindowAndRetryPausesTheTimer() {
        val card = NewsCarousel(2) { now }
        card.setVisible(true)
        val failure = Any()
        now = 6_500
        card.showResult(0, failure)
        assertEquals(10_500L, card.deadlineMillis)
        now = 10_400
        card.hideResult(failure)
        now = 24_000
        card.tick()
        assertEquals(0, card.index)
        val retryResult = Any()
        card.showResult(0, retryResult)
        card.hideResult(failure)
        assertEquals(28_000L, card.deadlineMillis)
        now = 28_000
        card.tick()
        assertEquals(1, card.index)
        assertNull(card.deadlineMillis)
    }

    @Test fun manualSelectionDoesNotWaitForAnUnfinishedPage() {
        val card = NewsCarousel(2) { now }
        card.setVisible(true)
        card.manualSelect(1)
        now = 20_000
        card.tick()
        assertEquals(1, card.index)
        val visible = Any()
        card.showResult(1, visible)
        assertEquals(28_000L, card.deadlineMillis)
        card.setVisible(false)
        card.hideResult(visible)
        card.setVisible(true)
        assertNull(card.deadlineMillis)
    }

    @Test fun zeroAndOneImageNeverStartATimer() {
        for (count in 0..1) {
            val card = NewsCarousel(count) { now }
            card.setVisible(true)
            if (count == 1) card.showResult(0, Any())
            assertNull(card.deadlineMillis)
            now += 100_000
            card.tick()
            assertEquals(0, card.index)
        }
    }

    @Test fun automaticAdvanceUsesFourSecondBoundariesAndNeverCatchesUp() {
        val card = NewsCarousel(3) { now }
        card.setVisible(true)
        card.showResult(card.index, Any())
        now = 3_999
        card.tick()
        assertEquals(0, card.index)
        now = 4_000
        card.tick()
        assertEquals(1, card.index)
        card.showResult(1, Any())
        now = 44_000
        card.tick()
        card.tick()
        assertEquals(2, card.index)
        card.showResult(2, Any())
        assertEquals(48_000L, card.deadlineMillis)
        now = 48_000
        card.tick()
        assertEquals(0, card.index)
    }

    @Test fun manualNavigationRestartsEightSecondDeferralAndHeldDragPauses() {
        val card = NewsCarousel(4) { now }
        card.setVisible(true)
        card.showResult(card.index, Any())
        now = 3_999
        card.manualSelect(2)
        card.showResult(2, Any())
        now = 11_998
        card.tick()
        assertEquals(2, card.index)
        card.beginDrag()
        now = 30_000
        card.tick()
        assertEquals(2, card.index)
        assertNull(card.deadlineMillis)
        card.endDrag(1)
        card.showResult(1, Any())
        now = 37_999
        card.tick()
        assertEquals(1, card.index)
        card.manualSelect(3)
        card.showResult(3, Any())
        now = 45_998
        card.tick()
        assertEquals(3, card.index)
        now = 45_999
        card.tick()
        assertEquals(0, card.index)
        card.showResult(0, Any())
        assertEquals(49_999L, card.deadlineMillis)
    }

    @Test fun returningToAVisibleCardStartsAFreshDeadlineFromItsRetainedIndex() {
        val card = NewsCarousel(3) { now }
        card.setVisible(true)
        card.manualSelect(1)
        card.beginDrag()
        card.setVisible(false)
        now = 120_000
        card.tick()
        assertNull(card.deadlineMillis)
        assertEquals(1, card.index)
        card.setVisible(true)
        card.showResult(card.index, Any())
        now += 3_999
        card.setVisible(true)
        card.tick()
        assertEquals(1, card.index)
        now++
        card.tick()
        assertEquals(2, card.index)
    }

    @Test fun previewFreezesClickedSequenceAndMovesIndependentlyOfArticleCard() {
        val gallery = NewsGalleryState()
        val originals = (1..10).map { "image-$it" }.toMutableList()
        val urls = newsCardImages(originals)
        assertEquals(originals.take(8), urls)
        val card = gallery.card("article-id", urls.size)
        card.setVisible(true)
        card.manualSelect(5)
        gallery.openPreview("article-id", "文章标题", urls, card.index)
        originals.clear()
        assertEquals("image-6", gallery.preview!!.urls[gallery.preview!!.index])
        gallery.selectPreview(7)
        assertEquals("image-8", gallery.preview!!.urls[gallery.preview!!.index])
        assertEquals(5, gallery.card("article-id", 8).index)
        assertEquals(0, gallery.card("another-article", 8).index)
        gallery.closePreview()
        assertNull(gallery.preview)
        assertEquals(5, gallery.card("article-id", 8).index)

        val mutableSource = mutableListOf("first", "second")
        gallery.openPreview("article-id", "文章标题", mutableSource, 1)
        mutableSource.clear()
        assertEquals(listOf("first", "second"), gallery.preview!!.urls)
        gallery.closePreview()
        gallery.openPreview("empty", "无附图", emptyList(), 0)
        assertNull(gallery.preview)
    }
}
