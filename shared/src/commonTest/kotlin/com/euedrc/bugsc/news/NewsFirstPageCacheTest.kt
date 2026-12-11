package com.euedrc.bugsc.news

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class NewsFirstPageCacheTest {
    @Test fun androidCurrentCacheRoundTripsWithoutRewritingLinksOrImages() {
        val raw = """
            {
              "cachedAt": 123456789,
              "items": [{
                "title": "标题",
                "tag": "官方",
                "author": "CIG",
                "summary": "摘要",
                "imageUrls": ["https://example.com/a.jpg","https://example.com/b.jpg"],
                "link": "https://Example.com/news?id=1#source",
                "pubDate": "2026-06-08T22:41:48.000Z",
                "postId": ""
              }]
            }
        """.trimIndent()

        val page = assertNotNull(NewsFirstPageCacheCodec.decode(raw))
        assertEquals(123456789L, page.cachedAt)
        assertEquals(
            NewsItem(
                title = "标题",
                tag = "官方",
                author = "CIG",
                summary = "摘要",
                imageUrls = listOf("https://example.com/a.jpg", "https://example.com/b.jpg"),
                link = "https://Example.com/news?id=1#source",
                pubDate = "2026-06-08T22:41:48.000Z",
                postId = "",
            ),
            page.items.single(),
        )
        assertEquals(page, NewsFirstPageCacheCodec.decode(NewsFirstPageCacheCodec.encode(page)))
    }

    @Test fun readsAndroidLegacyThumbnailAlongsideBadRows() {
        val raw = """
            {
              "cachedAt": 123,
              "items": [null, {"title": "坏记录"}, {
                "title": "旧缓存",
                "tag": "官方",
                "author": "CIG",
                "summary": "摘要",
                "thumbnailUrl": "https://example.com/legacy.jpg",
                "link": "https://example.com/news",
                "pubDate": "2026-06-08T22:41:48.000Z",
                "postId": "legacy"
              }]
            }
        """.trimIndent()

        val page = assertNotNull(NewsFirstPageCacheCodec.decode(raw))
        assertEquals("legacy", page.items.single().postId)
        assertEquals(listOf("https://example.com/legacy.jpg"), page.items.single().imageUrls)
    }

    @Test fun malformedRootDoesNotDecodeAsValidEmptyCache() {
        for (raw in listOf(
            "{broken",
            "[]",
            """{"items":[]}""",
            """{"cachedAt":123}""",
            """{"cachedAt":123,"items":{}}""",
            """{"cachedAt":{},"items":[]}""",
            """{"cachedAt":-1,"items":[]}""",
        )) {
            assertNull(NewsFirstPageCacheCodec.decode(raw), raw)
        }
        assertEquals(NewsFirstPageCache(123L, emptyList()), NewsFirstPageCacheCodec.decode("""{"cachedAt":123,"items":[]}"""))
    }
}
