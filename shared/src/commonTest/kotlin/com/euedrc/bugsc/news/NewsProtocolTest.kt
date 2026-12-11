package com.euedrc.bugsc.news

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class NewsProtocolTest {
    @Test fun parsesNewsAndCleansHtml() {
        val items = NewsProtocol.parsePage("""[{"title":"标题","link":"https://example.com","description":"<p>摘要 &amp; 内容</p><img src='/a.png'>"}]""")
        assertEquals("摘要 & 内容", items.single().summary)
        assertEquals("https://news.citizenwiki.cn/a.png", items.single().imageUrls.single())
    }
    @Test fun requestContainsSearch() { assertTrue(NewsProtocol.pageRequest(2, "飞船").contains("飞船")) }

    // Same response values as Android's NewsClientTest.
    @Test fun preservesAndroidGoldenSummariesAndImageOrder(): Unit = runBlocking {
        val items = NewsProtocol.parsePage(
            """
            [
              {
                "title":"【每周简报】",
                "author":"CIG",
                "description":"上周，Alpha 4.8.1 正式上线。",
                "link":"https://tieba.baidu.com/p/10778659737",
                "pubDate":"2026-06-08T22:41:48.000Z",
                "postId":"10778659737",
                "detailedDescription":[
                  "<img src=\"https://example.com/a.jpg\" /><br><br>上周，Alpha 4.8.1 正式上线。",
                  "<img src=\"//cdn.example.com/a-2.jpg\"><img src=\"https://example.com/a.jpg\">更多修复仍在进行中。"
                ],
                "tag":"官方"
              },
              {
                "title":"【商店捆绑包】",
                "author":"CIG",
                "description":"",
                "link":"https://tieba.baidu.com/p/10780681312",
                "pubDate":"2026-06-09T16:39:37.000Z",
                "postId":"10780681312",
                "detailedDescription":["<img src=\"https://example.com/b.jpg\" /><br><br>六月商店捆绑包现已上线。"],
                "tag":"官方"
              },
              {
                "title":"图片资讯",
                "author":"CIG",
                "description":"<img src=\"http://i2.hdslb.com/image.jpg\">",
                "link":"https://example.com/news",
                "pubDate":"",
                "postId":"image-news",
                "detailedDescription":["<img src=\"http://i2.hdslb.com/image.jpg\"><br>这是正文摘要"],
                "tag":"官方"
              }
            ]
            """.trimIndent(),
        )

        assertEquals(listOf("【每周简报】", "【商店捆绑包】", "图片资讯"), items.map(NewsItem::title))
        assertEquals(
            listOf("上周，Alpha 4.8.1 正式上线。", "六月商店捆绑包现已上线。", "这是正文摘要"),
            items.map(NewsItem::summary),
        )
        assertEquals(
            listOf(
                listOf("https://example.com/a.jpg", "https://cdn.example.com/a-2.jpg"),
                listOf("https://example.com/b.jpg"),
                listOf("https://i2.hdslb.com/image.jpg"),
            ),
            items.map(NewsItem::imageUrls),
        )
        val documents = items.map { NewsContentProjector.project(it) }
        assertEquals(List(3) { NewsContentKind.DETAILS }, documents.map { it.kind })
        assertEquals(
            listOf(
                listOf("https://example.com/a.jpg", "上周，Alpha 4.8.1 正式上线。", "https://cdn.example.com/a-2.jpg", "https://example.com/a.jpg", "更多修复仍在进行中。"),
                listOf("https://example.com/b.jpg", "六月商店捆绑包现已上线。"),
                listOf("https://i2.hdslb.com/image.jpg", "这是正文摘要"),
            ),
            documents.map { doc -> doc.blocks.map { if (it is NewsContentBlock.Image) it.url else (it as NewsContentBlock.Text).text } },
        )
        assertEquals(NewsPageInfo(1095, 73), NewsProtocol.parsePageInfo("""{"total":1095,"totalPages":73}"""))
    }

    @Test fun cleansSummarySeparatorsAndSkipsBlankImageSourcesLikeAndroid() {
        val followingImages = (2..9).joinToString("") { "<img src='/media/$it.jpg'>" }
        val raw = """
            [{
                "title":"图片资讯",
                "link":"https://example.com/news",
                "description":"<p>甲 . 乙</p><img src='   '><img src=' /media/1.jpg '>",
                "detailedDescription":["$followingImages"]
            }]
        """.trimIndent()

        val item = NewsProtocol.parsePage(raw).single()
        assertEquals("甲 乙", item.summary)
        assertEquals((1..8).map { "https://news.citizenwiki.cn/media/$it.jpg" }, item.imageUrls)
    }

    @Test fun invalidRecordsDoNotHideFollowingValidRecords() {
        val items = NewsProtocol.parsePage(
            """
            [
              null,
              "bad record",
              {"title":7,"link":"https://example.com/missing-title"},
              {"title":"坏链接","link":{}},
              {"title":"无链接"},
              {"title":"第一条","link":"https://news.example.test/post?id=1#source",
               "detailedDescription":[{},null,"<p>摘要</p>"]},
              {"title":"第二条","link":"https://News.example.test/post?id=2",
               "author":{},"description":[],"detailedDescription":"bad optional field"}
            ]
            """.trimIndent(),
        )

        assertEquals(listOf("第一条", "第二条"), items.map(NewsItem::title))
        assertEquals(listOf("摘要", ""), items.map(NewsItem::summary))
        assertEquals(
            listOf("https://news.example.test/post?id=1#source", "https://News.example.test/post?id=2"),
            items.map(NewsItem::link),
        )
    }

    @Test fun invalidPageRootIsNotTreatedAsEmpty() {
        for (raw in listOf("{}", "null", "[", "<html>")) {
            assertFails(raw) { NewsProtocol.parsePage(raw) }
        }
        assertEquals(emptyList(), NewsProtocol.parsePage("[]"))
    }

    @Test fun validatesPageInfoFieldsAndDistinguishesAValidEmptyResult() {
        for (raw in listOf(
            """[]""",
            """{}""",
            """{"total":0}""",
            """{"total":null,"totalPages":0}""",
            """{"total":0,"totalPages":{}}""",
            """{"total":"0","totalPages":0}""",
            """{"total":0,"totalPages":0.5}""",
            """{"total":2147483648,"totalPages":1}""",
            """{"total":-1,"totalPages":1}""",
            """{"total":1,"totalPages":-1}""",
            """{"total":1,"totalPages":0}""",
            """{"total":0,"totalPages":2}""",
            """{"total":1,"totalPages":2}""",
        )) {
            assertFails(raw) { NewsProtocol.parsePageInfo(raw) }
        }
        assertEquals(NewsPageInfo(0, 0), NewsProtocol.parsePageInfo("""{"total":0,"totalPages":0}"""))
        assertEquals(NewsPageInfo(0, 1), NewsProtocol.parsePageInfo("""{"total":0,"totalPages":1}"""))
    }
}
