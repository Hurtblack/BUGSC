package com.euedrc.bugsc

import java.util.Locale

data class InventoryDisplay(
    val title: String,
    val subtitle: String,
    val detail: String,
    val tags: List<String>,
    val status: String,
    val insurance: String,
    val children: List<InventorySubItem>,
    val imageUrl: String,
)

internal class InventoryVocabulary(ships: Map<String, String>, items: Map<String, String> = emptyMap()) {
    private val shipsByName = ships.mapKeys { key(it.key) }
    private val normalizedShips = ships.entries.groupBy { InventoryCcuPriceCalculator.normalizeShipName(it.key) }
        .mapValues { (_, matches) -> matches.map { it.value }.distinct().singleOrNull() }
    private val itemsByName = items.mapKeys { key(it.key) }

    fun ship(name: String): String {
        val normalized = key(name)
        shipsByName[normalized]?.let { return it }
        val catalogName = InventoryCcuPriceCalculator.normalizeShipName(name)
        if (catalogName.isNotBlank()) normalizedShips[catalogName]?.let { return it }
        return name
    }

    fun translate(text: String): String {
        val value = text.trim()
        val normalized = key(value)
        terms[normalized]?.let { return it }
        shipsByName[normalized]?.let { return it }
        itemsByName[normalized]?.let { return it }
        duration.matchEntire(value)?.let {
            val unit = if (it.groupValues[2].startsWith("y", true)) "年" else "个月"
            return "${it.groupValues[1]} $unit 保险"
        }
        if (value.startsWith("by ", true)) return "制造商：" + translate(value.substring(3))
        if (value.startsWith("Starting Money:", true)) return "起始资金：" + value.substringAfter(':').trim()
        if (" - " in value) return value.split(" - ").joinToString(" - ") { translate(it) }
        for ((suffix, label) in suffixes) {
            if (value.endsWith(" $suffix", true)) return "${translate(value.dropLast(suffix.length + 1))} $label"
        }
        return value
    }

    fun insurance(value: String): String = when {
        value == "LTI" -> "终身保险（LTI）"
        value.matches(Regex("""\d+[YM]""")) ->
            value.dropLast(1) + (if (value.endsWith('Y')) " 年保险" else " 个月保险")
        else -> translate(value)
    }

    companion object {
        private val spaces = Regex("""\s+""")
        private val duration = Regex("""(\d+)[ -]+(months?|years?)[ -]+insurance""", RegexOption.IGNORE_CASE)
        private fun key(text: String) = text.trim().replace(spaces, " ").replace('’', '\'').lowercase(Locale.ROOT)
        private val suffixes = mapOf("Warbond Edition" to "战争债券版", "Standard Edition" to "标准版",
            "Starter Pack" to "新手礼包", "Paint Pack" to "涂装包", "Paint" to "涂装")
        private val terms = mapOf(
            "ship" to "舰船", "vehicle" to "载具", "paint" to "涂装", "paints" to "涂装",
            "skin" to "外观", "item" to "物品", "component" to "组件", "equipment" to "装备",
            "weapon" to "武器", "armor" to "护甲", "hangar" to "机库", "package" to "礼包",
            "standalone ship" to "独立舰船", "starter pack" to "新手礼包", "citizen starter pack" to "公民新手礼包",
            "upgrade" to "升级包", "attributed" to "在库", "gifted" to "已赠送",
            "lifetime insurance" to "终身保险", "star citizen digital download" to "星际公民数字下载版",
            "squadron 42 digital download" to "42 中队数字下载版", "self-land hangar" to "自助机库",
            "aeroview hangar" to "航景机库", "vfg industrial hangar" to "VFG 工业机库",
            "starting money" to "起始资金", "manufacturer" to "制造商", "light fighter" to "轻型战斗机",
            "drake interplanetary" to "德雷克星际", "aegis dynamics" to "圣盾动力",
            "anvil aerospace" to "铁砧航天", "roberts space industries" to "罗伯茨太空工业",
            "crusader industries" to "十字军工业", "origin jumpworks" to "起源跃动",
            "medium fighter" to "中型战斗机", "heavy fighter" to "重型战斗机", "multi-role" to "多用途",
            "flight ready" to "可飞行", "in concept" to "概念阶段", "industrial" to "工业",
            "medium freight" to "中型货运", "light freight" to "轻型货运", "heavy freight" to "重型货运",
            "multi-crew" to "多人船员", "starter" to "入门", "salvage" to "打捞", "mining" to "采矿",
            "freight" to "货运", "exploration" to "探索", "standard edition" to "标准版",
            "warbond edition" to "战争债券版",
        )
    }
}

internal val InventoryItem.route: InventoryCcuInfo?
    get() = ccuInfo ?: InventoryParser.parseCcuInfoFromName(name)
internal val InventoryItem.isCcu: Boolean
    get() = upgradeData.isNotBlank() || route != null || name.startsWith("Upgrade - ", true)
internal val InventoryItem.ships: List<InventorySubItem>
    get() = subItems.filter { it.kind.equals("Ship", true) }

internal fun InventoryItem.currentShipNames(): List<String> = ships.map { it.title }.ifEmpty {
    if (name.startsWith("Standalone Ship - ", true)) {
        listOf(name.substringAfter(" - ").removeSuffix(" Standard Edition").removeSuffix(" Warbond Edition"))
    } else emptyList()
}

object InventoryDisplayFormatter {
    fun format(item: InventoryItem, shipAliases: Map<String, String>): InventoryDisplay =
        format(item, InventoryVocabulary(shipAliases), true)

    internal fun format(item: InventoryItem, words: InventoryVocabulary, translated: Boolean): InventoryDisplay {
        fun label(value: String) = if (translated) words.translate(value) else value
        fun ship(value: String) = if (translated) words.ship(value) else value
        val route = item.route
        val ships = if (item.isCcu) emptyList() else item.ships
        val single = ships.singleOrNull()
        val title = when {
            route != null -> "${ship(route.fromShipName)} -> ${ship(route.toShipName)}"
            single != null -> ship(single.title)
            translated && item.name.startsWith("Standalone Ship - ") -> {
                val name = item.name.removePrefix("Standalone Ship - ").removeSuffix(" Warbond Edition").removeSuffix(" Standard Edition")
                ship(name)
            }
            else -> label(item.name)
        }
        val subtitle = when {
            route != null -> "${route.fromShipName} -> ${route.toShipName}"
            ships.size > 1 -> ships.joinToString("、") { ship(it.title) }
            single != null && translated && label(item.name) != item.name -> "${label(item.name)} · ${item.name}"
            title != item.name -> item.name
            else -> ""
        }
        val tags = buildList {
            if (item.isCcu) add("CCU")
            if (ships.isNotEmpty() || item.name.startsWith("Standalone Ship", true)) add("整船/包")
            if (item.name.contains("package", true) || item.name.contains("starter pack", true)) add("包")
            if (item.subItems.any { it.kind.equals("Paint", true) } || item.name.contains("paint", true)) add("皮肤")
            if (isEmpty()) add("物品")
            val offer = item.name + " " + item.contains
            if (offer.contains("Warbond", true)) add("WB")
            if (offer.contains("Standard Edition", true)) add("标准")
            if (item.priceCents > 0) add("价格 ${InventoryListModel.money(item.priceCents.toLong())}")
            if (item.insurance.isNotBlank()) add(item.insurance)
            if (item.canGift) add("礼物")
            if (item.canReclaim) add("可融")
            if (item.canUpgrade) add("可升级")
        }
        // Insurance and structured child items have their own detail rows.
        val childTitles = item.subItems.map { it.title.lowercase(Locale.ROOT) }.toSet()
        val contents = item.contains.split("#").map(String::trim).filter {
            it.isNotBlank() && !it.equals(item.name, true) && it.lowercase(Locale.ROOT) !in childTitles &&
                (!translated || item.insurance.isBlank() || !it.endsWith(" Insurance", true))
        }.distinct().map(::label)
        val children = item.subItems.map {
            it.copy(title = if (it.kind.equals("Ship", true)) ship(it.title) else label(it.title),
                kind = label(it.kind), subtitle = label(it.subtitle))
        }
        val detail = if (contents.isEmpty()) "" else "包含：${contents.joinToString("、")}"
        return InventoryDisplay(title, subtitle, detail, tags, label(item.status),
            if (translated) words.insurance(item.insurance) else item.insurance, children,
            single?.imageUrl?.takeIf { it.isNotBlank() } ?: item.imageUrl)
    }
}
