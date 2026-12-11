package com.euedrc.bugsc.mining

import kotlinx.serialization.json.*

/** Complete local mining domain; storage and optional refresh stay with platform adapters. */
class MiningCatalog private constructor(
    val elements: Map<String, MiningElement>,
    val compositions: Map<String, MiningComposition>,
    val locations: List<MiningLocation>,
    val gameVersion: String?,
    val build: String?,
) {
    val aliases: Map<String, List<String>> = elements.values.groupBy { it.displayName }
        .mapValues { (_, siblings) -> siblings.map { it.guid } }
    val minerals: List<MiningElement> = elements.values.groupBy { it.displayName }.values.map { siblings ->
        siblings.maxBy { (if (it.scanSignature != null) 100 else 0) + (if (it.rarity != null) 10 else 0) + (if (it.fpsScanSignature != null) 1 else 0) }
    }.sortedWith(compareBy({ rarityOrder(it.rarity) }, { it.displayName }))

    // Preserve the Android raw query's per-part composition multiplicity and first matching part.
    private val rawOccurrences: Map<String, List<ElementOccurrence>> = run {
        val byElement = mutableMapOf<String, MutableList<MiningComposition>>()
        compositions.values.forEach { c -> c.parts.forEach { byElement.getOrPut(it.elementGuid) { mutableListOf() }.add(c) } }
        val byComposition = mutableMapOf<String, MutableList<Triple<MiningLocation, MiningGroup, MiningDeposit>>>()
        locations.forEach { l -> l.groups.forEach { g -> g.deposits.forEach { d -> d.compositionGuid?.let { byComposition.getOrPut(it) { mutableListOf() }.add(Triple(l, g, d)) } } } }
        elements.mapValues { (guid, element) ->
            byElement[guid].orEmpty().flatMap { c ->
                val part = c.parts.first { it.elementGuid == guid }
                byComposition[c.guid].orEmpty().map { (l, g, d) -> ElementOccurrence(element, c, part, l, g.groupName, d.probabilityInGroup) }
            }
        }
    }

    fun getElement(guid: String) = elements[guid]
    fun getElementByName(name: String) = elements.values.firstOrNull { it.nameEn == name }
    fun searchElements(keyword: String) = elements.values.filter { matches(it, keyword) }.sortedBy { it.displayName }
    fun elementsByRarity(rarity: String?) = elements.values.filter { it.rarity == rarity }.sortedBy { it.displayName }
    fun findElementOccurrences(guid: String) = rawOccurrences[guid].orEmpty().sortedByDescending { it.overallProbability }
    fun findElementOccurrencesByName(name: String) = getElementByName(name)?.let { findElementOccurrences(it.guid) }.orEmpty()
    fun locationsInSystem(system: String) = locations.filter { it.system.equals(system, true) }.sortedBy { it.locationName }
    fun allSystems() = locations.map { it.system }.distinct().sorted()
    fun getLocationYields(name: String): List<LocationYield> {
        val location = locations.firstOrNull { it.locationName == name } ?: return emptyList()
        return location.groups.flatMap { g -> g.deposits.mapNotNull { d ->
            val c = compositions[d.compositionGuid] ?: return@mapNotNull null
            LocationYield(location, g.groupName, c, d.probabilityInGroup, c.parts.mapNotNull { p -> elements[p.elementGuid]?.let { it to p } })
        } }.sortedByDescending { it.probabilityInGroup }
    }
    fun search(query: String = "", rarity: String = ALL): List<MiningElement> = minerals.filter {
        matches(it, query.trim()) && when (rarity) { ALL -> true; FPS -> it.rarity == null; else -> it.rarity == rarity }
    }
    /** Same-name GUIDs share one location row: highest overall probability, first source row on ties. */
    fun occurrences(guid: String): List<ElementOccurrence> {
        val element = elements[guid] ?: return emptyList()
        return aliases[element.displayName].orEmpty().flatMap { rawOccurrences[it].orEmpty() }
            .groupBy { it.location.locationName }.values.map { it.maxBy { row -> row.overallProbability } }
            .sortedWith(compareBy({ it.location.systemCn ?: it.location.system }, { -it.overallProbability }))
    }

    companion object {
        const val ALL = "__all__"
        const val FPS = "__fps__"
        private fun matches(e: MiningElement, q: String) = q.isBlank() || e.nameEn.contains(q, true) || e.nameCn?.contains(q) == true
        private fun rarityOrder(r: String?) = when (r) { "legendary" -> 0; "epic" -> 1; "rare" -> 2; "uncommon" -> 3; "common" -> 4; null -> 5; else -> 9 }
        fun parse(dataText: String, elementTranslationsText: String, locationTranslationsText: String, manifestText: String = "{}"): MiningCatalog {
            val root = Json.parseToJsonElement(dataText).jsonObject
            val translations = Json.parseToJsonElement(elementTranslationsText).jsonObject.obj("translations")
            val tr = Json.parseToJsonElement(locationTranslationsText).jsonObject
            val manifest = Json.parseToJsonElement(manifestText).jsonObject
            val elements = root.requiredObject("mineableElements").mapValues { (guid, raw) ->
                val e = raw.jsonObject
                val name = e.requiredString("name")
                MiningElement(guid, name, translations.text(name), e.text("rarity"),
                    e.number("density"), e.number("instability"), e.number("resistance"),
                    e.number("optimalWindowMidpoint"), e.number("optimalWindowRandomness"), e.number("optimalWindowThinness"),
                    e.number("explosionMultiplier"), e.number("clusterFactor"),
                    e.integer("scanSignature"), e.integer("fpsScanSignature"), e.integer("groundScanSignature"))
            }
            val compositions = root.requiredObject("compositions").mapValues { (guid, raw) ->
                val c = raw.jsonObject
                MiningComposition(guid, c.text("name").orEmpty(), c.integer("minimumDistinctElements") ?: 1,
                    c.requiredArray("parts").map { rawPart -> val p = rawPart.jsonObject
                        CompositionPart(p.requiredString("elementGuid"), p.text("elementName").orEmpty(), p.number("probability", 1.0), p.number("minPercent"), p.number("maxPercent"))
                    })
            }
            val locations = root.requiredArray("locations").map { raw ->
                val l = raw.jsonObject
                val name = l.text("locationName").orEmpty(); val system = l.text("system").orEmpty(); val type = l.text("locationType").orEmpty()
                MiningLocation(name, tr.obj("locations").text(name), system, tr.obj("systems").text(system), type, tr.obj("types").text(type),
                    l.array("groups").map { rawGroup -> val g = rawGroup.jsonObject
                        val deposits = g.array("deposits").map { it.jsonObject }
                        val total = deposits.sumOf { it.number("relativeProbability") }.takeIf { it > 0 } ?: 1.0
                        MiningGroup(g.text("groupName").orEmpty(), g.number("groupProbability", 1.0), deposits.map { d -> MiningDeposit(d.text("compositionGuid"), d.text("presetName"), d.number("relativeProbability"), d.number("relativeProbability") / total) })
                    })
            }
            return MiningCatalog(elements, compositions, locations, manifest.text("gameVersion"), manifest.text("build"))
        }
        private fun JsonObject.requiredObject(key: String): JsonObject =
            this[key] as? JsonObject ?: error("Required object missing or invalid: $key")
        private fun JsonObject.requiredArray(key: String): JsonArray =
            this[key] as? JsonArray ?: error("Required array missing or invalid: $key")
        private fun JsonObject.requiredString(key: String): String =
            (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: error("Required string missing or invalid: $key")
        private fun JsonObject.obj(key: String) = this[key] as? JsonObject ?: JsonObject(emptyMap())
        private fun JsonObject.array(key: String) = this[key] as? JsonArray ?: JsonArray(emptyList())
        private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        private fun JsonObject.number(key: String, default: Double = 0.0) = (this[key] as? JsonPrimitive)?.doubleOrNull ?: default
        private fun JsonObject.integer(key: String) = (this[key] as? JsonPrimitive)?.intOrNull
    }
}
