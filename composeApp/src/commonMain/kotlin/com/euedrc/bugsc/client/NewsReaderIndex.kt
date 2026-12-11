package com.euedrc.bugsc.client

import com.euedrc.bugsc.news.NewsContentBlock
import com.euedrc.bugsc.news.NewsContentDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.jetbrains.skia.BreakIterator
import kotlin.coroutines.CoroutineContext

internal sealed interface NewsReaderAnchor {
    val blockKey: String

    data class Text(override val blockKey: String, val offset: Int, val lineWithinPx: Int) : NewsReaderAnchor
    data class Image(override val blockKey: String, val elementOffsetPx: Int) : NewsReaderAnchor
}

internal sealed interface NewsReaderPiece {
    val block: NewsContentBlock
    val key: String

    /** The exclusive range includes any whitespace at the boundary, including a complete CRLF. */
    class Text(override val block: NewsContentBlock, val start: Int, val end: Int) : NewsReaderPiece {
        override val key = "${block.key}/text/$start"
        fun visibleText(): String = block.readerText().substring(start, end)
    }

    class Image(override val block: NewsContentBlock.Image) : NewsReaderPiece {
        override val key = "${block.key}/image"
    }
}

private fun NewsContentBlock.readerText(): String = when (this) {
    is NewsContentBlock.Heading -> text
    is NewsContentBlock.Text -> text
    is NewsContentBlock.Image -> error("An image has no reader text")
}

internal class NewsReaderIndex private constructor(
    val pieces: List<NewsReaderPiece>,
    private val blockRanges: Map<String, IntRange>,
) {
    /** Offsets address UTF-16 code units in their original block, including after a width change. */
    fun locate(anchor: NewsReaderAnchor): Int? {
        val range = blockRanges[anchor.blockKey] ?: return null
        val firstPiece = pieces[range.first]
        if (anchor is NewsReaderAnchor.Image) return range.first.takeIf { firstPiece is NewsReaderPiece.Image }
        if (anchor !is NewsReaderAnchor.Text || firstPiece !is NewsReaderPiece.Text) return null

        var low = range.first
        var high = range.last
        while (low < high) {
            val mid = low + (high - low) / 2
            val piece = pieces[mid] as NewsReaderPiece.Text
            if (anchor.offset < piece.end) high = mid else low = mid + 1
        }
        return low
    }

    companion object {
        suspend fun build(document: NewsContentDocument): NewsReaderIndex = withContext(Dispatchers.Default) {
            val pieces = mutableListOf<NewsReaderPiece>()
            val ranges = mutableMapOf<String, IntRange>()
            for (block in document.blocks) {
                ensureActive()
                val first = pieces.size
                when (block) {
                    is NewsContentBlock.Image -> pieces += NewsReaderPiece.Image(block)
                    else -> appendTextPieces(block, pieces, coroutineContext)
                }
                ranges[block.key] = first until pieces.size
            }
            ensureActive()
            NewsReaderIndex(pieces, ranges)
        }
    }
}

private const val TARGET_PIECE = 1024
private const val MAX_PIECE = 2048
private const val BREAK_LOOKBACK = 256

private fun appendTextPieces(block: NewsContentBlock, pieces: MutableList<NewsReaderPiece>, context: CoroutineContext) {
    val text = block.readerText()
    if (text.length <= MAX_PIECE) {
        pieces += NewsReaderPiece.Text(block, 0, text.length)
        return
    }

    // For an ASCII-only block, CRLF is the sole multi-code-unit grapheme.
    val breaks = if (text.isAscii(context)) null else BreakIterator.makeCharacterInstance()
    try {
        breaks?.setText(text)
        var start = 0
        var previous = 0
        var next = breaks?.first() ?: 0
        while (text.length - start > MAX_PIECE) {
            context.ensureActive()
            val target = start + TARGET_PIECE
            val limit = start + MAX_PIECE
            val preferred = text.preferredBoundary(target)
            val end = if (breaks == null) {
                preferred
            } else {
                // Forward traversal preserves regional-indicator pairing without repeatedly
                // seeking through its prefix. Keep the far end even across forced splits.
                while (next < preferred) {
                    previous = next
                    next = breaks.next()
                    check(next != BreakIterator.DONE)
                }
                when {
                    next == preferred -> next
                    previous > start -> previous
                    next <= limit -> next
                    else -> text.codePointBoundary(target)
                }
            }
            pieces += NewsReaderPiece.Text(block, start, end)
            start = end
        }
        pieces += NewsReaderPiece.Text(block, start, text.length)
    } finally {
        breaks?.close()
    }
}

private fun String.isAscii(context: CoroutineContext): Boolean {
    for (index in indices) {
        if (index % 4096 == 0) context.ensureActive()
        if (this[index] > '\u007f') return false
    }
    return true
}

private fun String.preferredBoundary(target: Int): Int {
    var whitespace = -1
    for (end in target downTo target - BREAK_LOOKBACK) {
        val previous = this[end - 1]
        if (previous == '\n') return end
        if (previous == '\r') return if (this[end] == '\n') end + 1 else end
        if (whitespace < 0 && previous.isWhitespace()) whitespace = end
    }
    return if (whitespace > 0) whitespace else target
}

private fun String.codePointBoundary(offset: Int): Int {
    val previous = this[offset - 1]
    val next = this[offset]
    return if ((previous.isHighSurrogate() && next.isLowSurrogate()) || (previous == '\r' && next == '\n')) {
        offset - 1
    } else offset
}
