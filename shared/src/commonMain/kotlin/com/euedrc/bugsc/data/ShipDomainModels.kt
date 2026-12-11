package com.euedrc.bugsc.data

/** Shared, source-neutral ship model. Monetary store values are always in cents. */
data class ShipRecord(
    val identity: ShipIdentity,
    val commerce: ShipCommerce? = null,
    val dimensions: ShipDimensions? = null,
    val durability: ShipDurability? = null,
    val flight: ShipFlight? = null,
    val insurance: ShipInsurance? = null,
    val protection: ShipProtection? = null,
    val crossSection: ShipCrossSection? = null,
    val combat: ShipCombatOverview? = null,
    val equipmentSummary: List<ShipEquipmentSummary> = emptyList(),
    val loadout: ShipLoadoutDefinition = ShipLoadoutDefinition(),
    val source: ShipDataSource,
    val gameVersion: String? = null,
    val localSupplemented: Boolean = false,
    val onlineFetchedAtMillis: Long? = null,
)

data class ShipIdentity(
    val id: String,
    val name: String,
    val nameCn: String? = null,
    val manufacturer: String? = null,
    val role: String? = null,
    val imageUrl: String? = null,
    val backupImageUrl: String? = null,
    val officialUrl: String? = null,
    val crew: String? = null,
    val cargoScu: Double? = null,
)

data class ShipCommerce(
    val storePriceCents: Long? = null,
    val ccuPriceCents: Long? = null,
    val currentWarbondPriceCents: Long? = null,
    val historicalWarbondPriceCents: Long? = null,
    val ccuPurchasable: Boolean? = null,
    val uecPrice: Long? = null,
    val uecPurchasable: Boolean? = null,
    val uecPurchaseLocations: List<String> = emptyList(),
    val rentalPrice: Long? = null,
    val rentable: Boolean? = null,
    val rentalLocations: List<String> = emptyList(),
    val delivered: Boolean? = null,
    val loanVehicles: List<String> = emptyList(),
)

data class ShipDimensions(val length: Double? = null, val beam: Double? = null, val height: Double? = null)
data class ShipDurability(
    val bodyHp: Double? = null,
    val armorHp: Double? = null,
    val hydrogenFuelScu: Double? = null,
    val quantumFuelScu: Double? = null,
)

data class ShipFlight(
    val scmSpeed: Double? = null,
    val navSpeed: Double? = null,
    val forwardBoost: Double? = null,
    val reverseBoost: Double? = null,
    val pitch: ShipFlightAxis? = null,
    val roll: ShipFlightAxis? = null,
    val yaw: ShipFlightAxis? = null,
)

data class ShipFlightAxis(val default: Double? = null, val boost: Double? = null)
data class ShipInsurance(
    val manufacturerClaimTimeSeconds: Double? = null,
    val manufacturerClaimCostUec: Long? = null,
    val insuredClaimTimeSeconds: Double? = null,
)

/** Flexible percentage maps keep the client compatible with newly added upstream damage channels. */
data class ShipProtection(
    val armorLayer: Map<String, Double> = emptyMap(),
    val body: Map<String, Double> = emptyMap(),
    val signalMultipliers: Map<String, Double> = emptyMap(),
)

data class ShipCrossSection(
    val mode: String? = null,
    val x: Double? = null,
    val y: Double? = null,
    val z: Double? = null,
)

data class ShipCombatOverview(
    val missileTotalDamage: Double? = null,
    val pdcDps: Double? = null,
    val weaponCapacitor: Double? = null,
)

/** Original-equipment rows embedded in a ship detail; full component details remain lazy. */
data class ShipEquipmentSummary(
    val category: String,
    val itemId: String? = null,
    val itemType: String,
    val name: String,
    val nameCn: String? = null,
    val size: Int? = null,
    val count: Int = 1,
)

enum class ShipDataSource { LOCAL, ONLINE, CACHED_ONLINE, LOCAL_FALLBACK }

data class ShipLoadoutDefinition(
    val slots: List<ShipSlotDefinition> = emptyList(),
    val defaultComponents: Map<String, String> = emptyMap(),
    val components: List<ShipComponentDefinition> = emptyList(),
)

data class ShipSlotDefinition(
    val key: String,
    val portName: String,
    val parentKey: String? = null,
    val itemType: String,
    val size: Int? = null,
    val minSize: Int? = size,
    val maxSize: Int? = size,
    val count: Int = 1,
    val locked: Boolean = false,
    val controlledBy: String? = null,
    val defaultComponentId: String? = null,
    val compatibleTypes: List<String> = listOf(itemType),
    val children: List<ShipSlotDefinition> = emptyList(),
)

/** Lightweight component data is sufficient for the first loadout screen. */
data class ShipComponentDefinition(
    val id: String,
    val name: String,
    val nameCn: String? = null,
    val resource: String,
    val type: String,
    val size: Int? = null,
    val grade: String? = null,
    val manufacturer: String? = null,
    val powerValue: Double? = null,
    val health: Double? = null,
    val priceUec: Long? = null,
    val purchaseLocations: List<String> = emptyList(),
    val source: ShipDataSource,
    val gameVersion: String? = null,
    val detailLoaded: Boolean = false,
)
