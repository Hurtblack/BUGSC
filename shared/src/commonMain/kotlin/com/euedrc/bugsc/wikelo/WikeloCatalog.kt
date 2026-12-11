package com.euedrc.bugsc.wikelo

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** Read-only index of one packaged Wikelo snapshot. */
class WikeloCatalog private constructor(
    val trades: List<WikeloTrade>,
    val materials: List<WikeloMaterialInfo>,
    val repTiers: List<WikeloRepTier>,
    val tradeMetadata: WikeloMetadata,
    val materialMetadata: WikeloMetadata,
    val systemNotes: List<String>,
    val needsVerification: List<String>,
) {
    val version: String? get() = tradeMetadata.version

    val materialEntries: List<WikeloMaterialEntry> = materials.withIndex().groupBy { (index, row) ->
        when {
            isMaterialName(row.nameCn) -> MaterialIdentity.Chinese(row.nameCn)
            isMaterialName(row.nameEn) -> MaterialIdentity.English(row.nameEn)
            else -> MaterialIdentity.Unnamed(index)
        }
    }.values.map { rows -> WikeloMaterialEntry(rows.first().index, rows.map { it.value }) }

    private val materialsInChinese = materialEntries.mapNotNull { entry ->
        entry.records.first().nameCn.takeIf(::isMaterialName)?.let { it to entry }
    }.toMap()

    private val materialsInEnglish = buildMap<String, WikeloMaterialEntry> {
        for (entry in materialEntries) {
            for (row in entry.records) {
                if (isMaterialName(row.nameEn) && row.nameEn !in this) put(row.nameEn, entry)
            }
        }
    }

    private val materialsBySourceIndex = materialEntries.associateBy(WikeloMaterialEntry::sourceIndex)
    private val requirementsByName = trades.flatMap(WikeloTrade::materials)
        .map(WikeloMaterialReq::nameCn).distinct().associateWith(::materialFor)
    private val tradesByMaterial = buildMap<WikeloMaterialEntry, MutableList<WikeloTrade>> {
        for (trade in trades) {
            val entries = trade.materials.mapNotNull { requirementsByName[it.nameCn] }.distinct()
            for (entry in entries) getOrPut(entry) { mutableListOf() }.add(trade)
        }
    }

    fun tradesByBranch(branch: WikeloBranch?): List<WikeloTrade> =
        if (branch == null) trades else trades.filter { it.branch == branch }

    fun categoriesIn(branch: WikeloBranch?): List<String> =
        tradesByBranch(branch).map(WikeloTrade::category).distinct()

    fun filterTrades(
        branch: WikeloBranch?,
        category: String?,
        keyword: String,
        hideUnavailable: Boolean,
    ): List<WikeloTrade> {
        val query = keyword.trim().lowercase()
        return trades.filter { trade ->
            (branch == null || trade.branch == branch) &&
                (category == null || trade.category == category) &&
                (!hideUnavailable || trade.available) &&
                (query.isEmpty() || trade.nameCn.lowercase().contains(query) ||
                    trade.nameEn.lowercase().contains(query) ||
                    trade.rewardItem?.lowercase()?.contains(query) == true ||
                    trade.materials.any { it.nameCn.lowercase().contains(query) })
        }
    }

    fun search(keyword: String): List<WikeloTrade> = filterTrades(null, null, keyword, false)

    fun searchMaterials(keyword: String): List<WikeloMaterialEntry> {
        val query = keyword.trim().lowercase()
        if (query.isEmpty()) return materialEntries
        return materialEntries.filter { entry ->
            entry.records.any { row ->
                (isMaterialName(row.nameCn) && row.nameCn.lowercase().contains(query)) ||
                    (isMaterialName(row.nameEn) && row.nameEn.lowercase().contains(query))
            }
        }
    }

    fun materialBySourceIndex(index: Int): WikeloMaterialEntry? = materialsBySourceIndex[index]

    fun materialFor(requirement: WikeloMaterialReq): WikeloMaterialEntry? =
        requirementsByName[requirement.nameCn]

    fun materialFor(name: String): WikeloMaterialEntry? {
        if (!isMaterialName(name)) return null
        materialsInChinese[name]?.let { return it }
        materialsInEnglish[name]?.let { return it }
        val base = name.replace(parenthesized, "").replace(setSuffix, "").trim()
        if (!isMaterialName(base)) return null
        return materialsInChinese.entries.firstOrNull { (key, _) ->
            key.contains(base) || base.contains(key)
        }?.value
    }

    fun acquisitionFor(name: String): List<String>? = materialFor(name)?.acquisition

    fun tradesUsing(material: WikeloMaterialEntry): List<WikeloTrade> = tradesByMaterial[material].orEmpty()

    private sealed interface MaterialIdentity {
        data class Chinese(val name: String) : MaterialIdentity
        data class English(val name: String) : MaterialIdentity
        data class Unnamed(val index: Int) : MaterialIdentity
    }

    companion object {
        private val parenthesized = Regex("[（(].*?[)）]")
        private val setSuffix = Regex("全套|套装")

        fun parse(tradesText: String, materialsText: String): WikeloCatalog {
            val tradeRoot = Json.parseToJsonElement(tradesText).asObject("trades source")
            val materialRoot = Json.parseToJsonElement(materialsText).asObject("materials source")
            val trades = (tradeRoot.array("prerequisites") + tradeRoot.array("trades")).mapNotNull { row ->
                val trade = row.asObject("trade")
                WikeloBranch.fromKey(trade.text("branch"))?.let { branch -> parseTrade(trade, branch) }
            }
            return WikeloCatalog(
                trades = trades,
                materials = materialRoot.array("materials").map { parseMaterial(it.asObject("material")) },
                repTiers = tradeRoot.array("reputation_tiers").map { value ->
                    val tier = value.asObject("reputation tier")
                    WikeloRepTier(
                        tier.integer("level") ?: 0,
                        tier.text("name_cn").orEmpty(),
                        tier.text("name_en").orEmpty(),
                        tier.integer("threshold") ?: 0,
                    )
                },
                tradeMetadata = parseMetadata(tradeRoot.objectValue("meta")),
                materialMetadata = parseMetadata(materialRoot.objectValue("meta")),
                systemNotes = tradeRoot.strings("system_notes"),
                needsVerification = tradeRoot.strings("needs_verification"),
            )
        }

        private fun parseTrade(trade: JsonObject, branch: WikeloBranch): WikeloTrade {
            val reputation = trade.objectValue("reputation")
            return WikeloTrade(
                nameEn = trade.text("name_en").orEmpty(),
                nameCn = trade.text("name_cn").orEmpty(),
                branch = branch,
                category = trade.text("category").orEmpty(),
                available = trade.primitive("available")?.booleanOrNull ?: true,
                rewardItem = trade.text("reward_item"),
                favorCost = trade.integer("favor_cost"),
                materials = trade.array("materials").map { value ->
                    val material = value.asObject("trade requirement")
                    WikeloMaterialReq(
                        material.text("name_cn").orEmpty(),
                        material.integer("qty"),
                        material.text("unit"),
                    )
                },
                reputation = WikeloReputation(
                    reward = reputation?.integer("reward"),
                    requiredTier = reputation?.integer("required_tier"),
                ),
                newThisVersion = trade.primitive("new_this_version")?.booleanOrNull ?: false,
                notes = trade.text("notes"),
                imageAsset = trade.text("image_asset"),
            )
        }

        private fun parseMaterial(material: JsonObject): WikeloMaterialInfo = WikeloMaterialInfo(
            nameEn = material.text("name_en").orEmpty(),
            nameCn = material.text("name_cn").orEmpty(),
            category = material.text("category").orEmpty(),
            acquisition = material.strings("acquisition"),
            note = material.text("note"),
            synthesis = material.text("synthesis"),
        )

        private fun parseMetadata(meta: JsonObject?): WikeloMetadata = WikeloMetadata(
            title = meta?.text("title"),
            version = meta?.text("version"),
            dataSource = meta?.text("data_source"),
            author = meta?.text("author"),
            note = meta?.text("note"),
        )
    }
}

private fun JsonElement.asObject(label: String): JsonObject =
    requireNotNull(this as? JsonObject) { "$label must be an object" }

private fun JsonObject.objectValue(key: String): JsonObject? =
    this[key]?.takeUnless { it == JsonNull }?.asObject(key)

private fun JsonObject.array(key: String): List<JsonElement> {
    val value = this[key]
    if (value == null || value == JsonNull) return emptyList()
    return requireNotNull(value as? JsonArray) { "$key must be an array" }
}

private fun JsonObject.strings(key: String): List<String> = array(key).map {
    requireNotNull((it as? JsonPrimitive)?.contentOrNull) { "$key must contain text" }
}

private fun JsonObject.primitive(key: String): JsonPrimitive? = this[key] as? JsonPrimitive

private fun JsonObject.text(key: String): String? = primitive(key)?.contentOrNull?.takeIf(String::isNotBlank)

private fun JsonObject.integer(key: String): Int? = primitive(key)?.intOrNull
