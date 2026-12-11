package com.euedrc.bugsc.client

import com.euedrc.bugsc.scm.ScmClientSession
import kotlinx.serialization.json.*

data class ClientWarehouseLocation(
    val id: Long, val name: String, val nameEn: String = "", val locationCode: String = "",
    val systemCode: String = "", val fullPath: String = "", val warehouseEnabled: Boolean = true,
)
data class ClientWarehouseSpace(
    val id: Long, val locationId: Long, val name: String, val description: String = "",
    val isDefault: Boolean = false, val location: ClientWarehouseLocation? = null,
)
data class ClientWarehouseInventoryItem(
    val id: Long, val itemId: Long, val itemName: String, val itemNameEn: String = "", val thumbnailUrl: String = "",
    val quantity: Long, val reservedQuantity: Long = 0, val qualityKey: String = "", val qualityData: String? = null,
    val spaceId: Long, val spaceName: String = "", val location: ClientWarehouseLocation? = null,
)
data class ClientWarehouseInventoryPage(val items: List<ClientWarehouseInventoryItem>, val total: Long)
data class ClientWarehouseItemOption(val id: Long, val name: String, val nameEn: String = "", val thumbnailUrl: String = "")
data class ClientWarehouseSpaceDraft(val locationId: Long?, val name: String, val description: String = "", val isDefault: Boolean = false)
data class ClientWarehouseStockInDraft(val spaceId: Long?, val itemId: Long?, val quantity: Long, val qualityData: String? = null, val note: String = "")
data class ClientWarehouseQualityDraft(val qualityText: String = "", val attributes: String = "")
enum class ClientWarehouseStockOutReason(val apiValue: String, val label: String) {
    PHYSICAL_WITHDRAWAL("PHYSICAL_WITHDRAWAL", "取出使用"), MANUFACTURING_CONSUMPTION("MANUFACTURING_CONSUMPTION", "制造消耗"),
    ACTIVITY_CONSUMPTION("ACTIVITY_CONSUMPTION", "活动消耗"), DISCARDED("DISCARDED", "丢弃 / 删除"),
    DAMAGED_OR_LOST("DAMAGED_OR_LOST", "损坏或遗失"), OTHER("OTHER", "其他"),
}
data class ClientWarehouseStockOutDraft(val quantity: Long, val reason: ClientWarehouseStockOutReason, val note: String = "")
/** Exact decimal text replaces JVM BigDecimal without a Double/Float conversion. */
data class ClientWarehouseSellDraft(val quantity: Long, val unitPrice: String, val expireTimeType: Int = 0, val listed: Boolean = true)
sealed interface ClientWarehouseMutation {
    data class CreateSpace(val draft: ClientWarehouseSpaceDraft) : ClientWarehouseMutation
    data class StockIn(val draft: ClientWarehouseStockInDraft) : ClientWarehouseMutation
    data class StockOut(val item: ClientWarehouseInventoryItem, val draft: ClientWarehouseStockOutDraft) : ClientWarehouseMutation
    data class Sell(val item: ClientWarehouseInventoryItem, val draft: ClientWarehouseSellDraft) : ClientWarehouseMutation
}
data class ClientWarehouseReceipt(val space: ClientWarehouseSpace? = null, val orderId: Long? = null)
enum class ClientWarehouseRejection { UNAVAILABLE, AUTH_REQUIRED, REJECTED, CONFLICT }
sealed interface ClientWarehouseWriteResult {
    data class Confirmed(val receipt: ClientWarehouseReceipt) : ClientWarehouseWriteResult
    data class Rejected(val reason: ClientWarehouseRejection) : ClientWarehouseWriteResult
    data object Unknown : ClientWarehouseWriteResult
}

/** Public typed boundary only. Implementations authenticate the supplied session server-side. */
interface ClientWarehouseService {
    val available: Boolean
    val supportsWrites: Boolean get() = true
    /** Optional public webpage action; never an API address or a private credential-bearing URL. */
    val starMapUrl: String? get() = null
    suspend fun spaces(session: ScmClientSession): List<ClientWarehouseSpace>
    suspend fun locations(session: ScmClientSession, keyword: String = ""): List<ClientWarehouseLocation>
    suspend fun inventory(session: ScmClientSession, pageNo: Int, pageSize: Int = 20, spaceId: Long? = null, keyword: String = ""): ClientWarehouseInventoryPage
    suspend fun searchItems(session: ScmClientSession, keyword: String): List<ClientWarehouseItemOption>
    suspend fun createSpace(session: ScmClientSession, draft: ClientWarehouseSpaceDraft): ClientWarehouseWriteResult
    suspend fun stockIn(session: ScmClientSession, draft: ClientWarehouseStockInDraft, idempotencyKey: String): ClientWarehouseWriteResult
    suspend fun stockOut(session: ScmClientSession, item: ClientWarehouseInventoryItem, draft: ClientWarehouseStockOutDraft, idempotencyKey: String): ClientWarehouseWriteResult
    suspend fun listForSale(session: ScmClientSession, item: ClientWarehouseInventoryItem, draft: ClientWarehouseSellDraft, idempotencyKey: String): ClientWarehouseWriteResult
    /** Optional media bytes remain inside the provider's authenticated/anonymous media policy. */
    suspend fun media(session: ScmClientSession, url: String): ByteArray? = null
}

object ClientWarehouseRules {
    fun available(item: ClientWarehouseInventoryItem): Long =
        if (item.quantity <= 0 || item.reservedQuantity < 0 || item.reservedQuantity >= item.quantity) 0 else item.quantity - item.reservedQuantity
    fun pageCount(total: Long, pageSize: Int = 20): Long {
        require(pageSize > 0)
        return if (total <= 0) 1 else (total - 1) / pageSize + 1
    }
    fun locationLabel(location: ClientWarehouseLocation): String = location.fullPath.ifBlank { location.name }.let {
        if (location.systemCode.isBlank()) it else "$it [${location.systemCode.removePrefix("system:").uppercase()}]"
    }
    fun qualityErrors(draft: ClientWarehouseQualityDraft): List<String> = buildList {
        val raw = draft.qualityText.trim()
        if (raw.isNotBlank() && raw.toIntOrNull()?.let { it in 0..1000 } != true) add("品质必须在 0 到 1000 之间")
        if (draft.attributes.trim().length > 500) add("物品属性最多 500 字")
    }
    fun qualityData(draft: ClientWarehouseQualityDraft): String? {
        require(qualityErrors(draft).isEmpty())
        val quality = draft.qualityText.trim().takeIf(String::isNotEmpty)?.toIntOrNull()
        val attributes = draft.attributes.trim()
        if (quality == null && attributes.isBlank()) return null
        return buildJsonObject {
            quality?.let { put("type", "material"); put("quality", it) }
            if (attributes.isNotBlank()) put("attributes", attributes)
        }.toString()
    }
    fun validate(mutation: ClientWarehouseMutation): List<String> = buildList {
        fun quantity(quantity: Long, available: Long?, action: String) {
            if (quantity <= 0) add("数量必须大于 0") else if (available != null && quantity > available) add("最多可${action} $available")
        }
        when (mutation) {
            is ClientWarehouseMutation.CreateSpace -> {
                if (mutation.draft.locationId?.let { it > 0 } != true) add("请选择仓储地点")
                if (mutation.draft.name.trim().isEmpty()) add("请输入仓库名称")
            }
            is ClientWarehouseMutation.StockIn -> {
                if (mutation.draft.spaceId?.let { it > 0 } != true) add("请选择仓库空间")
                if (mutation.draft.itemId?.let { it > 0 } != true) add("请从搜索结果选择物品")
                quantity(mutation.draft.quantity, null, "入库")
            }
            is ClientWarehouseMutation.StockOut -> {
                quantity(mutation.draft.quantity, available(mutation.item), "出库")
                if (mutation.draft.reason == ClientWarehouseStockOutReason.OTHER && mutation.draft.note.isBlank()) add("选择“其他”时必须填写备注")
            }
            is ClientWarehouseMutation.Sell -> {
                quantity(mutation.draft.quantity, available(mutation.item), "上架")
                if (!positiveDecimal(mutation.draft.unitPrice)) add("单价必须为有效正数")
                if (mutation.draft.expireTimeType !in 0..2) add("有效期必须为7天、14天或永久")
            }
        }
    }
    fun positiveDecimal(raw: String): Boolean {
        val text = raw.trim()
        if (text.length !in 1..512) return false
        val match = Regex("\\+?([0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE]([+-]?[0-9]+))?").matchEntire(text) ?: return false
        val exponentText = match.groupValues[2]
        val exponent = if (exponentText.isBlank()) 0 else exponentText.toIntOrNull() ?: return false
        return exponent in -1024..1024 && match.groupValues[1].any { it in '1'..'9' }
    }
}
