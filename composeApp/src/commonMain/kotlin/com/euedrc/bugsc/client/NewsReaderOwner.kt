package com.euedrc.bugsc.client

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import com.euedrc.bugsc.news.NewsContentDocument
import com.euedrc.bugsc.news.NewsContentLimit
import com.euedrc.bugsc.news.NewsContentLimitException
import com.euedrc.bugsc.news.NewsContentProjector
import com.euedrc.bugsc.news.NewsItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface NewsReaderBody {
    data object Closed : NewsReaderBody
    data object Loading : NewsReaderBody
    class Ready(val document: NewsContentDocument, val index: NewsReaderIndex) : NewsReaderBody
    data class Failed(val limit: NewsContentLimit?) : NewsReaderBody
}

/** One opened article per host. All commands and published reader state belong to the UI scope. */
internal class NewsReaderOwner(
    private val uiScope: CoroutineScope,
    private val project: suspend (NewsItem) -> NewsContentDocument = NewsContentProjector::project,
) {
    var article by mutableStateOf<NewsItem?>(null, referentialEqualityPolicy())
        private set
    var body by mutableStateOf<NewsReaderBody>(NewsReaderBody.Closed)
        private set
    var position by mutableStateOf<NewsReaderAnchor?>(null)
        private set

    private var generation = 0L
    private var work: Job? = null

    fun open(item: NewsItem): Job {
        // Copy list references at the open event. Their strings are immutable and can be shared.
        val source = item.sourceContent
        val snapshot = item.copy(
            imageUrls = item.imageUrls.toList(),
            sourceContent = source?.copy(detailedDescription = source.detailedDescription.toList()),
        )
        article = snapshot
        position = null
        return start(snapshot)
    }

    fun retry(): Job? {
        if (body !is NewsReaderBody.Failed) return null
        return article?.let(::start)
    }

    fun savePosition(from: NewsReaderBody.Ready, anchor: NewsReaderAnchor) {
        if (body === from && from.index.locate(anchor) != null) position = anchor
    }

    fun clearPosition(from: NewsReaderBody.Ready) {
        if (body === from) position = null
    }

    fun close() {
        invalidate()
        article = null
        position = null
        body = NewsReaderBody.Closed
    }

    private fun invalidate() {
        generation++
        work?.cancel()
        work = null
    }

    private fun start(snapshot: NewsItem): Job {
        invalidate()
        val opening = generation
        body = NewsReaderBody.Loading
        return uiScope.launch {
            val result = try {
                withContext(Dispatchers.Default) {
                    val document = project(snapshot)
                    ensureActive()
                    NewsReaderBody.Ready(document, NewsReaderIndex.build(document))
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (limit: NewsContentLimitException) {
                NewsReaderBody.Failed(limit.limit)
            } catch (_: Exception) {
                NewsReaderBody.Failed(null)
            }
            ensureActive()
            if (generation == opening) body = result
        }.also { work = it }
    }
}
