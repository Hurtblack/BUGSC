package com.euedrc.bugsc.data

import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale

enum class OnlineCatalogKind(val resource: String) {
    BLUEPRINT("crafts"),
    MINING("mineables"),
    MISSION("missions"),
    WIKELO("missions"),
}

data class OnlineCatalogCard(
    val id: String,
    val title: String,
    val subtitle: String?,
    val body: String,
    val version: String?,
    val nameEn: String? = null,
    val nameCn: String? = null,
)

/**
 * 一轮在线目录查询的结果。
 *
 * [results] 为空不代表出错——可能只是没命中。[message] 非空时页面提示一次，
 * 然后照常展示本地结果；一轮里最多一条提示。
 */
data class OnlineCatalogOutcome<T>(
    val results: List<T>,
    val message: String? = null,
)

/** 原生查询页面共用的 SCAPI 查询与展示转换，不经过 Agent/模型。 */
object OnlineCatalogLookup {
    suspend fun search(
        source: ShipOnlineDataSource,
        kind: OnlineCatalogKind,
        query: String,
        limit: Int = 3,
    ): OnlineCatalogOutcome<OnlineCatalogCard> {
        val reporter = OnlineQueryStatusReporter().apply { begin() }
        var message: String? = null
        var hits: List<OnlineCatalogSearchResult> = emptyList()
        for (candidate in queryCandidates(kind, query)) {
            val searchResult = source.searchCatalogResult(kind.resource, candidate, limit)
            message = message ?: reporter.consume(searchResult)
            hits = searchResult.valueOrNull().orEmpty()
            // 没命中可以换个查询词再试；但被限流或不可用时重试没有意义，只会多消耗一次配额。
            if (hits.isNotEmpty() || searchResult.isFailure) break
        }
        val cards = hits
            .filterNot { it.title.isUninitialized() }
            .take(limit)
            .map { hit ->
                val detailResult = source.getCatalogDetailResult(kind.resource, hit.id)
                message = message ?: reporter.consume(detailResult)
                val root = detailResult.valueOrNull()
                    ?.rawJson?.let { runCatching { JSONObject(it) }.getOrNull() }
                when (kind) {
                    OnlineCatalogKind.BLUEPRINT -> craftCard(hit, root)
                    OnlineCatalogKind.MINING -> miningCard(hit, root)
                    OnlineCatalogKind.MISSION, OnlineCatalogKind.WIKELO -> missionCard(hit, root)
                }
            }
        return OnlineCatalogOutcome(cards, message)
    }

    private fun queryCandidates(kind: OnlineCatalogKind, query: String): List<String> = buildList {
        query.trim().takeIf(String::isNotBlank)?.let(::add)
        if (kind == OnlineCatalogKind.WIKELO) {
            val cleaned = query.replace(
                Regex("(?i)wikelo|维克洛|维科洛|兑换|百货|查询|怎么换|如何换"),
                " ",
            ).trim()
            if (cleaned.isNotBlank() && cleaned != query.trim()) add(cleaned)
            if (cleaned.isBlank()) add("维克洛")
        }
    }.distinct()

    private fun craftCard(hit: OnlineCatalogSearchResult, root: JSONObject?): OnlineCatalogCard {
        val recipe = root?.optJSONArray("recipe").objects().mapNotNull { row ->
            val material = row.text("name_cn", "name_en") ?: return@mapNotNull null
            val amount = when {
                row.hasValue("count") -> "×${number(row.optDouble("count"))}"
                row.hasValue("centi_scu") -> " ${number(row.optDouble("centi_scu") / 100.0)} SCU"
                else -> ""
            }
            row.text("slot_cn", "slot_en")?.let { "$it：$material$amount" } ?: "$material$amount"
        }
        val sources = root?.optJSONArray("sources").objects().mapNotNull { it.text("mission_name") }.distinct()
        val time = root?.numberOrNull("craft_time")?.toLong()?.takeIf { it > 0 }?.let(::duration)
        return OnlineCatalogCard(
            id = hit.id,
            title = displayName(hit, root),
            subtitle = listOfNotNull(time?.let { "制作 $it" }, root?.text("version")).joinToString(" · ").ifBlank { null },
            body = buildList {
                if (recipe.isNotEmpty()) add("配方：${recipe.joinToString("；")}")
                if (sources.isNotEmpty()) add("来源任务：${sources.joinToString(" / ")}")
            }.joinToString("\n").ifBlank { "线上详情暂未提供配方。" },
            version = root?.text("version"),
            nameEn = root?.text("name_en") ?: hit.nameEn,
            nameCn = root?.text("name_cn") ?: hit.nameCn,
        )
    }

    private fun miningCard(hit: OnlineCatalogSearchResult, root: JSONObject?): OnlineCatalogCard {
        val stats = root?.optJSONObject("stats")
        val locations = stats?.optJSONArray("LocationNames").strings().distinct()
        val sellLocations = stats?.optJSONArray("CommoditySellLocations").strings().distinct()
        return OnlineCatalogCard(
            id = hit.id,
            title = displayName(hit, root),
            subtitle = root?.text("type") ?: stats?.text("MiningTypeCN", "MiningTypeEN"),
            body = buildList {
                val instability = stats?.numberOrNull("Instability")
                val resistance = stats?.numberOrNull("Resistance")
                if (instability != null || resistance != null) {
                    add(listOfNotNull(instability?.let { "不稳定性 ${number(it)}" }, resistance?.let { "阻力 ${number(it)}" }).joinToString(" · "))
                }
                if (locations.isNotEmpty()) add("分布：${locations.joinToString(" / ")}")
                stats?.numberOrNull("CommodityPriceSell")?.takeIf { it > 0 }?.let { add("参考最高卖价：${integer(it)} aUEC/SCU") }
                if (sellLocations.isNotEmpty()) add("出售地点：${sellLocations.joinToString("；")}")
            }.joinToString("\n"),
            version = root?.text("version"),
            nameEn = root?.text("name_en") ?: hit.nameEn,
            nameCn = root?.text("name_cn") ?: hit.nameCn,
        )
    }

    private fun missionCard(hit: OnlineCatalogSearchResult, root: JSONObject?): OnlineCatalogCard {
        val stats = root?.optJSONObject("stats")
        val availability = stats?.optJSONObject("Availability")
        val states = listOfNotNull(
            availability?.takeIf { it.has("Shareable") }?.optBoolean("Shareable")?.let { "可共享：${yesNo(it)}" },
            availability?.takeIf { it.has("Repeatable") }?.optBoolean("Repeatable")?.let { "可重复：${yesNo(it)}" },
        )
        return OnlineCatalogCard(
            id = hit.id,
            title = displayName(hit, root),
            subtitle = root?.text("manufacturer") ?: stats?.text("Organization"),
            body = listOfNotNull(root?.text("description_cn", "description_en"), states.takeIf(List<String>::isNotEmpty)?.joinToString(" · ")).joinToString("\n"),
            version = root?.text("version"),
            nameEn = root?.text("name_en") ?: hit.nameEn,
            nameCn = root?.text("name_cn") ?: hit.nameCn,
        )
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
}

/** 跨本地/线上目录使用的严格名称键；只消除大小写和标点差异，不做模糊包含。 */
fun catalogIdentity(value: String?): String = value.orEmpty().lowercase(Locale.ROOT)
    .replace(Regex("[^\\p{L}\\p{N}]+"), "")

/** SCAPI `Mission.xxx` 等命名空间中的底层 DataCore 键。 */
fun catalogEntityKey(value: String?): String = value.orEmpty().trim()
    .substringAfterLast('.').lowercase(Locale.ROOT)

private fun JSONObject.text(vararg keys: String): String? = keys.asSequence().map { optString(it).trim() }
    .firstOrNull { it.isNotBlank() && !it.isUninitialized() }
private fun JSONObject.hasValue(key: String) = has(key) && !isNull(key)
private fun JSONObject.numberOrNull(key: String): Double? = takeIf { hasValue(key) }?.optDouble(key)?.takeIf(Double::isFinite)
private fun JSONArray?.objects() = if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)
private fun JSONArray?.strings() = if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).trim().takeIf(String::isNotBlank) }
private fun String.isUninitialized() = contains("UNINITIALIZED", ignoreCase = true)
private fun number(value: Double) = if (value % 1.0 == 0.0) value.toLong().toString() else "%.2f".format(Locale.US, value)
private fun integer(value: Double) = NumberFormat.getIntegerInstance(Locale.US).format(value.toLong())
private fun yesNo(value: Boolean) = if (value) "是" else "否"
private fun duration(seconds: Long): String = when {
    seconds >= 3600L -> "${seconds / 3600L}小时${(seconds % 3600L / 60L).takeIf { it > 0 }?.let { "$it 分" }.orEmpty()}"
    seconds >= 60L -> "${seconds / 60L}分钟"
    else -> "$seconds 秒"
}
