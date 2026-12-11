package com.euedrc.bugsc.client

import com.euedrc.bugsc.data.*
import kotlinx.serialization.json.*

internal const val ONLINE_CATALOG_CACHE_MAX_BYTES = 8 * 1024 * 1024
internal data class OnlineCatalogCachedShip(val record: ShipRecord, val savedAt: Long)

/** Complete public domain record, independent of private service response/wire formats. */
internal object OnlineCatalogShipCodec {
    fun encode(value: OnlineCatalogCachedShip): String {
        require(value.savedAt >= 0)
        val record = value.record
        require(record.identity.id.isNotBlank() && record.identity.name.isNotBlank())
        val encoded = obj("schema" to 1, "savedAt" to value.savedAt, "record" to obj(
            "identity" to identity(record.identity), "commerce" to record.commerce?.let(::commerce),
            "dimensions" to record.dimensions?.let { obj("length" to it.length, "beam" to it.beam, "height" to it.height) },
            "durability" to record.durability?.let { obj("bodyHp" to it.bodyHp, "armorHp" to it.armorHp, "hydrogenFuelScu" to it.hydrogenFuelScu, "quantumFuelScu" to it.quantumFuelScu) },
            "flight" to record.flight?.let { obj("scmSpeed" to it.scmSpeed, "navSpeed" to it.navSpeed, "forwardBoost" to it.forwardBoost, "reverseBoost" to it.reverseBoost,
                "pitch" to it.pitch?.let(::axis), "roll" to it.roll?.let(::axis), "yaw" to it.yaw?.let(::axis)) },
            "insurance" to record.insurance?.let { obj("manufacturerClaimTimeSeconds" to it.manufacturerClaimTimeSeconds, "manufacturerClaimCostUec" to it.manufacturerClaimCostUec, "insuredClaimTimeSeconds" to it.insuredClaimTimeSeconds) },
            "protection" to record.protection?.let { obj("armorLayer" to it.armorLayer, "body" to it.body, "signalMultipliers" to it.signalMultipliers) },
            "crossSection" to record.crossSection?.let { obj("mode" to it.mode, "x" to it.x, "y" to it.y, "z" to it.z) },
            "combat" to record.combat?.let { obj("missileTotalDamage" to it.missileTotalDamage, "pdcDps" to it.pdcDps, "weaponCapacitor" to it.weaponCapacitor) },
            "equipmentSummary" to record.equipmentSummary.map { obj("category" to it.category, "itemId" to it.itemId, "itemType" to it.itemType, "name" to it.name, "nameCn" to it.nameCn, "size" to it.size, "count" to it.count) },
            "loadout" to loadout(record.loadout), "source" to record.source.name, "gameVersion" to record.gameVersion, "localSupplemented" to record.localSupplemented,
        )).toString()
        require(encoded.encodeToByteArray().size <= ONLINE_CATALOG_CACHE_MAX_BYTES)
        return encoded
    }

    fun decode(raw: String): OnlineCatalogCachedShip {
        require(raw.length <= ONLINE_CATALOG_CACHE_MAX_BYTES && raw.encodeToByteArray().size <= ONLINE_CATALOG_CACHE_MAX_BYTES)
        checkDepth(raw)
        val envelope = Json.parseToJsonElement(raw).jsonObject
        require(envelope.number("schema") == 1L)
        val savedAt = requireNotNull(envelope.number("savedAt")).also { require(it >= 0) }
        val value = requireNotNull(envelope.objectOrNull("record"))
        val identity = requireNotNull(value.objectOrNull("identity"))
        val source = ShipDataSource.valueOf(requireNotNull(value.text("source")))
        val record = ShipRecord(
            identity = ShipIdentity(identity.requiredText("id"), identity.requiredText("name"), identity.text("nameCn"), identity.text("manufacturer"), identity.text("role"),
                identity.text("imageUrl"), identity.text("backupImageUrl"), identity.text("officialUrl"), identity.text("crew"), identity.decimal("cargoScu")),
            commerce = value.objectOrNull("commerce")?.let { j -> ShipCommerce(j.number("storePriceCents"), j.number("ccuPriceCents"), j.number("currentWarbondPriceCents"), j.number("historicalWarbondPriceCents"),
                j.flag("ccuPurchasable"), j.number("uecPrice"), j.flag("uecPurchasable"), j.strings("uecPurchaseLocations"), j.number("rentalPrice"), j.flag("rentable"), j.strings("rentalLocations"), j.flag("delivered"), j.strings("loanVehicles")) },
            dimensions = value.objectOrNull("dimensions")?.let { ShipDimensions(it.decimal("length"), it.decimal("beam"), it.decimal("height")) },
            durability = value.objectOrNull("durability")?.let { ShipDurability(it.decimal("bodyHp"), it.decimal("armorHp"), it.decimal("hydrogenFuelScu"), it.decimal("quantumFuelScu")) },
            flight = value.objectOrNull("flight")?.let { ShipFlight(it.decimal("scmSpeed"), it.decimal("navSpeed"), it.decimal("forwardBoost"), it.decimal("reverseBoost"),
                it.objectOrNull("pitch")?.let(::decodeAxis), it.objectOrNull("roll")?.let(::decodeAxis), it.objectOrNull("yaw")?.let(::decodeAxis)) },
            insurance = value.objectOrNull("insurance")?.let { ShipInsurance(it.decimal("manufacturerClaimTimeSeconds"), it.number("manufacturerClaimCostUec"), it.decimal("insuredClaimTimeSeconds")) },
            protection = value.objectOrNull("protection")?.let { ShipProtection(it.numbers("armorLayer"), it.numbers("body"), it.numbers("signalMultipliers")) },
            crossSection = value.objectOrNull("crossSection")?.let { ShipCrossSection(it.text("mode"), it.decimal("x"), it.decimal("y"), it.decimal("z")) },
            combat = value.objectOrNull("combat")?.let { ShipCombatOverview(it.decimal("missileTotalDamage"), it.decimal("pdcDps"), it.decimal("weaponCapacitor")) },
            equipmentSummary = value.objects("equipmentSummary").map { ShipEquipmentSummary(it.requiredText("category"), it.text("itemId"), it.requiredText("itemType"), it.requiredText("name"), it.text("nameCn"), it.integer("size"), it.integer("count") ?: 1) },
            loadout = value.objectOrNull("loadout")?.let { j -> ShipLoadoutDefinition(j.objects("slots").map { decodeSlot(it, 0) }, j.objectOrNull("defaultComponents")?.mapValues { (_, raw) -> raw.stringValue() }.orEmpty(),
                j.objects("components").map { c -> ShipComponentDefinition(c.requiredText("id"), c.requiredText("name"), c.text("nameCn"), c.requiredText("resource"), c.requiredText("type"),
                    c.integer("size"), c.text("grade"), c.text("manufacturer"), c.decimal("powerValue"), c.decimal("health"), c.number("priceUec"), c.strings("purchaseLocations"),
                    c.text("source")?.let(ShipDataSource::valueOf) ?: source, c.text("gameVersion"), c.flag("detailLoaded") ?: false) }) } ?: ShipLoadoutDefinition(),
            source = source, gameVersion = value.text("gameVersion"), localSupplemented = value.flag("localSupplemented") ?: false,
        )
        return OnlineCatalogCachedShip(record, savedAt)
    }

    private fun identity(v: ShipIdentity) = obj("id" to v.id, "name" to v.name, "nameCn" to v.nameCn, "manufacturer" to v.manufacturer, "role" to v.role,
        "imageUrl" to v.imageUrl, "backupImageUrl" to v.backupImageUrl, "officialUrl" to v.officialUrl, "crew" to v.crew, "cargoScu" to v.cargoScu)
    private fun commerce(v: ShipCommerce) = obj("storePriceCents" to v.storePriceCents, "ccuPriceCents" to v.ccuPriceCents, "currentWarbondPriceCents" to v.currentWarbondPriceCents,
        "historicalWarbondPriceCents" to v.historicalWarbondPriceCents, "ccuPurchasable" to v.ccuPurchasable, "uecPrice" to v.uecPrice, "uecPurchasable" to v.uecPurchasable,
        "uecPurchaseLocations" to v.uecPurchaseLocations, "rentalPrice" to v.rentalPrice, "rentable" to v.rentable, "rentalLocations" to v.rentalLocations, "delivered" to v.delivered, "loanVehicles" to v.loanVehicles)
    private fun axis(v: ShipFlightAxis) = obj("default" to v.default, "boost" to v.boost)
    private fun decodeAxis(v: JsonObject) = ShipFlightAxis(v.decimal("default"), v.decimal("boost"))
    private fun loadout(v: ShipLoadoutDefinition): JsonObject {
        val budget = intArrayOf(4096)
        return obj("slots" to v.slots.map { slot(it, 0, budget) }, "defaultComponents" to v.defaultComponents,
            "components" to v.components.map { c -> obj("id" to c.id, "name" to c.name, "nameCn" to c.nameCn, "resource" to c.resource, "type" to c.type, "size" to c.size,
                "grade" to c.grade, "manufacturer" to c.manufacturer, "powerValue" to c.powerValue, "health" to c.health, "priceUec" to c.priceUec,
                "purchaseLocations" to c.purchaseLocations, "source" to c.source.name, "gameVersion" to c.gameVersion, "detailLoaded" to c.detailLoaded) })
    }
    private fun slot(v: ShipSlotDefinition, depth: Int, budget: IntArray): JsonObject {
        require(depth <= 16 && --budget[0] >= 0)
        return obj("key" to v.key, "portName" to v.portName, "parentKey" to v.parentKey, "itemType" to v.itemType, "size" to v.size, "minSize" to v.minSize,
            "maxSize" to v.maxSize, "count" to v.count, "locked" to v.locked, "controlledBy" to v.controlledBy, "defaultComponentId" to v.defaultComponentId,
            "compatibleTypes" to v.compatibleTypes, "children" to v.children.map { slot(it, depth + 1, budget) })
    }
    private fun decodeSlot(v: JsonObject, depth: Int): ShipSlotDefinition {
        require(depth <= 16)
        return ShipSlotDefinition(v.requiredText("key"), v.text("portName") ?: v.requiredText("key"), v.text("parentKey"), v.text("itemType").orEmpty(),
            v.integer("size"), v.integer("minSize"), v.integer("maxSize"), v.integer("count") ?: 1, v.flag("locked") ?: false, v.text("controlledBy"), v.text("defaultComponentId"),
            if (v["compatibleTypes"] == null) listOf(v.text("itemType").orEmpty()) else v.strings("compatibleTypes"), v.objects("children").map { decodeSlot(it, depth + 1) })
    }
    private fun obj(vararg pairs: Pair<String, Any?>): JsonObject = JsonObject(pairs.mapNotNull { (key, value) -> value?.let { key to element(it) } }.toMap())
    private fun element(value: Any): JsonElement = when (value) {
        is JsonElement -> value
        is String -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        is Number -> { if (value is Double) require(value.isFinite()); JsonPrimitive(value) }
        is Map<*, *> -> JsonObject(value.entries.associate { (k, v) -> require(k is String && v != null); k to element(v) })
        is Iterable<*> -> JsonArray(value.map { element(requireNotNull(it)) })
        else -> error("Unsupported cache value")
    }
    private fun JsonElement.stringValue() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content ?: error("Invalid cached text")
    private fun JsonObject.present(key: String) = this[key]?.takeUnless { it == JsonNull }
    private fun JsonObject.text(key: String) = present(key)?.stringValue()
    private fun JsonObject.requiredText(key: String) = requireNotNull(text(key)).also { require(it.isNotBlank()) }
    private fun JsonObject.number(key: String): Long? = present(key)?.let { val p = it as? JsonPrimitive ?: error("Invalid cached number"); require(!p.isString); requireNotNull(p.longOrNull) }
    private fun JsonObject.integer(key: String): Int? = number(key)?.also { require(it in Int.MIN_VALUE..Int.MAX_VALUE) }?.toInt()
    private fun JsonObject.decimal(key: String): Double? = present(key)?.let { val p = it as? JsonPrimitive ?: error("Invalid cached number"); require(!p.isString); requireNotNull(p.doubleOrNull).also { n -> require(n.isFinite()) } }
    private fun JsonObject.flag(key: String): Boolean? = present(key)?.let { val p = it as? JsonPrimitive ?: error("Invalid cached flag"); require(!p.isString); requireNotNull(p.booleanOrNull) }
    private fun JsonObject.objectOrNull(key: String): JsonObject? = present(key)?.let { it as? JsonObject ?: error("Invalid cached object") }
    private fun JsonObject.array(key: String): JsonArray = present(key)?.let { it as? JsonArray ?: error("Invalid cached list") } ?: JsonArray(emptyList())
    private fun JsonObject.objects(key: String) = array(key).map { it as? JsonObject ?: error("Invalid cached item") }
    private fun JsonObject.strings(key: String) = array(key).map { it.stringValue() }
    private fun JsonObject.numbers(key: String) = objectOrNull(key)?.mapValues { (k, _) -> requireNotNull(objectOrNull(key)?.decimal(k)) }.orEmpty()
    private fun checkDepth(raw: String) {
        var depth = 0; var quoted = false; var escaped = false
        for (char in raw) {
            if (quoted) {
                if (escaped) escaped = false else if (char == '\\') escaped = true else if (char == '"') quoted = false
            } else when (char) { '"' -> quoted = true; '{', '[' -> { depth++; require(depth <= 64) }; '}', ']' -> { depth--; require(depth >= 0) } }
        }
        require(depth == 0 && !quoted)
    }
}
