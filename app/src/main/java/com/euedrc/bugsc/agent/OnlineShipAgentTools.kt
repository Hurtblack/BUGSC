package com.euedrc.bugsc.agent

import com.euedrc.bugsc.data.ShipOnlineDataSource
import com.euedrc.bugsc.data.ShipRecord
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

object OnlineShipAgentTools {
    fun create(
        source: ShipOnlineDataSource,
        recordLookup: (suspend (String) -> ShipRecord?)? = null,
    ): List<AgentTool> = listOf(
        OnlineCompleteShipTool(source, recordLookup),
        OnlineShipSearchTool(source),
        OnlineShipDetailTool(source, recordLookup),
        OnlineComponentDetailTool(source),
    )
}

/** 兼容模型常用的旧工具名，同时保证 search_ship 实际走 SCAPI 并返回完整详情。 */
class OnlineCompleteShipTool(
    private val source: ShipOnlineDataSource,
    private val recordLookup: (suspend (String) -> ShipRecord?)? = null,
) : AgentTool {
    override val name = "search_ship"
    override val description = "飞船完整资料查询（线上优先，未命中时自动回退本地）"
    override val parameters = listOf(AgentToolParameter("query", "必填：船名、英文名或中文名"))

    override suspend fun run(call: AgentToolCall): AgentToolResult {
        val query = call.args["query"].orEmpty().ifBlank { call.args["term"].orEmpty() }.trim()
        if (query.isBlank()) return result(call, "请输入要搜索的船名。", 0f)
        val hits = source.searchShips(query, 5)
        val first = hits.firstOrNull() ?: return result(call, "线上飞船资料未命中。", 0f)
        val detailResult = OnlineShipDetailTool(source, recordLookup).run(
            AgentToolCall("get_online_ship_detail", mapOf("id" to first.id), "search_ship_detail"),
        )
        if (!AgentResultFormatter.hasUsefulData(detailResult)) return result(call, "线上飞船详情未命中。", 0f)
        return detailResult.copy(
            call = call,
            facts = detailResult.facts + hits.drop(1).take(4).flatMap { hit ->
                listOf(
                    AgentFact("其他线上匹配ID", hit.id),
                    AgentFact("其他线上匹配名称", hit.nameCn ?: hit.title),
                )
            },
            confidence = 0.96f,
        )
    }
}

class OnlineShipSearchTool(
    private val source: ShipOnlineDataSource,
) : AgentTool {
    override val name = "search_online_ship"
    override val description = "线上飞船资料搜索。仅在当前构建启用线上数据源时返回结果。"
    override val parameters = listOf(
        AgentToolParameter("query", "必填：船名、英文名或中文名", required = true),
        AgentToolParameter("limit", "可选：最多返回条数，默认 5，最大 12", required = false),
    )

    override suspend fun run(call: AgentToolCall): AgentToolResult {
        val query = call.args["query"]?.trim().orEmpty()
        if (query.isBlank()) return result(call, "请输入要搜索的船名。", 0.2f)
        val limit = call.args["limit"]?.toIntOrNull()?.coerceIn(1, 12) ?: 5
        val hits = source.searchShips(query, limit)
        if (hits.isEmpty()) {
            return result(call, "暂无线上结果，或当前构建未启用线上数据源。", 0.4f)
        }
        return AgentToolResult(
            call = call,
            summary = hits.joinToString("\n") { hit ->
                val cn = hit.nameCn ?: hit.title
                val en = hit.nameEn?.let { " / $it" }.orEmpty()
                "- $cn$en (${hit.id})"
            },
            facts = hits.flatMap {
                listOf(
                    AgentFact("线上飞船ID", it.id),
                    AgentFact("线上飞船名称", it.nameCn ?: it.title),
                )
            },
            sources = listOf(AgentSource("线上飞船资料", "remote")),
            confidence = 0.75f,
        )
    }
}

class OnlineShipDetailTool(
    private val source: ShipOnlineDataSource,
    private val recordLookup: (suspend (String) -> ShipRecord?)? = null,
) : AgentTool {
    override val name = "get_online_ship_detail"
    override val description = "线上飞船详情查询。用于挂点、导弹架、子物品等本地资产不完整的信息。"
    override val parameters = listOf(
        AgentToolParameter("id", "必填：飞船 ID，例如 rsi-polaris", required = true),
    )

    override suspend fun run(call: AgentToolCall): AgentToolResult {
        val id = call.args["id"]?.trim().orEmpty()
        if (id.isBlank()) return result(call, "请输入飞船 ID。", 0.2f)
        val resolvedRecord = recordLookup?.invoke(id)
        val detail = if (resolvedRecord == null) source.getShipDetail(id) else null
        val record = resolvedRecord ?: detail?.record
        if (record == null && detail == null) {
            return result(call, "未找到线上详情，或当前构建未启用线上数据源。", 0.4f)
        }
        val name = record?.identity?.nameCn ?: record?.identity?.name
            ?: detail?.nameCn ?: detail?.title.orEmpty()
        val englishName = record?.identity?.name?.takeUnless { it.equals(name, ignoreCase = true) }
            ?: detail?.nameEn
        val en = englishName?.let { " / $it" }.orEmpty()
        val formatted = record?.let(OnlineRecordFormatter::ship)
            ?: OnlineDetailFormatter.ship(detail?.rawJson.orEmpty())
        // UEX is the practical fallback when RSI media is blocked. Return one preferred
        // image instead of two separate chat images representing the same ship.
        val coverImage = record?.identity?.backupImageUrl
            ?: record?.identity?.imageUrl
            ?: runCatching { JSONObject(detail?.rawJson.orEmpty()).optString("cover_image") }.getOrNull()
                .orEmpty().takeIf { it.startsWith("https://") }
        return AgentToolResult(
            call = call,
            summary = "$name$en ($id)\n${formatted.summary}",
            facts = listOf(
                AgentFact("线上飞船ID", id),
                AgentFact("线上飞船名称", name),
            ) + formatted.facts + listOfNotNull(
                coverImage?.let { AgentFact("官网封面图", it) },
            ),
            sources = listOf(AgentSource("线上飞船详情", "remote")),
            confidence = 0.85f,
            imageUrls = listOfNotNull(coverImage),
        )
    }
}

class OnlineComponentDetailTool(
    private val source: ShipOnlineDataSource,
) : AgentTool {
    override val name = "get_online_component_detail"
    override val description = "线上配件或物品详情查询。type 使用挂点返回的 related.resource，id 使用 related.id。"
    override val parameters = listOf(
        AgentToolParameter("type", "必填：资源类型，例如 missiles、missile_racks、shields", required = true),
        AgentToolParameter("id", "必填：配件或物品 ID", required = true),
    )

    override suspend fun run(call: AgentToolCall): AgentToolResult {
        val type = call.args["type"]?.trim().orEmpty()
        val id = call.args["id"]?.trim().orEmpty()
        if (type.isBlank() || id.isBlank()) return result(call, "请输入资源类型和物品 ID。", 0.2f)
        val detail = source.getComponentDetail(type, id)
            ?: return result(call, "未找到线上物品详情，或当前构建未启用线上数据源。", 0.4f)
        val formatted = OnlineDetailFormatter.component(detail.rawJson)
        return AgentToolResult(
            call = call,
            summary = "${detail.type}/${detail.id}\n${formatted.summary}",
            facts = listOf(
                AgentFact("线上资源类型", detail.type),
                AgentFact("线上物品ID", detail.id),
            ) + formatted.facts,
            sources = listOf(AgentSource("线上物品详情", "remote")),
            confidence = 0.85f,
        )
    }
}

private data class FormattedOnlineDetail(
    val summary: String,
    val facts: List<AgentFact>,
)

/** The normalized path is used by current full adapters; raw parsing remains for old/fake adapters. */
private object OnlineRecordFormatter {
    fun ship(record: ShipRecord): FormattedOnlineDetail {
        val facts = buildList {
            record.identity.manufacturer?.let { add(AgentFact("制造商", it)) }
            record.identity.role?.let { add(AgentFact("定位", it)) }
            record.identity.cargoScu?.let { add(AgentFact("货舱", "${number(it)} SCU")) }
            record.gameVersion?.let { add(AgentFact("版本", it)) }
            record.commerce?.storePriceCents?.let { add(AgentFact("官网售价", usd(it))) }
            record.commerce?.currentWarbondPriceCents?.let { add(AgentFact("当前 WB", usd(it))) }
            record.commerce?.historicalWarbondPriceCents?.let { add(AgentFact("历史 WB", usd(it))) }
            record.flight?.scmSpeed?.let { add(AgentFact("巡航速度", "${number(it)} m/s")) }
            record.flight?.navSpeed?.let { add(AgentFact("量子巡航速度", "${number(it)} m/s")) }
            if (record.loadout.defaultComponents.isNotEmpty()) {
                add(AgentFact("原厂默认组件数", record.loadout.defaultComponents.size.toString()))
            }
        }
        val summary = buildString {
            facts.forEach { appendLine("${it.label}：${it.value}") }
            if (record.loadout.slots.isNotEmpty()) append("挂点槽位：${record.loadout.slots.size} 个")
        }.trim().ifBlank { "已取得规范化飞船详情。" }
        return FormattedOnlineDetail(summary, facts)
    }

    private fun usd(cents: Long): String = "$" + "%.2f".format(Locale.US, cents / 100.0)
    private fun number(value: Double): String = if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
}

private object OnlineDetailFormatter {
    fun ship(rawJson: String): FormattedOnlineDetail {
        val root = runCatching { JSONObject(rawJson) }.getOrNull()
            ?: return FormattedOnlineDetail("详情数据格式异常。", emptyList())
        val identity = listOfNotNull(
            pair("制造商", root.firstString("manufacturer_cn", "manufacturer_en")),
            pair("定位", root.firstString("role")),
            root.numberOrNull("cargo")?.let { "货舱" to "${formatNumber(it)} SCU" },
            pair("尺寸", root.dimensionsText()),
            pair("版本", root.firstString("version")),
        )
        val status = root.optJSONObject("status")
        val info = root.optJSONObject("info")
        val overview = root.optJSONObject("overview")
        val flight = root.optJSONObject("flight")
        val insurance = root.optJSONObject("insurance")
        val pricing = buildList {
            centsPrice("官网售价", status?.numberOrNull("Price") ?: root.numberOrNull("store_price"))?.let(::add)
            centsPrice("CCU 价格", status?.numberOrNull("CCUPrice"))?.let(::add)
            centsPrice("当前 WB", status?.numberOrNull("WBPrice"))?.let(::add)
            centsPrice("历史 WB", status?.numberOrNull("HistoricalWBPrice"))?.let(::add)
            status?.takeIf { it.has("CCUPurchasable") }?.let {
                add("CCU 可购买" to yesNo(it.optBoolean("CCUPurchasable")))
            }
            status?.takeIf { it.has("UECPurchasable") }?.let {
                val price = it.numberOrNull("UECPrice")
                add(
                    "游戏内购买" to if (it.optBoolean("UECPurchasable") && price != null) {
                        "${formatNumber(price)} aUEC"
                    } else {
                        "无法购买"
                    },
                )
            }
            status?.takeIf { it.has("Rentable") }?.let {
                val price = it.numberOrNull("RentalPrice")
                add(
                    "游戏内租赁" to if (it.optBoolean("Rentable") && price != null) {
                        "${formatNumber(price)} aUEC/日"
                    } else {
                        "无法租赁"
                    },
                )
            }
        }
        val durability = listOfNotNull(
            info?.numberOrNull("ArmorHP")?.let { "装甲血量" to formatNumber(it) },
            info?.numberOrNull("BodyHP")?.let { "船体血量" to formatNumber(it) },
        )
        val fuel = listOfNotNull(
            info?.numberOrNull("HydrogenFuel")?.let { "氢燃料" to "${formatNumber(it)} SCU" },
            info?.numberOrNull("QuantumFuel")?.let {
                "量子燃料" to "${formatNumber(it)} SCU（${formatNumber(it * 1_000)} mSCU）"
            },
        )
        val combat = listOfNotNull(
            overview?.numberOrNull("MissileTotalDamage")?.let { "导弹总伤害" to formatNumber(it) },
            overview?.numberOrNull("PDCDPS")?.let { "PDC DPS" to formatNumber(it) },
            overview?.numberOrNull("WeaponCapacitor")?.let { "武器电容" to formatNumber(it) },
        )
        val performance = listOfNotNull(
            flight?.numberOrNull("SCMSpeed")?.let { "巡航速度" to "${formatNumber(it)} m/s" },
            flight?.numberOrNull("NAVSpeed")?.let { "量子巡航速度" to "${formatNumber(it)} m/s" },
            flight?.numberOrNull("ForwardBoost")?.let { "前进加力" to "${formatNumber(it)} m/s" },
            flight?.numberOrNull("ReverseBoost")?.let { "后退加力" to "${formatNumber(it)} m/s" },
            flight?.angleText("Pitch")?.let { "俯仰" to it },
            flight?.angleText("Roll")?.let { "滚转" to it },
            flight?.angleText("Yaw")?.let { "偏航" to it },
        )
        val insuranceInfo = listOfNotNull(
            insurance?.positiveNumber("ManufacturerClaimTime")?.let { "原厂索赔时间" to "${formatNumber(it)} 秒" },
            insurance?.positiveNumber("ManufacturerClaimCost")?.let { "原厂索赔费用" to "${formatNumber(it)} aUEC" },
            insurance?.positiveNumber("InsuredClaimTime")?.let { "保险索赔时间" to "${formatNumber(it)} 秒" },
        ).ifEmpty {
            if (insurance != null) listOf("保险/索赔" to "后台未提供有效数值") else emptyList()
        }
        val availability = listOfNotNull(
            status?.takeIf { it.has("Delivered") }?.let { "交付状态" to if (it.optBoolean("Delivered")) "已交付" else "未交付" },
            status?.optJSONArray("LoanVehicle")?.strings()?.takeIf { it.isNotEmpty() }
                ?.let { "借用载具" to it.joinToString("、") },
        )
        val hardpoints = root.optJSONObject("hardpoints")
        val sections = hardpoints?.keys()?.asSequence().orEmpty().mapNotNull { key ->
            val section = hardpoints?.optJSONObject(key) ?: return@mapNotNull null
            val items = section.optJSONArray("items") ?: return@mapNotNull null
            if (items.length() == 0) return@mapNotNull null
            val label = section.optString("label").ifBlank { key }
            val nodes = (0 until minOf(items.length(), MAX_NODES_PER_SECTION))
                .mapNotNull(items::optJSONObject)
                .joinToString("；") { formatNode(it, 0) }
            val remainder = (items.length() - MAX_NODES_PER_SECTION).coerceAtLeast(0)
            "$label(${items.length()}组)：$nodes${if (remainder > 0) "；另有${remainder}组" else ""}"
        }.toList()
        val related = mutableListOf<String>()
        hardpoints?.let { collectRelated(it, related) }
        val summary = buildString {
            appendSection("基本信息", identity)
            appendSection("价格与可用性", pricing)
            appendSection("耐久与燃料", durability + fuel)
            appendSection("战斗概览", combat)
            appendSection("航行性能", performance)
            appendSection("保险与借用载具", insuranceInfo + availability)
            if (sections.isNotEmpty()) {
                appendLine("挂点配装：")
                sections.forEach { appendLine("- $it") }
            } else {
                append("未返回挂点配装。")
            }
        }.trim().take(MAX_SUMMARY_CHARS)
        val facts = buildList {
            (identity + pricing + durability + fuel + combat + performance + insuranceInfo + availability)
                .forEach { (label, value) -> add(AgentFact(label, value)) }
            if (sections.isNotEmpty()) add(AgentFact("挂点类别", sections.joinToString(" | ").take(FACT_VALUE_CHARS)))
            if (related.isNotEmpty()) add(AgentFact("可继续查询的关联物品", related.distinct().take(20).joinToString("；")))
        }
        return FormattedOnlineDetail(summary, facts)
    }

    fun component(rawJson: String): FormattedOnlineDetail {
        val root = runCatching { JSONObject(rawJson) }.getOrNull()
            ?: return FormattedOnlineDetail("详情数据格式异常。", emptyList())
        val name = root.firstString("name_cn", "NameCN", "name_en", "NameEN", "id", "ID")
        val preferredKeys = listOf(
            "manufacturer_cn", "manufacturer_en", "manufacturer", "type", "size", "grade",
            "description_cn", "description_en", "stats", "damage", "speed", "range", "health",
        )
        val details = preferredKeys.mapNotNull { key ->
            if (!root.has(key) || root.isNull(key)) return@mapNotNull null
            keyLabel(key) to compactValue(root.opt(key), 0)
        }.filter { it.second.isNotBlank() }
        val fallback = if (details.isEmpty()) {
            root.keys().asSequence()
                .filterNot { it in setOf("id", "ID", "name_cn", "NameCN", "name_en", "NameEN") }
                .take(12)
                .map { key -> keyLabel(key) to compactValue(root.opt(key), 0) }
                .filter { it.second.isNotBlank() }
                .toList()
        } else details
        val summary = buildString {
            if (name.isNotBlank()) appendLine("名称：$name")
            fallback.forEach { (label, value) -> appendLine("$label：$value") }
        }.trim().take(MAX_SUMMARY_CHARS)
        return FormattedOnlineDetail(
            summary = summary.ifBlank { "已取得物品详情。" },
            facts = fallback.take(6).map { (label, value) -> AgentFact(label, value.take(FACT_VALUE_CHARS)) },
        )
    }

    private fun formatNode(node: JSONObject, depth: Int): String {
        val name = node.firstString("name_cn", "name_en", "item_id", "port_name").ifBlank { "未命名挂点" }
        val tags = listOfNotNull(
            node.opt("size")?.takeUnless { it == JSONObject.NULL }?.let { "S$it" },
            node.optInt("count", 1).takeIf { it > 1 }?.let { "×$it" },
            node.optString("controlled_by").takeIf(String::isNotBlank),
            if (node.optBoolean("locked")) "锁定" else null,
            node.optJSONObject("related")?.let { related ->
                val resource = related.optString("resource")
                val id = related.optString("id")
                if (resource.isNotBlank() && id.isNotBlank()) "$resource/$id" else null
            },
        )
        val children = node.optJSONArray("children")
        val childText = if (depth < 1 && children != null && children.length() > 0) {
            (0 until minOf(children.length(), MAX_CHILDREN_PER_NODE))
                .mapNotNull(children::optJSONObject)
                .joinToString("、", prefix = " -> ") { formatNode(it, depth + 1) }
        } else ""
        return "$name${tags.joinToString(prefix = " [", postfix = "]").takeIf { tags.isNotEmpty() }.orEmpty()}$childText"
    }

    private fun collectRelated(value: Any?, output: MutableList<String>) {
        when (value) {
            is JSONObject -> {
                value.optJSONObject("related")?.let { related ->
                    val resource = related.optString("resource")
                    val id = related.optString("id")
                    if (resource.isNotBlank() && id.isNotBlank()) output += "$resource/$id"
                }
                value.keys().forEach { key -> collectRelated(value.opt(key), output) }
            }
            is JSONArray -> (0 until value.length()).forEach { collectRelated(value.opt(it), output) }
        }
    }

    private fun JSONObject.dimensionsText(): String? {
        val dimensions = optJSONObject("dimensions")
        val length = valueText("length") ?: dimensions?.valueText("length")
        val beam = valueText("beam") ?: dimensions?.valueText("beam")
        val height = valueText("height") ?: dimensions?.valueText("height")
        return listOfNotNull(length, beam, height).takeIf { it.isNotEmpty() }?.joinToString(" × ") { "$it m" }
    }

    private fun JSONObject.angleText(key: String): String? {
        val value = optJSONObject(key) ?: return null
        val normal = value.numberOrNull("Default") ?: return null
        val boost = value.numberOrNull("Boost")
        return if (boost == null) "${formatNumber(normal)}°/s" else "${formatNumber(normal)}°/s（加力 ${formatNumber(boost)}°/s）"
    }

    private fun JSONObject.numberOrNull(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        return when (val value = opt(key)) {
            is Number -> value.toDouble()
            is String -> value.toDoubleOrNull()
            else -> null
        }
    }

    private fun JSONObject.positiveNumber(key: String): Double? =
        numberOrNull(key)?.takeIf { it > 0.0 }

    private fun JSONArray.strings(): List<String> =
        (0 until length()).mapNotNull { optString(it).trim().takeIf(String::isNotBlank) }

    private fun StringBuilder.appendSection(title: String, values: List<Pair<String, String>>) {
        if (values.isEmpty()) return
        appendLine("$title：")
        values.forEach { (label, value) -> appendLine("- $label：$value") }
    }

    private fun centsPrice(label: String, cents: Double?): Pair<String, String>? =
        cents?.takeIf { it > 0.0 }?.let { label to "USD \$${formatNumber(it / 100.0)}" }

    private fun yesNo(value: Boolean): String = if (value) "是" else "否"

    private fun formatNumber(value: Double): String =
        if (value % 1.0 == 0.0) {
            String.format(Locale.US, "%,.0f", value)
        } else {
            String.format(Locale.US, "%,.2f", value).trimEnd('0').trimEnd('.')
        }

    private fun JSONObject.firstString(vararg keys: String): String =
        keys.asSequence().map(::optString).firstOrNull(String::isNotBlank).orEmpty()

    private fun JSONObject.valueText(key: String): String? =
        if (!has(key) || isNull(key)) null else compactValue(opt(key), 0).takeIf(String::isNotBlank)

    private fun compactValue(value: Any?, depth: Int): String {
        val formatted = when (value) {
            null, JSONObject.NULL -> ""
            is JSONObject -> {
                if (depth >= 2) {
                    "${value.length()} 项"
                } else {
                    value.keys().asSequence().take(16).joinToString("；") { key ->
                        "${keyLabel(key)}=${compactValue(value.opt(key), depth + 1)}"
                    }
                }
            }
            is JSONArray -> {
                if (depth >= 2) {
                    "${value.length()} 项"
                } else {
                    (0 until minOf(value.length(), 12)).joinToString("；") {
                        compactValue(value.opt(it), depth + 1)
                    }
                }
            }
            else -> value.toString()
        }
        return formatted.take(FACT_VALUE_CHARS)
    }

    private fun keyLabel(key: String): String = when (key) {
        "manufacturer_cn", "manufacturer_en", "manufacturer" -> "制造商"
        "type" -> "类型"
        "size" -> "尺寸"
        "grade" -> "等级"
        "description_cn", "description_en" -> "说明"
        "stats" -> "参数"
        "damage" -> "伤害"
        "speed" -> "速度"
        "range" -> "射程"
        "health" -> "耐久"
        else -> key
    }

    private fun pair(label: String, value: String?): Pair<String, String>? =
        value?.takeIf(String::isNotBlank)?.let { label to it }

    private const val MAX_NODES_PER_SECTION = 6
    private const val MAX_CHILDREN_PER_NODE = 8
    private const val MAX_SUMMARY_CHARS = 10_000
    private const val FACT_VALUE_CHARS = 3_000
}

private fun result(call: AgentToolCall, summary: String, confidence: Float): AgentToolResult =
    AgentToolResult(
        call = call,
        summary = summary,
        facts = emptyList(),
        sources = listOf(AgentSource("线上飞船资料", "remote")),
        confidence = confidence,
    )
