package com.euedrc.bugsc.shipfit

@kotlinx.serialization.Serializable
data class ShipCard(
    val id: String,
    val name: String,
    val uexId: Int?,
    val imageUrl: String?,
    val backupImageUrl: String?,
    val size: String?,
    val crew: String?,
    val cargo: String?,
    val salePriceCents: Int? = null,
    val officialUrl: String?,
    val enginePortCount: Int,
    val engineSizeScore: Int,
    val slots: List<ShipSlot>,
    val slotPatched: Boolean,
    val zhName: String?,
    val manufacturer: String? = null,
    val sizeClass: Int? = null,
    val length: Double? = null,
    val beam: Double? = null,
    val height: Double? = null,
)

@kotlinx.serialization.Serializable
data class ShipSlot(
    val key: String,
    val minSize: Int?,
    val maxSize: Int?,
    val types: List<String>,
)

@kotlinx.serialization.Serializable
data class FitComponent(
    val id: String,
    val name: String,
    val type: String,
    val size: Int?,
    val zhName: String?,
    val powerValue: Double? = null,
)
