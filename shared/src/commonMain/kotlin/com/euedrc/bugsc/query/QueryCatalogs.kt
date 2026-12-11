package com.euedrc.bugsc.query

import kotlinx.serialization.json.*
import com.euedrc.bugsc.blueprint.MissionCatalog
import com.euedrc.bugsc.mining.MiningCatalog

data class BlueprintEntry(
    val nameEn: String,
    val nameCn: String?,
    val category: String,
    val craftTimeSeconds: Int,
    val slots: List<BlueprintSlotSummary>,
    val missionCount: Int,
) { val displayName: String get() = nameCn?.let { "$it ($nameEn)" } ?: nameEn }

data class BlueprintSlotSummary(val slot: String, val material: String, val quantityScu: Double)

data class MissionEntry(
    val guid: String,
    val title: String,
    val missionType: String,
    val rewardUec: Long?,
    val locations: List<String>,
    val blueprintRewards: List<String>,
    val combat: Boolean,
)

data class MineralEntry(
    val guid: String,
    val nameEn: String,
    val nameCn: String?,
    val rarity: String?,
    val density: Double,
    val instability: Double,
    val resistance: Double,
    val occurrences: List<MineralOccurrence>,
) { val displayName: String get() = nameCn?.let { "$it ($nameEn)" } ?: nameEn }

data class MineralOccurrence(
    val location: String,
    val system: String,
    val group: String,
    val probability: Double,
    val minPercent: Double,
    val maxPercent: Double,
)

object QueryCatalogCodec {
    private val json = Json { ignoreUnknownKeys = true }

    fun blueprints(dataText: String, translationsText: String): List<BlueprintEntry> {
        val root = json.parseToJsonElement(dataText).jsonObject
        val translations = json.parseToJsonElement(translationsText).jsonObject["items_by_en"]?.jsonObject.orEmpty()
        return root["blueprints"]?.jsonObject.orEmpty().map { (name, raw) ->
            val item = raw.jsonObject
            val slots = item["slots"]?.jsonArray.orEmpty().map { slotRaw ->
                val slot = slotRaw.jsonObject
                BlueprintSlotSummary(slot.text("slot"), slot.text("material"), slot.double("quantityScu"))
            }
            BlueprintEntry(
                nameEn = name,
                nameCn = translations[name]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank),
                category = item.text("category"),
                craftTimeSeconds = item.int("craftTimeSeconds"),
                slots = slots,
                missionCount = item["missions"]?.jsonArray?.size ?: 0,
            )
        }.sortedBy(BlueprintEntry::displayName)
    }

    fun missions(dataText: String): List<MissionEntry> {
        val root = json.parseToJsonElement(dataText).jsonObject
        val types = root["missionTypes"]?.jsonObject.orEmpty()
        // Legacy query-home DTO remains a projection; complete task parsing lives in shared blueprint domain.
        return MissionCatalog.parse("{}", dataText).missions.map { item ->
            MissionEntry(
                guid = item.guid, title = item.displayTitle,
                missionType = types[item.missionType]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) ?: item.typeLabel.orEmpty(),
                rewardUec = item.rewardUec,
                locations = (item.locations + item.destinations).map { it.displayName }.distinct(),
                blueprintRewards = item.blueprints.map { it.nameEn }, combat = item.isCombat,
            )
        }.sortedBy(MissionEntry::title)
    }

    fun minerals(dataText: String, elementTranslationsText: String, locationTranslationsText: String): List<MineralEntry> {
        val catalog = MiningCatalog.parse(dataText, elementTranslationsText, locationTranslationsText)
        return catalog.minerals.map { e ->
            MineralEntry(e.guid, e.nameEn, e.nameCn, e.rarity, e.density, e.instability, e.resistance,
                catalog.occurrences(e.guid).map { row -> MineralOccurrence(
                    row.location.displayName, row.location.systemDisplay, row.groupName,
                    row.overallProbability, row.minPercent, row.maxPercent,
                ) })
        }
    }

    fun searchBlueprints(items: List<BlueprintEntry>, query: String): List<BlueprintEntry> = items.filter { item ->
        query.isBlank() || item.displayName.contains(query, true) || item.category.contains(query, true) || item.slots.any { it.material.contains(query, true) }
    }

    fun searchMissions(items: List<MissionEntry>, query: String): List<MissionEntry> = items.filter { item ->
        query.isBlank() || item.title.contains(query, true) || item.missionType.contains(query, true) || item.locations.any { it.contains(query, true) } || item.blueprintRewards.any { it.contains(query, true) }
    }

    fun searchMinerals(items: List<MineralEntry>, query: String): List<MineralEntry> {
        val q = query.trim()
        return items.filter { q.isBlank() || it.nameEn.contains(q, true) || it.nameCn?.contains(q) == true }
    }

    private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
    private fun JsonObject.int(key: String) = this[key]?.jsonPrimitive?.intOrNull ?: 0
    private fun JsonObject.double(key: String) = this[key]?.jsonPrimitive?.doubleOrNull ?: 0.0
    private fun JsonArray?.orEmpty(): JsonArray = this ?: JsonArray(emptyList())
    private fun JsonObject?.orEmpty(): JsonObject = this ?: JsonObject(emptyMap())
}
