package com.euedrc.bugsc.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class WarehouseDataSourceTest {
    @Test fun parsesLocationIdentityFromCurrentResponse() {
        val locations = WarehouseJson.locations(JSONObject("""
            {"code":0,"data":{"list":[{
              "id":28,"name":"死局空间站","nameEn":"Checkmate Station",
              "locationCode":"station:rr_p2_l4","systemCode":"system:pyro",
              "fullPath":"派罗 / 死局空间站","warehouseEnabled":true
            }],"total":1},"msg":""}
        """.trimIndent()))
        assertEquals("station:rr_p2_l4", locations.single().locationCode)
        assertEquals("system:pyro", locations.single().systemCode)
        assertEquals("派罗 / 死局空间站", locations.single().fullPath)
    }

    @Test fun parsesInventoryWithNestedSpaceAndLocation() {
        val page = WarehouseJson.inventory(JSONObject("""
            {"code":0,"data":{"list":[{
              "id":91,"itemId":44364,"itemName":"EE16","onHandQuantity":5,"reservedQuantity":2,
              "qualityKey":"quality:750",
              "qualityData":{"quality":750},"space":{"id":7,"name":"主仓","locationId":28,
              "location":{"id":28,"name":"死局空间站","fullPath":"派罗 / 死局空间站","systemCode":"system:pyro"}}
            }],"total":1}}
        """.trimIndent()))
        assertEquals(1L, page.total)
        assertEquals(3L, page.items.single().quantity - page.items.single().reservedQuantity)
        assertEquals("主仓", page.items.single().spaceName)
        assertEquals("quality:750", page.items.single().qualityKey)
        assertEquals("system:pyro", page.items.single().location?.systemCode)
    }

    @Test fun validatesWarehouseItemMutationsAgainstAvailableQuantity() {
        assertTrue(WarehouseStockOutDraft(3, WarehouseStockOutReason.PHYSICAL_WITHDRAWAL).validate(3).isValid)
        assertEquals("最多可出库 3", WarehouseStockOutDraft(4, WarehouseStockOutReason.DISCARDED).validate(3).quantityError)
        assertEquals(
            "选择“其他”时必须填写备注",
            WarehouseStockOutDraft(1, WarehouseStockOutReason.OTHER).validate(3).noteError,
        )
        assertTrue(WarehouseSellDraft(2, BigDecimal("1250.50")).validate(3).isValid)
        assertEquals("单价必须大于 0", WarehouseSellDraft(1, BigDecimal.ZERO).validate(3).priceError)
    }

    @Test fun validatesStockInRequiredValues() {
        val invalid = WarehouseStockInDraft(null, null, 0).validate()
        assertFalse(invalid.isValid)
        assertEquals("请选择仓库空间", invalid.spaceError)
        assertEquals("请从搜索结果选择物品", invalid.itemError)
        assertEquals("数量必须大于 0", invalid.quantityError)
        val valid = WarehouseStockInDraft(7, 44364, 5).validate()
        assertTrue(valid.isValid)
        assertNull(valid.quantityError)
    }

    @Test fun validatesAndSerializesWarehouseQualityAndAttributes() {
        assertTrue(WarehouseQualityDraft().validate().isValid)
        assertNull(WarehouseQualityDraft().toQualityData())

        val draft = WarehouseQualityDraft(" 750 ", "  红色 / 特别版  ")
        assertTrue(draft.validate().isValid)
        val qualityData = JSONObject(draft.toQualityData()!!)
        assertEquals("material", qualityData.getString("type"))
        assertEquals(750, qualityData.getInt("quality"))
        assertEquals("红色 / 特别版", qualityData.getString("attributes"))

        assertEquals(
            "品质必须在 0 到 1000 之间",
            WarehouseQualityDraft("1001").validate().qualityError,
        )
        assertEquals(
            "物品属性最多 500 字",
            WarehouseQualityDraft(attributes = "属".repeat(501)).validate().attributesError,
        )
    }

    @Test fun warehouseSellPayloadMatchesCurrentWebsiteSingleItemOrderContract() {
        val item = WarehouseInventoryItem(
            id = 91,
            itemId = 44364,
            itemName = "EE16",
            quantity = 5,
            qualityData = "{\"quality\":750}",
            spaceId = 7,
        )

        val body = WarehouseSellDraft(3, BigDecimal("1250.50")).toOrderJson(item, locationId = 28)
        assertEquals(28L, body.getLong("locationId"))
        assertEquals(3L, body.getLong("remainingQuantity"))
        assertFalse(body.has("unitPrice"))
        assertFalse(body.has("displayType"))
        val orderItem = body.getJSONArray("items").getJSONObject(0)
        assertEquals("44364", orderItem.getString("itemId"))
        assertEquals(1L, orderItem.getLong("quantity"))
        assertEquals(0, BigDecimal("1250.50").compareTo(BigDecimal(orderItem.get("price").toString())))
        assertEquals("{\"quality\":750}", orderItem.getString("qualityData"))
    }

    @Test fun parsesWarehouseOrderModeAndSellReserveSupport() {
        assertEquals(
            2,
            WarehouseJson.userOrderMode(JSONObject("""{"code":0,"data":{"orderMode":2}}""")),
        )
        assertTrue(
            WarehouseJson.supportsSellReserve(
                JSONObject("""{"code":0,"data":{"supported":true,"supportedModes":["SELL_RESERVE"]}}"""),
            ),
        )
        assertFalse(
            WarehouseJson.supportsSellReserve(
                JSONObject("""{"code":0,"data":{"supported":true,"supportedModes":["BUY_AUTO_INBOUND"]}}"""),
            ),
        )
    }

    @Test fun validatesPersonalSpaceCreationFields() {
        val invalid = WarehouseSpaceDraft(null, "   ").validate()
        assertFalse(invalid.isValid)
        assertEquals("请选择仓储地点", invalid.locationError)
        assertEquals("请输入仓库名称", invalid.nameError)

        assertTrue(WarehouseSpaceDraft(28, "死局主仓", "武器与配件", true).validate().isValid)
    }

    @Test fun buildsCurrentPersonalSpaceCreatePayload() {
        val complete = WarehouseSpaceDraft(28, "  死局主仓  ", "  武器与配件  ", true).toCreateJson()
        assertEquals(28L, complete.getLong("locationId"))
        assertEquals("死局主仓", complete.getString("name"))
        assertEquals("武器与配件", complete.getString("description"))
        assertTrue(complete.getBoolean("isDefault"))

        val minimal = WarehouseSpaceDraft(28, "副仓", "   ", false).toCreateJson()
        assertFalse(minimal.has("description"))
        assertFalse(minimal.has("isDefault"))
    }

    @Test fun regionHostParserRejectsUrlsAndAcceptsHostOnlyValues() {
        assertEquals("origin.flowcld.top", ScmRegionHostParser.parse("{\"apiHost\":\"origin.flowcld.top\"}"))
        assertNull(ScmRegionHostParser.parse("{\"apiHost\":\"https://evil.example/path\"}"))
        assertNull(ScmRegionHostParser.parse("not-json"))
    }
}
