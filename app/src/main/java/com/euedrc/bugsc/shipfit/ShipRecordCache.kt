package com.euedrc.bugsc.shipfit

import android.content.Context
import com.euedrc.bugsc.data.LocalCatalogDatabase
import com.euedrc.bugsc.data.ShipCommerce
import com.euedrc.bugsc.data.ShipCombatOverview
import com.euedrc.bugsc.data.ShipComponentDefinition
import com.euedrc.bugsc.data.ShipCrossSection
import com.euedrc.bugsc.data.ShipDataSource
import com.euedrc.bugsc.data.ShipDimensions
import com.euedrc.bugsc.data.ShipDurability
import com.euedrc.bugsc.data.ShipEquipmentSummary
import com.euedrc.bugsc.data.ShipFlight
import com.euedrc.bugsc.data.ShipFlightAxis
import com.euedrc.bugsc.data.ShipIdentity
import com.euedrc.bugsc.data.ShipInsurance
import com.euedrc.bugsc.data.ShipLoadoutDefinition
import com.euedrc.bugsc.data.ShipProtection
import com.euedrc.bugsc.data.ShipRecord
import com.euedrc.bugsc.data.ShipSlotDefinition
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

interface ShipRecordCache {
    fun get(id: String): ShipRecord?
    fun find(query: String): ShipRecord?
    fun findExactName(name: String): ShipRecord? = find(name)?.takeIf { it.identity.name.equals(name, true) }
    fun put(record: ShipRecord)
}

internal object NoOpShipRecordCache : ShipRecordCache {
    override fun get(id: String): ShipRecord? = null
    override fun find(query: String): ShipRecord? = null
    override fun put(record: ShipRecord) = Unit
}

/** Durable per-ship SCAPI completion cache. Corrupt entries are ignored independently. */
internal class FileShipRecordCache(context: Context) : ShipRecordCache {
    private val directory = File(context.applicationContext.filesDir, "ship_records_v1")

    override fun get(id: String): ShipRecord? = synchronized(this) {
        read(fileFor(id))
    }

    override fun find(query: String): ShipRecord? = synchronized(this) {
        val key = normalize(query)
        if (key.isBlank() || !directory.isDirectory) return@synchronized null
        directory.listFiles()
            ?.asSequence()
            ?.filter { it.isFile && it.extension == "json" }
            ?.mapNotNull(::read)
            ?.firstOrNull { record ->
                listOf(record.identity.id, record.identity.name, record.identity.nameCn.orEmpty())
                    .map(::normalize)
                    .any { it == key || it.contains(key) || key.contains(it) }
            }
    }

    override fun findExactName(name: String): ShipRecord? = synchronized(this) {
        directory.listFiles()?.asSequence()?.filter { it.extension == "json" }?.mapNotNull(::read)
            ?.filter { it.identity.name.equals(name, true) }?.take(2)?.singleOrNull()
    }

    override fun put(record: ShipRecord) = synchronized(this) {
        if (record.identity.id.isBlank()) return@synchronized
        if (!directory.exists() && !directory.mkdirs()) return@synchronized
        val target = fileFor(record.identity.id)
        val temporary = File(directory, "${target.name}.tmp")
        runCatching {
            temporary.writeText(ShipRecordJsonCodec.encode(record), Charsets.UTF_8)
            if (!temporary.renameTo(target)) {
                target.writeText(temporary.readText(Charsets.UTF_8), Charsets.UTF_8)
                temporary.delete()
            }
        }.onFailure { temporary.delete() }
    }

    private fun read(file: File): ShipRecord? = runCatching {
        if (!file.isFile) null else ShipRecordJsonCodec.decode(file.readText(Charsets.UTF_8))
    }.getOrNull()

    private fun fileFor(id: String): File {
        val name = URLEncoder.encode(id.trim().lowercase(Locale.ROOT), StandardCharsets.UTF_8.name())
        return File(directory, "$name.json")
    }

    private fun normalize(value: String): String = value.lowercase(Locale.ROOT)
        .replace(Regex("""[^\p{L}\p{N}]+"""), "")
}

/**
 * Room-backed cache for successful online ship details. Existing file entries are migrated
 * lazily so users keep their last known online result after upgrading.
 */
internal class RoomShipRecordCache(context: Context) : ShipRecordCache {
    private val database = LocalCatalogDatabase(context.applicationContext)
    private val legacy = FileShipRecordCache(context.applicationContext)

    override fun get(id: String): ShipRecord? = synchronized(this) {
        decode(runCatching { database.onlineShipPayload(id) }.getOrNull())
            ?: legacy.get(id)?.also(::put)
    }

    override fun find(query: String): ShipRecord? = synchronized(this) {
        val normalized = normalize(query)
        if (normalized.isBlank()) return@synchronized null
        decode(runCatching { database.findOnlineShipPayload(normalized) }.getOrNull())
            ?: legacy.find(query)?.also(::put)
    }

    override fun findExactName(name: String): ShipRecord? = synchronized(this) {
        val matches = database.onlineShipPayloadsNamed(name)
        if (matches.isEmpty()) legacy.findExactName(name)?.also(::put)
        else decode(matches.singleOrNull())
    }

    override fun put(record: ShipRecord) = synchronized(this) {
        if (record.identity.id.isBlank()) return@synchronized
        val stored = runCatching {
            database.upsertOnlineShip(
                id = record.identity.id,
                name = record.identity.name,
                nameCn = record.identity.nameCn,
                searchTokens = listOf(record.identity.id, record.identity.name, record.identity.nameCn.orEmpty())
                    .joinToString(separator = "", transform = ::normalize),
                payloadJson = ShipRecordJsonCodec.encode(record),
                savedAt = System.currentTimeMillis(),
                gameVersion = record.gameVersion,
            )
        }
        // A database failure must not remove the existing durable offline fallback.
        if (stored.isFailure) legacy.put(record)
    }

    private fun decode(raw: String?): ShipRecord? = raw?.let(ShipRecordJsonCodec::decode)

    private fun normalize(value: String): String = value.lowercase(Locale.ROOT)
        .replace(Regex("""[^\p{L}\p{N}]+"""), "")
}

internal object ShipRecordJsonCodec {
    fun encode(record: ShipRecord): String = JSONObject().apply {
        put("schema", 1)
        record.onlineFetchedAtMillis?.let { put("savedAt", it) }
        put("identity", identity(record.identity))
        record.commerce?.let { put("commerce", commerce(it)) }
        record.dimensions?.let { put("dimensions", dimensions(it)) }
        record.durability?.let { put("durability", durability(it)) }
        record.flight?.let { put("flight", flight(it)) }
        record.insurance?.let { put("insurance", insurance(it)) }
        record.protection?.let { put("protection", protection(it)) }
        record.crossSection?.let { put("crossSection", crossSection(it)) }
        record.combat?.let { put("combat", combat(it)) }
        put("equipmentSummary", JSONArray(record.equipmentSummary.map(::equipment)))
        put("loadout", loadout(record.loadout))
        record.gameVersion?.let { put("gameVersion", it) }
        put("localSupplemented", record.localSupplemented)
    }.toString()

    fun decode(raw: String): ShipRecord? {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        if (root.optInt("schema") != 1) return null
        val identity = decodeIdentity(root.optJSONObject("identity") ?: return null) ?: return null
        return ShipRecord(
            identity = identity,
            commerce = root.optJSONObject("commerce")?.let(::decodeCommerce),
            dimensions = root.optJSONObject("dimensions")?.let(::decodeDimensions),
            durability = root.optJSONObject("durability")?.let(::decodeDurability),
            flight = root.optJSONObject("flight")?.let(::decodeFlight),
            insurance = root.optJSONObject("insurance")?.let(::decodeInsurance),
            protection = root.optJSONObject("protection")?.let(::decodeProtection),
            crossSection = root.optJSONObject("crossSection")?.let(::decodeCrossSection),
            combat = root.optJSONObject("combat")?.let(::decodeCombat),
            equipmentSummary = root.objectList("equipmentSummary").mapNotNull(::decodeEquipment),
            loadout = root.optJSONObject("loadout")?.let(::decodeLoadout) ?: ShipLoadoutDefinition(),
            source = ShipDataSource.CACHED_ONLINE,
            onlineFetchedAtMillis = root.longOrNull("savedAt"),
            gameVersion = root.stringOrNull("gameVersion"),
            localSupplemented = root.optBoolean("localSupplemented", false),
        )
    }

    private fun identity(value: ShipIdentity) = JSONObject().apply {
        put("id", value.id); put("name", value.name)
        putOptional("nameCn", value.nameCn); putOptional("manufacturer", value.manufacturer)
        putOptional("role", value.role); putOptional("imageUrl", value.imageUrl)
        putOptional("backupImageUrl", value.backupImageUrl); putOptional("officialUrl", value.officialUrl)
        putOptional("crew", value.crew); putOptional("cargoScu", value.cargoScu)
    }

    private fun commerce(value: ShipCommerce) = JSONObject().apply {
        putOptional("storePriceCents", value.storePriceCents); putOptional("ccuPriceCents", value.ccuPriceCents)
        putOptional("currentWarbondPriceCents", value.currentWarbondPriceCents)
        putOptional("historicalWarbondPriceCents", value.historicalWarbondPriceCents)
        putOptional("ccuPurchasable", value.ccuPurchasable); putOptional("uecPrice", value.uecPrice)
        putOptional("uecPurchasable", value.uecPurchasable); put("uecPurchaseLocations", JSONArray(value.uecPurchaseLocations))
        putOptional("rentalPrice", value.rentalPrice); putOptional("rentable", value.rentable)
        put("rentalLocations", JSONArray(value.rentalLocations)); putOptional("delivered", value.delivered)
        put("loanVehicles", JSONArray(value.loanVehicles))
    }

    private fun dimensions(value: ShipDimensions) = JSONObject().apply {
        putOptional("length", value.length); putOptional("beam", value.beam); putOptional("height", value.height)
    }

    private fun durability(value: ShipDurability) = JSONObject().apply {
        putOptional("bodyHp", value.bodyHp); putOptional("armorHp", value.armorHp)
        putOptional("hydrogenFuelScu", value.hydrogenFuelScu); putOptional("quantumFuelScu", value.quantumFuelScu)
    }

    private fun flight(value: ShipFlight) = JSONObject().apply {
        putOptional("scmSpeed", value.scmSpeed); putOptional("navSpeed", value.navSpeed)
        putOptional("forwardBoost", value.forwardBoost); putOptional("reverseBoost", value.reverseBoost)
        value.pitch?.let { put("pitch", axis(it)) }; value.roll?.let { put("roll", axis(it)) }
        value.yaw?.let { put("yaw", axis(it)) }
    }

    private fun axis(value: ShipFlightAxis) = JSONObject().apply {
        putOptional("default", value.default); putOptional("boost", value.boost)
    }

    private fun insurance(value: ShipInsurance) = JSONObject().apply {
        putOptional("manufacturerClaimTimeSeconds", value.manufacturerClaimTimeSeconds)
        putOptional("manufacturerClaimCostUec", value.manufacturerClaimCostUec)
        putOptional("insuredClaimTimeSeconds", value.insuredClaimTimeSeconds)
    }

    private fun protection(value: ShipProtection) = JSONObject().apply {
        put("armorLayer", JSONObject(value.armorLayer))
        put("body", JSONObject(value.body))
        put("signalMultipliers", JSONObject(value.signalMultipliers))
    }

    private fun crossSection(value: ShipCrossSection) = JSONObject().apply {
        putOptional("mode", value.mode); putOptional("x", value.x)
        putOptional("y", value.y); putOptional("z", value.z)
    }

    private fun combat(value: ShipCombatOverview) = JSONObject().apply {
        putOptional("missileTotalDamage", value.missileTotalDamage)
        putOptional("pdcDps", value.pdcDps); putOptional("weaponCapacitor", value.weaponCapacitor)
    }

    private fun equipment(value: ShipEquipmentSummary) = JSONObject().apply {
        put("category", value.category); putOptional("itemId", value.itemId)
        put("itemType", value.itemType); put("name", value.name); putOptional("nameCn", value.nameCn)
        putOptional("size", value.size); put("count", value.count)
    }

    private fun loadout(value: ShipLoadoutDefinition) = JSONObject().apply {
        put("slots", JSONArray(value.slots.map(::slot)))
        put("defaultComponents", JSONObject(value.defaultComponents))
        put("components", JSONArray(value.components.map(::component)))
    }

    private fun slot(value: ShipSlotDefinition): JSONObject = JSONObject().apply {
        put("key", value.key); put("portName", value.portName); put("itemType", value.itemType)
        putOptional("parentKey", value.parentKey); putOptional("size", value.size)
        putOptional("minSize", value.minSize); putOptional("maxSize", value.maxSize)
        put("count", value.count); put("locked", value.locked); putOptional("controlledBy", value.controlledBy)
        putOptional("defaultComponentId", value.defaultComponentId)
        put("compatibleTypes", JSONArray(value.compatibleTypes)); put("children", JSONArray(value.children.map(::slot)))
    }

    private fun component(value: ShipComponentDefinition) = JSONObject().apply {
        put("id", value.id); put("name", value.name); putOptional("nameCn", value.nameCn)
        put("resource", value.resource); put("type", value.type); putOptional("size", value.size)
        putOptional("grade", value.grade); putOptional("manufacturer", value.manufacturer)
        putOptional("powerValue", value.powerValue); putOptional("health", value.health)
        putOptional("priceUec", value.priceUec); put("purchaseLocations", JSONArray(value.purchaseLocations))
        putOptional("gameVersion", value.gameVersion); put("detailLoaded", value.detailLoaded)
    }

    private fun decodeIdentity(json: JSONObject): ShipIdentity? {
        val id = json.optString("id").trim(); val name = json.optString("name").trim()
        if (id.isBlank() || name.isBlank()) return null
        return ShipIdentity(id, name, json.stringOrNull("nameCn"), json.stringOrNull("manufacturer"),
            json.stringOrNull("role"), json.stringOrNull("imageUrl"), json.stringOrNull("backupImageUrl"),
            json.stringOrNull("officialUrl"), json.stringOrNull("crew"), json.doubleOrNull("cargoScu"))
    }

    private fun decodeCommerce(j: JSONObject) = ShipCommerce(
        j.longOrNull("storePriceCents"), j.longOrNull("ccuPriceCents"), j.longOrNull("currentWarbondPriceCents"),
        j.longOrNull("historicalWarbondPriceCents"), j.booleanOrNull("ccuPurchasable"), j.longOrNull("uecPrice"),
        j.booleanOrNull("uecPurchasable"), j.stringList("uecPurchaseLocations"), j.longOrNull("rentalPrice"),
        j.booleanOrNull("rentable"), j.stringList("rentalLocations"), j.booleanOrNull("delivered"), j.stringList("loanVehicles"))

    private fun decodeDimensions(j: JSONObject) = ShipDimensions(j.doubleOrNull("length"), j.doubleOrNull("beam"), j.doubleOrNull("height"))
    private fun decodeDurability(j: JSONObject) = ShipDurability(j.doubleOrNull("bodyHp"), j.doubleOrNull("armorHp"), j.doubleOrNull("hydrogenFuelScu"), j.doubleOrNull("quantumFuelScu"))
    private fun decodeFlight(j: JSONObject) = ShipFlight(j.doubleOrNull("scmSpeed"), j.doubleOrNull("navSpeed"),
        j.doubleOrNull("forwardBoost"), j.doubleOrNull("reverseBoost"), j.optJSONObject("pitch")?.let(::decodeAxis),
        j.optJSONObject("roll")?.let(::decodeAxis), j.optJSONObject("yaw")?.let(::decodeAxis))
    private fun decodeAxis(j: JSONObject) = ShipFlightAxis(j.doubleOrNull("default"), j.doubleOrNull("boost"))
    private fun decodeInsurance(j: JSONObject) = ShipInsurance(j.doubleOrNull("manufacturerClaimTimeSeconds"),
        j.longOrNull("manufacturerClaimCostUec"), j.doubleOrNull("insuredClaimTimeSeconds"))

    private fun decodeProtection(j: JSONObject) = ShipProtection(
        armorLayer = j.optJSONObject("armorLayer").numberMap(),
        body = j.optJSONObject("body").numberMap(),
        signalMultipliers = j.optJSONObject("signalMultipliers").numberMap(),
    )

    private fun decodeCrossSection(j: JSONObject) = ShipCrossSection(
        j.stringOrNull("mode"), j.doubleOrNull("x"), j.doubleOrNull("y"), j.doubleOrNull("z"),
    )

    private fun decodeCombat(j: JSONObject) = ShipCombatOverview(
        j.doubleOrNull("missileTotalDamage"), j.doubleOrNull("pdcDps"), j.doubleOrNull("weaponCapacitor"),
    )

    private fun decodeEquipment(j: JSONObject): ShipEquipmentSummary? {
        val category = j.optString("category")
        val itemType = j.optString("itemType")
        val name = j.optString("name")
        if (category.isBlank() || itemType.isBlank() || name.isBlank()) return null
        return ShipEquipmentSummary(
            category = category,
            itemId = j.stringOrNull("itemId"),
            itemType = itemType,
            name = name,
            nameCn = j.stringOrNull("nameCn"),
            size = j.intOrNull("size"),
            count = j.optInt("count", 1).coerceAtLeast(1),
        )
    }

    private fun decodeLoadout(j: JSONObject) = ShipLoadoutDefinition(
        slots = j.objectList("slots").mapNotNull(::decodeSlot),
        defaultComponents = j.optJSONObject("defaultComponents")?.let { map ->
            map.keys().asSequence().associateWith { map.optString(it) }.filterValues(String::isNotBlank)
        }.orEmpty(),
        components = j.objectList("components").mapNotNull(::decodeComponent),
    )

    private fun decodeSlot(j: JSONObject): ShipSlotDefinition? {
        val key = j.optString("key"); if (key.isBlank()) return null
        return ShipSlotDefinition(key, j.optString("portName", key), j.stringOrNull("parentKey"),
            j.optString("itemType"), j.intOrNull("size"), j.intOrNull("minSize"), j.intOrNull("maxSize"),
            j.optInt("count", 1), j.optBoolean("locked"), j.stringOrNull("controlledBy"),
            j.stringOrNull("defaultComponentId"), j.stringList("compatibleTypes"),
            j.objectList("children").mapNotNull(::decodeSlot))
    }

    private fun decodeComponent(j: JSONObject): ShipComponentDefinition? {
        val id = j.optString("id"); if (id.isBlank()) return null
        return ShipComponentDefinition(id, j.optString("name"), j.stringOrNull("nameCn"), j.optString("resource"),
            j.optString("type"), j.intOrNull("size"), j.stringOrNull("grade"), j.stringOrNull("manufacturer"),
            j.doubleOrNull("powerValue"), j.doubleOrNull("health"), j.longOrNull("priceUec"),
            j.stringList("purchaseLocations"), ShipDataSource.CACHED_ONLINE, j.stringOrNull("gameVersion"),
            j.optBoolean("detailLoaded"))
    }

    private fun JSONObject.putOptional(key: String, value: Any?) { if (value != null) put(key, value) }
    private fun JSONObject.stringOrNull(key: String) = if (isNull(key)) null else optString(key).takeIf(String::isNotBlank)
    private fun JSONObject.longOrNull(key: String) = if (isNull(key)) null else optLong(key)
    private fun JSONObject.intOrNull(key: String) = if (isNull(key)) null else optInt(key)
    private fun JSONObject.doubleOrNull(key: String) = if (isNull(key)) null else optDouble(key)
    private fun JSONObject.booleanOrNull(key: String) = if (isNull(key)) null else optBoolean(key)
    private fun JSONObject?.numberMap(): Map<String, Double> {
        if (this == null) return emptyMap()
        return keys().asSequence().mapNotNull { key -> doubleOrNull(key)?.let { key to it } }.toMap()
    }
    private fun JSONObject.stringList(key: String): List<String> = optJSONArray(key)?.let { array ->
        (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
    }.orEmpty()
    private fun JSONObject.objectList(key: String): List<JSONObject> = optJSONArray(key)?.let { array ->
        (0 until array.length()).mapNotNull(array::optJSONObject)
    }.orEmpty()
}
