package com.euedrc.bugsc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InventoryListModelTest {

    private fun item(
        id: String,
        name: String = "Standalone Ship - Aurora MR",
        priceCents: Int = 0,
        date: String = "",
        canReclaim: Boolean = false,
        canGift: Boolean = false,
        canUpgrade: Boolean = false,
        ccu: InventoryCcuInfo? = null,
        status: String = "",
        insurance: String = "",
    ) = InventoryItem(
        id = id,
        name = name,
        priceCents = priceCents,
        currentPriceCents = priceCents,
        status = status,
        date = date,
        insurance = insurance,
        contains = "",
        imageUrl = "",
        page = 1,
        canGift = canGift,
        canReclaim = canReclaim,
        canUpgrade = canUpgrade,
        ccuInfo = ccu,
    )

    private fun row(value: InventoryItem) = InventoryRowFactory.create(value, emptyMap(), emptyList())

    @Test
    fun filtersByCapability() {
        val rows = listOf(
            row(item("1", canReclaim = true)),
            row(item("2", canGift = true)),
            row(item("3", canUpgrade = true)),
        )
        assertEquals(listOf("1"), InventoryListModel.apply(rows, "", InventoryFilters().with(InventoryField.ACTION, setOf("可融解")), InventorySort.SOURCE).map { it.id })
        assertEquals(listOf("2"), InventoryListModel.apply(rows, "", InventoryFilters().with(InventoryField.GIFT, setOf("可赠送")), InventorySort.SOURCE).map { it.id })
        assertEquals(listOf("3"), InventoryListModel.apply(rows, "", InventoryFilters().with(InventoryField.ACTION, setOf("可升级")), InventorySort.SOURCE).map { it.id })
        assertEquals(3, InventoryListModel.apply(rows, "", InventoryFilters(), InventorySort.SOURCE).size)
    }

    @Test
    fun searchMatchesSourceAndStatusCaseInsensitively() {
        val rows = listOf(
            row(item("1", name = "Standalone Ship - Aurora MR")),
            row(item("2", name = "Paints - Aurora", status = "Giftable")),
        )
        assertEquals(listOf("1"), InventoryListModel.apply(rows, "aurora mr", InventoryFilters(), InventorySort.SOURCE).map { it.id })
        assertEquals(listOf("2"), InventoryListModel.apply(rows, "GIFTABLE", InventoryFilters(), InventorySort.SOURCE).map { it.id })
        assertTrue(InventoryListModel.apply(rows, "不存在", InventoryFilters(), InventorySort.SOURCE).isEmpty())
    }

    @Test
    fun sortsByValueDateAndName() {
        val rows = listOf(
            row(item("1", name = "B ship", priceCents = 5000, date = "2026年01月02日")),
            row(item("2", name = "A ship", priceCents = 9000, date = "2026年12月05日")),
            row(item("3", name = "C ship", priceCents = 100, date = "2026年06月09日")),
        )
        assertEquals(listOf("2", "1", "3"), InventoryListModel.apply(rows, "", InventoryFilters(), InventorySort.VALUE_DESC).map { it.id })
        assertEquals(listOf("3", "1", "2"), InventoryListModel.apply(rows, "", InventoryFilters(), InventorySort.VALUE_ASC).map { it.id })
        assertEquals(listOf("2", "3", "1"), InventoryListModel.apply(rows, "", InventoryFilters(), InventorySort.DATE_DESC).map { it.id })
        assertEquals(listOf("2", "1", "3"), InventoryListModel.apply(rows, "", InventoryFilters(), InventorySort.NAME).map { it.id })
    }

    @Test
    fun summaryIncludesPledgeAmountsEvenWhenNotReclaimable() {
        val prices = listOf(InventoryShipPrice(1, "Aurora MR", 10000), InventoryShipPrice(2, "Avenger Titan", 20000))
        val ccuItem = item("2", name = "Upgrade - Aurora MR to Avenger Titan", priceCents = 4000, ccu = InventoryCcuInfo("Aurora MR", "Avenger Titan", 1, 2))
        val rows = listOf(
            InventoryRowFactory.create(item("1", priceCents = 10000, canReclaim = true), emptyMap(), prices),
            InventoryRowFactory.create(ccuItem, emptyMap(), prices),
        )
        val summary = InventoryListModel.summarize(rows)
        assertEquals(0, summary.missingCurrent)
        assertEquals(0, summary.missingPledge)
        assertEquals(20000L, summary.currentCents)
        assertEquals(14000L, summary.pledgeCents)
    }

    @Test
    fun overpaidUpgradeDoesNotCountAsSaving() {
        val prices = listOf(InventoryShipPrice(1, "Aurora MR", 10000), InventoryShipPrice(2, "Avenger Titan", 20000))
        val ccuItem = item("2", name = "Upgrade - Aurora MR to Avenger Titan", priceCents = 15000, ccu = InventoryCcuInfo("Aurora MR", "Avenger Titan", 1, 2))
        val row = InventoryRowFactory.create(ccuItem, emptyMap(), prices)
        assertEquals(0L, row.savingCents)
    }

    @Test
    fun upgradedPackageRevaluesFromCachedShipContents() {
        val pack = item("sample", "Package - Citizen Starter Pack", priceCents = 25000, canReclaim = true)
            .copy(subItems = listOf(
                InventorySubItem("RSI Perseus", "Ship", "", ""),
                InventorySubItem("Aurora Mk II - Shimmerscale Paint", "Paint", "", ""),
                InventorySubItem("Lifetime Insurance", "", "", ""),
            ))
        val cached = InventoryCacheCodec.decodeItems(InventoryCacheCodec.encodeItems(listOf(pack))).single()
        val row = InventoryRowFactory.create(cached, emptyMap(), listOf(InventoryShipPrice(217, "Perseus", 80000)))
        assertEquals(80000L, row.currentValueCents)
        assertEquals(55000L, row.savingCents)
        val summary = InventoryListModel.summarize(listOf(row))
        assertEquals(25000L, summary.pledgeCents)
        assertEquals(80000L, summary.currentCents)
    }

    @Test
    fun multiShipPledgesCountEachHullAndRequireAllPrices() {
        val ship = InventorySubItem("Perseus", "Ship", "", "")
        val pack = item("pack", "Package", 25000).copy(subItems = listOf(ship, ship))
        val prices = listOf(InventoryShipPrice(null, "Perseus", 80000))
        val known = InventoryRowFactory.create(pack, emptyMap(), prices)
        val missing = InventoryRowFactory.create(pack.copy(subItems = pack.subItems + ship.copy(title = "Unknown")), emptyMap(), prices)
        assertEquals(160000L, known.currentValueCents)
        assertEquals(null, missing.currentValueCents)
        assertEquals(null, missing.savingCents)
        val summary = InventoryListModel.summarize(listOf(known, missing))
        assertEquals(160000L, summary.currentCents)
        assertEquals(50000L, summary.pledgeCents)
        assertEquals(1, summary.missingCurrent)
    }

    @Test
    fun summaryDistinguishesEmptyUnknownAndFree() {
        assertEquals(InventorySummary(0, 0L, 0L, 0, 0), InventoryListModel.summarize(emptyList()))
        val unknown = item("u", name = "Gift")
        assertEquals(InventorySummary(1, null, null, 1, 1), InventoryListModel.summarize(listOf(row(unknown))))
        val free = unknown.copy(id = "f", priceAvailable = true)
        assertEquals(InventorySummary(2, 0L, 0L, 1, 1), InventoryListModel.summarize(listOf(row(unknown), row(free))))
    }

    @Test
    fun moneyKeepsTwoDecimals() {
        assertEquals("$0.00", InventoryListModel.money(0))
        assertEquals("$7.00", InventoryListModel.money(700))
        assertEquals("$12.34", InventoryListModel.money(1234))
    }
}
