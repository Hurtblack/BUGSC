package com.euedrc.bugsc.client

import com.euedrc.bugsc.news.NewsCacheStorage
import com.euedrc.bugsc.news.NewsFeedSession
import com.euedrc.bugsc.news.NewsFeedSource
import com.euedrc.bugsc.news.NewsFetchError
import com.euedrc.bugsc.news.NewsFetchException
import com.euedrc.bugsc.news.NewsProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal expect fun platformNewsCacheStorage(): NewsCacheStorage
internal expect fun formatNewsTimestamp(epochMillis: Long): String

internal fun newsFeedSession(scope: CoroutineScope) =
    NewsFeedSession(scope, PlatformNewsSource, platformNewsCacheStorage()) { currentEpochSeconds() * 1_000 }

private object PlatformNewsSource : NewsFeedSource {
    private val headers = mapOf("User-Agent" to "SCMobiGlas-iOS")

    override suspend fun fetchPage(query: String, page: Int) =
        fetch(NewsProtocol.newsUrl, NewsProtocol.pageRequest(page, query), NewsProtocol::parsePage)

    override suspend fun fetchPageInfo(query: String) =
        fetch(NewsProtocol.pageInfoUrl, NewsProtocol.pageInfoRequest(query), NewsProtocol::parsePageInfo)

    private suspend fun <T> fetch(url: String, request: String, parse: (String) -> T): T {
        val response = try {
            platformPost(ServiceScope.NEWS, url, request, headers)
        } catch (failure: TransportException) {
            throw NewsFetchException(when (failure.failure) {
                TransportFailure.TIMEOUT -> NewsFetchError.Timeout
                TransportFailure.TOO_LARGE -> NewsFetchError.ResponseTooLarge
                TransportFailure.INVALID_REQUEST, TransportFailure.NETWORK -> NewsFetchError.Network
            })
        }
        return withContext(Dispatchers.Default) {
            decodeNewsResponse(response.status, response.body, parse, response.newsVerificationRequired)
        }
    }
}

private val htmlDocument = Regex("""^<(?:!doctype\s+html\b|html\b)""", RegexOption.IGNORE_CASE)
private val cloudflareChallengeScript = Regex(
    """<script\b[^>]*\ssrc\s*=\s*["'][^"']*/cdn-cgi/challenge-platform/|\bwindow\._cf_chl_opt\s*=""",
    RegexOption.IGNORE_CASE,
)

internal fun <T> decodeNewsResponse(
    status: Int,
    body: String,
    parse: (String) -> T,
    newsVerificationRequired: Boolean = false,
): T {
    if (newsVerificationRequired) throw NewsFetchException(NewsFetchError.Verification)
    if (status in 200..299 || status == 403) {
        val document = body.trimStart { it.isWhitespace() || it == '\uFEFF' }
        if (htmlDocument.containsMatchIn(document) && cloudflareChallengeScript.containsMatchIn(document)) {
            throw NewsFetchException(NewsFetchError.Verification)
        }
    }
    if (status !in 200..299) throw NewsFetchException(NewsFetchError.HttpStatus(status))
    return try {
        parse(body)
    } catch (_: IllegalArgumentException) {
        throw NewsFetchException(NewsFetchError.InvalidResponse)
    }
}
