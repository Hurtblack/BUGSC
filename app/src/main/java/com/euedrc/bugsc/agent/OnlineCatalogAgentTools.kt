package com.euedrc.bugsc.agent

import com.euedrc.bugsc.data.OnlineCatalogSearchResult
import com.euedrc.bugsc.data.ShipOnlineDataSource
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale

/** SCAPI 在线目录工具：制造蓝图、矿物、任务，以及以任务为载体的维科洛兑换。 */
object OnlineCatalogAgentTools {
    fun create(source: ShipOnlineDataSource): List<AgentTool> = listOf(
        OnlineCatalogTool("search_mining", "线上矿物资料查询", "mineables", CatalogKind.MINING, source),
        OnlineCatalogTool("search_blueprint", "线上蓝图资料查询", "crafts", CatalogKind.CRAFT, source),
        OnlineCatalogTool("search_mission", "线上任务资料查询", "missions", CatalogKind.MISSION, source),
        OnlineCatalogTool("search_wikelo", "线上维科洛兑换查询", "missions", CatalogKind.WIKELO, source),
    )
}

/**
 * 同名工具不能依赖注册顺序覆盖。这里明确规定线上优先，并可把本地更丰富的兑换/任务关系合并进来。
 */
class HybridAgentTool(
    private val online: AgentTool,
    private val local: AgentTool,
    private val mergeLocal: Boolean,
) : AgentTool {
    override val name: String = online.name
    override val description: String = online.description.removePrefix("线上")
    override val parameters: List<AgentToolParameter> = online.parameters

    override suspend fun run(call: AgentToolCall): AgentToolResult {
        val onlineResult = runCatching { online.run(call) }.getOrNull()
        val onlineUseful = onlineResult?.let(AgentResultFormatter::hasUsefulData) == true
        if (onlineUseful && !mergeLocal) return onlineResult!!

        val localResult = runCatching { local.run(call) }.getOrNull()
        val localUseful = localResult?.let(AgentResultFormatter::hasUsefulData) == true
        if (!onlineUseful) return localResult ?: onlineResult ?: unavailable(call)
        if (!localUseful) return onlineResult!!

        return AgentToolResult(
            call = call,
            summary = listOf(onlineResult!!.summary, localResult!!.summary).filter(String::isNotBlank).distinct().joinToString("\n"),
            facts = (onlineResult.facts + localResult.facts).distinctBy { it.label to it.value },
            sources = (onlineResult.sources + localResult.sources).distinct(),
            confidence = maxOf(onlineResult.confidence, localResult.confidence),
            imageUrls = (onlineResult.imageUrls + localResult.imageUrls).distinct(),
        )
    }

    private fun unavailable(call: AgentToolCall) = AgentToolResult(
        call = call,
        summary = "$description 未命中相关数据",
        facts = emptyList(),
        sources = emptyList(),
        confidence = 0f,
    )
}

private enum class CatalogKind { CRAFT, MINING, MISSION, WIKELO }

private class OnlineCatalogTool(
    override val name: String,
    override val description: String,
    private val resource: String,
    private val kind: CatalogKind,
    private val source: ShipOnlineDataSource,
) : AgentTool {
    override suspend fun run(call: AgentToolCall): AgentToolResult {
        val original = call.args["query"].orEmpty().ifBlank { call.args["term"].orEmpty() }.trim()
        val candidates = queryCandidates(original)
        var onlineHits: List<OnlineCatalogSearchResult> = emptyList()
        for (query in candidates) {
            onlineHits = source.searchCatalog(resource, query, MAX_RESULTS)
            if (onlineHits.isNotEmpty()) break
        }
        val hits = onlineHits
            .filterNot { it.title.isUninitialized() }
            .take(MAX_RESULTS)
        if (hits.isEmpty()) return emptyResult(call)

        val parsed = hits.map { hit ->
            val detail = source.getCatalogDetail(resource, hit.id)
            parse(hit, detail?.rawJson?.let(::JSONObject))
        }
        return AgentToolResult(
            call = call,
            summary = parsed.joinToString("\n") { it.summary },
            facts = parsed.flatMap { it.facts },
            sources = parsed.map { AgentSource("SCAPI 在线${kind.label()}", "remote", it.id) },
            confidence = 0.96f,
        )
    }

    private fun queryCandidates(value: String): List<String> = buildList {
        if (value.isNotBlank()) add(value)
        if (kind == CatalogKind.WIKELO) {
            val cleaned = value
                .replace(Regex("(?i)wikelo|维克洛|维科洛|兑换|百货|查询|怎么换|如何换"), " ")
                .trim()
            if (cleaned.isNotBlank() && cleaned != value) add(cleaned)
            if (cleaned.isBlank()) add("维克洛")
        }
    }.distinct()

    private fun parse(hit: OnlineCatalogSearchResult, json: JSONObject?): ParsedCatalog = when (kind) {
        CatalogKind.CRAFT -> parseCraft(hit, json)
        CatalogKind.MINING -> parseMining(hit, json)
        CatalogKind.MISSION, CatalogKind.WIKELO -> parseMission(hit, json)
    }

    private fun parseCraft(hit: OnlineCatalogSearchResult, root: JSONObject?): ParsedCatalog {
        val name = displayName(hit, root)
        val recipes = root?.optJSONArray("recipe").objects()
        val materials = recipes.mapNotNull { row ->
            val material = row.text("name_cn", "name_en") ?: return@mapNotNull null
            val amount = when {
                row.hasValue("count") -> "×${number(row.optDouble("count"))}"
                row.hasValue("centi_scu") -> " ${number(row.optDouble("centi_scu") / 100.0)} SCU"
                else -> ""
            }
            val slot = row.text("slot_cn", "slot_en")
            listOfNotNull(slot, "$material$amount").joinToString("：")
        }
        val sources = root?.optJSONArray("sources").objects().mapNotNull { it.text("mission_name") }.distinct()
        val craftTime = root?.numberOrNull("craft_time")?.toLong()?.takeIf { it > 0 }?.let(::duration)
        return ParsedCatalog(
            id = hit.id,
            summary = buildString {
                append(name).append(" 制造蓝图")
                craftTime?.let { append("，制作时间 ").append(it) }
                if (materials.isNotEmpty()) append("，配方：").append(materials.joinToString("；"))
                if (sources.isNotEmpty()) append("，来源任务：").append(sources.joinToString(" / "))
            },
            facts = listOfNotNull(
                AgentFact("线上蓝图", name),
                craftTime?.let { AgentFact("制作时间", it) },
                materials.takeIf(List<String>::isNotEmpty)?.let { AgentFact("完整配方", it.joinToString("；")) },
                sources.takeIf(List<String>::isNotEmpty)?.let { AgentFact("来源任务", it.joinToString(" / ")) },
                root?.text("version")?.let { AgentFact("数据版本", it) },
            ),
        )
    }

    private fun parseMining(hit: OnlineCatalogSearchResult, root: JSONObject?): ParsedCatalog {
        val stats = root?.optJSONObject("stats")
        val name = displayName(hit, root)
        val locations = stats?.optJSONArray("LocationNames").strings().distinct()
        val sellLocations = stats?.optJSONArray("CommoditySellLocations").strings().distinct()
        val sellPrice = stats?.numberOrNull("CommodityPriceSell")?.takeIf { it > 0 }
        val type = root?.text("type") ?: stats?.text("MiningTypeCN", "MiningTypeEN")
        return ParsedCatalog(
            id = hit.id,
            summary = buildString {
                append(name)
                type?.let { append("，类型 ").append(it) }
                stats?.numberOrNull("Instability")?.let { append("，不稳定性 ").append(number(it)) }
                stats?.numberOrNull("Resistance")?.let { append("，阻力 ").append(number(it)) }
                if (locations.isNotEmpty()) append("，分布：").append(locations.joinToString(" / "))
                sellPrice?.let { append("，参考最高卖价 ").append(integer(it)).append(" aUEC/SCU") }
            },
            facts = listOfNotNull(
                AgentFact("线上矿物", name),
                type?.let { AgentFact("采矿类型", it) },
                stats?.numberOrNull("Instability")?.let { AgentFact("不稳定性", number(it)) },
                stats?.numberOrNull("Resistance")?.let { AgentFact("阻力", number(it)) },
                locations.takeIf(List<String>::isNotEmpty)?.let { AgentFact("完整分布", it.joinToString(" / ")) },
                sellPrice?.let { AgentFact("参考最高卖价", "${integer(it)} aUEC/SCU") },
                sellLocations.takeIf(List<String>::isNotEmpty)?.let { AgentFact("出售地点", it.joinToString("；")) },
            ),
        )
    }

    private fun parseMission(hit: OnlineCatalogSearchResult, root: JSONObject?): ParsedCatalog {
        val name = displayName(hit, root)
        val stats = root?.optJSONObject("stats")
        val organization = root?.text("manufacturer") ?: stats?.text("Organization")
        val descriptionText = root?.text("description_cn", "description_en")
        val availability = stats?.optJSONObject("Availability")
        return ParsedCatalog(
            id = hit.id,
            summary = buildString {
                append(name)
                organization?.let { append("，发布方 ").append(it) }
                descriptionText?.let { append("：").append(it) }
            },
            facts = listOfNotNull(
                AgentFact(if (kind == CatalogKind.WIKELO) "线上维科洛兑换" else "线上任务", name),
                organization?.let { AgentFact("发布方", it) },
                descriptionText?.let { AgentFact("任务说明", it) },
                availability?.optBoolean("Shareable")?.let { AgentFact("可共享", if (it) "是" else "否") },
                availability?.optBoolean("Repeatable")?.let { AgentFact("可重复", if (it) "是" else "否") },
                root?.text("version")?.let { AgentFact("数据版本", it) },
            ),
        )
    }

    private fun emptyResult(call: AgentToolCall) = AgentToolResult(
        call = call,
        summary = "$description 未命中相关数据",
        facts = emptyList(),
        sources = listOf(AgentSource("SCAPI 在线${kind.label()}", "remote")),
        confidence = 0f,
    )

    private fun CatalogKind.label(): String = when (this) {
        CatalogKind.CRAFT -> "蓝图"
        CatalogKind.MINING -> "矿物"
        CatalogKind.MISSION -> "任务"
        CatalogKind.WIKELO -> "维科洛"
    }

    private data class ParsedCatalog(val id: String, val summary: String, val facts: List<AgentFact>)

    private companion object {
        const val MAX_RESULTS = 3
    }
}

private fun displayName(hit: OnlineCatalogSearchResult, root: JSONObject?): String {
    val cn = root?.text("name_cn") ?: hit.nameCn?.takeUnless(String::isUninitialized)
    val en = root?.text("name_en") ?: hit.nameEn?.takeUnless(String::isUninitialized)
    return when {
        !cn.isNullOrBlank() && !en.isNullOrBlank() && cn != en -> "$cn / $en"
        !cn.isNullOrBlank() -> cn
        !en.isNullOrBlank() -> en
        else -> hit.title.takeUnless(String::isUninitialized).orEmpty().ifBlank { hit.id }
    }
}

private fun JSONObject.text(vararg keys: String): String? = keys.asSequence()
    .map { optString(it).trim() }
    .firstOrNull { it.isNotBlank() && !it.isUninitialized() }

private fun JSONObject.hasValue(key: String): Boolean = has(key) && !isNull(key)
private fun JSONObject.numberOrNull(key: String): Double? = takeIf { hasValue(key) }?.optDouble(key)?.takeIf { it.isFinite() }
private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)
private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).trim().takeIf(String::isNotBlank) }
private fun String.isUninitialized(): Boolean = contains("UNINITIALIZED", ignoreCase = true)
private fun number(value: Double): String = if (value % 1.0 == 0.0) value.toLong().toString() else "%.2f".format(Locale.US, value)
private fun integer(value: Double): String = NumberFormat.getIntegerInstance(Locale.US).format(value.toLong())
private fun duration(seconds: Long): String = when {
    seconds % 3600L == 0L -> "${seconds / 3600L} 小时"
    seconds >= 3600L -> "${seconds / 3600L} 小时 ${seconds % 3600L / 60L} 分钟"
    seconds % 60L == 0L -> "${seconds / 60L} 分钟"
    else -> "$seconds 秒"
}
