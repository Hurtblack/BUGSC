package com.euedrc.bugsc.warehouse

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WarehouseLayoutPolicyTest {
    @Test
    fun textButtonsDoNotUseNarrowFixedWidths() {
        val layout = File("src/main/res/layout/fragment_warehouse.xml").readText()
        val buttonBlocks = Regex("<Button[\\s\\S]*?/>").findAll(layout).map { it.value }.toList()

        assertTrue(buttonBlocks.isNotEmpty())
        assertFalse(
            "Text buttons must use content/weight sizing instead of narrow fixed dp widths",
            buttonBlocks.any { Regex("layout_width=\\\"(?:[1-9]\\d?|1[01]\\d)dp\\\"").containsMatchIn(it) },
        )
        assertTrue(layout.contains("style=\"@style/WarehouseCompactActionButton\""))
    }

    @Test
    fun compactButtonStyleControlsVendorInsetsAndFontScaling() {
        val style = File("src/main/res/values/button_styles.xml").readText()

        assertTrue(style.contains("<item name=\"android:minWidth\">0dp</item>"))
        assertTrue(style.contains("<item name=\"android:maxLines\">1</item>"))
        assertTrue(style.contains("<item name=\"autoSizeTextType\">uniform</item>"))
        assertTrue(style.contains("<item name=\"autoSizeMinTextSize\">11sp</item>"))
    }

    @Test
    fun auditedSearchButtonsUseSharedSafeSizingPolicy() {
        listOf("fragment_bug_list.xml", "fragment_market_order_edit.xml").forEach { name ->
            val layout = File("src/main/res/layout/$name").readText()
            assertTrue("$name must use CompactActionButton", layout.contains("style=\"@style/CompactActionButton\""))
        }
    }

    @Test
    fun createSpaceUsesWarehouseSheetInsteadOfVendorAlertDialog() {
        val page = File("src/main/res/layout/fragment_warehouse.xml").readText()
        val sheet = File("src/main/res/layout/bottom_sheet_warehouse_create.xml").readText()

        assertTrue(page.contains("@drawable/warehouse_create_action_bg"))
        assertTrue(page.contains("选择星图地点"))
        assertTrue(sheet.contains("SCM // CREATE SPACE"))
        assertTrue(sheet.contains("android:text=\"01\""))
        assertTrue(sheet.contains("android:text=\"02\""))
        assertTrue(sheet.contains("android:text=\"03\""))
        assertTrue(sheet.contains("MaterialSwitch"))
        assertTrue(sheet.contains("android:text=\"确认创建\""))
    }

    @Test
    fun warehouseActionAreaUsesOneHudControlSystem() {
        val page = File("src/main/res/layout/fragment_warehouse.xml").readText()
        val stockIn = File("src/main/res/layout/bottom_sheet_warehouse_stock_in.xml").readText()

        assertTrue(page.contains("OutlinedBox.ExposedDropdownMenu"))
        assertTrue(page.contains("搜索并增加库存"))
        assertTrue(page.contains("查看仓储地点与星系路径"))
        assertTrue(stockIn.contains("SCM // STOCK IN"))
        assertTrue(stockIn.contains("android:text=\"01\""))
        assertTrue(stockIn.contains("android:text=\"02\""))
        assertTrue(stockIn.contains("android:text=\"03\""))
        assertTrue(stockIn.contains("android:text=\"确认入库\""))
    }

    @Test
    fun stockInSheetCollectsQualityAndItemAttributesWithoutCrowding() {
        val stockIn = File("src/main/res/layout/bottom_sheet_warehouse_stock_in.xml").readText()

        assertTrue(stockIn.contains("@+id/input_stock_in_quality"))
        assertTrue(stockIn.contains("品质（可选，0–1000）"))
        assertTrue(stockIn.contains("android:maxLength=\"4\""))
        assertTrue(stockIn.contains("@+id/input_stock_in_attributes"))
        assertTrue(stockIn.contains("物品属性（可选）"))
        assertTrue(stockIn.contains("app:counterMaxLength=\"500\""))
        assertTrue(stockIn.contains("android:layout_height=\"88dp\""))
    }

    @Test
    fun itemMutationsUseDedicatedReadableConfirmationSheet() {
        val sheet = File("src/main/res/layout/bottom_sheet_warehouse_item_action.xml").readText()
        val detailSheet = File("src/main/java/com/euedrc/bugsc/warehouse/WarehouseItemDetailSheet.kt").readText()

        assertTrue(sheet.contains("WAREHOUSE // OPERATION"))
        assertTrue(sheet.contains("@+id/tv_item_action_notice"))
        assertTrue(sheet.contains("@+id/group_item_action_sell"))
        assertTrue(sheet.contains("@+id/group_item_action_stock_out"))
        assertTrue(sheet.contains("style=\"@style/WarehouseWeightedActionButton\""))
        assertTrue(sheet.contains("android:singleLine=\"true\""))
        assertTrue(detailSheet.contains("WarehouseItemActionSheet.Mode.SELL"))
        assertTrue(detailSheet.contains("WarehouseItemActionSheet.Mode.STOCK_OUT"))

        val sheetCode = File("src/main/java/com/euedrc/bugsc/warehouse/WarehouseItemActionSheet.kt").readText()
        assertTrue(sheetCode.contains("仓储绑定要求账号使用仓储订单模式"))
        assertTrue(sheetCode.contains("库存已预留"))
    }
}
