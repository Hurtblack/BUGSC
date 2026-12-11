package com.euedrc.bugsc.client

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Measurements for a single visible text piece, in that piece's local coordinates. */
internal interface NewsReaderTextLines {
    val widthPx: Int
    fun lineAtY(y: Int): Int
    fun lineAtOffset(offset: Int): Int
    fun start(line: Int): Int
    fun top(line: Int): Int
    fun bottom(line: Int): Int
}

internal class NewsReaderViewport(private val reader: NewsReaderOwner) {
    private var current: Mount? = null

    fun mount(ready: NewsReaderBody.Ready, widthPx: Int): Mount =
        Mount(ready, widthPx, reader.position).also { current = it }

    inner class Mount(
        private val ready: NewsReaderBody.Ready,
        private val widthPx: Int,
        private val opening: NewsReaderAnchor?,
    ) {
        // One lazy header contains all article metadata.
        val targetRow = opening?.let(ready.index::locate)?.plus(1)
        private var correcting by mutableStateOf(targetRow != null)
        private var issued = false
        val live get() = current === this && reader.body === ready

        fun unmount() {
            if (current === this) current = null
        }

        fun capture(row: Int, scrollPx: Int, textTopPx: Int, lines: NewsReaderTextLines?): NewsReaderAnchor? {
            if (!live || correcting) return null
            if (row == 0) {
                reader.clearPosition(ready)
                return null
            }
            val anchor = when (val piece = ready.index.pieces.getOrNull(row - 1)) {
                is NewsReaderPiece.Image -> NewsReaderAnchor.Image(piece.block.key, scrollPx.coerceAtLeast(0))
                is NewsReaderPiece.Text -> {
                    if (lines == null || lines.widthPx != widthPx) return null
                    val y = (scrollPx - textTopPx).coerceAtLeast(0)
                    val line = lines.lineAtY(y)
                    val within = (y - lines.top(line)).coerceIn(0, (lines.bottom(line) - lines.top(line) - 1).coerceAtLeast(0))
                    NewsReaderAnchor.Text(piece.block.key, piece.start + lines.start(line), within)
                }
                null -> return null
            }
            reader.savePosition(ready, anchor)
            return anchor
        }

        fun correction(pieceKey: String, textTopPx: Int, lines: NewsReaderTextLines?): Int? {
            if (!live || !correcting || issued) return null
            val piece = ready.index.pieces[(targetRow ?: return null) - 1]
            if (piece.key != pieceKey) return null
            val offset = when {
                piece is NewsReaderPiece.Image && opening is NewsReaderAnchor.Image -> opening.elementOffsetPx.coerceAtLeast(0)
                piece is NewsReaderPiece.Text && opening is NewsReaderAnchor.Text -> {
                    if (lines == null || lines.widthPx != widthPx) return null
                    val line = lines.lineAtOffset((opening.offset - piece.start).coerceIn(0, piece.end - piece.start))
                    val within = opening.lineWithinPx.coerceIn(0, (lines.bottom(line) - lines.top(line) - 1).coerceAtLeast(0))
                    textTopPx + lines.top(line) + within
                }
                else -> return null
            }
            issued = true
            return offset
        }

        fun restored() { correcting = false }
        fun userDrag() { correcting = false }

        val acceptsCapture get() = live && !correcting
    }
}
