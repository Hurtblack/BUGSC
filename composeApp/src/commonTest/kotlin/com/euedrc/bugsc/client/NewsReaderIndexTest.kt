package com.euedrc.bugsc.client

import com.euedrc.bugsc.news.NewsContentBlock
import com.euedrc.bugsc.news.NewsContentDocument
import com.euedrc.bugsc.news.NewsContentKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NewsReaderIndexTest {
    private fun document(vararg blocks: NewsContentBlock) =
        NewsContentDocument(NewsContentKind.DETAILS, blocks.toList(), true)

    private fun checkCoverage(index: NewsReaderIndex, block: NewsContentBlock.Text) {
        var cursor = 0
        val keys = mutableSetOf<String>()
        for (piece in index.pieces) {
            val range = assertIs<NewsReaderPiece.Text>(piece)
            assertSame(block, range.block)
            assertEquals(cursor, range.start)
            assertTrue(range.end - range.start in 1..2048)
            assertTrue(keys.add(range.key))
            assertTrue(block.text.regionMatches(cursor, range.visibleText(), 0, range.end - range.start))
            assertEquals(range.end - range.start, range.visibleText().length)
            cursor = range.end
            if (cursor < block.text.length) {
                assertFalse(block.text[cursor].isLowSurrogate() && block.text[cursor - 1].isHighSurrogate())
                assertFalse(block.text[cursor] == '\n' && block.text[cursor - 1] == '\r')
            }
        }
        assertEquals(block.text.length, cursor)
    }

    @Test fun fullBudgetSingleParagraphIndexesWithoutLosingItsFinalCodeUnits() = runBlocking {
        val block = NewsContentBlock.Text("details:0", "z".repeat(8 * 1024 * 1024 - 4) + "tail")
        val index = NewsReaderIndex.build(document(block))
        checkCoverage(index, block)
        assertTrue(index.pieces.size <= block.text.length / 512)
        assertTrue(assertIs<NewsReaderPiece.Text>(index.pieces.last()).visibleText().endsWith("tail"))
    }

    @Test fun ordinaryBlocksAndImageOccurrencesKeepTheirOwnKeysIncludingRepeatsAndTheNinth() = runBlocking {
        val text = "t".repeat(2048)
        val blocks = listOf(NewsContentBlock.Text("p1", text), NewsContentBlock.Text("p2", text),
            NewsContentBlock.Heading("h", 3, "heading")) +
            List(10) { NewsContentBlock.Image("i$it", "https://cdn.example/${it % 9}", "alt $it") }
        val doc = NewsContentDocument(NewsContentKind.DETAILS, blocks, true)
        val index = NewsReaderIndex.build(doc)
        assertEquals(blocks.size, index.pieces.size)
        assertEquals(blocks, index.pieces.map { it.block })
        assertEquals(blocks.size, index.pieces.map { it.key }.distinct().size)
        assertEquals(index.pieces.map { it.key }, NewsReaderIndex.build(doc).pieces.map { it.key })
        assertEquals("heading", assertIs<NewsReaderPiece.Text>(index.pieces[2]).visibleText())
        val image = assertIs<NewsReaderPiece.Image>(index.pieces.last())
        assertEquals("alt 9", image.block.alt)
        assertEquals(12, index.locate(NewsReaderAnchor.Image("i9", 18)))
        assertEquals(1, index.locate(NewsReaderAnchor.Text("p2", 20, 6)))
        assertNull(index.locate(NewsReaderAnchor.Image("p2", 18)))
        assertNull(index.locate(NewsReaderAnchor.Text("i0", 0, 6)))
        assertNull(index.locate(NewsReaderAnchor.Text("gone", 4, 10)))
    }

    @Test fun utf16OffsetsRestoreTheExactRangeAcrossLargeHeadingsAndRepeatedContent() = runBlocking {
        val text = ("𠮷abc  🇨🇳\r\n\n").repeat(700)
        val heading = NewsContentBlock.Heading("heading", 2, text)
        val doc = document(NewsContentBlock.Text("repeat", text), heading)
        val index = NewsReaderIndex.build(doc)
        val ranges = index.pieces.filterIsInstance<NewsReaderPiece.Text>().filter { it.block === heading }
        assertTrue(ranges.size > 2)
        assertEquals(text, ranges.joinToString("") { it.visibleText() })
        val first = index.pieces.indexOf(ranges.first())
        ranges.forEachIndexed { i, range ->
            for (offset in listOf(range.start, range.end - 1)) {
                assertEquals(first + i, index.locate(NewsReaderAnchor.Text("heading", offset, 13)))
            }
        }
        assertEquals(first, index.locate(NewsReaderAnchor.Text("heading", -1, 13)))
        assertEquals(index.pieces.lastIndex, index.locate(NewsReaderAnchor.Text("heading", text.length + 20, 13)))
    }

    @Test fun splitPrefersExistingLineAndWordEndsAndPreservesWhitespaceExactly() = runBlocking {
        for (breakText in listOf("\r\n", "\n", " ")) {
            val before = "x".repeat(1000) + breakText
            val block = NewsContentBlock.Text("p", before + "x".repeat(2100) + "\n\n")
            val index = NewsReaderIndex.build(document(block))
            checkCoverage(index, block)
            assertEquals(before.length, assertIs<NewsReaderPiece.Text>(index.pieces.first()).end)
        }
    }

    @Test fun extendedGraphemesStayWholeAndAnOversizedClusterStillHasBoundedPieces() = runBlocking {
        for (cluster in listOf("a\u0301\u0327", "👨‍👩‍👧‍👦", "🇨🇳", "👍🏽", "𠮷", "\r\n")) {
            val text = cluster.repeat(3000)
            val block = NewsContentBlock.Text("unicode", text)
            val index = NewsReaderIndex.build(document(block))
            checkCoverage(index, block)
            index.pieces.forEach { assertEquals(0, (it as NewsReaderPiece.Text).end % cluster.length) }
        }
        val oversized = NewsContentBlock.Text("one", "a" + "𝅥".repeat(20_000) + "\r\n\nTAIL")
        checkCoverage(NewsReaderIndex.build(document(oversized)), oversized)
    }

    @Test fun longRegionalIndicatorRunKeepsFlagPairsAndTailAtTheirOriginalOffsets() = runBlocking {
        val flag = "🇨🇳"
        val count = 80_000
        val tail = "END"
        val block = NewsContentBlock.Text("flags", flag.repeat(count) + tail)
        val index = NewsReaderIndex.build(document(block))
        checkCoverage(index, block)
        for (piece in index.pieces.dropLast(1)) {
            assertEquals(0, (piece as NewsReaderPiece.Text).end % flag.length)
        }
        val last = assertIs<NewsReaderPiece.Text>(index.pieces.last())
        assertEquals(tail, last.visibleText().substring(count * flag.length - last.start))
    }

    @Test fun cancellationWhileIndexingPreventsPublicationOfAPartialIndex() = runBlocking {
        val indexing = Job()
        val blocks = object : AbstractList<NewsContentBlock>() {
            override val size = 100
            override fun get(index: Int): NewsContentBlock {
                if (index == 2) indexing.cancel()
                check(index <= 3) { "Index kept reading after cancellation" }
                return NewsContentBlock.Text("block:$index", "text")
            }
        }
        try {
            withContext(indexing) { NewsReaderIndex.build(NewsContentDocument(NewsContentKind.SUMMARY, blocks, false)) }
            error("Cancelled indexing produced a result")
        } catch (_: CancellationException) {
            assertTrue(indexing.isCancelled)
        } finally {
            indexing.cancel()
        }
    }
}
