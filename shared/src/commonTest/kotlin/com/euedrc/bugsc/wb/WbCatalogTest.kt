package com.euedrc.bugsc.wb

import kotlin.test.Test
import kotlin.test.assertEquals

class WbCatalogTest {
    @Test fun savingsPreserveCentsZeroPremiumAndUnknownPrices() {
        val offer = WbItem("Offer", standardPrice = 19.90, warbondPrice = 19.90)
        assertEquals(0.0, offer.savings)
        assertEquals(-0.01, offer.copy(warbondPrice = 19.91).savings)
        assertEquals(null, offer.copy(warbondPrice = null).savings)
        assertEquals(null, offer.copy(standardPrice = null).savings)
    }

    @Test fun parsesAndComputesDiscount() {
        val catalog = WbCatalogCodec.decode("""{"version":1,"items":[{"nameEn":"Ironclad","warbondPrice":525,"standardPrice":600}]}""")
        assertEquals(1, catalog.items.size)
        assertEquals(75.0, catalog.items.first().savings)
        assertEquals(12, catalog.items.first().discountPercent)
    }
}
