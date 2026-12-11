package com.euedrc.bugsc.wb

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class WbRemoteProtocolTest {
    @Test fun completeAnonymousChainKeepsCookiesAndConvertsCents() = runBlocking {
        val requests = mutableListOf<WbHttpRequest>()
        val transport = WbTransport { request ->
            requests += request
            when (requests.size) {
                1 -> WbHttpResponse(200, """<meta name="csrf-token" content="csrf">""", listOf("Rsi-Token=anonymous; Path=/", "Unrelated=ignored"))
                2 -> WbHttpResponse(200, "{}", listOf("Rsi-Account-Auth=anonymous-auth; Path=/"))
                3 -> WbHttpResponse(200, "{}", listOf("Rsi-ShipUpgrades-Context=browse; Path=/"))
                4 -> WbHttpResponse(200, """{"data":{"to":{"ships":[{"id":"1","name":"Ship","skus":[{"title":"Warbond","price":10025},{"title":"Standard","price":12050},{"title":"Unknown","price":null}]}]}}}""")
                else -> WbHttpResponse(200, """{"data":{"store":{"search":{"resources":[{"id":"1","url":"/ship","imageComposer":[{"slot":"thumbnail","url":"/image"}]}]}}}}""")
            }
        }
        val result = WbRemoteProtocol(transport).fetch(10, "now")
        assertEquals(5, requests.size)
        assertNull(requests.first().headers["Cookie"])
        assertEquals("Rsi-Token=anonymous", requests[1].headers["Cookie"])
        assertEquals("csrf", requests[1].headers["X-CSRF-TOKEN"])
        assertTrue(requests[3].headers.getValue("Cookie").contains("Rsi-ShipUpgrades-Context=browse"))
        assertFalse(requests[3].headers.getValue("Cookie").contains("Unrelated"))
        assertEquals(100.25, result.items.single().warbondPrice)
        assertEquals(120.5, result.items.single().standardPrice)
        assertEquals("https://robertsspaceindustries.com/ship", result.items.single().url)
    }
    @Test fun browseCancellationIsNeverSwallowedAsOptionalMetadataFailure() = runBlocking {
        var step = 0
        val transport = WbTransport {
            when (++step) {
                1 -> WbHttpResponse(200, """<meta name="csrf-token" content="csrf">""", listOf("Rsi-Token=anonymous"))
                2, 3 -> WbHttpResponse(200, "{}")
                4 -> WbHttpResponse(200, """{"data":{"to":{"ships":[{"id":"1","name":"Ship","skus":[{"title":"Warbond","price":10025}]}]}}}""")
                else -> throw CancellationException("cancelled during browse")
            }
        }
        assertFailsWith<CancellationException> { WbRemoteProtocol(transport).fetch(1, "now") }
        assertEquals(5, step)
    }
    @Test fun malformedOptionalBrowseFieldsPreserveValidPrices() = runBlocking {
        val browseResponses = listOf(
            """{"store":null}""",
            """{"store":{"search":null}}""",
            """{"store":{"search":{"resources":null}}}""",
            """{"store":{"search":{"resources":[null,{"id":"1","url":"/ship","imageComposer":[null]}]}}}""",
        )
        for (browse in browseResponses) {
            var step = 0
            val transport = WbTransport {
                when (++step) {
                    1 -> WbHttpResponse(200, """<meta name="csrf-token" content="csrf">""", listOf("Rsi-Token=anonymous"))
                    2, 3 -> WbHttpResponse(200, "{}")
                    4 -> WbHttpResponse(200, """{"data":{"to":{"ships":[{"id":"1","name":"Ship","skus":[{"title":"Warbond","price":10025}]}]}}}""")
                    else -> WbHttpResponse(200, "{\"data\":$browse}")
                }
            }
            val result = WbRemoteProtocol(transport).fetch(1, "now")
            assertEquals(100.25, result.items.single().warbondPrice)
        }
    }
    @Test fun failureAndCancellationRemainFailures() = runBlocking {
        assertFailsWith<IllegalStateException> { WbRemoteProtocol(WbTransport { WbHttpResponse(403, "secret body") }).fetch(1, "now") }
        assertFailsWith<CancellationException> { WbRemoteProtocol(WbTransport { throw CancellationException() }).fetch(1, "now") }
        Unit
    }
}
