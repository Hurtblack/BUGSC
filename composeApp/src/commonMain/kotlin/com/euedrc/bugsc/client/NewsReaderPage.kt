package com.euedrc.bugsc.client

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.euedrc.bugsc.news.NewsContentBlock
import com.euedrc.bugsc.news.NewsContentKind
import com.euedrc.bugsc.news.NewsContentLimit
import com.euedrc.bugsc.news.NewsItem
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.ceil

private const val HeaderKey = "news-reader-header"

@Composable
internal fun NewsReaderPage(owner: NewsFeedOwner, article: NewsItem, modifier: Modifier) {
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = {
                owner.original.invalidate()
                owner.reader.close()
            }, modifier = Modifier.semantics { contentDescription = "返回资讯列表" }) { Text("返回资讯列表") }
            OutlinedButton(onClick = { owner.original.open(article.link) }) { Text("打开原文") }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (val body = owner.reader.body) {
                is NewsReaderBody.Ready -> ReaderBody(owner, article, body)
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    item(key = HeaderKey) {
                        ReaderHeader(article, null)
                        when (body) {
                            NewsReaderBody.Loading -> {
                                Text("正在读取资讯内容")
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                            is NewsReaderBody.Failed -> {
                                Text(when (body.limit) {
                                    NewsContentLimit.INPUT -> "来源内容超过大小限制"
                                    NewsContentLimit.DEPTH -> "来源内容超过嵌套层数限制"
                                    NewsContentLimit.BLOCKS -> "来源内容超过段落数量限制"
                                    null -> "资讯内容读取失败"
                                })
                                OutlinedButton(onClick = { owner.reader.retry() }) { Text("重试") }
                            }
                            else -> Unit
                        }
                    }
                }
            }
            if (owner.original.failed) {
                Snackbar(modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp), action = {
                    TextButton(onClick = { owner.original.open(article.link) }) { Text("重试") }
                }) { Text("无法打开资讯链接，请重试") }
            }
        }
    }
}

@Composable
private fun ReaderHeader(article: NewsItem, ready: NewsReaderBody.Ready?) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(article.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        val byline = newsByline(article)
        if (byline.isNotEmpty()) Text(byline, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val note = when (ready?.document?.kind) {
            NewsContentKind.SUMMARY -> "来源摘要"
            NewsContentKind.EMPTY -> "暂无可展示正文"
            else -> null
        }
        if (note != null) Text(note, style = MaterialTheme.typography.labelLarge)
        if (ready?.document?.omittedEmbeddedContent == true) {
            Text("已省略来源中的嵌入内容", style = MaterialTheme.typography.bodySmall)
        }
    }
}

internal class NewsReaderMeasuredLines(val result: TextLayoutResult, continues: Boolean) : NewsReaderTextLines {
    private val last = result.lineCount - 1
    private val text = result.layoutInput.text.text
    private val separatorStart = when (text.lastOrNull()) {
        '\n' -> text.length - if (text.endsWith("\r\n")) 2 else 1
        '\r', '\u000B', '\u000C', '\u2028', '\u2029' -> text.length - 1
        else -> text.length
    }
    // Skia can assign the separator itself to the terminal empty row. Other layouts
    // start that row at the exclusive end. Preserve the earlier rows of consecutive breaks.
    private val crop = continues && separatorStart < text.length && last > 0 &&
        result.getLineStart(last) in separatorStart..text.length
    private val lastVisible = if (crop) last - 1 else last
    val heightPx = if (crop) ceil(result.getLineTop(last)).toInt() else result.size.height
    override val widthPx get() = result.size.width
    override fun lineAtY(y: Int) = result.getLineForVerticalPosition(y.toFloat()).coerceAtMost(lastVisible)
    override fun lineAtOffset(offset: Int) = result.getLineForOffset(offset).coerceAtMost(lastVisible)
    override fun start(line: Int) = result.getLineStart(line)
    override fun top(line: Int) = ceil(result.getLineTop(line)).toInt()
    override fun bottom(line: Int) = ceil(result.getLineBottom(line)).toInt()
}

private data class VisibleRow(val index: Int, val scrollPx: Int, val lines: NewsReaderMeasuredLines?)

@Composable
private fun ReaderBody(owner: NewsFeedOwner, article: NewsItem, ready: NewsReaderBody.Ready) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthPx = constraints.maxWidth
        if (widthPx == 0) return@BoxWithConstraints
        val frame = remember(owner, ready, widthPx) { owner.readerViewport.mount(ready, widthPx) }
        DisposableEffect(frame) { onDispose { frame.unmount() } }
        key(frame) { ReaderRows(owner, article, ready, frame, widthPx) }
    }
}

private val ParagraphGap = 10.dp

@Composable
private fun ReaderRows(owner: NewsFeedOwner, article: NewsItem, ready: NewsReaderBody.Ready, frame: NewsReaderViewport.Mount, widthPx: Int) {
    val pieces = ready.index.pieces
    val state = remember { LazyListState(firstVisibleItemIndex = frame.targetRow ?: 0) }
    val measured = remember { mutableStateMapOf<String, NewsReaderMeasuredLines>() }
    val scope = rememberCoroutineScope()
    val gap = with(LocalDensity.current) { ParagraphGap.roundToPx() }

    fun inset(row: Int): Int {
        val piece = pieces.getOrNull(row - 1)
        return if (piece is NewsReaderPiece.Text && piece.start == 0) gap else 0
    }

    fun visibleRow(): VisibleRow? {
        if (!frame.acceptsCapture) return null
        val layout = state.layoutInfo
        if (layout.viewportSize.width != widthPx) return null
        val index = state.firstVisibleItemIndex
        val row = layout.visibleItemsInfo.firstOrNull { it.index == index } ?: return null
        val key = pieces.getOrNull(index - 1)?.key ?: HeaderKey
        if (row.key != key || row.offset + row.size <= layout.viewportStartOffset) return null
        return VisibleRow(index, layout.viewportStartOffset - row.offset, measured[key])
    }

    fun capture(row: VisibleRow): NewsReaderAnchor? = frame.capture(row.index, row.scrollPx, inset(row.index), row.lines)

    LaunchedEffect(frame) {
        val row = frame.targetRow ?: return@LaunchedEffect
        val target = pieces[row - 1]
        val lines = if (target is NewsReaderPiece.Text) {
            snapshotFlow { frame.acceptsCapture to measured[target.key] }.first { (dragged, metrics) ->
                dragged || metrics?.widthPx == widthPx
            }.second
        } else null
        val offset = frame.correction(target.key, inset(row), lines) ?: return@LaunchedEffect
        try {
            state.scrollToItem(row, offset)
        } finally {
            frame.restored()
        }
    }

    LaunchedEffect(frame) {
        var lastReported: Triple<String, Int, Int>? = null
        snapshotFlow { visibleRow() }.collect { row ->
            if (row == null) return@collect
            val anchor = capture(row)
            val piece = pieces.getOrNull(row.index - 1)
            if (anchor is NewsReaderAnchor.Text && piece is NewsReaderPiece.Text && row.lines != null) {
                // Use the actual measured line, including the width-specific end offset.
                val line = row.lines.lineAtY((row.scrollPx - inset(row.index)).coerceAtLeast(0))
                val range = Triple(anchor.blockKey, anchor.offset, piece.start + row.lines.result.getLineEnd(line))
                if (range != lastReported) reportNewsReaderVisibleLine(range.first, range.second, range.third)
                lastReported = range
            } else lastReported = null
        }
    }

    val drag = remember(frame) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) frame.userDrag()
                return Offset.Zero
            }
        }
    }

    LazyColumn(Modifier.fillMaxSize().nestedScroll(drag).semantics { contentDescription = "资讯正文" }, state = state) {
        item(key = HeaderKey) { ReaderHeader(article, ready) }
        items(pieces, key = NewsReaderPiece::key) { piece ->
            val visible by remember(state, piece.key) {
                derivedStateOf {
                    val layout = state.layoutInfo
                    layout.visibleItemsInfo.any { it.key == piece.key && it.offset < layout.viewportEndOffset &&
                        it.offset + it.size > layout.viewportStartOffset }
                }
            }
            when (piece) {
                is NewsReaderPiece.Text -> ReaderTextPiece(piece, visible, measured)
                is NewsReaderPiece.Image -> {
                    val ordinal = owner.readerPhotos?.ordinals?.get(piece.block.key) ?: return@items
                    NewsReaderImage(owner, article.title, piece.block, ordinal, visible) {
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            // A tap may coincide with reflow or a newly visible Text receiving its measurement.
                            val row = snapshotFlow {
                                visibleRow()?.takeIf {
                                    pieces.getOrNull(it.index - 1) !is NewsReaderPiece.Text || it.lines?.widthPx == widthPx
                                }
                            }.filterNotNull().first()
                            val opening = capture(row)
                            if (frame.live && (row.index == 0 || opening != null)) {
                                owner.openReaderPreview(ready, piece.block.key, opening)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderTextPiece(piece: NewsReaderPiece.Text, visible: Boolean, measured: MutableMap<String, NewsReaderMeasuredLines>) {
    val text = remember(piece) { piece.visibleText() }
    val block = piece.block
    val headingBlock = block as? NewsContentBlock.Heading
    val style = when (headingBlock?.level) {
        1 -> MaterialTheme.typography.headlineLarge
        2 -> MaterialTheme.typography.headlineMedium
        3 -> MaterialTheme.typography.headlineSmall
        4 -> MaterialTheme.typography.titleLarge
        5 -> MaterialTheme.typography.titleMedium
        6 -> MaterialTheme.typography.titleSmall
        else -> MaterialTheme.typography.bodyLarge
    }
    val length = when (block) {
        is NewsContentBlock.Text -> block.text.length
        is NewsContentBlock.Heading -> block.text.length
        else -> error("Unexpected text block")
    }
    val continues = piece.end < length
    var metrics by remember(piece) { mutableStateOf<NewsReaderMeasuredLines?>(null) }
    val lines = metrics
    DisposableEffect(piece, visible, lines) {
        if (visible && lines != null) measured[piece.key] = lines
        onDispose { measured.remove(piece.key) }
    }
    val crop = if (!continues) Modifier else Modifier.clipToBounds().layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val current = metrics
        val height = if (current?.widthPx == placeable.width) current.heightPx else placeable.height
        layout(placeable.width, height.coerceIn(constraints.minHeight, placeable.height)) { placeable.place(0, 0) }
    }
    Text(text, modifier = Modifier.fillMaxWidth().padding(top = if (piece.start == 0) ParagraphGap else 0.dp)
        .then(crop).then(if (headingBlock != null) Modifier.semantics { heading() } else Modifier), style = style,
        onTextLayout = { if (metrics?.result != it) metrics = NewsReaderMeasuredLines(it, continues) })
}
