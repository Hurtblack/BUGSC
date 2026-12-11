package com.euedrc.bugsc

import org.junit.Assert.*
import org.junit.Test

class RsiBuybackTest {
    private fun pledge(button: String) = """
        <article class="pledge"><img src="/media/item.jpg"><div class="information">
          <h1>Ship &amp; <span>paint</span></h1><dl><dd>Dec 1, 2026</dd><dd>1</dd><dd>One ship</dd></dl>
          <a class="holosmallbtn" $button>Buy back</a></div></article>
    """.trimIndent()

    @Test fun parsesDistinctPledgesAndOfficialPagination() {
        val page = RsiBuyback.parse(pledge("href='/pledge/buyback/12'") +
            pledge("data-pledgeid='34' data-fromshipid='5'") +
            "<a href='?pagesize=20&amp;page=2'>2</a>", 1)
        assertTrue(page.hasNext)
        assertEquals(listOf(12L, 34L), page.pledges.map { it.pledgeId })
        assertEquals("Ship & paint", page.pledges.first().title)
        assertEquals("Dec 1, 2026", page.pledges.first().date)
        assertEquals("One ship", page.pledges.first().contents)
        assertEquals("https://robertsspaceindustries.com/media/item.jpg", page.pledges.first().imageUrl)
        assertFalse(page.pledges.first().upgrade)
        assertTrue(page.pledges.last().upgrade)
    }

    @Test fun ignoresOtherListsAndOffsitePagination() {
        val page = RsiBuyback.parse(pledge("") + """
            <a href='/en/account/pledges?page=2'>2</a>
            <a href='https://example.com/account/buy-back-pledges?page=2'>2</a>
        """, 1)
        assertFalse(page.hasNext)
        assertNull(page.pledges.single().pledgeId)
    }

    @Test fun readsLabelledFieldsAcrossCurrentAndReorderedMarkup() {
        val html = pledge("data-pledgeId='21' data-toSkuId='12'").replace(
            "<dd>Dec 1, 2026</dd><dd>1</dd><dd>One ship</dd>",
            "<dt>Contained</dt><dd>Upgrade</dd><dt>Reclaim Date</dt><dd>July 21, 2026</dd>"
        )
        val item = RsiBuyback.parse(html, 1).pledges.single()
        assertEquals("Upgrade", item.contents)
        assertEquals("July 21, 2026", item.date)
        assertEquals(21L, item.pledgeId)
        assertTrue(item.upgrade)
    }

    @Test fun recognizesExplicitEmptyList() {
        assertTrue(RsiBuyback.parse("<h1>Buy Back Pledges</h1><p>You have no pledges available.</p>", 1).pledges.isEmpty())
    }

    @Test fun neverTreatsUnexpectedLoginDeniedOrMalformedPagesAsEmpty() {
        listOf("", "<h1>Sign in</h1>", "<h1>Buy Back Pledges</h1>",
            "<h1>Buy Back Pledges</h1><script>'You have no pledges'</script>",
            "<title>Access denied</title>" + pledge(""), "<article class='pledge'><img></article>"
        ).forEach { html -> assertThrows(InventoryParseException::class.java) { RsiBuyback.parse(html, 1) } }
    }
}
