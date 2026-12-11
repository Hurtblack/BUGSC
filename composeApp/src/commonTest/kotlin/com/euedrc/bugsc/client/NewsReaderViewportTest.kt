package com.euedrc.bugsc.client

import com.euedrc.bugsc.news.NewsContentBlock
import com.euedrc.bugsc.news.NewsContentDocument
import com.euedrc.bugsc.news.NewsContentKind
import com.euedrc.bugsc.news.NewsItem
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class NewsReaderViewportTest {
    private val article = NewsItem("reader", "", "", "", emptyList(), "", "", "fixture")
    private val document = NewsContentDocument(NewsContentKind.DETAILS, listOf(
        NewsContentBlock.Text("paragraph", "a".repeat(3500)),
        NewsContentBlock.Image("photo", "https://example.test/photo", ""),
    ), false)

    // Synthetic measured lines have deliberately different UTF-16 lengths and pixel heights.
    private class Lines(
        override val widthPx: Int,
        private val starts: List<Int>,
        private val tops: List<Int>,
    ) : NewsReaderTextLines {
        override fun lineAtY(y: Int) = tops.dropLast(1).indexOfLast { it <= y }.coerceAtLeast(0)
        override fun lineAtOffset(offset: Int) = starts.indexOfLast { it <= offset }.coerceAtLeast(0)
        override fun start(line: Int) = starts[line]
        override fun top(line: Int) = tops[line]
        override fun bottom(line: Int) = tops[line + 1]
    }

    @Test fun reflowUsesMeasuredSourceLineInsideContinuationAndCorrectsOnce() = runBlocking {
        val reader = NewsReaderOwner(this) { document }
        reader.open(article).join()
        val ready = assertIs<NewsReaderBody.Ready>(reader.body)
        val piece = assertIs<NewsReaderPiece.Text>(ready.index.pieces[1])
        val viewport = NewsReaderViewport(reader)
        val narrow = viewport.mount(ready, 280)
        val narrowLines = Lines(280, listOf(0, 16, 37), listOf(0, 18, 43, 71))
        narrow.capture(row = 2, scrollPx = 61, textTopPx = 0, lines = narrowLines)
        val expected = NewsReaderAnchor.Text("paragraph", piece.start + 37, 18)
        assertEquals(expected, reader.position)

        val wide = viewport.mount(ready, 620)
        assertEquals(2, wide.targetRow)
        wide.capture(0, 0, 0, null)
        narrow.capture(0, 0, 0, null)
        assertEquals(expected, reader.position, "Initial header and obsolete measurements must not win")
        val wideLines = Lines(620, listOf(0, 32, 65), listOf(0, 24, 34, 56))
        assertNull(wide.correction(piece.key, 0, narrowLines))
        assertNull(wide.correction(ready.index.pieces.first().key, 0, wideLines))
        assertEquals(33, wide.correction(piece.key, 0, wideLines), "18px must fit the new 10px line")
        assertNull(wide.correction(piece.key, 0, wideLines))
        wide.restored()
        wide.capture(0, 0, 0, null)
        assertNull(reader.position, "After a real return to the header the next mount starts at the top")
        assertNull(viewport.mount(ready, 280).targetRow)
    }

    @Test fun userDragCancelsThePendingCorrectionAndOldDocumentCannotClearTheReplacement() = runBlocking {
        val reader = NewsReaderOwner(this) { document }
        reader.open(article).join()
        val ready = assertIs<NewsReaderBody.Ready>(reader.body)
        val viewport = NewsReaderViewport(reader)
        reader.savePosition(ready, NewsReaderAnchor.Text("paragraph", 15, 2))
        val frame = viewport.mount(ready, 420)
        val lines = Lines(420, listOf(0, 12, 34), listOf(0, 18, 40, 60))
        frame.userDrag()
        assertNull(frame.correction(ready.index.pieces.first().key, 8, lines))
        frame.capture(1, 18, 8, lines)
        assertEquals(NewsReaderAnchor.Text("paragraph", 0, 10), reader.position)
        frame.capture(1, -9, 8, lines)
        assertEquals(NewsReaderAnchor.Text("paragraph", 0, 0), reader.position)

        val imageRow = ready.index.pieces.size
        frame.capture(imageRow, 17, 0, null)
        assertEquals(NewsReaderAnchor.Image("photo", 17), reader.position)
        val next = viewport.mount(ready, 600)
        assertEquals(imageRow, next.targetRow)
        assertEquals(17, next.correction(ready.index.pieces.last().key, 0, null))
        reader.open(article.copy(title = "next")).join()
        val replacement = assertIs<NewsReaderBody.Ready>(reader.body)
        val replacementPosition = NewsReaderAnchor.Text("paragraph", 50, 1)
        reader.savePosition(replacement, replacementPosition)
        next.restored()
        next.capture(0, 0, 0, null)
        assertEquals(replacementPosition, reader.position)
    }
}
