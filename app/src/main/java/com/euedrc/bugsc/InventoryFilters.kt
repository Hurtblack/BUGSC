package com.euedrc.bugsc

import com.euedrc.bugsc.wbccu.WbccuChain
import com.euedrc.bugsc.wbccu.WbccuChainValidator

enum class InventoryField(val label: String, vararg val choices: String) {
    TYPE("类型", "舰船", "涂装", "CCU", "订阅"),
    STATUS("状态", "在库", "已赠送"),
    INSURANCE("保险", "终身保险", "10 年及以上", "其他"),
    PRICE("价格", "零价", "非零价", "未知"),
    GIFT("赠送", "可赠送", "不可赠送"),
    ACTION("操作", "可融解", "可升级"),
    FROM("起始船"),
    TO("目标船"),
    CHAIN("已存 CCU 链"),
}

data class InventoryFilters(val selections: Map<InventoryField, Set<String>> = emptyMap()) {
    fun with(field: InventoryField, values: Set<String>) = InventoryFilters(
        if (values.isEmpty()) selections - field else selections + (field to values.toSet())
    )

    fun matches(row: InventoryRow): Boolean = selections.all { (field, selected) ->
        val available = row.facets[field].orEmpty()
        if (field == InventoryField.ACTION) available.containsAll(selected) else selected.any { it in available }
    }
}

internal fun inventoryFacets(item: InventoryItem, chains: List<WbccuChain>): Map<InventoryField, Set<String>> {
    val route = item.route
    val shipNames = item.currentShipNames()
    return buildMap {
        put(InventoryField.TYPE, buildSet {
            if (!item.isCcu && shipNames.isNotEmpty()) add("舰船")
            if (item.isCcu) add("CCU")
            if (item.name.contains("paint", true) || item.subItems.any {
                    it.kind.equals("Paint", true) || it.title.contains("paint", true) || it.title.contains("skin", true)
                }) add("涂装")
            if (item.name.contains("subscriber", true) || item.name.contains("subscription", true)) add("订阅")
        })
        when {
            item.status.equals("Attributed", true) -> put(InventoryField.STATUS, setOf("在库"))
            item.status.equals("Gifted", true) -> put(InventoryField.STATUS, setOf("已赠送"))
        }
        val months = when {
            item.insurance.endsWith("Y") -> (item.insurance.dropLast(1).toLongOrNull() ?: 0) * 12
            item.insurance.endsWith("M") -> item.insurance.dropLast(1).toLongOrNull() ?: 0
            else -> 0
        }
        put(InventoryField.INSURANCE, setOf(when {
            item.insurance == "LTI" -> "终身保险"
            months >= 120 -> "10 年及以上"
            else -> "其他"
        }))
        put(InventoryField.PRICE, setOf(when {
            !item.priceAvailable -> "未知"
            item.priceCents == 0 -> "零价"
            else -> "非零价"
        }))
        put(InventoryField.GIFT, setOf(if (item.canGift) "可赠送" else "不可赠送"))
        put(InventoryField.ACTION, buildSet {
            if (item.canReclaim) add("可融解")
            if (item.canUpgrade) add("可升级")
        })
        if (route != null) {
            put(InventoryField.FROM, setOf(route.fromShipName))
            put(InventoryField.TO, setOf(route.toShipName))
        }
        put(InventoryField.CHAIN, chains.filter { chain ->
            val first = chain.steps.firstOrNull() ?: return@filter false
            val baseShip = if (first.isBase) first.toShipName else first.fromShipName
            (!item.isCcu && shipNames.any { sameShip(it, baseShip) }) || chain.steps.any { step ->
                when {
                    step.inventoryItemId.isNotBlank() -> step.inventoryItemId == item.id
                    step.isBase || route == null -> false
                    else -> step.paidCents == item.priceCents && sameShip(route.fromShipName, step.fromShipName) &&
                        sameShip(route.toShipName, step.toShipName)
                }
            }
        }.map { it.id }.toSet())
    }
}

private fun sameShip(left: String, right: String): Boolean {
    if (left.isBlank() || right.isBlank()) return false
    if (left.equals(right, true)) return true
    val a = WbccuChainValidator.normalizeShipName(left)
    return a.isNotBlank() && a == WbccuChainValidator.normalizeShipName(right)
}
