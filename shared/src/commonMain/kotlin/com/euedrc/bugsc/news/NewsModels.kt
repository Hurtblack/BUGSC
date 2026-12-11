package com.euedrc.bugsc.news

import kotlinx.serialization.json.*

/** Original source strings in service order, including their whitespace and markup. */
data class NewsSourceContent(val description: String, val detailedDescription: List<String>)

data class NewsItem(
    val title: String,
    val tag: String,
    val author: String,
    val summary: String,
    val imageUrls: List<String>,
    val link: String,
    val pubDate: String,
    val postId: String,
    val sourceContent: NewsSourceContent? = null,
) {
    val identity: String get() = if (postId.isNotBlank()) "id:$postId" else "link:$link"
}

data class NewsPageInfo(val total: Int, val totalPages: Int)

internal fun NewsPageInfo.validate(): NewsPageInfo {
    // Empty feeds can use either zero pages or a single empty first page.
    require(if (total == 0) totalPages in 0..1 else total > 0 && totalPages in 1..total) {
        "Invalid news page counts"
    }
    return this
}

object NewsProtocol {
    const val newsUrl = "https://news.citizenwiki.cn/v2/api/news"
    const val pageInfoUrl = "https://news.citizenwiki.cn/v2/api/page_size"

    fun pageRequest(page: Int, search: String): String = buildJsonObject {
        put("message_type", "新闻")
        put("page_number", page)
        put("search_text", search)
    }.toString()

    fun pageInfoRequest(search: String): String = buildJsonObject {
        put("message_type", "新闻")
        put("search_text", search)
    }.toString()

    fun parsePage(body: String): List<NewsItem> = Json.parseToJsonElement(body).jsonArray.mapNotNull { element ->
        val item = element as? JsonObject ?: return@mapNotNull null
        val title = item.newsText("title").trim()
        val link = item.newsText("link")
        if (title.isBlank() || link.isBlank()) return@mapNotNull null
        val description = item.newsText("description")
        val detailed = (item["detailedDescription"] as? JsonArray)?.mapNotNull { it.newsString() }.orEmpty()
        val cardDetails = detailed.mapNotNull { it.trim().takeIf(String::isNotEmpty) }
        NewsItem(
            title = title,
            tag = item.newsText("tag").trim(),
            author = item.newsText("author").trim(),
            summary = summaryFromHtml(description.trim()).ifBlank { summaryFromHtml(cardDetails.joinToString("\n")) },
            imageUrls = extractImageUrls(description.trim(), cardDetails),
            link = link,
            pubDate = item.newsText("pubDate").trim(),
            postId = item.newsText("postId").trim(),
            sourceContent = NewsSourceContent(description, detailed),
        )
    }

    fun parsePageInfo(body: String): NewsPageInfo {
        val root = Json.parseToJsonElement(body).jsonObject
        return NewsPageInfo(root.pageCount("total"), root.pageCount("totalPages")).validate()
    }

    private fun JsonObject.pageCount(key: String): Int =
        (this[key] as? JsonPrimitive)?.takeUnless(JsonPrimitive::isString)?.intOrNull
            ?: throw IllegalArgumentException("Invalid news page count")

    fun summaryFromHtml(html: String): String = html
        .replace(Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("<iframe\\b[^>]*>.*?</iframe>", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("</?(h1|h2|h3|p|div|li|ul|ol)[^>]*>", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("<[^>]+>"), " ")
        .replace("&nbsp;", " ").replace("&quot;", "\"").replace("&amp;", "&")
        .replace(Regex("\\s+"), " ")
        .replace(" . ", " ")
        .trim()

    fun extractImageUrls(description: String, detailed: List<String>): List<String> =
        sequenceOf(description).plus(detailed.asSequence()).flatMap { html ->
            Regex("""<img\b[^>]*src=["']([^"']+)["']""", RegexOption.IGNORE_CASE).findAll(html)
                .mapNotNull { it.groupValues[1].trim().takeIf(String::isNotEmpty) }
        }.map(::normalizeNewsImageUrl).distinct().take(8).toList()

}

internal fun normalizeNewsImageUrl(raw: String): String = when {
    raw.startsWith("http://") -> "https://${raw.removePrefix("http://")}"
    raw.startsWith("//") -> "https:$raw"
    raw.startsWith("/") -> "https://news.citizenwiki.cn$raw"
    else -> raw
}

internal fun JsonObject.newsText(key: String): String = this[key].newsString().orEmpty()

internal fun JsonArray.newsStrings(): List<String> =
    mapNotNull { it.newsString()?.trim()?.takeIf(String::isNotEmpty) }

internal fun JsonElement?.newsString(): String? =
    (this as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content
