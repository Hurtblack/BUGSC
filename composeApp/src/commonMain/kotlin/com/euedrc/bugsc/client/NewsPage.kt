package com.euedrc.bugsc.client

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.euedrc.bugsc.news.*
import com.euedrc.bugsc.ui.Mobi
import com.euedrc.bugsc.ui.MobiButton
import com.euedrc.bugsc.ui.MobiButtonKind
import com.euedrc.bugsc.ui.MobiText
import kotlinx.coroutines.Job
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

private const val QueryLabelLength = 24

internal sealed interface NewsPreviewOrigin {
    data class List(val articleId: String, val viewport: IntSize) : NewsPreviewOrigin
    class Reader(val ready: NewsReaderBody.Ready, val opening: NewsReaderAnchor?) : NewsPreviewOrigin
}

internal class NewsReaderPhotos(document: NewsContentDocument) {
    private val images = document.blocks.filterIsInstance<NewsContentBlock.Image>()
    val urls = images.map { it.url }
    val ordinals = images.mapIndexed { index, image -> image.key to index }.toMap()
}

internal class NewsFeedOwner(
    val session: NewsFeedSession,
    val listState: LazyListState,
    val imageLoader: NewsImageLoader,
    val activity: NewsGalleryActivity,
    val reader: NewsReaderOwner,
    val original: NewsOriginalLink,
    val verification: NewsVerificationOwner,
    val imageBudget: NewsBitmapBudget = NewsBitmapBudget.processWide,
) {
    val gallery = NewsGalleryState()
    val readerViewport = NewsReaderViewport(reader)
    val readerPhotos by derivedStateOf { (reader.body as? NewsReaderBody.Ready)?.let { NewsReaderPhotos(it.document) } }
    var listQuery: String? = null
    private var origin: NewsPreviewOrigin? = null
    var pendingReturn by mutableStateOf<NewsPreviewOrigin.List?>(null)
        private set

    fun search() = submit(session::search)
    fun refresh() = submit(session::refresh)
    fun retry() = submit(session::retry)
    fun loadMore() = submit(session::loadMore)

    private fun submit(action: () -> Job?): Job? {
        verification.invalidate()
        return action()
    }

    fun openPreview(item: NewsItem, urls: List<String>, index: Int) {
        if (index !in urls.indices) return
        gallery.openPreview(item.identity, item.title, urls, index)
        origin = NewsPreviewOrigin.List(item.identity, listState.layoutInfo.viewportSize)
    }

    fun openReaderPreview(ready: NewsReaderBody.Ready, imageKey: String, anchor: NewsReaderAnchor?) {
        if (reader.body !== ready) return
        val article = reader.article ?: return
        val photos = readerPhotos ?: return
        val ordinal = photos.ordinals[imageKey] ?: return
        origin = NewsPreviewOrigin.Reader(ready, anchor)
        original.invalidate()
        gallery.openPreview(article.identity, article.title, photos.urls, ordinal)
    }

    fun closePreview() {
        when (val from = origin) {
            is NewsPreviewOrigin.List -> pendingReturn = from
            is NewsPreviewOrigin.Reader -> {
                if (from.opening == null) reader.clearPosition(from.ready)
                else reader.savePosition(from.ready, from.opening)
            }
            null -> Unit
        }
        origin = null
        gallery.closePreview()
    }

    fun restorePreviewOrigin(items: List<NewsItem>, viewport: IntSize, imageHeight: Int, minTarget: Int, imageTopInset: Int = 0) {
        val target = pendingReturn ?: return
        pendingReturn = null
        if (target.viewport == viewport) return
        val articleIndex = items.indexOfFirst { it.identity == target.articleId }
        if (articleIndex < 0) return
        val layout = listState.layoutInfo
        val row = layout.visibleItemsInfo.firstOrNull { it.key == target.articleId }
        if (row != null) {
            val imageTop = row.offset + imageTopInset
            val start = maxOf(imageTop, layout.viewportStartOffset)
            val end = minOf(imageTop + imageHeight, layout.viewportEndOffset)
            if (end - start >= minOf(minTarget, viewport.height)) return
        }
        // The news status occupies row zero. Resolve by identity against the current feed.
        listState.requestScrollToItem(articleIndex + 1)
    }
}

internal val LocalNewsFeed = staticCompositionLocalOf<NewsFeedOwner> { error("News feed owner unavailable") }

/**
 * 资讯首页。
 *
 * 结构：顶栏（标题 + 刷新）→ 检索栏 → 来源说明行 → 资讯行列表 → 分页动作。
 * 页面底色用 MobiBackdrop；标题完整换行，带图行保留独立图片预览入口，纯文字行占满整行宽度。
 */
@Composable
fun NewsPage(modifier: Modifier = Modifier) {
    val owner = LocalNewsFeed.current
    val session = owner.session
    val state by session.state.collectAsState()
    val snapshot = state.snapshot
    val focus = LocalFocusManager.current

    LaunchedEffect(snapshot?.items) {
        snapshot?.items?.let { items -> owner.gallery.retainCards(items.mapTo(mutableSetOf(), NewsItem::identity)) }
    }
    LaunchedEffect(session) { session.start() }
    LaunchedEffect(snapshot?.query) {
        val query = snapshot?.query ?: return@LaunchedEffect
        if (owner.listQuery != null && owner.listQuery != query) owner.listState.requestScrollToItem(0)
        owner.listQuery = query
    }

    fun search() {
        focus.clearFocus()
        owner.listState.requestScrollToItem(0)
        owner.search()
    }

    val verificationAttempt = owner.verification.attempt
    if (verificationAttempt != null) {
        HidePrimaryNavigationForDetail()
        NewsVerificationPage(owner.verification, verificationAttempt, modifier)
        return
    }
    val preview = owner.gallery.preview
    if (preview != null) {
        HidePrimaryNavigationForDetail()
        NewsPreviewPage(owner, preview, modifier)
        return
    }
    val article = owner.reader.article
    if (article != null) {
        HidePrimaryNavigationForDetail()
        NewsReaderPage(owner, article, modifier)
        return
    }

    val failure = state.failure
    val loading = state.loading
    val canLoadMore = state.canLoadMore
    val showEnd = snapshot?.source == NewsFeedOrigin.LIVE && snapshot.items.isNotEmpty() &&
        loading == null && failure == null

    Box(modifier.fillMaxSize()) {
        if (!isIosClient) MobiBackdrop(Modifier.matchParentSize(), ambient = true)
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = clientPagePadding),
        ) {
            NewsHomeTopBar(
                onRefresh = {
                    focus.clearFocus()
                    owner.listState.requestScrollToItem(0)
                    owner.refresh()
                },
            )
            NewsHomeSearchField(
                value = state.input,
                onValueChange = session::editInput,
                onSubmit = { search() },
            )
            snapshot?.let {
                val timestamp = remember(it.updatedAt) { formatNewsTimestamp(it.updatedAt) }
                NewsHomeCaptionRow(
                    source = if (it.source == NewsFeedOrigin.CACHED) "本地缓存" else "实时资讯",
                    updatedAt = timestamp,
                    page = it.page,
                    query = it.query.takeIf { query -> query.isNotEmpty() }
                        ?.let { query -> "搜索结果「${query.labelText()}」" },
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val density = LocalDensity.current
                val returnPosition = if (owner.pendingReturn == null) Modifier else Modifier.onGloballyPositioned { coordinates ->
                    // This is the remounted list's actual viewport, after measuring the new shell.
                    owner.restorePreviewOrigin(
                        snapshot?.items.orEmpty(), coordinates.size,
                        with(density) { NewsCardImageHeight.roundToPx() }, with(density) { 48.dp.roundToPx() },
                        imageTopInset = with(density) { NewsHomeRowPadding.roundToPx() },
                    )
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize().then(returnPosition).semantics { contentDescription = "资讯列表" },
                    state = owner.listState,
                    contentPadding = PaddingValues(bottom = if (isIosClient) 12.dp else 0.dp),
                ) {
                    item(key = "news-status") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (isIosClient && loading == null && failure == null && snapshot?.source == NewsFeedOrigin.LIVE && snapshot.page == 1) {
                                MobiText("第一页已更新 · ${snapshot.items.size} 条", size = 13.sp, color = Mobi.Green)
                            }
                            if (snapshot != null && snapshot.items.isEmpty()) {
                                MobiText("暂无资讯", size = 13.sp, color = Mobi.T3)
                            }
                            if (failure?.request?.reset == true) NewsFailureNotice(failure, owner)
                            val cacheProblem = when (state.cacheStatus) {
                                NewsCacheStatus.READ_FAILED -> "读取资讯缓存失败"
                                NewsCacheStatus.CORRUPT -> "资讯缓存无法解析"
                                else -> null
                            }
                            if (cacheProblem != null) NewsNotice(cacheProblem, action = "重读缓存") { session.retryCacheRead() }
                            if (loading?.reset == true) NewsLoading(loading)
                        }
                    }
                    items(snapshot?.items.orEmpty(), key = NewsItem::identity) { item ->
                        val inViewport by remember(owner.listState, item.identity) {
                            derivedStateOf { owner.listState.layoutInfo.visibleItemsInfo.any { it.key == item.identity } }
                        }
                        NewsHomeRow(owner, item, inViewport) { owner.reader.open(item) }
                    }
                    if (canLoadMore || showEnd || failure?.request?.reset == false || loading?.reset == false) {
                        item(key = "news-pagination") {
                            when {
                                failure?.request?.reset == false -> NewsFailureNotice(failure, owner)
                                loading?.reset == false -> NewsLoading(loading)
                                canLoadMore -> MobiButton(
                                    "加载更多",
                                    onClick = { owner.loadMore() },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                else -> MobiText(
                                    "已加载全部资讯",
                                    size = 13.sp,
                                    color = Mobi.T3,
                                    modifier = Modifier.padding(vertical = 10.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NewsLoading(request: NewsFeedRequest) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MobiText("正在加载${request.label()}", size = 13.sp, color = Mobi.T2, maxLines = 2)
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
private fun NewsFailureNotice(failure: NewsFeedFailure, owner: NewsFeedOwner) {
    val query = failure.request.query.takeIf { it.length <= QueryLabelLength }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NewsNotice(failure.message(), action = "重试", context = query?.let { "查询「${it.labelText()}」" }) { owner.retry() }
        if (failure.fetchError == NewsFetchError.Verification) {
            MobiButton(
                "打开资讯验证页",
                onClick = { owner.verification.open(failure) },
                kind = MobiButtonKind.Secondary,
                small = true,
            )
        }
    }
}

@Composable
private fun NewsNotice(message: String, action: String, context: String? = null, retry: () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            MobiText(message, size = 13.sp, color = Mobi.Red, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (context != null) MobiText(context, size = 12.sp, color = Mobi.T3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MobiButton(action, onClick = retry, kind = MobiButtonKind.Secondary, small = true)
    }
}

private fun String.labelText(): String {
    if (length <= QueryLabelLength) return this
    val end = if (this[QueryLabelLength - 1].isHighSurrogate()) QueryLabelLength - 1 else QueryLabelLength
    return take(end) + "…"
}

private fun NewsFeedRequest.label(showQuery: Boolean = true): String =
    if (query.isEmpty() || !showQuery) "资讯第 $page 页" else "「${query.labelText()}」第 $page 页"

private fun NewsFeedFailure.message(): String {
    val target = request.label(showQuery = request.query.length <= QueryLabelLength)
    val operation = when (kind) {
        NewsFeedFailureKind.PAGE -> "${target}加载失败"
        NewsFeedFailureKind.PAGE_INFO -> "${target}页数读取失败"
        NewsFeedFailureKind.CACHE_WRITE -> "${target}缓存保存失败"
    }
    val reason = when (val error = fetchError) {
        NewsFetchError.Network -> "网络请求失败"
        NewsFetchError.Timeout -> "请求超时"
        NewsFetchError.ResponseTooLarge -> "响应超过大小限制"
        NewsFetchError.InvalidResponse -> "资讯源响应格式无效"
        NewsFetchError.Verification -> "资讯源触发了网页安全验证"
        is NewsFetchError.HttpStatus -> "HTTP ${error.status}"
        null -> null
    }
    return if (reason == null) operation else "${operation} · ${reason}"
}

@OptIn(ExperimentalTime::class)
internal fun publicationTime(raw: String): String = try {
    formatNewsTimestamp(Instant.parse(raw).toEpochMilliseconds())
} catch (_: IllegalArgumentException) {
    raw
}

internal fun newsByline(item: NewsItem): String =
    listOf(item.author.ifBlank { item.tag }, publicationTime(item.pubDate))
        .filter(String::isNotBlank).joinToString(" · ")
