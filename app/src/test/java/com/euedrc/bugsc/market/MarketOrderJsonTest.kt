package com.euedrc.bugsc.market

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MarketOrderJsonTest {
    @Test fun parsesCurrentOrderWhileIgnoringAdditiveLocationFields() {
        val order = MarketOrderJson.parse(JSONObject("""
            {"orderNumber":"CSDD202608061906301","creatorType":1,"remainingQuantity":5,
             "unitPrice":500000,"status":1,"itemName":"EE16","locationId":4,
             "locationName":"拜基尼空间站","locationCode":"station:baijini",
             "locationFullPath":"斯坦顿 / 阿卡普 / 拜基尼空间站",
             "itemDetails":[{"itemId":"44364","itemName":"EE16","quantity":1,"unitPrice":1000000,"qualityData":null}]}
        """.trimIndent()))
        assertEquals("CSDD202608061906301", order.orderNumber)
        assertEquals("拜基尼空间站", order.locationName)
        assertEquals("44364", order.itemDetails.single().itemId)
        assertNull(order.itemDetails.single().quality)
    }
}
