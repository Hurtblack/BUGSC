package com.euedrc.bugsc.data

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal

data class WarehouseLocation(
    val id: Long,
    val name: String,
    val nameEn: String = "",
    val locationCode: String = "",
    val systemCode: String = "",
    val fullPath: String = "",
    val warehouseEnabled: Boolean = true,
)

data class WarehouseSpace(
    val id: Long,
    val locationId: Long,
    val name: String,
    val description: String = "",
    val isDefault: Boolean = false,
    val location: WarehouseLocation? = null,
)

data class WarehouseInventoryItem(
    val id: Long,
    val itemId: Long,
    val itemName: String,
    val itemNameEn: String = "",
    val thumbnailUrl: String = "",
    val quantity: Long,
    val reservedQuantity: Long = 0,
    val qualityKey: String = "",
    val qualityData: String? = null,
    val spaceId: Long,
    val spaceName: String = "",
    val location: WarehouseLocation? = null,
)

data class WarehouseInventoryPage(
    val items: List<WarehouseInventoryItem>,
    val total: Long,
)

data class WarehouseItemOption(
    val id: Long,
    val name: String,
    val nameEn: String = "",
    val thumbnailUrl: String = "",
)

data class WarehouseStockInDraft(
    val spaceId: Long?,
    val itemId: Long?,
    val quantity: Long,
    val qualityData: String? = null,
    val note: String = "",
)

data class WarehouseQualityDraft(
    val qualityText: String = "",
    val attributes: String = "",
)

data class WarehouseQualityValidation(
    val qualityError: String? = null,
    val attributesError: String? = null,
) {
    val isValid: Boolean get() = qualityError == null && attributesError == null
}

fun WarehouseQualityDraft.validate(): WarehouseQualityValidation {
    val rawQuality = qualityText.trim()
    val quality = rawQuality.takeIf(String::isNotBlank)?.toIntOrNull()
    return WarehouseQualityValidation(
        qualityError = when {
            rawQuality.isBlank() -> null
            quality == null || quality !in 0..1000 -> "品质必须在 0 到 1000 之间"
            else -> null
        },
        attributesError = if (attributes.trim().length > 500) "物品属性最多 500 字" else null,
    )
}

fun WarehouseQualityDraft.toQualityData(): String? {
    val quality = qualityText.trim().takeIf(String::isNotBlank)?.toIntOrNull()
    val attributeText = attributes.trim()
    if (quality == null && attributeText.isBlank()) return null
    return JSONObject()
        .apply {
            quality?.let {
                put("type", "material")
                put("quality", it)
            }
            attributeText.takeIf(String::isNotBlank)?.let { put("attributes", it) }
        }
        .toString()
}

enum class WarehouseStockOutReason(val apiValue: String, val label: String) {
    PHYSICAL_WITHDRAWAL("PHYSICAL_WITHDRAWAL", "取出使用"),
    MANUFACTURING_CONSUMPTION("MANUFACTURING_CONSUMPTION", "制造消耗"),
    ACTIVITY_CONSUMPTION("ACTIVITY_CONSUMPTION", "活动消耗"),
    DISCARDED("DISCARDED", "丢弃 / 删除"),
    DAMAGED_OR_LOST("DAMAGED_OR_LOST", "损坏或遗失"),
    OTHER("OTHER", "其他"),
}

data class WarehouseStockOutDraft(
    val quantity: Long,
    val reason: WarehouseStockOutReason,
    val note: String = "",
)

data class WarehouseSellDraft(
    val quantity: Long,
    val unitPrice: BigDecimal,
    val expireTimeType: Int = 0,
    val listed: Boolean = true,
)

/** Builds the current website's single-item currency sell body before reserve-node binding is appended. */
fun WarehouseSellDraft.toOrderJson(item: WarehouseInventoryItem, locationId: Long): JSONObject {
    val orderItem = JSONObject()
        .put("itemId", item.itemId.toString())
        .put("quantity", 1)
        .put("price", unitPrice)
        .apply { item.qualityData?.takeIf(String::isNotBlank)?.let { put("qualityData", it) } }
    return JSONObject()
        .put("creatorType", 1)
        .put("locationId", locationId)
        .put("remainingQuantity", quantity)
        .put("status", if (listed) 1 else 0)
        .put("expireTimeType", expireTimeType)
        .put("items", JSONArray().put(orderItem))
}

data class WarehouseItemActionValidation(
    val quantityError: String? = null,
    val priceError: String? = null,
    val noteError: String? = null,
) {
    val isValid: Boolean get() = quantityError == null && priceError == null && noteError == null
}

fun WarehouseStockOutDraft.validate(available: Long): WarehouseItemActionValidation = WarehouseItemActionValidation(
    quantityError = when {
        quantity <= 0 -> "数量必须大于 0"
        quantity > available -> "最多可出库 $available"
        else -> null
    },
    noteError = if (reason == WarehouseStockOutReason.OTHER && note.isBlank()) "选择“其他”时必须填写备注" else null,
)

fun WarehouseSellDraft.validate(available: Long): WarehouseItemActionValidation = WarehouseItemActionValidation(
    quantityError = when {
        quantity <= 0 -> "数量必须大于 0"
        quantity > available -> "最多可上架 $available"
        else -> null
    },
    priceError = if (unitPrice <= BigDecimal.ZERO) "单价必须大于 0" else null,
)

data class WarehouseStockInValidation(
    val spaceError: String? = null,
    val itemError: String? = null,
    val quantityError: String? = null,
) {
    val isValid: Boolean get() = spaceError == null && itemError == null && quantityError == null
}

fun WarehouseStockInDraft.validate(): WarehouseStockInValidation = WarehouseStockInValidation(
    spaceError = if (spaceId == null || spaceId <= 0) "请选择仓库空间" else null,
    itemError = if (itemId == null || itemId <= 0) "请从搜索结果选择物品" else null,
    quantityError = if (quantity <= 0) "数量必须大于 0" else null,
)

data class WarehouseSpaceDraft(
    val locationId: Long?,
    val name: String,
    val description: String = "",
    val isDefault: Boolean = false,
)

data class WarehouseSpaceValidation(
    val locationError: String? = null,
    val nameError: String? = null,
) {
    val isValid: Boolean get() = locationError == null && nameError == null
}

fun WarehouseSpaceDraft.validate(): WarehouseSpaceValidation = WarehouseSpaceValidation(
    locationError = if (locationId == null || locationId <= 0) "请选择仓储地点" else null,
    nameError = if (name.trim().isEmpty()) "请输入仓库名称" else null,
)

/** Builds the current SCM personal-space create payload without leaking endpoint details. */
fun WarehouseSpaceDraft.toCreateJson(): JSONObject = JSONObject()
    .put("locationId", locationId)
    .put("name", name.trim())
    .apply { description.trim().takeIf(String::isNotBlank)?.let { put("description", it) } }
    .apply { if (isDefault) put("isDefault", true) }

interface WarehouseDataSource {
    val isAvailable: Boolean
    suspend fun spaces(): List<WarehouseSpace>
    suspend fun locations(keyword: String = ""): List<WarehouseLocation>
    suspend fun inventory(
        pageNo: Int,
        pageSize: Int = 20,
        spaceId: Long? = null,
        keyword: String = "",
    ): WarehouseInventoryPage
    suspend fun searchItems(keyword: String): List<WarehouseItemOption>
    suspend fun createSpace(draft: WarehouseSpaceDraft): WarehouseSpace?
    suspend fun stockIn(draft: WarehouseStockInDraft, idempotencyKey: String)
    suspend fun stockOut(item: WarehouseInventoryItem, draft: WarehouseStockOutDraft, idempotencyKey: String)
    suspend fun listForSale(item: WarehouseInventoryItem, draft: WarehouseSellDraft, idempotencyKey: String): Long
}

/** Tolerant parser for the current SCM warehouse envelopes. Kept public for fixture regression tests. */
object WarehouseJson {
    fun userOrderMode(root: JSONObject): Int = root.optJSONObject("data")?.optInt("orderMode", -1) ?: -1

    fun supportsSellReserve(root: JSONObject): Boolean {
        val data = root.optJSONObject("data") ?: return false
        if (!data.optBoolean("supported")) return false
        val modes = data.optJSONArray("supportedModes") ?: return true
        return modes.length() == 0 || (0 until modes.length()).any { modes.optString(it) == "SELL_RESERVE" }
    }

    fun spaces(root: JSONObject): List<WarehouseSpace> = dataArray(root).objects().map(::space)

    fun locations(root: JSONObject): List<WarehouseLocation> {
        val data = root.opt("data")
        val array = when (data) {
            is JSONArray -> data
            is JSONObject -> data.optJSONArray("list") ?: JSONArray()
            else -> JSONArray()
        }
        return array.objects().map(::location)
    }

    fun inventory(root: JSONObject): WarehouseInventoryPage {
        val data = root.optJSONObject("data") ?: JSONObject()
        return WarehouseInventoryPage(
            items = data.optJSONArray("list").objects().map(::inventoryItem),
            total = data.optLong("total"),
        )
    }

    fun itemOptions(root: JSONObject): List<WarehouseItemOption> = dataArray(root).objects().mapNotNull { item ->
        val id = item.optLong("id", item.optLong("itemId"))
        val name = item.text("itemName").ifBlank { item.text("name") }
        if (id <= 0 || name.isBlank()) null else WarehouseItemOption(
            id = id,
            name = name,
            nameEn = item.text("itemNameEn").ifBlank { item.text("nameEn") },
            thumbnailUrl = item.text("thumbnailUrlHd").ifBlank { item.text("thumbnailUrl") },
        )
    }

    private fun dataArray(root: JSONObject): JSONArray = when (val data = root.opt("data")) {
        is JSONArray -> data
        is JSONObject -> data.optJSONArray("list") ?: data.optJSONArray("records") ?: JSONArray()
        else -> JSONArray()
    }

    private fun space(item: JSONObject): WarehouseSpace {
        val nestedLocation = item.optJSONObject("location")
        val locationId = item.optLong("locationId", nestedLocation?.optLong("id") ?: 0L)
        val parsedLocation = locationFrom(item, nestedLocation, locationId)
        return WarehouseSpace(
            id = item.optLong("id"),
            locationId = locationId,
            name = item.text("name"),
            description = item.text("description").ifBlank { item.text("desc") },
            isDefault = item.optBoolean("isDefault"),
            location = parsedLocation.takeIf { it.id > 0 || it.name.isNotBlank() },
        )
    }

    private fun inventoryItem(item: JSONObject): WarehouseInventoryItem {
        val nestedSpace = item.optJSONObject("space")
        val nestedLocation = item.optJSONObject("location") ?: nestedSpace?.optJSONObject("location")
        val locationId = item.optLong(
            "locationId",
            nestedLocation?.optLong("id") ?: nestedSpace?.optLong("locationId") ?: 0L,
        )
        val rawQuality = item.opt("qualityData")
        return WarehouseInventoryItem(
            id = item.optLong("id", item.optLong("nodeId")),
            itemId = item.optLong("itemId"),
            itemName = item.text("itemName").ifBlank { item.text("displayName") },
            itemNameEn = item.text("itemNameEn"),
            thumbnailUrl = item.text("thumbnailUrlHd").ifBlank { item.text("thumbnailUrl") },
            quantity = item.optLong("quantity", item.optLong("onHandQuantity")),
            reservedQuantity = item.optLong("reservedQuantity"),
            qualityKey = item.text("qualityKey"),
            qualityData = when (rawQuality) {
                null, JSONObject.NULL -> null
                is JSONObject -> rawQuality.toString()
                else -> rawQuality.toString().takeIf(String::isNotBlank)
            },
            spaceId = item.optLong("spaceId", nestedSpace?.optLong("id") ?: 0L),
            spaceName = item.text("spaceName").ifBlank { nestedSpace?.text("name").orEmpty() },
            location = locationFrom(item, nestedLocation, locationId).takeIf { it.id > 0 || it.name.isNotBlank() },
        )
    }

    private fun location(item: JSONObject) = locationFrom(item, item, item.optLong("id"))

    private fun locationFrom(owner: JSONObject, nested: JSONObject?, id: Long): WarehouseLocation {
        val source = nested ?: owner
        return WarehouseLocation(
            id = id,
            name = owner.text("locationName").ifBlank { source.text("name") },
            nameEn = owner.text("locationNameEn").ifBlank { source.text("nameEn") },
            locationCode = owner.text("locationCode").ifBlank { source.text("locationCode") },
            systemCode = owner.text("systemCode").ifBlank { source.text("systemCode") },
            fullPath = owner.text("locationFullPath").ifBlank {
                owner.text("fullPath").ifBlank { source.text("fullPath") }
            },
            warehouseEnabled = if (source.has("warehouseEnabled")) source.optBoolean("warehouseEnabled") else true,
        )
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)

    private fun JSONObject.text(key: String): String = if (isNull(key)) "" else optString(key)
}
