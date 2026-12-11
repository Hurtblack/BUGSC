package com.euedrc.bugsc.blueprint

import com.euedrc.bugsc.catalog.CatalogPayload
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

@Serializable
data class BlueprintSummary(
    val nameEn: String,
    val displayName: String,
    val category: String,
    @kotlinx.serialization.SerialName("materials") val sourceMaterials: List<String>,
    val materialTranslations: Map<String, String> = emptyMap(),
    val craftTimeSeconds: Int = 0,
    val missionCount: Int = 0,
    val blueprintId: String = "",
) {
    // Global search and guide callers also index translated material names.
    val materials: List<String> get() = sourceMaterials.flatMap { listOfNotNull(it, materialTranslations[it]) }.distinct()

    private fun materialMatches(name: String, needle: String): Boolean =
        name.contains(needle, ignoreCase = true) || materialTranslations[name]?.contains(needle, ignoreCase = true) == true

    fun matches(query: String, filter: String): Boolean {
        val needle = query.trim()
        return (filter == "All" || category.substringBefore('/').trim().equals(filter, true)) &&
            (needle.isEmpty() || nameEn.contains(needle, true) || displayName.contains(needle, true) ||
                sourceMaterials.any { materialMatches(it, needle) })
    }

    fun matchingMaterialsLabel(query: String): String? {
        val needle = query.trim()
        if (needle.isEmpty()) return null
        val hits = sourceMaterials.filter { materialMatches(it, needle) }.map { source ->
            val translated = materialTranslations[source]
            if (translated.isNullOrBlank() || translated == source) source else "$translated（$source）"
        }
        return hits.takeIf { it.isNotEmpty() }?.joinToString("、", prefix = "所需材料 · ")
    }

    fun listMetadata(showCategory: Boolean): String = listOfNotNull(
        category.substringAfter('/').trim().takeIf { showCategory && it.isNotEmpty() },
        "$missionCount 个获取任务".takeIf { missionCount > 0 },
    ).joinToString(" · ")

    fun craftTimeLabel(): String? {
        if (craftTimeSeconds <= 0) return null
        val hours = craftTimeSeconds / 3600
        val minutes = craftTimeSeconds % 3600 / 60
        val seconds = craftTimeSeconds % 60
        return listOfNotNull(
            "$hours 小时".takeIf { hours > 0 }, "$minutes 分钟".takeIf { minutes > 0 },
            "$seconds 秒".takeIf { seconds > 0 },
        ).joinToString(" ")
    }
}

/** Build the searchable names and their display labels together, including alternative slot materials. */
fun ScCraftIndexEntry.toBlueprintSummary(translate: (String) -> String?): BlueprintSummary {
    val sources = materials.filter(String::isNotBlank).distinct()
    val translations = sources.mapNotNull { name ->
        translate(name)?.takeIf { it.isNotBlank() && it != name }?.let { name to it }
    }.toMap()
    return BlueprintSummary(nameEn, translate(nameEn)?.takeIf(String::isNotBlank) ?: nameEn, category,
        sources, translations, craftTimeSeconds, missionCount, blueprintId)
}

@Serializable
data class IndexedBlueprint(
    val blueprint: ScCraftBlueprint, val stats: Map<String, Double>, val labels: Map<String, String>,
    val missionGuids: List<String>,
) {
    fun displayName(name: String) = labels[name] ?: name
}

@Serializable
data class MissionSummaryIdentity(val stableIds: List<String>, val names: List<String>)

@Serializable
data class MissionSummary(
    val guid: String, val displayTitle: String, val cardSecondaryLine: String, val listFlags: List<String>,
    val searchTokens: String, val availableSystems: List<String>, val displayFaction: String?,
    val factionName: String?, val factionNameCn: String?, val missionType: String?, val typeLabel: String?,
    val illegal: Boolean?, val rewardUec: Long?, val canBeShared: Boolean?,
    /** Null identifies historical summaries that cannot safely disambiguate bilingual names. */
    val identity: MissionSummaryIdentity? = null,
) {
    fun matches(query: String, system: String, faction: String, legality: MissionSpecialFilter) =
        matchesMissionFields(query, system, faction, legality, searchTokens, availableSystems, displayFaction, factionName, factionNameCn, illegal)
}

@Serializable
data class IndexedMission(val mission: RewardMission, val labels: Map<String, String>)

data class BlueprintVersion(val game: String?, val data: Int?)

/** Missing optional maps are valid. A present value of the wrong kind is a malformed source. */
private fun JsonObject.sourceMap(key: String): JsonObject {
    val value = this[key]?.takeUnless { it == JsonNull } ?: return JsonObject(emptyMap())
    return requireNotNull(value as? JsonObject) { "目录字段 $key 应为对象" }
}

private fun JsonObject.sourceList(key: String): JsonArray {
    val value = this[key]?.takeUnless { it == JsonNull } ?: return JsonArray(emptyList())
    return requireNotNull(value as? JsonArray) { "目录字段 $key 应为数组" }
}

object CatalogPayloads {
    fun blueprints(source: String, translations: String, stats: String, links: String, onVersion: (BlueprintVersion) -> Unit): List<CatalogPayload> {
        val root = Json.parseToJsonElement(source).jsonObject
        onVersion(BlueprintVersion(root.text("gameVersion").takeIf(String::isNotBlank), (root["version"] as? JsonPrimitive)?.intOrNull))
        val blueprints = requireNotNull(root["blueprints"] as? JsonObject) { "缺少蓝图目录" }
        val names = Json.parseToJsonElement(translations).jsonObject.sourceMap("items_by_en")
        val values = Json.parseToJsonElement(stats).jsonObject.sourceMap("stats")
        val relationships = Json.parseToJsonElement(links).jsonObject.sourceMap("blueprintMissions")
        return blueprints.map { (name, raw) ->
            val blueprint = ScCraftCodec.blueprint(name, raw.jsonObject)
            val materials = blueprint.slots.flatMap { listOf(it.material) + it.allOptions.map { option -> option.name } }.distinct()
            val labels = (materials + name).mapNotNull { key -> names.text(key).takeIf(String::isNotBlank)?.let { key to it } }.toMap()
            val summary = ScCraftIndexEntry(name, blueprint.blueprintId, blueprint.category, blueprint.craftTimeSeconds,
                blueprint.missions.size, materials).toBlueprintSummary(labels::get)
            val baseStats = values.sourceMap(name).mapNotNull { (key, value) -> (value as? JsonPrimitive)?.doubleOrNull?.let { key to it } }.toMap()
            val guids = relationships.sourceList(name).mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.distinct()
            val detail = IndexedBlueprint(blueprint, baseStats, labels, guids)
            CatalogPayload(name, Json.encodeToString(summary), Json.encodeToString(detail))
        }
    }

    fun missions(full: String, legacy: String, translations: String): List<CatalogPayload> {
        val names = Json.parseToJsonElement(translations).jsonObject.sourceMap("items_by_en")
        val fullRoot = Json.parseToJsonElement(full).jsonObject
        require(fullRoot["missions"] is JsonObject) { "缺少任务目录" }
        val legacyRoot = Json.parseToJsonElement(legacy).jsonObject
        legacyRoot.sourceMap("missions")
        return MissionCatalog.parse(fullRoot, legacyRoot).missions.map { m ->
            val summary = MissionSummary(m.guid, m.displayTitle, m.cardSecondaryLine, m.listFlags, m.searchTokens, m.availableSystems,
                m.displayFaction, m.factionName, m.factionNameCn, m.missionType, m.typeLabel, m.illegal, m.rewardUec, m.canBeShared,
                identity = MissionSummaryIdentity(listOfNotNull(m.guid, m.debugName).filter(String::isNotBlank).distinct(),
                    listOfNotNull(m.title, m.titleCn, m.debugName).filter(String::isNotBlank).distinct()))
            val labels = m.blueprints.associate { it.nameEn to names.text(it.nameEn).ifBlank { it.nameEn } }
            CatalogPayload(m.guid, Json.encodeToString(summary), Json.encodeToString(IndexedMission(m, labels)))
        }
    }
}
