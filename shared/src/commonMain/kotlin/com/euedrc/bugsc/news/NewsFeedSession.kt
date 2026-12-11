package com.euedrc.bugsc.news

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

interface NewsFeedSource {
    suspend fun fetchPage(query: String, page: Int): List<NewsItem>
    suspend fun fetchPageInfo(query: String): NewsPageInfo
}

sealed interface NewsFetchError {
    data object Network : NewsFetchError
    data object Timeout : NewsFetchError
    data object ResponseTooLarge : NewsFetchError
    data object InvalidResponse : NewsFetchError
    data object Verification : NewsFetchError
    data class HttpStatus(val status: Int) : NewsFetchError
}

class NewsFetchException(val error: NewsFetchError) : Exception()

data class NewsFeedRequest(val query: String, val page: Int, val reset: Boolean)

enum class NewsFeedOrigin { CACHED, LIVE }
enum class NewsCacheStatus { UNREAD, READING, MISS, AVAILABLE, CORRUPT, READ_FAILED }
enum class NewsFeedFailureKind { PAGE, PAGE_INFO, CACHE_WRITE }

data class NewsFeedFailure(
    val request: NewsFeedRequest,
    val kind: NewsFeedFailureKind,
    val fetchError: NewsFetchError? = null,
)

data class NewsFeedSnapshot(
    val query: String,
    val page: Int,
    val pageInfo: NewsPageInfo?,
    val items: List<NewsItem>,
    val source: NewsFeedOrigin,
    val updatedAt: Long,
)

data class NewsFeedState(
    val input: String = "",
    val requestedQuery: String? = null,
    val snapshot: NewsFeedSnapshot? = null,
    val loading: NewsFeedRequest? = null,
    val failure: NewsFeedFailure? = null,
    val cacheStatus: NewsCacheStatus = NewsCacheStatus.UNREAD,
) {
    val canLoadMore: Boolean
        get() = loading == null && failure == null && snapshot?.let { committed ->
            committed.pageInfo?.let { committed.page < it.totalPages }
        } == true
}

/**
 * The app owns this session and calls its actions on the same dispatcher as [scope].
 * Generations protect both visible state and the cache's final atomic replace.
 */
class NewsFeedSession(
    private val scope: CoroutineScope,
    private val source: NewsFeedSource,
    private val cache: NewsCacheStorage,
    private val clock: () -> Long,
) {
    private val mutableState = MutableStateFlow(NewsFeedState())
    val state = mutableState.asStateFlow()
    private var requestGeneration = 0L
    private var requestJob: Job? = null
    private var cacheGeneration = 0L
    private var cacheReadJob: Job? = null
    private var cachedHomepage: NewsFeedSnapshot? = null

    fun editInput(value: String) {
        mutableState.value = state.value.copy(input = value)
    }

    fun start(): Job? = if (state.value.requestedQuery == null) submit(firstPage(""), readCache = true) else null

    fun search(): Job? = submit(firstPage(state.value.input.trim()))

    fun refresh(): Job? = submit(firstPage(state.value.requestedQuery.orEmpty()))

    fun retry(): Job? = state.value.failure?.request?.let { submit(it) }

    /** Retries a verification failure once if the captured instance is still current. */
    fun retryIfCurrent(expectedFailure: NewsFeedFailure): Job? {
        if (expectedFailure.fetchError != NewsFetchError.Verification) return null
        if (state.value.failure !== expectedFailure) return null
        return submit(expectedFailure.request)
    }

    fun loadMore(): Job? {
        val current = state.value
        if (!current.canLoadMore) return null
        val committed = checkNotNull(current.snapshot)
        return submit(NewsFeedRequest(committed.query, committed.page + 1, reset = false))
    }

    fun retryCacheRead(): Job? = when (state.value.cacheStatus) {
        NewsCacheStatus.CORRUPT, NewsCacheStatus.READ_FAILED -> readCache()
        else -> null
    }

    private fun firstPage(query: String) = NewsFeedRequest(query, 1, reset = true)

    private fun submit(request: NewsFeedRequest, readCache: Boolean = false): Job? {
        if (!scope.isActive) return null
        val generation = ++requestGeneration
        requestJob?.cancel()
        val next = scope.launch(start = CoroutineStart.LAZY) { load(request, generation) }
        requestJob = next
        val current = state.value
        mutableState.value = current.copy(
            requestedQuery = request.query,
            snapshot = current.snapshot ?: cachedHomepage.takeIf { request.query.isEmpty() },
            loading = request,
            failure = null,
        )
        if (readCache) readCache()
        next.start()
        return next
    }

    private fun readCache(): Job? {
        if (!scope.isActive) return null
        val generation = ++cacheGeneration
        val next = scope.launch(start = CoroutineStart.LAZY) {
            val (status, page) = try {
                val raw = cache.readCache()
                if (raw == null) {
                    NewsCacheStatus.MISS to null
                } else {
                    val decoded = withContext(Dispatchers.Default) { NewsFirstPageCacheCodec.decode(raw) }
                    (if (decoded == null) NewsCacheStatus.CORRUPT else NewsCacheStatus.AVAILABLE) to decoded
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: InvalidNewsCacheEncoding) {
                NewsCacheStatus.CORRUPT to null
            } catch (_: NewsCacheTooLarge) {
                NewsCacheStatus.CORRUPT to null
            } catch (_: Exception) {
                NewsCacheStatus.READ_FAILED to null
            }
            currentCoroutineContext().ensureActive()
            if (generation != cacheGeneration) return@launch
            cachedHomepage = page?.let {
                NewsFeedSnapshot("", 1, null, it.items.distinctBy(NewsItem::identity), NewsFeedOrigin.CACHED, it.cachedAt)
            }
            val current = state.value
            val fallback = cachedHomepage.takeIf { current.requestedQuery == "" }
            mutableState.value = current.copy(snapshot = current.snapshot ?: fallback, cacheStatus = status)
        }
        cacheReadJob = next
        mutableState.value = state.value.copy(cacheStatus = NewsCacheStatus.READING)
        next.start()
        return next
    }

    private suspend fun load(request: NewsFeedRequest, generation: Long) {
        var stage = NewsFeedFailureKind.PAGE
        try {
            ensureCurrent(generation)
            val items = source.fetchPage(request.query, request.page)
            ensureCurrent(generation)
            val snapshot = if (request.reset) {
                stage = NewsFeedFailureKind.PAGE_INFO
                val pageInfo = source.fetchPageInfo(request.query).validate()
                ensureCurrent(generation)
                require(pageInfo.total > 0 || items.isEmpty()) { "News list and page counts disagree" }
                NewsFeedSnapshot(request.query, request.page, pageInfo, items.distinctBy(NewsItem::identity), NewsFeedOrigin.LIVE, clock())
            } else {
                val committed = checkNotNull(state.value.snapshot)
                committed.copy(page = request.page, items = (committed.items + items).distinctBy(NewsItem::identity))
            }
            if (request.reset && request.query.isEmpty()) {
                stage = NewsFeedFailureKind.CACHE_WRITE
                saveAndPublish(snapshot, generation)
            } else {
                publish(snapshot)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            ensureCurrent(generation)
            val failure = NewsFeedFailure(request, stage, (error as? NewsFetchException)?.error)
            mutableState.value = state.value.copy(loading = null, failure = failure)
        } finally {
            if (generation == requestGeneration && scope.isActive && state.value.loading != null) {
                mutableState.value = state.value.copy(loading = null)
            }
        }
    }

    private suspend fun saveAndPublish(snapshot: NewsFeedSnapshot, generation: Long) {
        val raw = withContext(Dispatchers.Default) {
            NewsFirstPageCacheCodec.encode(NewsFirstPageCache(snapshot.updatedAt, snapshot.items))
        }
        ensureCurrent(generation)
        // Keep the staging handle through cancellation so its file can always be removed.
        val write = withContext(NonCancellable) { cache.prepareWrite(raw) }
        try {
            ensureCurrent(generation)
            write.commit()
            ++cacheGeneration
            cacheReadJob?.cancel()
            cachedHomepage = null
            publish(snapshot, cacheStatus = NewsCacheStatus.AVAILABLE)
        } finally {
            withContext(NonCancellable) {
                try {
                    write.discard()
                } catch (_: Exception) {
                    // Cleanup cannot change the already committed cache or the original failure.
                }
            }
        }
    }

    private fun publish(snapshot: NewsFeedSnapshot, cacheStatus: NewsCacheStatus = state.value.cacheStatus) {
        mutableState.value = state.value.copy(snapshot = snapshot, loading = null, failure = null, cacheStatus = cacheStatus)
    }

    private suspend fun ensureCurrent(generation: Long) {
        currentCoroutineContext().ensureActive()
        if (generation != requestGeneration) throw CancellationException()
    }
}
