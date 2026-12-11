package com.euedrc.bugsc.shipfit

import com.euedrc.bugsc.data.ShipCommerce
import com.euedrc.bugsc.data.ShipComponentDefinition
import com.euedrc.bugsc.data.ShipDataSource
import com.euedrc.bugsc.data.ShipDimensions
import com.euedrc.bugsc.data.ShipIdentity
import com.euedrc.bugsc.data.ShipLoadoutDefinition
import com.euedrc.bugsc.data.ShipRecord
import com.euedrc.bugsc.data.ShipSlotDefinition

fun ShipCard.toShipRecord(source: ShipDataSource = ShipDataSource.LOCAL): ShipRecord = ShipRecord(
    identity = ShipIdentity(
        id = id,
        name = name,
        nameCn = zhName,
        manufacturer = manufacturer,
        imageUrl = imageUrl,
        backupImageUrl = backupImageUrl,
        officialUrl = officialUrl,
        crew = crew,
        cargoScu = cargo?.substringBefore(' ')?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 },
    ),
    commerce = salePriceCents?.let { ShipCommerce(storePriceCents = it.toLong()) },
    dimensions = if (listOf(length, beam, height).any { it != null }) ShipDimensions(length, beam, height) else size?.removeSuffix("m")?.split('/')?.let { parts ->
        ShipDimensions(
            length = parts.getOrNull(0)?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 },
            beam = parts.getOrNull(1)?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 },
            height = parts.getOrNull(2)?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 },
        )
    },
    loadout = ShipLoadoutDefinition(
        slots = slots.map { slot ->
            ShipSlotDefinition(
                key = slot.key,
                portName = slot.key,
                itemType = slot.types.firstOrNull().orEmpty(),
                minSize = slot.minSize,
                maxSize = slot.maxSize,
                compatibleTypes = slot.types,
            )
        },
    ),
    source = source,
)

fun ShipRecord.toShipCard(): ShipCard = ShipCard(
    id = identity.id,
    name = identity.name,
    uexId = null,
    imageUrl = identity.imageUrl,
    backupImageUrl = identity.backupImageUrl,
    size = dimensions?.let { d ->
        listOf(d.length, d.beam, d.height).takeIf { values -> values.all { it != null } }
            ?.joinToString("/") { numberText(requireNotNull(it)) }
            ?.plus("m")
    },
    crew = identity.crew,
    cargo = identity.cargoScu?.let { "${numberText(it)} SCU" },
    salePriceCents = commerce?.storePriceCents?.takeIf { it <= Int.MAX_VALUE }?.toInt(),
    officialUrl = identity.officialUrl,
    enginePortCount = 0,
    engineSizeScore = 0,
    slots = loadout.slots.flattenSlots().map { it.toLegacySlot() },
    slotPatched = false,
    zhName = identity.nameCn,
    manufacturer = identity.manufacturer,
    length = dimensions?.length,
    beam = dimensions?.beam,
    height = dimensions?.height,
)

fun ShipSlotDefinition.toLegacySlot(): ShipSlot = ShipSlot(
    key = key,
    minSize = minSize ?: size,
    maxSize = maxSize ?: size,
    types = compatibleTypes.ifEmpty { listOf(itemType) },
)

fun ShipComponentDefinition.toFitComponent(): FitComponent = FitComponent(
    id = id,
    name = name,
    type = type,
    size = size,
    zhName = nameCn,
    powerValue = powerValue,
)

fun List<ShipSlotDefinition>.flattenSlots(): List<ShipSlotDefinition> = flatMap { slot ->
    listOf(slot) + slot.children.flattenSlots()
}

private fun numberText(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
