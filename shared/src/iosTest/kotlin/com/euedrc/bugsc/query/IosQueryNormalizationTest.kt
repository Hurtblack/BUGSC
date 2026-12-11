package com.euedrc.bugsc.query

import kotlin.test.Test
import kotlin.test.assertEquals

class IosQueryNormalizationTest {
    @Test fun foundationNormalizesFullWidthLigatureAndDecomposedAccent() {
        assertEquals("A ffi Café", normalizeQueryCompatibility("Ａ　ﬃ　Cafe\u0301"))
    }

    @Test fun fullWidthPunctuatedSearchRetainsTheCanonicalShipIdentity() {
        val engine = LocalQuerySearchEngine(listOf(QueryEntity("ship", "rsi_polaris", "北极星", listOf("RSI Polaris"))))
        val result = engine.search("ＲＳＩ／Ｐｏｌａｒｉｓ").first()
        assertEquals(QueryDestination.SHIP, result.destination)
        assertEquals("rsi_polaris", result.value)
    }
}
