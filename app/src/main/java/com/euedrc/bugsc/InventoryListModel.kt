package com.euedrc.bugsc

import com.euedrc.bugsc.wbccu.WbccuChain
import java.util.Locale

/** One prepared list row: source item plus everything that must not be recomputed while scrolling. */
data class InventoryRow(
    val item: InventoryItem,
    val display: InventoryDisplay,
    val ccu: InventoryCcuPriceSummary?,
    val currentValueCents: Long?,
    val facets: Map<InventoryField, Set<String>>,
    val searchText: String,
) {
    val id: String get() = item.id

    /** Only money actually saved counts as a saving; a negative difference is an overpay. */
    val savingCents: Long? = currentValueCents?.takeIf { item.priceAvailable }?.let { current ->
        (current - item.priceCents).coerceAtLeast(0L)
    }
}

data class InventoryStack(val rows: List<InventoryRow>) {
    val first: InventoryRow get() = rows.first()
}

object InventoryRowFactory {
    fun create(item: InventoryItem, shipAliases: Map<String, String>, shipPrices: List<InventoryShipPrice>): InventoryRow =
        prepare(item, InventoryVocabulary(shipAliases), InventoryShipPriceCatalog(shipPrices), emptyList(), true)

    internal fun createAll(
        items: List<InventoryItem>,
        words: InventoryVocabulary,
        shipPrices: List<InventoryShipPrice>,
        chains: List<WbccuChain>,
        translated: Boolean,
    ): List<InventoryRow> {
        val catalog = InventoryShipPriceCatalog(shipPrices)
        return items.map { prepare(it, words, catalog, chains, translated) }
    }

    private fun prepare(
        item: InventoryItem, words: InventoryVocabulary, catalog: InventoryShipPriceCatalog,
        chains: List<WbccuChain>, translated: Boolean,
    ): InventoryRow {
        val zh = InventoryDisplayFormatter.format(item, words, true)
        val display = if (translated) zh else InventoryDisplayFormatter.format(item, words, false)
        val routePrices = item.route?.let { InventoryCcuPriceCalculator.summarize(item, it, catalog) }
        val current = if (item.isCcu) routePrices?.standardUpgradeValueCents?.toLong() else shipOrPledgeValue(item, catalog)
        val facets = inventoryFacets(item, chains)
        val search = buildList {
            addAll(listOf(item.name, item.contains, item.status, item.insurance, zh.title, zh.subtitle,
                zh.status, zh.insurance, zh.detail, words.translate(item.name), item.id))
            addAll(item.contains.split("#").map(words::translate))
            addAll(zh.tags)
            addAll(facets[InventoryField.TYPE].orEmpty())
            item.route?.let {
                add(it.fromShipName)
                add(it.toShipName)
            }
            for (child in item.subItems + zh.children) addAll(listOf(child.title, child.subtitle, child.kind))
        }.joinToString(" ").lowercase(Locale.ROOT)
        return InventoryRow(item, display, routePrices?.takeIf { item.priceAvailable }, current, facets, search)
    }

    private fun shipOrPledgeValue(item: InventoryItem, catalog: InventoryShipPriceCatalog): Long? {
        val ships = item.currentShipNames()
        if (ships.isEmpty()) return item.priceCents.toLong().takeIf { item.priceAvailable }
        return ships.sumOf { name -> catalog.resolve(name)?.toLong() ?: return null }
    }
}

enum class InventorySort(val label: String) {
    SOURCE("默认顺序"),
    VALUE_DESC("价值从高到低"),
    VALUE_ASC("价值从低到高"),
    DATE_DESC("最新创建"),
    NAME("名称"),
}

data class InventorySummary(
    val count: Int,
    val currentCents: Long?,
    val pledgeCents: Long?,
    val missingCurrent: Int,
    val missingPledge: Int,
)

object InventoryListModel {

    fun stack(rows: List<InventoryRow>, enabled: Boolean): List<InventoryStack> {
        if (!enabled) return rows.map { InventoryStack(listOf(it)) }
        // Keep every concrete pledge for the chooser and for actions. Only acquisition metadata can vary.
        return rows.groupBy { it.item.copy(id = "", date = "", page = 0) }.values.map(::InventoryStack)
    }

    /** Source order is preserved for equal keys so that paging order stays stable. */
    fun apply(
        rows: List<InventoryRow>,
        query: String,
        filter: InventoryFilters,
        sort: InventorySort,
    ): List<InventoryRow> {
        val needle = query.trim().lowercase(Locale.US)
        val filtered = rows.filter { row ->
            filter.matches(row) && (needle.isEmpty() || row.searchText.contains(needle))
        }
        return when (sort) {
            InventorySort.SOURCE -> filtered
            InventorySort.VALUE_DESC -> filtered.sortedByDescending { it.currentValueCents }
            InventorySort.VALUE_ASC -> filtered.sortedBy { it.currentValueCents ?: Long.MAX_VALUE }
            // Dates are stored as zero-padded yyyy年MM月dd日, so text order is chronological order.
            InventorySort.DATE_DESC -> filtered.sortedByDescending { it.item.date }
            InventorySort.NAME -> filtered.sortedBy { it.display.title.lowercase(Locale.US) }
        }
    }

    fun summarize(rows: List<InventoryRow>): InventorySummary {
        val current = rows.mapNotNull { it.currentValueCents }
        val pledge = pledgeSummary(rows.map { it.item })
        return InventorySummary(
            count = rows.size,
            currentCents = current.sum().takeIf { rows.isEmpty() || current.isNotEmpty() },
            pledgeCents = pledge.cents,
            missingCurrent = rows.size - current.size,
            missingPledge = pledge.missing,
        )
    }

    data class PledgeSummary(val cents: Long?, val missing: Int)

    fun pledgeSummary(items: List<InventoryItem>): PledgeSummary {
        val known = items.filter { it.priceAvailable }
        val cents = known.sumOf { it.priceCents.toLong() }.takeIf { items.isEmpty() || known.isNotEmpty() }
        return PledgeSummary(cents, items.size - known.size)
    }

    fun money(cents: Long): String = "$" + "%.2f".format(Locale.US, cents / 100.0)
}
