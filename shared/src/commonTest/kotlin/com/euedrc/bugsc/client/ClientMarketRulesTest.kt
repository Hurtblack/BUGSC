package com.euedrc.bugsc.client

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClientMarketRulesTest {
    private val item = ClientMarketItem(11, "钛", nameEn = "Titanium")
    private fun draft(quantity: String = "1", price: String = "123.4500", quality: String = "500") =
        ClientMarketPublishDraft(ClientMarketType.SELL, 22, ClientMarketVisibility.VISIBLE,
            ClientMarketExpiry.SEVEN_DAYS, listOf(ClientMarketItemDraft(item, quantity, price, quality)))

    @Test fun completePublishInputRetainsExactDecimalAndNullableQuality() {
        val value = assertNotNull(ClientMarketRules.validatePublish(draft(price = " 12345678901234567890.1234500 ", quality = "")).value)
        assertEquals("12345678901234567890.1234500", value.items.single().unitPrice)
        assertNull(value.items.single().quality)
        assertEquals(ClientMarketVisibility.VISIBLE, value.visibility)
        assertEquals(22, value.locationId)
    }
    @Test fun quantitiesPricesAndQualityAreCheckedWithoutFloatingPoint() {
        for ((quantity, price, quality) in listOf(Triple("0", "1", ""), Triple("1", "0", ""), Triple("1", "NaN", ""), Triple("1", "1", "bad"), Triple("1", "1", "1001"))) {
            assertNull(ClientMarketRules.validatePublish(draft(quantity, price, quality)).value)
        }
        assertNotNull(ClientMarketRules.validatePublish(draft(price = "+1.25e3", quality = "0")).value)
        assertNotNull(ClientMarketRules.validatePublish(draft(quality = "1000")).value)
    }
    @Test fun locationEmptyItemAndDuplicateIdentitiesAreRejected() {
        assertNull(ClientMarketRules.validatePublish(draft().copy(locationId = null)).value)
        assertNull(ClientMarketRules.validatePublish(draft().copy(items = emptyList())).value)
        assertNull(ClientMarketRules.validatePublish(draft().copy(items = draft().items + draft().items)).value)
        val locations = listOf(ClientMarketLocation(1, 0, "Stanton"), ClientMarketLocation(2, 1, "Area18"))
        assertFalse(ClientMarketRules.isLeaf(1, locations))
        assertTrue(ClientMarketRules.isLeaf(2, locations))
        assertFalse(ClientMarketRules.isLeaf(999, locations))
    }
    @Test fun editAndDeleteRequireRealIdentifiersAndValidFields() {
        val update = ClientMarketMutation.Update("order-1", "10.25", 2, ClientMarketVisibility.VISIBLE, ClientMarketExpiry.FOURTEEN_DAYS, 1000)
        assertTrue(ClientMarketRules.validateMutation(update).isEmpty())
        assertFalse(ClientMarketRules.validateMutation(update.copy(orderNumber = "")).isEmpty())
        assertFalse(ClientMarketRules.validateMutation(update.copy(unitPrice = "-1")).isEmpty())
        assertFalse(ClientMarketRules.validateMutation(update.copy(quality = -1)).isEmpty())
        assertFalse(ClientMarketRules.validateMutation(ClientMarketMutation.Delete("")).isEmpty())
    }
    @Test fun exponentAndScaleMustRemainRepresentableByTheExistingDecimalContract() {
        for (invalid in listOf("1e2147483649", "1e-2147483648", "1.0e-2147483647", "1e999999999999999999999")) {
            assertFalse(ClientMarketRules.positiveDecimal(invalid), invalid)
        }
        assertTrue(ClientMarketRules.positiveDecimal("1e2147483647"))
        assertTrue(ClientMarketRules.positiveDecimal("1e2147483648"))
        assertTrue(ClientMarketRules.positiveDecimal("1.0e2147483649"))
        assertTrue(ClientMarketRules.positiveDecimal("1.0e-2147483646"))
        assertTrue(ClientMarketRules.positiveDecimal("0.00125"))
    }
}
