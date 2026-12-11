package com.euedrc.bugsc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URL

class RsiInventoryClientTest {

    @Test
    fun creditUsesOnlyConfirmedUsdStoreLedgerMinorUnits() {
        fun read(value: String, code: String = "USD", extra: String = ""): Long? {
            val json = """{"data":{"customer":{"ledgerCredit":{"amount":{"value":$value,"currency":{"code":"$code"}}},"ledgerUec":{"amount":{"value":999}}}}$extra}"""
            return RsiInventoryClient.parseStoreCreditCents(org.json.JSONObject(json))
        }
        assertEquals(1234L, read("1234"))
        assertEquals(0L, read("0"))
        assertNull(read("null"))
        assertNull(read("1.25"))
        assertNull(read("-2"))
        assertNull(read("45", "UEC"))
        assertNull(read("45", extra = ""","errors":[{}]"""))
        assertNull(RsiInventoryClient.parseStoreCreditCents(org.json.JSONObject()))
    }

    @Test
    fun extractsMaxLinkedPageFromPaginationLinks() {
        val html = """
            <html>
              <body>
                <div class="pagination">
                  <a href="/account/pledges?page=1">1</a>
                  <a href="/account/pledges?page=2">2</a>
                  <a href="/account/pledges?page=3">3</a>
                </div>
              </body>
            </html>
        """.trimIndent()

        val info = RsiInventoryClient().extractPaginationInfo(html)

        assertEquals(3, info.maxLinkedPage)
    }

    @Test
    fun returnsNullWhenPaginationLinksAreMissing() {
        val html = """
            <html>
              <body>
                <div class="list-items">
                  <div class="row">
                    <input class="js-pledge-id" value="12345" />
                  </div>
                </div>
              </body>
            </html>
        """.trimIndent()

        val info = RsiInventoryClient().extractPaginationInfo(html)

        assertNull(info.maxLinkedPage)
    }

    @Test
    fun recognizesRsiAccessDeniedPageEvenWhenHttpStatusWasSuccessful() {
        val denied = """
            <!DOCTYPE html><html><head>
            <title>Access denied - Roberts Space Industries</title>
            <script data-sub-category="denied"></script>
            </head></html>
        """.trimIndent()

        assertTrue(RsiInventoryClient.isAccessDeniedPage(denied))
        assertFalse(RsiInventoryClient.isAccessDeniedPage("<html><title>My Hangar</title><div class='list-items'></div></html>"))
    }

    @Test
    fun redactsAccountIdentifiersAndUnknownQueryValuesFromDiagnosticPaths() {
        assertEquals(
            "/en/citizens/[redacted]",
            RsiInventoryClient.safeRequestPath(URL("https://robertsspaceindustries.com/en/citizens/BrianBlack")),
        )
        assertEquals(
            "/en/account/pledges?page=13",
            RsiInventoryClient.safeRequestPath(URL("https://robertsspaceindustries.com/en/account/pledges?page=13")),
        )
        assertEquals(
            "/graphql?[redacted]",
            RsiInventoryClient.safeRequestPath(URL("https://robertsspaceindustries.com/graphql?handle=BrianBlack")),
        )
    }

    @Test
    fun buildsReclaimPledgeRequestLikeRsiHangarApi() {
        val request = RsiInventoryClient.accountActionRequest(
            RsiAccountAction.Reclaim(pledgeId = "12345", currentPassword = "secret")
        )

        assertEquals("api/account/reclaimPledge", request.endpoint)
        assertEquals("12345", request.body.getString("pledge_id"))
        assertEquals("secret", request.body.getString("current_password"))
    }

    @Test
    fun buildsGiftPledgeRequestLikeRsiHangarApi() {
        val request = RsiInventoryClient.accountActionRequest(
            RsiAccountAction.Gift(
                pledgeId = "12345",
                currentPassword = "secret",
                email = "target@example.com",
                name = "Friend"
            )
        )

        assertEquals("api/account/giftPledge", request.endpoint)
        assertEquals("12345", request.body.getString("pledge_id"))
        assertEquals("secret", request.body.getString("current_password"))
        assertEquals("target@example.com", request.body.getString("email"))
        assertEquals("Friend", request.body.getString("name"))
    }

    @Test
    fun buildsCancelGiftRequestLikeRsiHangarApi() {
        val request = RsiInventoryClient.accountActionRequest(
            RsiAccountAction.CancelGift(pledgeId = "12345")
        )

        assertEquals("api/account/cancelGift", request.endpoint)
        assertEquals("12345", request.body.getString("pledge_id"))
    }
}
