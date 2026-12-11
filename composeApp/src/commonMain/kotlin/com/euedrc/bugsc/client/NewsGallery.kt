package com.euedrc.bugsc.client

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.euedrc.bugsc.news.NewsContentBlock
import com.euedrc.bugsc.news.NewsItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val ImageSurface = Color(0xFF101C24)
internal val NewsCardImageHeight = 68.dp

@Composable
internal fun NewsCardGallery(owner: NewsFeedOwner, item: NewsItem, active: Boolean) {
    val urls = remember(item.imageUrls) { newsCardImages(item.imageUrls) }
    val card = remember(owner, item.identity, urls.size) { owner.gallery.card(item.identity, urls.size) }
    if (active) {
        DisposableEffect(owner, card) {
            val unregister = owner.activity.register(card::setVisible)
            onDispose { unregister() }
        }
    }
    val deadline = card.deadlineMillis
    LaunchedEffect(card, active, deadline) {
        if (active && deadline != null) {
            while (true) {
                val remaining = deadline - newsElapsedMillis()
                if (remaining <= 0) break
                delay(remaining)
            }
            card.tick()
        }
    }
    NewsImagePager(
        owner, item.title, urls, { card.index }, active, NewsImageSize.Card,
        modifier = Modifier.fillMaxWidth(), imageModifier = Modifier.height(NewsCardImageHeight),
        onHold = card::beginDrag, onRelease = card::endDrag, onSelect = card::manualSelect,
        onSettled = card::pagerSettled, onUserMotion = card::setPagerMoving,
        onOpen = { index -> owner.openPreview(item, urls, index) }, carousel = card,
    )
}

@Composable
internal fun NewsPreviewPage(owner: NewsFeedOwner, preview: NewsPreview, modifier: Modifier) {
    Column(modifier.fillMaxSize().background(Color(0xFF050C12)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(preview.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton(
                onClick = owner::closePreview,
                modifier = Modifier.semantics { contentDescription = "关闭图片预览" },
            ) { Text("关闭") }
        }
        NewsImagePager(
            owner, preview.title, preview.urls, { owner.gallery.preview?.index ?: preview.index }, true, NewsImageSize.Detail,
            modifier = Modifier.weight(1f).fillMaxWidth(), imageModifier = Modifier.weight(1f),
            onHold = {}, onRelease = owner.gallery::selectPreview, onSelect = owner.gallery::selectPreview,
            onSettled = owner.gallery::selectPreview, onUserMotion = {}, onOpen = null,
        )
    }
}

@Composable
private fun NewsImagePager(
    owner: NewsFeedOwner,
    title: String,
    urls: List<String>,
    currentIndex: () -> Int,
    active: Boolean,
    size: NewsImageSize,
    modifier: Modifier,
    imageModifier: Modifier,
    onHold: () -> Unit,
    onRelease: (Int) -> Unit,
    onSelect: (Int) -> Unit,
    onSettled: (Int) -> Unit,
    onUserMotion: (Boolean) -> Unit,
    onOpen: ((Int) -> Unit)?,
    carousel: NewsCarousel? = null,
) {
    val pager = rememberPagerState(initialPage = currentIndex()) { urls.size }
    val multiple = urls.size > 1
    val readIndex by rememberUpdatedState(currentIndex)
    val acceptPage by rememberUpdatedState(onSettled)
    val motion by rememberUpdatedState(onUserMotion)
    LaunchedEffect(pager) {
        val sync = NewsPagerSync { moving -> motion(moving) }
        snapshotFlow { Triple(readIndex(), pager.settledPage, pager.isScrollInProgress) }
            .collect { (ownerIndex, settled, moving) ->
                when (sync.observe(ownerIndex, settled, moving)) {
                    NewsPagerChange.ShowOwner -> {
                        pager.requestScrollToPage(ownerIndex)
                        if (!pager.isScrollInProgress && pager.settledPage == ownerIndex) {
                            sync.observe(ownerIndex, ownerIndex, moving = false)
                        }
                    }
                    NewsPagerChange.AcceptPage -> acceptPage(settled)
                    NewsPagerChange.None -> Unit
                }
            }
    }

    fun select(page: Int) {
        pager.requestScrollToPage(page)
        onSelect(page)
    }

    Column(modifier.observeGalleryTouch(pager, active && owner.activity.active && multiple, onHold, onRelease)) {
        HorizontalPager(
            state = pager,
            userScrollEnabled = active && owner.activity.active && multiple,
            modifier = imageModifier.fillMaxWidth().clipToBounds().background(ImageSurface),
        ) { page ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (active && page == pager.currentPage) {
                    key(page, urls[page]) {
                        NewsImageViewport(owner, title, urls[page], page, size, onOpen, carousel = carousel)
                    }
                }
            }
        }
        if (multiple && size == NewsImageSize.Card) {
            Text("${pager.currentPage + 1}/${urls.size} · 滑动查看", style = MaterialTheme.typography.labelSmall)
        }
        if (multiple && size != NewsImageSize.Card) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val prefix = if (size == NewsImageSize.Detail) "预览" else ""
                TextButton(
                    onClick = { select((pager.currentPage - 1 + urls.size) % urls.size) },
                    modifier = Modifier.semantics { contentDescription = "${title}，${prefix}上一张" },
                ) { Text("上一张") }
                Text("${pager.currentPage + 1}/${urls.size}", style = MaterialTheme.typography.labelMedium)
                TextButton(
                    onClick = { select((pager.currentPage + 1) % urls.size) },
                    modifier = Modifier.semantics { contentDescription = "${title}，${prefix}下一张" },
                ) { Text("下一张") }
            }
        }
    }
}

/** Pointer observation never consumes a gesture. Programmatic pager changes therefore do not defer autoplay. */
@Composable
private fun Modifier.observeGalleryTouch(
    pager: PagerState,
    enabled: Boolean,
    onHold: () -> Unit,
    onRelease: (Int) -> Unit,
): Modifier {
    if (!enabled) return this
    val hold by rememberUpdatedState(onHold)
    val release by rememberUpdatedState(onRelease)
    val scope = rememberCoroutineScope()
    return pointerInput(pager) {
        var settled: Job? = null
        try {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                settled?.cancel()
                hold()
                do {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                } while (event.changes.any { it.pressed })
                settled = scope.launch {
                    // Let the pager handle the up event and finish any ensuing fling.
                    withFrameNanos { }
                    snapshotFlow { pager.isScrollInProgress }.first { !it }
                    release(pager.settledPage)
                }
            }
        } finally {
            settled?.cancel()
        }
    }
}

@Composable
internal fun NewsReaderImage(owner: NewsFeedOwner, title: String, image: NewsContentBlock.Image, ordinal: Int, visible: Boolean, open: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(160.dp).clipToBounds().background(ImageSurface), contentAlignment = Alignment.Center) {
        if (visible) NewsImageViewport(owner, title, image.url, ordinal, NewsImageSize.Card, { open() }, readerAlt = image.alt)
    }
}

@Composable
private fun NewsImageViewport(
    owner: NewsFeedOwner, title: String, url: String, page: Int, size: NewsImageSize,
    onOpen: ((Int) -> Unit)?,
    readerAlt: String? = null,
    carousel: NewsCarousel? = null,
) {
    val scope = rememberCoroutineScope()
    val slot = remember(owner) { NewsImageSlot(owner.imageBudget, owner.imageLoader::load) }
    DisposableEffect(slot, url, size) {
        val unregister = owner.activity.register { active ->
            if (active) slot.show(scope, url, size) else slot.clear()
        }
        onDispose { unregister() }
    }
    val number = page + 1
    val finishedAttempt = slot.finishedAttempt
    val display = if (finishedAttempt != null && carousel != null) remember(slot, finishedAttempt) { Any() } else null
    if (carousel != null && display != null) {
        DisposableEffect(carousel, page, display) {
            carousel.showResult(page, display)
            onDispose { carousel.hideResult(display) }
        }
    }
    when {
        finishedAttempt != null && slot.error == null -> {
            val label = when {
                readerAlt != null -> "${title}，正文图片 $number"
                size == NewsImageSize.Detail -> "${title}，大图 $number"
                else -> "${title}，预览图片 $number"
            }
            val click = if (onOpen == null) Modifier else Modifier.clickable(role = Role.Button) { onOpen(page) }
            Image(
                remember(slot, finishedAttempt) { NewsSlotPainter(slot) }, contentDescription = label, modifier = Modifier.fillMaxSize().then(click)
                    .then(if (!readerAlt.isNullOrBlank()) Modifier.semantics { stateDescription = readerAlt } else Modifier),
                contentScale = if (readerAlt != null || size == NewsImageSize.Detail) ContentScale.Fit else ContentScale.Crop,
            )
        }
        slot.error != null -> {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("图片加载失败", Modifier.semantics { contentDescription = "${title}，图片 $number 加载失败" })
                TextButton(
                    onClick = {
                        if (owner.activity.active) {
                            if (display != null) carousel?.hideResult(display)
                            slot.show(scope, url, size)
                        }
                    },
                    modifier = Modifier.semantics { contentDescription = "${title}，重试图片 $number" },
                ) { Text("重试图片") }
            }
        }
        else -> Text("正在加载图片", Modifier.semantics { contentDescription = "${title}，图片 $number 加载中" })
    }
}

/** The retained Compose drawing node follows the slot even if the host pauses before its next frame. */
private class NewsSlotPainter(private val slot: NewsImageSlot) : Painter() {
    override val intrinsicSize: Size
        get() = slot.bitmap?.let { Size(it.width.toFloat(), it.height.toFloat()) } ?: Size.Unspecified

    override fun DrawScope.onDraw() {
        val image = slot.bitmap ?: return
        drawImage(image, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
    }
}
