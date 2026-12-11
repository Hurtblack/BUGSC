package com.euedrc.bugsc.blueprint

import kotlinx.serialization.json.*

/** Full local task records, with legacy records only filling missing GUIDs. */
class MissionCatalog private constructor(val missions: List<RewardMission>) {
    private val byGuid = missions.associateBy { it.guid }
    fun mission(guid: String) = byGuid[guid]
    val systems = MissionQuery.systems(missions)
    val factions = MissionQuery.factions(missions)

    fun search(
        query: String = "", selectedSystem: String = "__all__", selectedFaction: String = "__all__",
        specialFilter: MissionSpecialFilter = MissionSpecialFilter.ALL,
    ): List<RewardMission> = MissionQuery.search(missions, query, selectedSystem, selectedFaction, specialFilter)

    companion object {
        fun parse(fullJson: String, legacyJson: String): MissionCatalog = parse(
            Json.parseToJsonElement(fullJson).jsonObject, Json.parseToJsonElement(legacyJson).jsonObject,
        )

        internal fun parse(fullRoot: JsonObject, legacyRoot: JsonObject): MissionCatalog {
            val full = fullRoot.obj("missions")
            val legacy = legacyRoot.obj("missions")
            val records = (full.keys + legacy.keys).mapNotNull { guid ->
                val primary = full[guid] as? JsonObject ?: legacy[guid] as? JsonObject ?: return@mapNotNull null
                val old = legacy[guid] as? JsonObject ?: JsonObject(emptyMap())
                RewardMission.parse(guid, withMissionTypeFallback(primary, old), droppedBlueprints(old))
            }
            return MissionCatalog(records)
        }

        /** Only the established type fallback is field-merged; false, zero and absent full fields retain meaning. */
        fun normalizedPayload(fullJson: String, legacyJson: String): String = withMissionTypeFallback(
            Json.parseToJsonElement(fullJson).jsonObject, Json.parseToJsonElement(legacyJson).jsonObject,
        ).toString()

        private fun withMissionTypeFallback(primary: JsonObject, legacy: JsonObject): JsonObject {
            val raw = primary.text("missionType").ifBlank { legacy.text("missionType") }
            val label = listOf(primary.text("missionTypeCn"), primary.text("missionType"), legacy.text("missionTypeCn"), legacy.text("missionType"))
                .firstOrNull(String::isNotBlank)
            return JsonObject(primary.toMutableMap().apply {
                if (raw.isNotBlank()) put("missionType", JsonPrimitive(raw))
                if (!label.isNullOrBlank()) put("missionTypeCn", JsonPrimitive(label))
            })
        }

        internal fun droppedBlueprints(mission: JsonObject): List<DroppedBlueprint> = mission.array("blueprints").mapNotNull { raw ->
            val bp = raw as? JsonObject ?: return@mapNotNull null
            val name = bp.text("nameEn").takeIf(String::isNotBlank) ?: return@mapNotNull null
            DroppedBlueprint(name, (bp["dropChance"] as? JsonPrimitive)?.doubleOrNull)
        }
    }
}
