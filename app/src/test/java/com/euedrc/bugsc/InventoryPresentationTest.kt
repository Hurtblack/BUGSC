package com.euedrc.bugsc

import com.euedrc.bugsc.wbccu.WbccuChain
import com.euedrc.bugsc.wbccu.WbccuChainStep
import com.euedrc.bugsc.wbccu.WbccuChainStepSource
import com.euedrc.bugsc.wbccu.WbccuSaleType
import org.junit.Assert.*
import org.junit.Test

class InventoryPresentationTest {
    private val words = InventoryVocabulary(mapOf("Cutlass Black" to "黑弯刀", "Railen" to "瑞伦"),
        mapOf("Pilot Helmet" to "飞行员头盔"))
    private val pack = InventoryParser.parseHangarItems("""
        <div class="row">
          <input class="js-pledge-id" value="17"><input class="js-pledge-value" value="$0.00 USD">
          <input class="js-pledge-name" value="Package - Citizen Starter Pack">
          <span class="availability">Attributed</span><span class="title">120 Month Insurance</span>
          <div class="with-images">
            <div class="item"><span class="title">Drake Cutlass Black</span><span class="kind">Ship</span>
              <span class="liner">Medium Freight</span></div>
            <div class="item"><span class="title">Pilot Helmet</span><span class="kind">Armor</span></div>
          </div>
          <aside class="item"><span class="title">Unrelated preview</span><span class="kind">Ship</span></aside>
          <button class="js-reclaim"></button>
        </div>
    """.trimIndent(), 1).single()

    private val upgrade = pack.copy(id = "18", name = "Upgrade - Cutlass Black to Railen Warbond Edition",
        subItems = emptyList(), contains = "", canGift = true, insurance = "", priceCents = 500)
    private fun rows(vararg items: InventoryItem, translated: Boolean = true, chains: List<WbccuChain> = emptyList()) =
        InventoryRowFactory.createAll(items.toList(), words, emptyList(), chains, translated)

    @Test fun shipPackageUsesCurrentHullWithoutImageAndSearchesBothLanguages() {
        val row = rows(InventoryCacheCodec.decodeItems(InventoryCacheCodec.encodeItems(listOf(pack))).single()).single()
        assertEquals("黑弯刀", row.display.title)
        assertTrue(row.display.subtitle.contains(pack.name))
        assertEquals(listOf("黑弯刀", "飞行员头盔"), row.display.children.map { it.title })
        assertEquals("中型货运", row.display.children.first().subtitle)
        assertEquals("护甲", row.display.children.last().kind)
        assertEquals("在库", row.display.status)
        for (text in listOf("黑弯刀", "Drake Cutlass Black", "citizen starter pack", "飞行员头盔", "10 年保险")) {
            assertEquals(listOf(row), InventoryListModel.apply(listOf(row), text, InventoryFilters(), InventorySort.NAME))
        }
        val original = rows(pack, translated = false).single()
        assertEquals("Drake Cutlass Black", original.display.title)
        assertEquals("Medium Freight", original.display.children.first().subtitle)
        assertTrue(original.searchText.contains("黑弯刀"))
    }

    @Test fun aKnownVariantDoesNotRenameAnUnknownHullByPrefix() {
        val variants = InventoryVocabulary(mapOf("Terrapin Medic" to "陆龟医疗型"))
        assertEquals("Terrapin", variants.ship("Terrapin"))
    }

    @Test fun multiShipPackKeepsBothShipsAndUnknownText() {
        val second = InventorySubItem("Unknown Hull", "Ship", "Rare role", "")
        val row = rows(pack.copy(subItems = pack.subItems + second)).single()
        assertTrue(row.display.title.contains("礼包"))
        assertTrue(row.display.subtitle.contains("黑弯刀"))
        assertTrue(row.display.subtitle.contains("Unknown Hull"))
        assertEquals("Rare role", row.display.children.last().subtitle)
    }

    @Test fun combinesSelectionsAndKeepsUnpricedCcuRoutes() {
        val rows = rows(pack, upgrade)
        var filters = InventoryFilters().with(InventoryField.TYPE, setOf("舰船", "CCU"))
        assertEquals(2, rows.count(filters::matches))
        filters = filters.with(InventoryField.INSURANCE, setOf("10 年及以上"))
            .with(InventoryField.PRICE, setOf("零价")).with(InventoryField.GIFT, setOf("不可赠送"))
        assertEquals(listOf("17"), rows.filter(filters::matches).map { it.id })
        val route = InventoryFilters().with(InventoryField.TYPE, setOf("CCU"))
            .with(InventoryField.FROM, setOf("Cutlass Black")).with(InventoryField.TO, setOf("Railen"))
        assertNull(rows.last().ccu)
        assertEquals(listOf("18"), rows.filter(route::matches).map { it.id })
        assertFalse(InventoryFilters().with(InventoryField.TYPE, setOf("舰船")).matches(rows.last()))
        assertFalse(InventoryFilters().with(InventoryField.ACTION, setOf("可升级", "可融解")).matches(rows.first()))
    }

    @Test fun unknownPriceIsDistinctFromRecordedZeroIncludingLegacyCache() {
        val encoded = InventoryCacheCodec.encodeItems(listOf(pack))
        assertTrue(InventoryCacheCodec.decodeItems(encoded).single().priceAvailable)
        val legacy = InventoryCacheCodec.decodeItems(encoded.substringBeforeLast('\t')).single()
        assertFalse(legacy.priceAvailable)
        assertEquals(setOf("未知"), rows(legacy).single().facets[InventoryField.PRICE])
    }

    @Test fun stackRetainsConcreteIdsAndSeparatesDifferentContentsOrPermissions() {
        val rows = rows(pack, pack.copy(id = "99", date = "later"), pack.copy(id = "3", canGift = true),
            pack.copy(id = "4", subItems = emptyList()))
        assertEquals(listOf(listOf("17", "99"), listOf("3"), listOf("4")),
            InventoryListModel.stack(rows, true).map { stack -> stack.rows.map { it.id } })
        assertEquals(4, InventoryListModel.stack(rows, false).size)
        assertEquals(4, InventoryListModel.summarize(rows).count)
    }

    @Test fun savedChainMatchesItsBaseAndExactPledgeWhenStepSpecifiesOne() {
        val step = WbccuChainStep("step", "Cutlass Black", "Railen", 0, 0, 500,
            WbccuSaleType.WARBOND, WbccuChainStepSource.INVENTORY, inventoryItemId = "18")
        val chain = WbccuChain("chain", "我的链", listOf(step))
        val candidates = rows(pack, upgrade, upgrade.copy(id = "19"), chains = listOf(chain))
        val filters = InventoryFilters().with(InventoryField.CHAIN, setOf(chain.id))
        assertEquals(listOf("17", "18"), candidates.filter(filters::matches).map { it.id })
    }
}
