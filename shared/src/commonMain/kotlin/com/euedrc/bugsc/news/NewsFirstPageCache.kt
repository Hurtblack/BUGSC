package com.euedrc.bugsc.news

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

data class NewsFirstPageCache(val cachedAt: Long, val items: List<NewsItem>)

const val NEWS_FIRST_PAGE_CACHE_MAX_BYTES = 8 * 1024 * 1024

/** Compatible with the Android first-page payload, including the older thumbnail field. */
object NewsFirstPageCacheCodec {
    fun encode(page: NewsFirstPageCache): String = buildJsonObject {
        put("cachedAt", page.cachedAt)
        put("items", buildJsonArray {
            page.items.forEach { item ->
                add(buildJsonObject {
                    put("title", item.title)
                    put("tag", item.tag)
                    put("author", item.author)
                    put("summary", item.summary)
                    put("imageUrls", JsonArray(item.imageUrls.map(::JsonPrimitive)))
                    put("link", item.link)
                    put("pubDate", item.pubDate)
                    put("postId", item.postId)
                    item.sourceContent?.let { source ->
                        put("sourceContent", buildJsonObject {
                            put("description", source.description)
                            put("detailedDescription", JsonArray(source.detailedDescription.map(::JsonPrimitive)))
                        })
                    }
                })
            }
        })
    }.toString()

    fun decode(raw: String): NewsFirstPageCache? {
        val root = try {
            Json.parseToJsonElement(raw) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        } ?: return null
        val cachedAt = (root["cachedAt"] as? JsonPrimitive)?.takeUnless(JsonPrimitive::isString)?.longOrNull
            ?.takeIf { it >= 0 } ?: return null
        val rows = root["items"] as? JsonArray ?: return null
        val items = rows.mapNotNull { row ->
            val item = row as? JsonObject ?: return@mapNotNull null
            // A malformed new payload invalidates the cache, even if other rows could be restored.
            val source = item["sourceContent"]?.let { element ->
                val fields = element as? JsonObject ?: return null
                val description = fields["description"].newsString() ?: return null
                val details = fields["detailedDescription"] as? JsonArray ?: return null
                NewsSourceContent(description, details.map { it.newsString() ?: return null })
            }
            val title = item.newsText("title").trim()
            val link = item.newsText("link")
            if (title.isBlank() || link.isBlank()) return@mapNotNull null
            val imageUrls = (item["imageUrls"] as? JsonArray)?.newsStrings()
                ?: listOfNotNull(item.newsText("thumbnailUrl").trim().takeIf { it.isNotEmpty() && it != "null" })
            NewsItem(
                title = title,
                tag = item.newsText("tag"),
                author = item.newsText("author"),
                summary = item.newsText("summary"),
                imageUrls = imageUrls,
                link = link,
                pubDate = item.newsText("pubDate"),
                postId = item.newsText("postId").trim(),
                sourceContent = source,
            )
        }
        return NewsFirstPageCache(cachedAt, items)
    }
}

interface NewsCacheStorage {
    /**
     * Missing entries return null. I/O failure throws. Invalid UTF-8 and oversize records throw
     * [InvalidNewsCacheEncoding] and [NewsCacheTooLarge] respectively.
     */
    suspend fun readCache(): String?

    /**
     * Reject UTF-8 above [NEWS_FIRST_PAGE_CACHE_MAX_BYTES] before staging. Clean up staged files on
     * failure and leave the live cache intact.
     */
    suspend fun prepareWrite(raw: String): NewsCacheWrite
}

class InvalidNewsCacheEncoding : Exception()
class NewsCacheTooLarge : Exception()

interface NewsCacheWrite {
    /**
     * Replace the previous file atomically or throw without modifying it. Called on the owner
     * dispatcher after a generation check. This is a short rename and must not suspend or call back.
     */
    fun commit()

    /** Remove any temporary resources, including after a successful commit. */
    suspend fun discard()
}
