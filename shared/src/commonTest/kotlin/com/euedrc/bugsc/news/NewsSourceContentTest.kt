package com.euedrc.bugsc.news

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NewsSourceContentTest {
    private val legacy = NewsItem("title", "", "", "legacy <img src='/x'>", listOf("/card"), "https://Example.test/A?Q=1#F", "", "")

    private fun article(vararg details: String, description: String = "") =
        legacy.copy(sourceContent = NewsSourceContent(description, details.toList()))

    @Test fun retainsExactSourceStringsAcrossNetworkAndCache() {
        val raw = """[{"title":"title","link":"https://Example.test/A?Q=1#F",
            "description":"  <p>摘要</p>\n","detailedDescription":["", {}, " a ", 4, null, "\n<p>后文</p> "]}]"""
        val item = NewsProtocol.parsePage(raw).single()
        assertEquals(NewsSourceContent("  <p>摘要</p>\n", listOf("", " a ", "\n<p>后文</p> ")), item.sourceContent)
        assertEquals("摘要", item.summary)
        assertEquals("link:https://Example.test/A?Q=1#F", item.identity)
        val page = NewsFirstPageCache(1, listOf(item))
        val encoded = NewsFirstPageCacheCodec.encode(page)
        val row = Json.parseToJsonElement(encoded).jsonObject.getValue("items").jsonArray.single().jsonObject
        assertEquals(setOf("description", "detailedDescription"), row.getValue("sourceContent").jsonObject.keys)
        assertEquals(page, NewsFirstPageCacheCodec.decode(encoded))
    }

    @Test fun malformedOptionalSourceInvalidatesCacheInsteadOfDiscardingIt() {
        for (source in listOf("null", "42", "[]", "{}", """{"description":1,"detailedDescription":[]}""",
            """{"description":"x"}""", """{"description":"x","detailedDescription":"x"}""",
            """{"description":"x","detailedDescription":["ok", null]}""")) {
            val raw = """{"cachedAt":1,"items":[{"title":"old","link":"a"},{"title":"new","link":"b","sourceContent":$source}]}"""
            assertNull(NewsFirstPageCacheCodec.decode(raw), source)
        }
    }

    @Test fun detailsOwnTheBodyIncludingRepeatedSentencesAndAllImagePositions(): Unit = runBlocking {
        val tail = "后续段落。".repeat(2000)
        val pictures = (1..9).joinToString("") { "<img src='/img/$it'>" }
        val raw = """[{"title":"每周简报","link":"https://Example.test/A?Q=1#F","description":"上周更新。",
            "detailedDescription":["<p>上周更新。</p>$pictures","<img src='/img/1'><p>上周更新。</p><p>$tail</p>"]}]"""
        val item = NewsProtocol.parsePage(raw).single()
        val document = NewsContentProjector.project(item)
        val origin = "https://news.citizenwiki.cn"
        assertEquals(NewsContentKind.DETAILS, document.kind)
        assertEquals((1..8).map { "$origin/img/$it" }, item.imageUrls)
        assertEquals(listOf("上周更新。") + ((1..9).toList() + 1).map { "$origin/img/$it" } + listOf("上周更新。", tail),
            document.blocks.map { if (it is NewsContentBlock.Image) it.url else (it as NewsContentBlock.Text).text })
        assertEquals(document.blocks.size, document.blocks.map { it.key }.distinct().size)
        val restored = NewsFirstPageCacheCodec.decode(NewsFirstPageCacheCodec.encode(NewsFirstPageCache(1, listOf(item))))
        assertEquals(document, NewsContentProjector.project(assertNotNull(restored).items.single()))
    }

    @Test fun choosesDisplayableDetailsThenDescriptionOrLiteralLegacySummary(): Unit = runBlocking {
        val imageOnly = NewsContentProjector.project(article("<img src=' http://cdn.example/a ' alt='图'>", description = "摘要"))
        assertEquals(NewsContentKind.DETAILS, imageOnly.kind)
        assertEquals("https://cdn.example/a", (imageOnly.blocks.single() as NewsContentBlock.Image).url)
        val fallback = NewsContentProjector.project(article("<iframe>private</iframe>", description = "<p>说明</p>"))
        assertEquals(NewsContentKind.SUMMARY, fallback.kind)
        assertEquals("说明", (fallback.blocks.single() as NewsContentBlock.Text).text)
        assertTrue(fallback.omittedEmbeddedContent)
        val raw = """{"cachedAt":1,"items":[{"title":"title","link":"link","summary":"legacy <img src='/x'>","thumbnailUrl":"/card"}]}"""
        val old = NewsFirstPageCacheCodec.decode(raw)!!.items.single()
        assertNull(old.sourceContent)
        val summary = NewsContentProjector.project(old)
        assertEquals(NewsContentKind.SUMMARY, summary.kind)
        assertEquals(old.summary, (summary.blocks.single() as NewsContentBlock.Text).text)
        for (empty in listOf(old.copy(summary = ""), article("<style>body{}</style>", description = "<br>"))) {
            val document = NewsContentProjector.project(empty)
            assertEquals(NewsContentKind.EMPTY, document.kind)
            assertTrue(document.blocks.isEmpty())
        }
    }

    @Test fun headingsParagraphsListItemsLineBreaksAndMalformedInlineTextRetainOrder(): Unit = runBlocking {
        val doc = NewsContentProjector.project(article(
            "<h2>标题</h2><p>甲<strong>乙</strong><br>丙</p><ul><li>一<li>二</ul>",
            "<unknown>尾�字<b>仍可见",
        ))
        val heading = doc.blocks.first() as NewsContentBlock.Heading
        assertEquals(2, heading.level)
        assertEquals("标题", heading.text)
        assertEquals(listOf("甲乙\n丙", "一", "二", "尾�字仍可见"), doc.blocks.drop(1).map { (it as NewsContentBlock.Text).text })
        assertFalse(doc.omittedEmbeddedContent)
    }

    @Test fun inactiveSubtreesAndPageResourcesCannotBecomeBlocks(): Unit = runBlocking {
        val hidden = "<img src='/hidden'>不可见"
        val doc = NewsContentProjector.project(article(
            """<!DOCTYPE html SYSTEM "https://dtd.example.test/news.dtd"><meta http-equiv="refresh" content="0; URL=/go">
                <link rel="stylesheet" href="/sheet"><script>$hidden</script><style>$hidden</style>
                <form><div>$hidden</div></form><iframe>$hidden</iframe><object>$hidden</object>
                <embed src="/hidden"><frame src="/hidden"><p onclick="go()" style="background:url(/hidden)">可见</p>
                <wrapper><img src="//cdn.example.test/visible" onerror="go()"></wrapper>""",
        ))
        assertTrue(doc.omittedEmbeddedContent)
        assertEquals(2, doc.blocks.size)
        assertEquals("可见", (doc.blocks[0] as NewsContentBlock.Text).text)
        assertEquals("https://cdn.example.test/visible", (doc.blocks[1] as NewsContentBlock.Image).url)
    }

    @Test fun decodesUnicodeEntitiesOnceAndHandlesAnInvalidEntityLocally(): Unit = runBlocking {
        val doc = NewsContentProjector.project(article(
            "<p>&#128640; &#x1F680; &NotEqualTilde; &madeUp; &amp;lt; &lt;script&gt; &#x110000; 后</p>" +
                "<img src='/a?q=1&amp;r=2' alt='图&#x1F680; &amp;lt;'>",
        ))
        assertEquals("🚀 🚀 ≂̸ &madeUp; &lt; <script> &#x110000; 后", (doc.blocks.first() as NewsContentBlock.Text).text)
        val image = doc.blocks.last() as NewsContentBlock.Image
        assertEquals("https://news.citizenwiki.cn/a?q=1&r=2", image.url)
        assertEquals("图🚀 &lt;", image.alt)
    }

    @Test fun numericReferencesWithLongLeadingZerosRetainAdjacentTextAndInvalidReferences(): Unit = runBlocking {
        val zeros = "0".repeat(128)
        val invalid = "&#x${zeros}110000;"
        val raw = "前&#${zeros}128640;&#X${zeros}1f680;$invalid&amp;后"
        val doc = NewsContentProjector.project(article(raw))
        assertEquals("前🚀🚀$invalid&后", (doc.blocks.single() as NewsContentBlock.Text).text)
    }

    @Test fun datalistFallbackStaysHiddenThroughInputAndSelectUntilItsSourceClose(): Unit = runBlocking {
        for (inner in listOf(
            "<input>hidden fallback<img src='/hidden'>",
            "<select><option>choice</option></select><span>hidden fallback</span>",
            "<datalist><input>hidden inner</datalist>hidden outer",
        )) {
            val html = "<datalist>$inner</datalist>"
            val summary = NewsContentProjector.project(article(html, description = "来源摘要"))
            assertTrue(summary.omittedEmbeddedContent)
            assertEquals(NewsContentKind.SUMMARY, summary.kind)
            assertEquals("来源摘要", (summary.blocks.single() as NewsContentBlock.Text).text)
            val details = NewsContentProjector.project(article("<p>之前</p>$html<p>之后</p>"))
            assertEquals(listOf("之前", "之后"), details.blocks.map { (it as NewsContentBlock.Text).text })
        }
    }

    @Test fun closingAnAncestorEndsItsOmittedControlsAndPreservesFollowingText(): Unit = runBlocking {
        for (hidden in listOf("<button>隐藏", "<datalist><input>隐藏")) {
            val doc = NewsContentProjector.project(article("<div>$hidden</div><p>正文</p>"))
            assertEquals(NewsContentKind.DETAILS, doc.kind)
            assertTrue(doc.omittedEmbeddedContent)
            assertEquals("正文", (doc.blocks.single() as NewsContentBlock.Text).text)
        }
    }

    @Test fun closingAnInnerElementPreservesTheOuterDatalistUntilItsOwnEnd(): Unit = runBlocking {
        for (surrounding in listOf(false, true)) {
            val control = "<datalist><input><div>隐藏甲</div>隐藏乙<img src='/hidden'></datalist>"
            val html = if (surrounding) "<div>$control</div><p>正文</p>" else "$control<p>正文</p>"
            val doc = NewsContentProjector.project(article(html))
            assertEquals(NewsContentKind.DETAILS, doc.kind)
            assertTrue(doc.omittedEmbeddedContent)
            assertEquals("正文", (doc.blocks.single() as NewsContentBlock.Text).text)
        }
    }

    @Test fun standaloneOutputAndEmbedFallbacksCannotSupplyReaderTextOrImages(): Unit = runBlocking {
        for (tag in listOf("output", "noframes", "noembed")) {
            val hidden = "<$tag>隐藏<img src='/hidden'></$tag>"
            val fallback = NewsContentProjector.project(article(hidden, description = "摘要"))
            assertTrue(fallback.omittedEmbeddedContent, tag)
            assertEquals(NewsContentKind.SUMMARY, fallback.kind, tag)
            assertEquals("摘要", (fallback.blocks.single() as NewsContentBlock.Text).text, tag)

            val body = NewsContentProjector.project(article("$hidden<p>后文</p>"))
            assertEquals(NewsContentKind.DETAILS, body.kind, tag)
            assertEquals("后文", (body.blocks.single() as NewsContentBlock.Text).text, tag)
        }
    }

    @Test fun longSingleTextTokenKeepsRepeatedAndUnterminatedAmpersands(): Unit = runBlocking {
        val prefix = "&x".repeat(128 * 1024)
        val suffix = "z".repeat(64 * 1024)
        val html = "$prefix&amp;&notReallyAnEntity;&#xD800;尾&$suffix"
        val doc = NewsContentProjector.project(article(html))
        assertEquals("$prefix&&notReallyAnEntity;&#xD800;尾&$suffix", (doc.blocks.single() as NewsContentBlock.Text).text)
    }

    @Test fun limitsFailExplicitlyAcrossFragmentsAndInsideOmittedSubtrees(): Unit = runBlocking {
        val cases = listOf(
            NewsContentLimit.INPUT to article("x".repeat(4 * 1024 * 1024), description = "y".repeat(4 * 1024 * 1024 + 1)),
            NewsContentLimit.DEPTH to article("<form>" + "<div>".repeat(129) + "x"),
            NewsContentLimit.BLOCKS to article("<p>x</p>".repeat(4096), "<p>one too many</p>"),
        )
        for ((expected, item) in cases) {
            assertEquals(expected, assertFailsWith<NewsContentLimitException> { NewsContentProjector.project(item) }.limit)
        }
    }

    @Test fun callerCancellationPropagatesAtProjectionEntry(): Unit = runBlocking {
        var observed = false
        launch {
            cancel(CancellationException("reader closed"))
            assertFailsWith<CancellationException> { NewsContentProjector.project(article("body")) }
            observed = true
        }.join()
        assertTrue(observed)
    }
}
