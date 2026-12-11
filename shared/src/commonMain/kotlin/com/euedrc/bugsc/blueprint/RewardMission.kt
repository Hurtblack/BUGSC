package com.euedrc.bugsc.blueprint

import kotlinx.serialization.json.*

/** 数据未提供中文译名的派系兜底翻译。 */
private val FACTION_CN_FALLBACK = mapOf(
    "HolidayOrg" to "光灯节",
)

/**
 * SCMDB 任务数据模型。
 *
 * 任务详情来自独立任务库 assets/blueprint/scmdb_missions.json。
 * 蓝图数据只提供任务 ID 与掉落关系，运行时再叠加到 [blueprints]。
 */

/** 任务地点（星系/星球，带中文）。 */
@kotlinx.serialization.Serializable
data class MissionLocation(
    val name: String,
    val nameCn: String?,
    val system: String?,
    val systemCn: String?,
    val planet: String?,
    val moon: String?,
    val type: String?,
) {
    val displayName: String get() = nameCn ?: name
    val displaySystem: String? get() = systemCn ?: system
    val context: String?
        get() = listOfNotNull(systemCn ?: system, planet, moon)
            .distinct()
            .takeIf { it.isNotEmpty() }
            ?.joinToString(" / ")
}

/** 某任务能掉落的一个蓝图。 */
@kotlinx.serialization.Serializable
data class DroppedBlueprint(val nameEn: String, val dropChance: Double?)

@kotlinx.serialization.Serializable
data class MissionStanding(
    val name: String?,
    val nameCn: String?,
    val minReputation: Long?,
    val scopeDisplayName: String?,
    val scopeDisplayNameCn: String?,
    val includeWhenSharing: Boolean? = null,
) {
    val displayName: String? get() = nameCn ?: name
    val displayScope: String? get() = scopeDisplayNameCn ?: scopeDisplayName
}

@kotlinx.serialization.Serializable
data class MissionFactionReward(
    val amount: Long?,
    val factionName: String?,
    val factionNameCn: String?,
    val scopeName: String?,
    val scopeNameCn: String?,
) {
    val displayFaction: String? get() = factionNameCn ?: factionName
    val displayScope: String? get() = scopeNameCn ?: scopeName
}

@kotlinx.serialization.Serializable
data class MissionBlueprintReward(
    val poolName: String?,
    val chance: Double?,
    val trigger: String?,
)

enum class MissionSpecialFilter {
    ALL,
    LAWFUL,
    ILLEGAL,
}

/** 一个 SCMDB 任务详情。 */
@kotlinx.serialization.Serializable
data class RewardMission(
    val guid: String,
    val debugName: String?,
    val category: String?,
    val missionType: String?,
    val missionTypeCn: String?,
    val title: String?,
    val titleCn: String?,
    val description: String?,
    val descriptionCn: String?,
    val factionName: String?,
    val factionNameCn: String?,
    val canBeShared: Boolean?,
    val illegal: Boolean?,
    val onceOnly: Boolean?,
    val isCombat: Boolean,
    val timeToComplete: Double?,
    val rewardUec: Long?,
    val buyIn: Long?,
    val minStanding: MissionStanding?,
    val maxStanding: MissionStanding?,
    val factionRewards: List<MissionFactionReward>,
    val availableSystems: List<String>,
    val pyroRegion: List<String>,
    val rewardChance: Double?,
    val locations: List<MissionLocation>,
    val destinations: List<MissionLocation>,
    val blueprintRewards: List<MissionBlueprintReward>,
    val hasPersonalCooldown: Boolean?,
    val personalCooldownTime: Int?,
    val abandonedCooldownTime: Int?,
    val maxPlayersPerInstance: Int?,
    val availableInPrison: Boolean?,
    val canReacceptAfterAbandoning: Boolean?,
    val canReacceptAfterFailing: Boolean?,
    val blueprints: List<DroppedBlueprint>,
    val prerequisites: MissionPrerequisites = MissionPrerequisites.EMPTY,
    val indexedSearchTokens: String? = null,
) {
    /** 标题优先中文（已洗占位），回退英文模板，再回退类型。 */
    val displayTitle: String
        get() = (titleCn?.takeIf { it.isNotBlank() }
            ?: title?.takeIf { it.isNotBlank() }
            ?: missionTypeCn?.takeIf(String::isNotBlank) ?: missionType?.takeIf(String::isNotBlank) ?: "未知任务")
            .let(::cleanMissionPlaceholders)

    val typeLabel: String? get() = missionTypeCn?.takeIf(String::isNotBlank) ?: missionType?.takeIf(String::isNotBlank)
    val displayFaction: String?
        get() = factionNameCn?.takeIf { it.isNotBlank() }
            ?: factionName?.takeIf { it.isNotBlank() && !it.isPlaceholderText() }
                ?.let { FACTION_CN_FALLBACK[it] ?: it }
    val displayDescription: String?
        get() = (descriptionCn?.takeIf { it.isNotBlank() } ?: description)
            ?.let(::cleanMissionPlaceholders)
            ?.takeIf { it.isNotBlank() }
    val displaySystems: String
        get() = availableSystems
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" / ")
            .ifBlank { "暂无星系信息" }
    val locationNames: List<String>
        get() = (locations + destinations)
            .flatMap { listOfNotNull(it.nameCn, it.name, it.systemCn, it.system, it.planet, it.moon) }
            .filter { it.isNotBlank() }
            .distinct()
    val searchTokens: String
        get() = (indexedSearchTokens ?: buildString {
            listOfNotNull(
                displayTitle,
                title,
                missionTypeCn,
                missionType,
                factionNameCn,
                factionName,
                displaySystems,
                debugName,
            ).forEach {
                append(it)
                append('\n')
            }
            locationNames.forEach {
                append(it)
                append('\n')
            }
        }) + "\n" + displayFaction.orEmpty()
    val cardSecondaryLine: String
        get() = listOfNotNull(
            displayFaction?.takeIf { it.isNotBlank() },
            displaySystems.takeIf { it.isNotBlank() },
            typeLabel?.takeIf { it.isNotBlank() },
        ).joinToString(" / ")
    val cardTertiaryBadges get() = listBadges(includeTerms = true)
    val listFlags get() = listBadges(includeTerms = false)

    private fun listBadges(includeTerms: Boolean): List<String> = buildList {
        if (includeTerms) rewardUec?.let { add("${MissionPresenter.integer(it)} aUEC") }
        if (isCombat) add("战斗")
        if (illegal == true) add("非法")
        if (includeTerms && canBeShared == true) add("可共享")
        if (onceOnly == true) add("一次性")
        if (blueprints.isNotEmpty()) add("蓝图×${blueprints.size}")
    }

    companion object {
        fun parseJson(guid: String, text: String, blueprints: List<DroppedBlueprint> = emptyList()): RewardMission =
            parse(guid, Json.parseToJsonElement(text).jsonObject, blueprints)

        internal fun parse(guid: String, m: JsonObject, blueprints: List<DroppedBlueprint> = emptyList()): RewardMission {
            fun text(key: String) = m.text(key).takeIf(String::isNotBlank)
            fun boolean(key: String) = (m[key] as? JsonPrimitive)?.booleanOrNull
            fun long(key: String) = (m[key] as? JsonPrimitive)?.longOrNull
            fun int(key: String) = (m[key] as? JsonPrimitive)?.intOrNull
            fun number(key: String) = (m[key] as? JsonPrimitive)?.doubleOrNull
            fun strings(key: String) = m.array(key).mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
            fun locations(key: String) = m.array(key).mapNotNull { raw ->
                val loc = raw as? JsonObject ?: return@mapNotNull null
                fun value(key: String) = loc.text(key).takeIf(String::isNotBlank)
                MissionLocation(value("name") ?: return@mapNotNull null, value("nameCn"), value("system"), value("systemCn"), value("planet"), value("moon"), value("type"))
            }
            fun standing(key: String): MissionStanding? {
                val obj = m[key] as? JsonObject ?: return null
                fun value(key: String) = obj.text(key).takeIf(String::isNotBlank)
                return MissionStanding(value("name"), value("nameCn"), (obj["minReputation"] as? JsonPrimitive)?.longOrNull, value("scopeDisplayName") ?: value("scopeName"), value("scopeDisplayNameCn"), (obj["includeWhenSharing"] as? JsonPrimitive)?.booleanOrNull)
            }
            return RewardMission(
                guid = guid,
                debugName = text("debugName"), category = text("category"),
                missionType = text("missionType"), missionTypeCn = text("missionTypeCn"),
                title = text("title"), titleCn = text("titleCn"), description = text("description"), descriptionCn = text("descriptionCn"),
                factionName = text("factionName"), factionNameCn = text("factionNameCn"),
                canBeShared = boolean("canBeShared"), illegal = boolean("illegal"), onceOnly = boolean("onceOnly"), isCombat = boolean("isCombat") ?: false,
                timeToComplete = number("timeToComplete"), rewardUec = long("rewardUec"), buyIn = long("buyIn"),
                minStanding = standing("minStanding"), maxStanding = standing("maxStanding"),
                factionRewards = m.array("factionRewards").mapNotNull { raw ->
                    val obj = raw as? JsonObject ?: return@mapNotNull null
                    fun value(key: String) = obj.text(key).takeIf(String::isNotBlank)
                    MissionFactionReward((obj["amount"] as? JsonPrimitive)?.longOrNull, value("factionName"), value("factionNameCn"), value("scopeName"), value("scopeNameCn"))
                },
                availableSystems = strings("availableSystems"), pyroRegion = strings("pyroRegion"), rewardChance = number("rewardChance"),
                locations = locations("locations"), destinations = locations("destinations"),
                blueprintRewards = m.array("blueprintRewards").mapNotNull { raw ->
                    val obj = raw as? JsonObject ?: return@mapNotNull null
                    MissionBlueprintReward(obj.text("poolName").takeIf(String::isNotBlank), (obj["chance"] as? JsonPrimitive)?.doubleOrNull, obj.text("trigger").takeIf(String::isNotBlank))
                },
                hasPersonalCooldown = boolean("hasPersonalCooldown"), personalCooldownTime = int("personalCooldownTime"), abandonedCooldownTime = int("abandonedCooldownTime"),
                maxPlayersPerInstance = int("maxPlayersPerInstance"), availableInPrison = boolean("availableInPrison"),
                canReacceptAfterAbandoning = boolean("canReacceptAfterAbandoning"), canReacceptAfterFailing = boolean("canReacceptAfterFailing"),
                blueprints = blueprints, prerequisites = MissionPrerequisites.parse(m.obj("prerequisites")),
            )
        }
    }
}

fun RewardMission.matchesMissionQuery(
    query: String,
    selectedSystem: String,
    selectedFaction: String,
    specialFilter: MissionSpecialFilter = MissionSpecialFilter.ALL,
): Boolean {
    return matchesMissionFields(query, selectedSystem, selectedFaction, specialFilter, searchTokens, availableSystems, displayFaction, factionName, factionNameCn, illegal)
}

internal fun matchesMissionFields(
    query: String, selectedSystem: String, selectedFaction: String, specialFilter: MissionSpecialFilter,
    searchTokens: String, availableSystems: List<String>, displayFaction: String?, factionName: String?, factionNameCn: String?, illegal: Boolean?,
): Boolean {
    val normalizedQuery = query.trim().lowercase()
    val queryOk = normalizedQuery.isEmpty() || searchTokens.lowercase().contains(normalizedQuery)
    val systemOk = selectedSystem == "__all__" ||
        availableSystems.any { it.equals(selectedSystem, ignoreCase = true) }
    val factionOk = selectedFaction == "__all__" ||
        displayFaction.equals(selectedFaction, ignoreCase = true) ||
        factionName.equals(selectedFaction, ignoreCase = true) ||
        factionNameCn.equals(selectedFaction, ignoreCase = true)
    val specialOk = when (specialFilter) {
        MissionSpecialFilter.ALL -> true
        MissionSpecialFilter.LAWFUL -> illegal == false
        MissionSpecialFilter.ILLEGAL -> illegal == true
    }
    return queryOk && systemOk && factionOk && specialOk
}
