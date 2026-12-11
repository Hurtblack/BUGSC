package com.euedrc.bugsc.shipfit

import kotlinx.serialization.json.*

private fun objectFrom(text: String) = Json.parseToJsonElement(text).jsonObject
private fun arrayFrom(text: String) = Json.parseToJsonElement(text).jsonArray
private fun galleryAt(text: String, position: Int, excludeNullText: Boolean = false): String? {
    val gallery = try { arrayFrom(text) } catch (_: IllegalArgumentException) { return null }
    return gallery.asSequence().map { it.sourceText() }
        .filter { it.isNotBlank() && (!excludeNullText || it != "null") }.drop(position).firstOrNull()
}

private fun JsonElement?.sourceText() = when (this) {
    null -> ""
    is JsonPrimitive -> content
    else -> toString()
}
private fun JsonObject.optString(key: String) = this[key].sourceText()
private fun JsonObject.optInt(key: String, fallback: Int = 0) = optString(key).toDoubleOrNull()?.toInt() ?: fallback
private fun JsonObject.optDouble(key: String, fallback: Double) = optString(key).toDoubleOrNull() ?: fallback
private fun JsonObject.optJSONObject(key: String) = this[key] as? JsonObject
private fun JsonObject.optJSONArray(key: String) = this[key] as? JsonArray
private fun JsonArray.optJSONObject(index: Int) = getOrNull(index) as? JsonObject
private fun JsonArray.optString(index: Int) = getOrNull(index).sourceText()

private data class ZhAliasPack(
    val ships: Map<String, String>,
    val components: Map<String, String>,
)

/** Interprets packaged public assets. Clients own cache policy and resource I/O. */
class ShipCatalogImporter(
    private val readAsset: (String) -> String,
    private val validateCatalogRoots: Boolean = false,
    private val optionalFailure: (Exception) -> Unit = {},
) {
    private fun requiredArray(root: JsonObject, key: String): JsonArray? {
        val array = root.optJSONArray(key)
        require(!validateCatalogRoots || array != null) { "缺少目录字段 $key" }
        return array
    }

    private fun catalogObject(root: JsonObject, key: String): JsonObject? {
        val value = root.optJSONObject(key)
        require(!validateCatalogRoots || root[key] == null || root[key] == JsonNull || value != null) { "缺少目录字段 $key" }
        return value
    }

    /** Keep usable optional entries while preventing publication of an incomplete derived index. */
    private inline fun <reified T : JsonElement> optionalEntry(value: JsonElement?, field: String): T? {
        if (validateCatalogRoots && value != null && value != JsonNull && value !is T) {
            optionalFailure(IllegalArgumentException("无效的目录字段 $field"))
        }
        return value as? T
    }

    private inline fun <T> optional(default: T, read: () -> T): T = try {
        read()
    } catch (cancel: kotlinx.coroutines.CancellationException) {
        throw cancel
    } catch (failure: Exception) {
        optionalFailure(failure)
        default
    }

    fun ships(): List<ShipCard> {
        val erkul = objectFrom(readAsset("shipfit/erkul_ship_slots_live.json"))
        val uex = objectFrom(readAsset("shipfit/uex_shipfit_dataset.json"))
        val zh = readZhAliasPack(includeComponents = false)
        val wikiGuns = loadWikiGunSlots()

        val uexBySlug = mutableMapOf<String, JsonObject>()
        val uexByName = mutableMapOf<String, JsonObject>()
        val shipsArr = requiredArray(uex, "ships")
        if (shipsArr != null) {
            for (i in 0 until shipsArr.size) {
                val s = shipsArr.optJSONObject(i) ?: continue
                s.optString("slug").takeIf { it.isNotBlank() }?.let { uexBySlug[it] = s }
                s.optString("name").takeIf { it.isNotBlank() }?.let { uexByName[it.lowercase()] = s }
            }
        }

        val result = mutableListOf<ShipCard>()
        val erkulShips = requiredArray(erkul, "ships") ?: return emptyList()
        for (i in 0 until erkulShips.size) {
            val s = erkulShips.optJSONObject(i) ?: continue
            val localName = s.optString("localName")
            val name = s.optString("name")
            val rawSlots = parseSlots(s.optJSONArray("slots"))
            val (fallbackSlots, slotPatched) = applyShipSlotFallback(localName, rawSlots)
            // 用 SC Wiki 的真实枪位替换 erkul 的「枪/武器炮塔」槽：erkul 对焊死炮塔只给
            // 炮塔座、不展开内部武器，导致 F8C 等被算成 2×S2+5×S3（应为 4×S2+4×S3）。
            val slots = replaceGunSlots(fallbackSlots, wikiGuns[localName].orEmpty())
            if (localName.isBlank() || slots.isEmpty()) continue

            val u = uexBySlug[localName] ?: uexByName[name.lowercase()]
            val sizeObj = u?.optJSONObject("size")
            val size = sizeObj?.let {
                val l = it.optInt("length", 0)
                val w = it.optInt("width", 0)
                val h = it.optInt("height", 0)
                if (l > 0 && w > 0 && h > 0) "${l}/${w}/${h}m" else null
            }

            result += ShipCard(
                manufacturer = cleanUexString(s, "manufacturer") ?: u?.let { cleanUexString(it, "company") },
                sizeClass = s.optInt("size").takeIf { it > 0 },
                length = axis(u, "length"),
                beam = axis(u, "width"),
                height = axis(u, "height"),
                id = localName,
                name = if (name.isBlank()) localName else name,
                uexId = u?.optInt("id"),
                imageUrl = resolvePrimaryImageUrl(u),
                backupImageUrl = resolveBackupImageUrl(u),
                size = size,
                crew = u?.let(::crewFromUex),
                cargo = u?.let(::cargoFromUex),
                salePriceCents = u?.optInt("sale_price_cents")?.takeIf { it > 0 },
                // TODO: 补齐缺失的官方链接（url_store 为空时建立人工映射/定期校验）。
                officialUrl = u?.let { cleanUexString(it, "url_store") },
                enginePortCount = s.optInt("enginePortCount", 0),
                engineSizeScore = s.optInt("engineSizeScore", 0),
                slots = slots,
                slotPatched = slotPatched,
                zhName = zh.ships[name]?.takeIf { it.isNotBlank() && !it.equals(name, ignoreCase = true) },
            )
        }
        if (shipsArr != null) {
            val existingNames = result.map { it.name.lowercase() }.toMutableSet()
            val existingIds = result.map { it.id.lowercase() }.toMutableSet()
            for (i in 0 until shipsArr.size) {
                val u = shipsArr.optJSONObject(i) ?: continue
                val card = createUexOnlyShipCard(u, zh.ships[u.optString("name")]) ?: continue
                if (card.name.lowercase() in existingNames || card.id.lowercase() in existingIds) continue
                result += card
                existingNames += card.name.lowercase()
                existingIds += card.id.lowercase()
            }
        }
        val rsiCatalog = optional(null) {
            objectFrom(readAsset("shipfit/rsi_ship_prices.json")).also { requiredArray(it, "ships") }
        }
        return mergeRsiShipCatalog(result, rsiCatalog).sortedBy { it.name.lowercase() }
    }
    fun components(): List<FitComponent> {
        val uex = objectFrom(readAsset("shipfit/uex_shipfit_dataset.json"))
        val zh = readZhAliasPack(includeComponents = true)
        val powerMap = loadComponentPowerMap()
        val arr = requiredArray(uex, "components") ?: return emptyList()
        val list = mutableListOf<FitComponent>()
        for (i in 0 until arr.size) {
            val c = arr.optJSONObject(i) ?: continue
            val id = c.optString("id")
            val name = c.optString("name")
            val type = c.optString("type")
            val size = c.optInt("size").takeIf { it > 0 }
            // 注意：Android 自带 org.json 的 optString 遇到 JSON null 会返回字符串 "null"，
            // 必须用 isNull 判定，否则整船独有件过滤会把 vehicle_name 为 null 的组件全部误杀。
            val vehicleName = c.optString("vehicle_name")
            if (id.isBlank() || name.isBlank() || type.isBlank()) continue
            if (!isSelectableComponent(vehicleName)) continue
            list += FitComponent(
                id = id,
                name = name,
                type = type,
                size = size,
                zhName = zh.components[name]?.takeIf { it.isNotBlank() && !it.equals(name, ignoreCase = true) },
                powerValue = powerMap[id],
            )
        }
        list += readMiningLaserComponents(zh)
        list += readMiningModuleComponents(zh)
        return list.distinctBy { it.id }
    }
    private fun loadComponentPowerMap(): Map<String, Double> {
        return optional(emptyMap()) {
            val json = objectFrom(readAsset("shipfit/component_power.json"))
            val map = mutableMapOf<String, Double>()
            val keys = json.keys.iterator()
            while (keys.hasNext()) {
                val k = keys.next()
                val obj = optionalEntry<JsonObject>(json[k], k) ?: continue
                map[k] = obj.optDouble("value", -1.0).takeIf { it >= 0 } ?: continue
            }
            map
        }
    }

    /**
     * 从 ship_hardpoints.json（由 tools/gen_ship_hardpoints.py 基于 SC Wiki API 生成）
     * 读取每艘船的真实「枪位」。SC Wiki 递归展开了炮塔内部武器，每个枪位带 min/max 尺寸，
     * 因此能修正 erkul 把焊死炮塔塌缩成单个炮塔座的缺陷。仅取 WeaponGun，导弹/反制仍由 erkul 提供。
     */
    private fun loadWikiGunSlots(): Map<String, List<ShipSlot>> {
        return optional(emptyMap()) {
            val json = objectFrom(readAsset("shipfit/ship_hardpoints.json"))
            val result = mutableMapOf<String, List<ShipSlot>>()
            val shipKeys = json.keys.iterator()
            while (shipKeys.hasNext()) {
                val shipId = shipKeys.next()
                val typesObj = optionalEntry<JsonObject>(json[shipId], shipId) ?: continue
                val slotArr = optionalEntry<JsonArray>(typesObj["WeaponGun"], "$shipId.WeaponGun") ?: continue
                val slots = mutableListOf<ShipSlot>()
                for (i in 0 until slotArr.size) {
                    val s = optionalEntry<JsonObject>(slotArr[i], "$shipId.WeaponGun[$i]") ?: continue
                    slots += ShipSlot(
                        key = "wiki_weapon_$i",
                        minSize = if (s["min"] == null || s["min"] == JsonNull) null else s.optInt("min").takeIf { it > 0 },
                        maxSize = if (s["max"] == null || s["max"] == JsonNull) null else s.optInt("max").takeIf { it > 0 },
                        types = listOf("WeaponGun"),
                    )
                }
                if (slots.isNotEmpty()) result[shipId] = slots
            }
            result
        }
    }

    // erkul 中应被 SC Wiki 枪位替换的「枪/武器炮塔」槽：types 仅含 WeaponGun/Turret。
    // 牵引（tractor）、采矿（含 mining 关键字或 UtilityTurret/ToolArm）等非武器炮塔须保留。
    private fun isErkulGunSlot(slot: ShipSlot): Boolean {
        if (slot.types.isEmpty()) return false
        if (slot.types.any { it != "WeaponGun" && it != "Turret" }) return false
        if (slot.key.contains("tractor", ignoreCase = true)) return false
        if (slot.key.contains("mining", ignoreCase = true)) return false
        return true
    }

    /** wiki 有枪位数据时，剔除 erkul 的枪/武器炮塔槽并替换为真实展开的枪位；否则原样返回。 */
    private fun replaceGunSlots(erkul: List<ShipSlot>, wikiGuns: List<ShipSlot>): List<ShipSlot> {
        if (wikiGuns.isEmpty()) return erkul
        return erkul.filterNot { isErkulGunSlot(it) } + wikiGuns
    }

    private fun parseSlots(arr: JsonArray?): List<ShipSlot> {
        if (arr == null) return emptyList()
        val list = mutableListOf<ShipSlot>()
        for (i in 0 until arr.size) {
            val s = arr.optJSONObject(i) ?: continue
            val key = s.optString("port")
            if (key.isBlank()) continue
            val types = mutableListOf<String>()
            val tArr = s.optJSONArray("types")
            if (tArr != null) {
                for (j in 0 until tArr.size) {
                    tArr.optString(j).takeIf { it.isNotBlank() }?.let { types += it }
                }
            }
            if (types.isEmpty()) continue
            list += ShipSlot(
                key = key,
                minSize = s.optInt("minSize").takeIf { s.containsKey("minSize") && it > 0 },
                maxSize = s.optInt("maxSize").takeIf { s.containsKey("maxSize") && it > 0 },
                types = types.distinct(),
            )
        }
        return list
    }

    private fun readZhAliasPack(includeComponents: Boolean): ZhAliasPack {
        val json = objectFrom(readAsset("shipfit/zh_aliases.json"))
        fun parseMap(key: String): Map<String, String> {
            val obj = catalogObject(json, key) ?: return emptyMap()
            val map = mutableMapOf<String, String>()
            val it = obj.keys.iterator()
            while (it.hasNext()) {
                val k = it.next()
                val v = obj.optString(k)
                if (k.isNotBlank() && v.isNotBlank()) map[k] = v
            }
            return map
        }
        val blueprintItems = if (includeComponents) readBlueprintItemTranslations() else emptyMap()
        return ZhAliasPack(
            ships = if (includeComponents) emptyMap() else parseMap("ships"),
            components = if (includeComponents) parseMap("components") + blueprintItems else emptyMap(),
        )
    }

    private fun readBlueprintItemTranslations(): Map<String, String> = optional(emptyMap()) {
        val root = objectFrom(readAsset("blueprint/scm_translations.json"))
        val obj = catalogObject(root, "items_by_en") ?: return@optional emptyMap()
        val map = LinkedHashMap<String, String>(obj.size)
        for (key in obj.keys.iterator()) {
            val value = obj.optString(key)
            if (key.isNotBlank() && value.isNotBlank()) map[key] = value
        }
        map
    }

    private fun readMiningLaserComponents(zh: ZhAliasPack): List<FitComponent> = optional(emptyList()) {
        val root = objectFrom(readAsset("blueprint/sccraft_blueprints.json"))
        val obj = catalogObject(root, "blueprints") ?: return@optional emptyList()
        val out = ArrayList<FitComponent>()
        for (name in obj.keys.iterator()) {
            val bp = obj.optJSONObject(name) ?: continue
            val category = bp.optString("category")
            if (!category.equals("Vehiclegear / Mininglaser", ignoreCase = true)) continue
            out += FitComponent(
                id = "blueprint:$name",
                name = name,
                type = "mining_laser",
                size = parseMiningLaserSize(name, bp.optString("blueprintId")),
                zhName = zh.components[name]?.takeIf { it.isNotBlank() && !it.equals(name, ignoreCase = true) },
            )
        }
        out
    }

    private fun readMiningModuleComponents(zh: ZhAliasPack): List<FitComponent> {
        val moduleNames = setOf(
            "Brandt Module",
            "FLTR Module",
            "FLTR-L Module",
            "FLTR-XL Module",
            "Focus Module",
            "Focus II Module",
            "Focus III Module",
            "Forel Module",
            "Lifeline Module",
            "Optimum Module",
            "Rieger Module",
            "Rieger-C2 Module",
            "Rieger-C3 Module",
            "Rime Module",
            "ROC Module",
            "Stampede Module",
            "Surge Module",
            "Torpid Module",
            "Torrent Module",
            "Torrent II Module",
            "Torrent III Module",
            "Vaux Module",
            "Vaux-C2 Module",
            "Vaux-C3 Module",
            "XTR Module",
            "XTR-L Module",
            "XTR-XL Module",
        )
        return moduleNames.map { name ->
            FitComponent(
                id = "blueprint:$name",
                name = name,
                type = "mining_module",
                size = null,
                zhName = zh.components[name]?.takeIf { it.isNotBlank() && !it.equals(name, ignoreCase = true) },
            )
        }
    }

    private fun parseMiningLaserSize(name: String, blueprintId: String): Int? {
        val haystack = "$name $blueprintId"
        Regex("""(?i)(?:^|[_\-\s])s([0-9])(?:$|[_\-\s])""")
            .find(haystack)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?.let { return it }
        return when {
            name.contains("MHV", ignoreCase = true) -> 0
            name.contains("MH1", ignoreCase = true) || name.contains(" I ", ignoreCase = true) -> 1
            name.contains("MH2", ignoreCase = true) || name.contains(" II ", ignoreCase = true) -> 2
            else -> null
        }
    }

    private fun resolvePrimaryImageUrl(u: JsonObject?): String? = u?.let(::resolvePrimaryImageUrlFromUex)

    private fun resolveBackupImageUrl(u: JsonObject?): String? = u?.let(::resolveBackupImageUrlFromUex)

    private fun applyShipSlotFallback(shipId: String, slots: List<ShipSlot>): Pair<List<ShipSlot>, Boolean> {
        val normalizedSlots = normalizeKnownShipSlots(shipId, normalizeMiningSlots(shipId, slots))
        var patched = normalizedSlots != slots
        fun hasType(type: String): Boolean = normalizedSlots.any { it.types.contains(type) }
        fun hasMiningSlot(): Boolean = normalizedSlots.any { slot ->
            slot.types.any { it == "UtilityTurret" || it == "ToolArm" } &&
                slot.key.contains("mining", ignoreCase = true)
        }
        val needsCorePatch = !hasType("PowerPlant") || !hasType("Cooler") || !hasType("Shield")

        val fallback = buildList {
            if (!hasMiningSlot()) {
                when (shipId) {
                    "misc_prospector" -> add(ShipSlot("fallback_mining_laser", 1, 1, listOf("UtilityTurret")))
                    "drak_golem" -> add(ShipSlot("fallback_mining_laser", 1, 1, listOf("UtilityTurret")))
                }
            }
            if (!needsCorePatch) return@buildList
            when (shipId) {
                "rsi_zeus_es" -> addAll(listOf(
                ShipSlot("fallback_power_plant_1", 2, 2, listOf("PowerPlant")),
                ShipSlot("fallback_power_plant_2", 2, 2, listOf("PowerPlant")),
                ShipSlot("fallback_cooler_1", 2, 2, listOf("Cooler")),
                ShipSlot("fallback_cooler_2", 2, 2, listOf("Cooler")),
                ShipSlot("fallback_shield_1", 2, 2, listOf("Shield")),
                ShipSlot("fallback_shield_2", 2, 2, listOf("Shield")),
                ShipSlot("fallback_shield_3", 2, 2, listOf("Shield")),
                ShipSlot("fallback_shield_4", 2, 2, listOf("Shield")),
                ShipSlot("fallback_quantum", 2, 2, listOf("QuantumDrive")),
                ShipSlot("fallback_radar", 3, 3, listOf("Radar")),
                ShipSlot("fallback_weapon_left", 4, 4, listOf("WeaponGun")),
                ShipSlot("fallback_weapon_right", 4, 4, listOf("WeaponGun")),
                ShipSlot("fallback_missile_1", 2, 2, listOf("MissileLauncher")),
                ShipSlot("fallback_missile_2", 2, 2, listOf("MissileLauncher")),
                ShipSlot("fallback_missile_3", 2, 2, listOf("MissileLauncher")),
                ShipSlot("fallback_missile_4", 2, 2, listOf("MissileLauncher")),
                ShipSlot("fallback_missile_5", 2, 2, listOf("MissileLauncher")),
                ShipSlot("fallback_missile_6", 2, 2, listOf("MissileLauncher")),
                ShipSlot("fallback_missile_7", 2, 2, listOf("MissileLauncher")),
                ShipSlot("fallback_missile_8", 2, 2, listOf("MissileLauncher")),
                ShipSlot("fallback_turret", 3, 3, listOf("Turret")),
                ))
                "rsi_polaris" -> addAll(listOf(
                ShipSlot("fallback_power_plant", 4, 4, listOf("PowerPlant")),
                ShipSlot("fallback_cooler", 4, 4, listOf("Cooler")),
                ShipSlot("fallback_shield", 4, 4, listOf("Shield")),
                ShipSlot("fallback_quantum", 3, 3, listOf("QuantumDrive")),
                ShipSlot("fallback_radar", 4, 4, listOf("Radar")),
                ))
            }
        }
        if (fallback.isEmpty()) return normalizedSlots to patched

        val merged = normalizedSlots.toMutableList()
        val existedTypes = normalizedSlots.flatMap { it.types }.toSet()
        val existedKeys = normalizedSlots.map { it.key }.toSet()
        fallback.forEach { slot ->
            val shouldAppend = slot.types.any { it !in existedTypes }
            if (slot.key !in existedKeys && (shouldAppend ||
                    slot.key.startsWith("fallback_mining_") ||
                    slot.key.startsWith("fallback_missile_") ||
                    slot.key.startsWith("fallback_weapon_")
                )) {
                merged += slot
                patched = true
            }
        }
        return merged to patched
    }

    private fun normalizeMiningSlots(shipId: String, slots: List<ShipSlot>): List<ShipSlot> {
        val miningSize = when (shipId) {
            "argo_mole" -> 2
            "grin_roc", "grin_roc_ds" -> 0
            else -> return slots
        }
        return slots.map { slot ->
            val isMiningSlot = slot.key.contains("mining", ignoreCase = true) &&
                slot.types.any { it == "UtilityTurret" || it == "ToolArm" }
            if (isMiningSlot) slot.copy(minSize = miningSize, maxSize = miningSize) else slot
        }
    }

    private fun normalizeKnownShipSlots(shipId: String, slots: List<ShipSlot>): List<ShipSlot> {
        if (shipId != "orig_m80") return slots
        val filtered = slots.filterNot { slot ->
            slot.key == "hardpoint_power_plant" ||
                slot.key == "hardpoint_shield_generator_left" ||
                slot.key == "hardpoint_shield_generator_right" ||
                slot.key == "hardpoint_quantum_drive" ||
                slot.key == "hardpoint_weapon_frontleft" ||
                slot.key == "hardpoint_weapon_frontright" ||
                slot.key == "hardpoint_weapon_rearleft" ||
                slot.key == "hardpoint_weapon_rearright"
        }
        val fixedCoreSlots = listOf(
            ShipSlot("hardpoint_powerplant_left", 2, 2, listOf("PowerPlant")),
            ShipSlot("hardpoint_powerplant_right", 2, 2, listOf("PowerPlant")),
            ShipSlot("hardpoint_shield_generator_left", 2, 2, listOf("Shield")),
            ShipSlot("hardpoint_shield_generator_right", 2, 2, listOf("Shield")),
            ShipSlot("hardpoint_quantum_drive", 2, 2, listOf("QuantumDrive")),
            ShipSlot("hardpoint_weapon_frontleft", 5, 5, listOf("WeaponGun")),
            ShipSlot("hardpoint_weapon_frontright", 5, 5, listOf("WeaponGun")),
            ShipSlot("hardpoint_weapon_rearleft", 4, 4, listOf("WeaponGun")),
            ShipSlot("hardpoint_weapon_rearright", 4, 4, listOf("WeaponGun")),
        )
        val existingKeys = filtered.map { it.key }.toSet()
        return filtered + fixedCoreSlots.filter { it.key !in existingKeys }
    }

    companion object {
        fun isSelectableComponent(vehicleName: String?): Boolean =
            vehicleName.isNullOrBlank() || vehicleName.equals("null", ignoreCase = true)

        fun mergeRsiPayload(ships: List<ShipCard>, json: String?): List<ShipCard> =
            mergeRsiShipCatalog(ships, json?.let(::objectFrom))

        fun uexOnlyPayload(json: String, zhName: String?): ShipCard? = createUexOnlyShipCard(objectFrom(json), zhName)

        /**
         * RSI sometimes publishes the final model designation before the other packaged
         * ship sources do. Keep the richer UEX/Erkul card, but adopt the unambiguous RSI
         * name and price so both the ship picker and the global entity index can find it.
         */
        internal fun mergeRsiShipCatalog(
            ships: List<ShipCard>,
            rsiRoot: JsonObject?,
        ): List<ShipCard> {
            val prices = rsiRoot?.optJSONArray("ships") ?: return ships
            val merged = ships.toMutableList()
            for (i in 0 until prices.size) {
                val price = prices.optJSONObject(i) ?: continue
                val officialName = cleanUexString(price, "name") ?: continue
                val matches = merged.indices.filter { index ->
                    catalogNamesMatch(officialName, merged[index].name) ||
                        catalogNamesMatch(officialName, merged[index].id)
                }
                // A suffix such as "Hornet" can describe several variants. Only merge
                // when the packaged catalog identifies exactly one existing card.
                if (matches.size != 1) continue
                val index = matches.single()
                val existing = merged[index]
                merged[index] = existing.copy(
                    name = officialName,
                    salePriceCents = price.optInt("sale_price_cents")
                        .takeIf { it > 0 }
                        ?: existing.salePriceCents,
                )
            }
            return merged
        }

        private fun catalogNamesMatch(left: String, right: String): Boolean {
            val a = normalizeCatalogName(left)
            val b = normalizeCatalogName(right)
            if (a.isBlank() || b.isBlank()) return false
            if (a == b) return true
            if (minOf(a.length, b.length) < 5) return false
            return a.endsWith(" $b") || b.endsWith(" $a")
        }

        private fun normalizeCatalogName(value: String): String =
            value.lowercase()
                .replace(Regex("""[^a-z0-9]+"""), " ")
                .trim()

        internal fun createUexOnlyShipCard(u: JsonObject, zhName: String?): ShipCard? {
            val name = cleanUexString(u, "name") ?: return null
            val id = cleanUexString(u, "slug")
                ?: name.lowercase().replace(Regex("""[^a-z0-9]+"""), "-").trim('-')
            if (id.isBlank()) return null
            return ShipCard(
                manufacturer = cleanUexString(u, "company"),
                length = axis(u, "length"),
                beam = axis(u, "width"),
                height = axis(u, "height"),
                id = id,
                name = name,
                uexId = u.optInt("id").takeIf { it > 0 },
                imageUrl = resolvePrimaryImageUrlFromUex(u),
                backupImageUrl = resolveBackupImageUrlFromUex(u),
                size = resolveSizeFromUex(u),
                crew = crewFromUex(u),
                cargo = cargoFromUex(u),
                salePriceCents = u.optInt("sale_price_cents").takeIf { it > 0 },
                officialUrl = cleanUexString(u, "url_store"),
                enginePortCount = 0,
                engineSizeScore = 0,
                slots = emptyList(),
                slotPatched = false,
                zhName = zhName?.takeIf { it.isNotBlank() && !it.equals(name, ignoreCase = true) },
            )
        }

        private fun crewFromUex(u: JsonObject): String? = cleanUexString(u, "crew")?.takeIf { text ->
            text.split(',').all { part ->
                part.trim().toDoubleOrNull()?.let { it.isFinite() && it > 0 } == true
            }
        }

        private fun cargoFromUex(u: JsonObject): String? = cleanUexString(u, "scu")?.takeIf {
            it.toDoubleOrNull()?.let { number -> number.isFinite() && number > 0 } == true
        }?.let { "$it SCU" }

        private fun axis(u: JsonObject?, name: String): Double? =
            u?.optJSONObject("size")?.optDouble(name, 0.0)?.takeIf { it.isFinite() && it > 0 }

        private fun resolveSizeFromUex(u: JsonObject): String? {
            val sizeObj = u.optJSONObject("size") ?: return null
            val l = sizeObj.optInt("length", 0)
            val w = sizeObj.optInt("width", 0)
            val h = sizeObj.optInt("height", 0)
            return if (l > 0 && w > 0 && h > 0) "${l}/${w}/${h}m" else null
        }

        private fun resolvePrimaryImageUrlFromUex(u: JsonObject): String? {
            val raw = cleanUexString(u, "url_photos") ?: return cleanUexString(u, "url_photo")
            val firstGallery = galleryAt(raw, 0, excludeNullText = true)
            return firstGallery ?: cleanUexString(u, "url_photo")
        }

        private fun resolveBackupImageUrlFromUex(u: JsonObject): String? {
            val direct = cleanUexString(u, "url_photo")
            val raw = cleanUexString(u, "url_photos") ?: return direct
            val primary = galleryAt(raw, 0, excludeNullText = true) ?: direct
            // Gallery entries commonly share one RSI media host. Keep the supplied
            // independent photo reachable when that entire source is unavailable.
            if (direct != null && direct != primary) return direct
            val secondGallery = galleryAt(raw, 1, excludeNullText = true)
            return secondGallery ?: direct
        }

        private fun cleanUexString(u: JsonObject, key: String): String? =
            u.optString(key)
                .trim()
                .takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
    }
}
