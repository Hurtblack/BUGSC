package com.euedrc.bugsc.client

import kotlin.test.*

class ClientWarehouseRulesTest {
    private fun item(quantity: Long, reserved: Long = 0) = ClientWarehouseInventoryItem(1, 2, "item", quantity = quantity, reservedQuantity = reserved, spaceId = 3)

    @Test fun availableAndPageCountsRetainLongPrecisionAndCannotOverflow() {
        assertEquals(Long.MAX_VALUE, ClientWarehouseRules.available(item(Long.MAX_VALUE)))
        assertEquals(1L, ClientWarehouseRules.available(item(Long.MAX_VALUE, Long.MAX_VALUE - 1)))
        assertEquals(0L, ClientWarehouseRules.available(item(5, 8)))
        assertEquals(0L, ClientWarehouseRules.available(item(Long.MIN_VALUE, 5)))
        assertEquals((Long.MAX_VALUE - 1) / 20 + 1, ClientWarehouseRules.pageCount(Long.MAX_VALUE))
        assertEquals(1L, ClientWarehouseRules.pageCount(0))
    }

    @Test fun qualityRulesMatchAndroidAndPreserveBothMaterialQualityAndAttributes() {
        assertTrue(ClientWarehouseRules.qualityErrors(ClientWarehouseQualityDraft("0", "attributes")).isEmpty())
        assertTrue(ClientWarehouseRules.qualityErrors(ClientWarehouseQualityDraft("1000", "")).isEmpty())
        assertTrue(ClientWarehouseRules.qualityErrors(ClientWarehouseQualityDraft("1001", "x".repeat(501))).size == 2)
        assertNull(ClientWarehouseRules.qualityData(ClientWarehouseQualityDraft()))
        val data = ClientWarehouseRules.qualityData(ClientWarehouseQualityDraft("500", "精炼"))!!
        assertTrue(data.contains("\"quality\":500"))
        assertTrue(data.contains("\"attributes\":\"精炼\""))
    }

    @Test fun stockInRequiresSelectedSpaceItemAndPositiveLongQuantity() {
        assertTrue(ClientWarehouseRules.validate(ClientWarehouseMutation.StockIn(ClientWarehouseStockInDraft(3, 2, Long.MAX_VALUE))).isEmpty())
        assertEquals(3, ClientWarehouseRules.validate(ClientWarehouseMutation.StockIn(ClientWarehouseStockInDraft(null, null, 0))).size)
    }

    @Test fun stockOutOtherReasonRequiresNoteAndCannotExceedUnreservedQuantity() {
        val stock = item(10, 3)
        assertTrue(ClientWarehouseRules.validate(ClientWarehouseMutation.StockOut(stock, ClientWarehouseStockOutDraft(7, ClientWarehouseStockOutReason.PHYSICAL_WITHDRAWAL))).isEmpty())
        assertTrue(ClientWarehouseRules.validate(ClientWarehouseMutation.StockOut(stock, ClientWarehouseStockOutDraft(8, ClientWarehouseStockOutReason.OTHER))).size == 2)
    }

    @Test fun exactPositiveDecimalPricesAndExpiryRemainSourceCompatible() {
        val stock = item(Long.MAX_VALUE)
        for (price in listOf("0.00000000000000001", "9007199254740993.25", "1e3")) {
            assertTrue(ClientWarehouseRules.validate(ClientWarehouseMutation.Sell(stock, ClientWarehouseSellDraft(Long.MAX_VALUE, price, 2, false))).isEmpty(), price)
        }
        for (price in listOf("0", "-1", "NaN", "Infinity", "1e999999999999999999999")) {
            assertTrue(ClientWarehouseRules.validate(ClientWarehouseMutation.Sell(stock, ClientWarehouseSellDraft(1, price))).isNotEmpty(), price)
        }
        assertTrue(ClientWarehouseRules.validate(ClientWarehouseMutation.Sell(stock, ClientWarehouseSellDraft(1, "1", 3))).isNotEmpty())
    }
}
