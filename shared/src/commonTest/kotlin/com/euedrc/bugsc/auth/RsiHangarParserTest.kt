package com.euedrc.bugsc.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RsiHangarParserTest {
    private val pledge = """<div class="row"><input class="js-pledge-id" value="opaque-42"></div>"""

    @Test fun parsesMinimalPledgeRow() {
        val html = """<div class="row"><input class="js-pledge-id" value="42"><input class="js-pledge-name" value="Avenger Titan"><input class="js-pledge-value" value="$60.00"><span class="availability">Giftable</span><button class="js-gift"></button></div>"""
        val item = RsiHangarParser.parse(html, 1).single()
        assertEquals("Avenger Titan", item.name)
        assertEquals(6000, item.priceCents)
    }

    @Test fun decodesActivePledgeFieldsAndOnlyCountsActivePaginationLinks() {
        val html = """
            <div class="row">layout</div>
            <div class="row"><input value="opaque-42" class="js-pledge-id">
              <input class="js-pledge-name" value="Avenger Titan Contains extras">
              <input class="js-pledge-value" value="$60.00">
              <span class="availability">Giftable</span><span title="Lifetime Insurance"></span>
              <button class="js-gift"></button><button class="js-reclaim"></button>
              <button class="js-apply-upgrade"></button>
            </div>
            <!-- <a href="/account/pledges?page=17">17</a> -->
            <script>var fake = '<a href="/account/pledges?page=99">99</a>';</script>
            <a href="/en/account/pledges?page=2">2</a>
        """.trimIndent()
        val page = RsiHangarParser.decodeResponse(200, html, 2)
        assertEquals(listOf(RsiHangarItem("opaque-42", "Avenger Titan", 6000, "Giftable",
            "Lifetime Insurance", 2, true, true, true)), page.items)
        assertFalse(page.hasMore)
        assertTrue(RsiHangarParser.decodeResponse(200, html, 1).hasMore)
        assertTrue(RsiHangarParser.decodeResponse(200, pledge, 1).hasMore)
    }

    @Test fun successfulHttpDenialRecognizesEachAndroidSignal() {
        for (signal in listOf("<title lang='en'>  ACCESS DENIED - RSI</title>",
            "<script data-sub-category='denied'></script>")) {
            val error = assertFailsWith<RsiHangarException> {
                RsiHangarParser.decodeResponse(200, "<html><head>$signal</head><body>$pledge</body></html>", 1)
            }
            assertEquals(RsiHangarFailure.ACCESS_DENIED, error.failure)
            assertNull(error.cause)
        }
    }

    @Test fun nonSuccessHttpRetainsStatusAndDiscardsResponseBody() {
        val error = assertFailsWith<RsiHangarException> {
            RsiHangarParser.decodeResponse(403,
                "<html><title>Access denied fixture-private-body</title></html>", 1)
        }
        assertEquals(RsiHangarFailure.HTTP_STATUS, error.failure)
        assertEquals(403, error.httpStatus)
        assertFalse(error.toString().contains("fixture-private-body"))
        assertNull(error.cause)
    }

    @Test fun markersOutsideARealPledgeAndUnconfirmedEmptyDocumentsFailSafely() {
        for (body in listOf(
            """{"html":"<div class='row'><input class='js-pledge-id' value='opaque'></div>"}""",
            "<html><!-- $pledge --></html>", "<html><script>$pledge</script></html>",
            "<html><template>$pledge</template></html>", "<div>js-pledge-id</div>",
            "<input class='js-pledge-id' value='no-row'>",
            "<html><title>My Hangar</title><div class='list-items'></div></html>",
        )) {
            val error = assertFailsWith<RsiHangarException> { RsiHangarParser.parse(body, 1) }
            assertEquals(RsiHangarFailure.UNRECOGNIZED_RESPONSE, error.failure)
            assertNull(error.cause)
        }
    }

    @Test fun malformedPledgeRowFailsTheWholePage() {
        for (field in listOf("<input class='js-pledge-id'>",
            "<input class='js-pledge-id' value='  '>", "<input class='js-pledge-name' value='item'>")) {
            val error = assertFailsWith<RsiHangarException> {
                RsiHangarParser.parse("$pledge<div class='row'>$field</div>", 2)
            }
            assertEquals(RsiHangarFailure.UNRECOGNIZED_RESPONSE, error.failure)
        }
    }

    @Test fun actionOnlyPledgeRowCannotBeDroppedFromATerminalPage() {
        for (action in listOf("js-reclaim", "js-apply-upgrade", "js-gift", "js-upgrade-data")) {
            val body = "$pledge<div class='row'><button class='$action'></button></div>" +
                "<a href='/en/account/pledges?page=1'>1</a>"
            val error = assertFailsWith<RsiHangarException> { RsiHangarParser.decodeResponse(200, body, 1) }
            assertEquals(RsiHangarFailure.UNRECOGNIZED_RESPONSE, error.failure)
        }
    }

    @Test fun queryRelativeNextLinkContinuesOnTheCurrentPledgeRoute() {
        val body = "$pledge<a href='/en/account/pledges?page=1'>1</a>" +
            "<a href='?page=2'>Next</a><a href='/other?page=99'>Other</a>"
        assertEquals(2, RsiHangarParser.maxLinkedPage(body))
        assertTrue(RsiHangarParser.decodeResponse(200, body, 1).hasMore)
        assertFalse(RsiHangarParser.decodeResponse(200, body, 2).hasMore)
    }

    @Test fun relativeNextLinksResolveAgainstTheOfficialPledgeRequestPath() {
        for (path in listOf("pledges", "./pledges", "/account/pledges", "/en/account/pledges",
            "https://robertsspaceindustries.com/en/account/pledges")) {
            val body = "$pledge<a href='?page=1'>1</a><a href='$path?page=2'>Next</a>"
            assertTrue(RsiHangarParser.decodeResponse(200, body, 1).hasMore, path)
        }
    }

    @Test fun unrelatedRelativePledgeSuffixCannotProveTheLastPage() {
        val body = "$pledge<a href='account/pledges?page=1'>Unrelated</a>"
        assertNull(RsiHangarParser.maxLinkedPage(body))
        assertTrue(RsiHangarParser.decodeResponse(200, body, 1).hasMore)
    }

    @Test fun insuranceCanComeFromAnActivePledgeTitleElement() {
        val row = """
            <div class="row"><input class="js-pledge-id" value="opaque">
              <script><div class="title">Lifetime Insurance</div></script>
              <template><div class="title">24 Month Insurance</div></template>
              <div class="title">Avenger Titan</div>
              <div class="title">120 Month Insurance</div>
            </div>
        """.trimIndent()
        assertEquals("120 Month Insurance", RsiHangarParser.parse(row, 2).single().insurance)
    }

    @Test fun insuranceAbbreviationMustBeAWholeWord() {
        for (insurance in listOf("120 Month Insurance", "LTI")) {
            val row = """
                <div class="row"><input class="js-pledge-id" value="opaque">
                  <div class="title">Multi-Tool</div><div class="title">$insurance</div>
                </div>
            """.trimIndent()
            assertEquals(insurance, RsiHangarParser.parse(row, 1).single().insurance)
        }
    }
}
