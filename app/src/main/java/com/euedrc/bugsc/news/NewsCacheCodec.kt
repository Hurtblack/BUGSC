package com.euedrc.bugsc.news

object NewsCacheCodec {
    fun encode(items: List<NewsItem>, cachedAt: Long): String =
        NewsFirstPageCacheCodec.encode(NewsFirstPageCache(cachedAt, items))

    fun decode(raw: String): NewsFirstPageCache? = NewsFirstPageCacheCodec.decode(raw)
}
