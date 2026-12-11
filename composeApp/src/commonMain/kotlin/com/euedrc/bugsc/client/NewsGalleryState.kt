package com.euedrc.bugsc.client

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.time.TimeSource

private val timeOrigin = TimeSource.Monotonic.markNow()
internal fun newsElapsedMillis(): Long = timeOrigin.elapsedNow().inWholeMilliseconds
internal fun newsCardImages(urls: List<String>): List<String> = urls.asSequence().distinct().take(8).toList()

internal class NewsCarousel(
    val count: Int,
    initialIndex: Int = 0,
    private val nowMillis: () -> Long = ::newsElapsedMillis,
) {
    var index by mutableIntStateOf(initialIndex.coerceIn(0, (count - 1).coerceAtLeast(0)))
        private set
    var deadlineMillis by mutableStateOf<Long?>(null)
        private set
    private var visible = false
    private var dragging = false
    private var userScrollInProgress = false
    private var renderedPage: Int? = null
    private var renderedBy: Any? = null
    private var interval = 4_000L

    fun setVisible(value: Boolean) {
        if (value == visible) return
        visible = value
        dragging = false
        userScrollInProgress = false
        if (!visible) {
            renderedPage = null
            renderedBy = null
        }
        schedule(4_000)
    }

    // A loading page has no deadline. An actual image or its visible retry control starts the dwell.
    fun showResult(page: Int, display: Any) {
        if (!visible || renderedBy === display) return
        renderedBy = display
        renderedPage = page
        schedule(interval)
    }

    fun hideResult(display: Any) {
        if (renderedBy !== display) return
        renderedBy = null
        renderedPage = null
        deadlineMillis = null
    }

    fun beginDrag() {
        dragging = true
        deadlineMillis = null
    }

    fun endDrag(page: Int) {
        if (!dragging) return
        dragging = false
        manualSelect(page)
    }

    fun manualSelect(page: Int) {
        if (page !in 0 until count) return
        index = page
        schedule(8_000)
    }

    fun setPagerMoving(moving: Boolean) {
        if (userScrollInProgress == moving) return
        userScrollInProgress = moving
        schedule(8_000)
    }

    fun pagerSettled(page: Int) {
        if (page != index) manualSelect(page)
    }

    fun tick() {
        val deadline = deadlineMillis ?: return
        if (nowMillis() < deadline) return
        index = (index + 1) % count
        schedule(4_000)
    }

    private fun schedule(interval: Long) {
        this.interval = interval
        deadlineMillis = if (visible && renderedPage == index && !dragging && !userScrollInProgress && count > 1) {
            nowMillis() + interval
        } else null
    }
}

internal data class NewsPreview(val articleId: String, val title: String, val urls: List<String>, val index: Int)

internal class NewsGalleryState {
    private val cards = mutableMapOf<String, NewsCarousel>()
    var preview by mutableStateOf<NewsPreview?>(null)
        private set

    fun card(articleId: String, count: Int): NewsCarousel {
        val previous = cards[articleId]
        if (previous?.count == count) return previous
        return NewsCarousel(count, previous?.index ?: 0).also { cards[articleId] = it }
    }

    fun retainCards(ids: Set<String>) {
        cards.keys.retainAll(ids)
    }

    fun openPreview(articleId: String, title: String, urls: List<String>, index: Int) {
        if (index in urls.indices) preview = NewsPreview(articleId, title, urls.toList(), index)
    }

    fun selectPreview(index: Int) {
        val current = preview ?: return
        if (index in current.urls.indices) preview = current.copy(index = index)
    }

    fun closePreview() {
        preview = null
    }
}

/** All callbacks run on the UI dispatcher, including immediately at a lifecycle or tab transition. */
internal class NewsGalleryActivity(initialNewsSelected: Boolean = false) {
    private var selectedSectionIsNews = initialNewsSelected
    private var hostResumed = false
    var active by mutableStateOf(false)
        private set
    private val registrations = mutableMapOf<Any, (Boolean) -> Unit>()

    fun setNewsSelected(value: Boolean) {
        selectedSectionIsNews = value
        update()
    }

    fun setResumed(value: Boolean) {
        hostResumed = value
        update()
    }

    private fun update() {
        val next = hostResumed && selectedSectionIsNews
        if (next == active) return
        active = next
        registrations.values.toList().forEach { it(next) }
    }

    fun register(update: (Boolean) -> Unit): () -> Unit {
        val token = Any()
        registrations[token] = update
        update(active)
        return { registrations.remove(token)?.invoke(false) }
    }
}

internal enum class NewsPagerChange { None, ShowOwner, AcceptPage }

/** Wait for a commanded page to settle before interpreting other settled pages as user navigation. */
internal class NewsPagerSync(private val onUserMotion: (Boolean) -> Unit = {}) {
    private var knownOwner: Int? = null
    private var awaitingOwner = false

    fun observe(owner: Int, settled: Int, moving: Boolean): NewsPagerChange {
        if (knownOwner != owner) {
            knownOwner = owner
            awaitingOwner = moving || settled != owner
            if (awaitingOwner) return NewsPagerChange.ShowOwner
        }
        if (awaitingOwner) {
            if (moving || settled != owner) return NewsPagerChange.None
            awaitingOwner = false
        }
        onUserMotion(moving)
        if (moving || settled == owner) return NewsPagerChange.None
        knownOwner = settled
        return NewsPagerChange.AcceptPage
    }
}
