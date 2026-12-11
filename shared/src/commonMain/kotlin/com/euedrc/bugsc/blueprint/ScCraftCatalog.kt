package com.euedrc.bugsc.blueprint

import kotlinx.serialization.json.*

internal fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun JsonObject.num(key: String, default: Double = 0.0) = (this[key] as? JsonPrimitive)?.doubleOrNull ?: default
internal fun JsonObject.array(key: String) = (this[key] as? JsonArray).orEmpty()
internal fun JsonObject.obj(key: String) = this[key] as? JsonObject ?: JsonObject(emptyMap())

object ScCraftCodec {
    fun blueprint(name: String, text: String) = blueprint(name, Json.parseToJsonElement(text).jsonObject)

    internal fun blueprint(name: String, json: JsonObject) = ScCraftBlueprint(
        nameEn = name,
        blueprintId = json.text("blueprintId"),
        category = json.text("category"),
        craftTimeSeconds = json.num("craftTimeSeconds").toInt(),
        tiers = json.num("tiers", 1.0).toInt(),
        slots = json.array("slots").mapNotNull { (it as? JsonObject)?.let(::parseSlot) },
        missions = json.array("missions").mapNotNull { raw ->
            val mission = raw as? JsonObject ?: return@mapNotNull null
            ScCraftMission((mission["missionId"] as? JsonPrimitive)?.longOrNull ?: 0L, mission.text("name"), mission.num("dropChance", 1.0))
        },
    )

    private fun parseSlot(slot: JsonObject) = ScCraftSlot(
        slot = slot.text("slot"),
        slotLocKey = slot.text("slotLocKey"),
        material = slot.text("material"),
        materialLocKey = slot.text("materialLocKey"),
        quantityScu = slot.num("quantityScu"),
        minQuality = slot.num("minQuality", 1.0).toInt(),
        qualityEffects = slot.array("qualityEffects").mapNotNull { raw ->
            val effect = raw as? JsonObject ?: return@mapNotNull null
            val key = effect.text("statLocKey")
            fun sanitized(value: Double) =
                if (key == "statname_gpp_armor_damagemitigation" && value > 5) value / 10 else value
            ScCraftEffect(
                effect.text("stat"), key,
                effect.num("qualityMin").toInt(), effect.num("qualityMax", 1000.0).toInt(),
                sanitized(effect.num("modifierAtMin", 1.0)), sanitized(effect.num("modifierAtMax", 1.0)),
            )
        },
        allOptions = slot.array("allOptions").mapNotNull { raw ->
            val option = raw as? JsonObject ?: return@mapNotNull null
            ScCraftOption(option.text("name"), option.text("locKey"), option.num("quantityScu"), option.num("minQuality", 1.0).toInt())
        },
    )
}

class ScCraftSelection(private val blueprint: ScCraftBlueprint) {
    private val qualities = mutableMapOf<String, Int>()
    private val options = mutableMapOf<String, Int>()

    fun quality(slot: String) = qualities[slot] ?: 500
    fun setQuality(slot: String, value: Int) { qualities[slot] = value.coerceIn(0, 1000) }
    fun selectOption(slot: String, index: Int) {
        require(index in choices(slot).indices)
        options[slot] = index
    }
    private fun choices(slot: String) = blueprint.slots.first { it.slot == slot }.options()
    fun option(slot: String) = choices(slot)[options[slot] ?: 0]
}

fun ScCraftSlot.options(): List<ScCraftOption> = allOptions.ifEmpty {
    listOf(ScCraftOption(material, materialLocKey, quantityScu, minQuality))
}

data class ScCraftRelatedMission(
    val guid: String,
    val title: String,
    val missionType: String,
    val rewardUec: Long?,
    val systems: List<String>,
    val locations: List<String>,
    val blueprintRewards: List<String>,
    val prerequisites: String,
    val description: String,
    val source: String,
    val typeLabel: String = missionType.ifBlank { "未知" },
)

class ScCraftCatalog private constructor(
    val blueprints: Map<String, ScCraftBlueprint>,
    val gameVersion: String?,
    val dataVersion: Int?,
    val baseStats: Map<String, Map<String, Double>>,
    private val translations: Map<String, String>,
    private val links: Map<String, List<String>>,
    private val missions: Map<String, ScCraftRelatedMission>,
    val missionCatalog: MissionCatalog,
) {
    fun displayName(name: String) = translations[name]?.takeIf { it.isNotBlank() } ?: name
    fun mission(guid: String) = missions[guid]
    fun missionsFor(name: String) = links[name].orEmpty().mapNotNull(missions::get)

    fun search(query: String, category: String = "All"): List<ScCraftBlueprint> = blueprints.values.filter { blueprint ->
        val matchesCategory = category == "All" || blueprint.category.substringBefore('/').trim().equals(category, true)
        val materials = blueprint.slots.flatMap { slot -> listOf(slot.material) + slot.allOptions.map { it.name } }
        val searchable = (listOf(blueprint.nameEn) + materials).flatMap { listOf(it, displayName(it)) }
        matchesCategory && (query.isBlank() || searchable.any { it.contains(query.trim(), true) })
    }.sortedBy { displayName(it.nameEn) }

    companion object {
        fun parse(
            blueprints: String,
            translations: String,
            baseStats: String,
            missionLinks: String,
            missions: String,
        ): ScCraftCatalog {
            fun root(text: String) = Json.parseToJsonElement(text).jsonObject
            val blueprintRoot = root(blueprints)
            val names = root(translations).obj("items_by_en").mapNotNull { (key, value) ->
                (value as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let { key to it }
            }.toMap()
            val relation = root(missionLinks)
            val links = relation.obj("blueprintMissions").mapValues { (_, value) ->
                (value as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.distinct()
            }
            val complete = MissionCatalog.parse(root(missions), relation)
            val fullIds = root(missions).obj("missions").keys
            val parsed = complete.missions.associate { mission -> mission.guid to ScCraftRelatedMission(
                guid = mission.guid, title = mission.displayTitle, missionType = mission.missionType.orEmpty(),
                rewardUec = mission.rewardUec, systems = mission.availableSystems,
                locations = (mission.locations + mission.destinations).map { it.displayName }.distinct(),
                blueprintRewards = mission.blueprints.map { it.nameEn },
                prerequisites = mission.prerequisites.displayLines().joinToString("\n"),
                description = mission.displayDescription.orEmpty(),
                source = if (mission.guid in fullIds) "scmdb_missions" else "scm_blueprint_missions",
                typeLabel = mission.typeLabel ?: "未知",
            ) }
            return ScCraftCatalog(
                blueprints = blueprintRoot.obj("blueprints").mapValues { (name, raw) ->
                    ScCraftCodec.blueprint(name, raw.jsonObject)
                },
                gameVersion = blueprintRoot.text("gameVersion").takeIf { it.isNotBlank() },
                dataVersion = (blueprintRoot["version"] as? JsonPrimitive)?.intOrNull,
                baseStats = root(baseStats).obj("stats").mapValues { (_, raw) ->
                    raw.jsonObject.mapNotNull { (key, value) -> (value as? JsonPrimitive)?.doubleOrNull?.let { key to it } }.toMap()
                },
                translations = names,
                links = links,
                missions = parsed,
                missionCatalog = complete,
            )
        }
    }
}
