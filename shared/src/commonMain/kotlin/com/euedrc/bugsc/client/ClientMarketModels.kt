package com.euedrc.bugsc.client

import com.euedrc.bugsc.scm.ScmClientSession

enum class ClientMarketType(val label: String) { BUY("求购"), SELL("出售") }
enum class ClientMarketVisibility(val label: String) { HIDDEN("下架"), VISIBLE("上架") }
enum class ClientMarketExpiry(val label: String) { SEVEN_DAYS("7 天"), FOURTEEN_DAYS("14 天"), PERMANENT("永久") }

data class ClientMarketItem(
    val id: Long,
    val name: String,
    val nameEn: String = "",
    val thumbnailUrl: String = "",
    val thumbnailUrlHd: String = "",
)

data class ClientMarketOrderItem(
    val itemId: String,
    val name: String,
    val quantity: Int,
    val unitPrice: String,
    val quality: Int? = null,
    val thumbnailUrl: String = "",
    val thumbnailUrlHd: String = "",
)

/** Prices are exact source decimal strings, never binary floating-point amounts. */
data class ClientMarketOrder(
    val orderNumber: String,
    val creatorType: ClientMarketType,
    val itemName: String,
    val remainingQuantity: Int,
    val unitPrice: String,
    val visibility: ClientMarketVisibility,
    val creatorId: Long? = null,
    val nickname: String = "",
    val avatar: String = "",
    val point: Int? = null,
    val creatorStatus: Int? = null,
    val locationName: String = "",
    val locationUrl: String = "",
    val tradeDays: String = "",
    val tradeStartTime: String = "",
    val tradeEndTime: String = "",
    val createTime: String = "",
    val expireTime: String = "",
    val remark: String = "",
    val items: List<ClientMarketOrderItem> = emptyList(),
)

data class ClientMarketListRequest(
    val creatorType: ClientMarketType? = ClientMarketType.SELL,
    val page: Int = 1,
    val pageSize: Int = 10,
    val keyword: String = "",
)
data class ClientMarketOrderPage(val items: List<ClientMarketOrder>, val total: Long)
data class ClientMarketLocation(val id: Long, val parentId: Long, val name: String)
data class ClientMarketImageStatus(val itemId: Long, val status: Int?, val rejectReason: String = "")
/** Local in-memory attachment budget; this is not a claim about an upstream upload limit. */
const val CLIENT_MARKET_IMAGE_MAX_BYTES = 8 * 1024 * 1024
data class ClientMarketImage(val bytes: ByteArray, val mimeType: String, val fileName: String = "item-image")

data class ClientMarketItemDraft(val item: ClientMarketItem, val quantityText: String = "1", val priceText: String = "", val qualityText: String = "")
data class ClientMarketPublishDraft(
    val creatorType: ClientMarketType = ClientMarketType.SELL,
    val locationId: Long? = null,
    val visibility: ClientMarketVisibility = ClientMarketVisibility.VISIBLE,
    val expiry: ClientMarketExpiry = ClientMarketExpiry.SEVEN_DAYS,
    val items: List<ClientMarketItemDraft> = emptyList(),
)
data class ClientMarketPublishItem(val item: ClientMarketItem, val quantity: Int, val unitPrice: String, val quality: Int?)
data class ClientMarketPublishValue(
    val creatorType: ClientMarketType,
    val locationId: Long,
    val visibility: ClientMarketVisibility,
    val expiry: ClientMarketExpiry,
    val items: List<ClientMarketPublishItem>,
) {
    val manifestTitle: String? get() = if (items.size > 1) "${items.first().item.name} 等 ${items.size} 件".take(50) else null
}
data class ClientMarketValidation(val value: ClientMarketPublishValue?, val errors: List<String>)

sealed interface ClientMarketMutation {
    /** A provider may need item-list creation followed by order creation. Partial/unknown results MUST NOT be replayed. */
    data class Create(val value: ClientMarketPublishValue) : ClientMarketMutation
    data class Update(
        val orderNumber: String, val unitPrice: String, val remainingQuantity: Int,
        val visibility: ClientMarketVisibility, val expiry: ClientMarketExpiry, val quality: Int?,
    ) : ClientMarketMutation
    data class SetStatus(val orderNumber: String, val visibility: ClientMarketVisibility) : ClientMarketMutation
    data class QuantityAdd(val orderNumber: String) : ClientMarketMutation
    data class Delete(val orderNumber: String) : ClientMarketMutation
    data class Upload(val itemId: Long, val image: ClientMarketImage) : ClientMarketMutation
}
data class ClientMarketReceipt(val orderNumber: String? = null, val createdId: Long? = null)
enum class ClientMarketFailure { UNAVAILABLE, AUTH_REQUIRED, NOT_FOUND, REJECTED, INVALID_RESPONSE, UNKNOWN_RESULT }
sealed interface ClientMarketResult<out T> {
    data class Success<T>(val value: T) : ClientMarketResult<T>
    data class Failure(val reason: ClientMarketFailure) : ClientMarketResult<Nothing>
}

/** Public host injection boundary. No HTTP endpoints, account storage or private protocol is defined here. */
interface ClientMarketService {
    val available: Boolean
    val allowedImageMimeTypes: Set<String> get() = setOf("image/jpeg", "image/png", "image/webp")
    suspend fun page(session: ScmClientSession?, request: ClientMarketListRequest): ClientMarketResult<ClientMarketOrderPage> = ClientMarketResult.Failure(ClientMarketFailure.UNAVAILABLE)
    suspend fun detail(session: ScmClientSession?, orderNumber: String): ClientMarketResult<ClientMarketOrder> = ClientMarketResult.Failure(ClientMarketFailure.UNAVAILABLE)
    suspend fun ownOrders(session: ScmClientSession?, request: ClientMarketListRequest): ClientMarketResult<ClientMarketOrderPage> = ClientMarketResult.Failure(ClientMarketFailure.UNAVAILABLE)
    suspend fun searchItems(session: ScmClientSession?, keyword: String): ClientMarketResult<List<ClientMarketItem>> = ClientMarketResult.Failure(ClientMarketFailure.UNAVAILABLE)
    suspend fun locations(session: ScmClientSession?): ClientMarketResult<List<ClientMarketLocation>> = ClientMarketResult.Failure(ClientMarketFailure.UNAVAILABLE)
    suspend fun imageStatus(session: ScmClientSession?, itemId: Long): ClientMarketResult<ClientMarketImageStatus?> = ClientMarketResult.Failure(ClientMarketFailure.UNAVAILABLE)
    suspend fun media(session: ScmClientSession?, url: String): ClientMarketResult<ByteArray> = ClientMarketResult.Failure(ClientMarketFailure.UNAVAILABLE)
    suspend fun mutate(session: ScmClientSession?, mutation: ClientMarketMutation): ClientMarketResult<ClientMarketReceipt> = ClientMarketResult.Failure(ClientMarketFailure.UNAVAILABLE)
}

object ClientMarketRules {
    private val decimal = Regex("[+]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?")
    fun positiveDecimal(raw: String): Boolean {
        val text = raw.trim()
        if (!decimal.matches(text)) return false
        val exponentIndex = text.indexOfFirst { it == 'e' || it == 'E' }
        val mantissa = if (exponentIndex < 0) text else text.substring(0, exponentIndex)
        if (mantissa.none { it in '1'..'9' }) return false
        val exponent = if (exponentIndex < 0) 0L else text.substring(exponentIndex + 1).toLongOrNull() ?: return false
        val decimalIndex = mantissa.indexOf('.')
        val fractionDigits = if (decimalIndex < 0) 0L else (mantissa.length - decimalIndex - 1).toLong()
        // Match Android BigDecimal's signed Int scale without rounding through Double.
        // Compare before subtracting, so even a Long-sized exponent cannot overflow.
        return exponent >= fractionDigits - Int.MAX_VALUE.toLong() &&
            exponent <= fractionDigits - Int.MIN_VALUE.toLong()
    }
    fun isLeaf(id: Long, locations: List<ClientMarketLocation>): Boolean =
        id > 0 && locations.any { it.id == id } && locations.none { it.parentId == id }

    fun validatePublish(draft: ClientMarketPublishDraft): ClientMarketValidation {
        val errors = mutableListOf<String>()
        if (draft.locationId == null || draft.locationId <= 0) errors += "请选择交易地点"
        if (draft.items.isEmpty()) errors += "请至少添加一个物品"
        if (draft.items.map { it.item.id }.distinct().size != draft.items.size) errors += "同一物品不能重复添加"
        val values = draft.items.mapIndexedNotNull { index, item ->
            val quantity = item.quantityText.trim().toIntOrNull()
            val price = item.priceText.trim()
            val qualityText = item.qualityText.trim()
            val quality = qualityText.takeIf(String::isNotEmpty)?.toIntOrNull()
            val previousErrors = errors.size
            if (item.item.id <= 0) errors += "第${index + 1}项物品标识无效"
            if (quantity == null || quantity <= 0) errors += "第${index + 1}项数量必须为正整数"
            if (!positiveDecimal(price)) errors += "第${index + 1}项单价必须为有效正数"
            if (qualityText.isNotEmpty() && (quality == null || quality !in 0..1000)) errors += "第${index + 1}项品质必须在0到1000之间"
            if (errors.size != previousErrors) null else ClientMarketPublishItem(item.item, quantity!!, price, quality)
        }
        if (values.sumOf { it.quantity.toLong() } > Int.MAX_VALUE) errors += "物品总数量过大"
        return ClientMarketValidation(if (errors.isEmpty()) ClientMarketPublishValue(draft.creatorType, draft.locationId!!, draft.visibility, draft.expiry, values) else null, errors)
    }

    fun validateMutation(mutation: ClientMarketMutation): List<String> = buildList {
        fun order(number: String) { if (number.isBlank()) add("挂单编号不可为空") }
        when (mutation) {
            is ClientMarketMutation.Create -> addAll(validatePublish(ClientMarketPublishDraft(
                mutation.value.creatorType, mutation.value.locationId, mutation.value.visibility, mutation.value.expiry,
                mutation.value.items.map { ClientMarketItemDraft(it.item, it.quantity.toString(), it.unitPrice, it.quality?.toString().orEmpty()) },
            )).errors)
            is ClientMarketMutation.Update -> {
                order(mutation.orderNumber)
                if (!positiveDecimal(mutation.unitPrice)) add("请输入有效正单价")
                if (mutation.remainingQuantity <= 0) add("数量必须大于0")
                if (mutation.quality != null && mutation.quality !in 0..1000) add("品质必须在0到1000之间")
            }
            is ClientMarketMutation.SetStatus -> order(mutation.orderNumber)
            is ClientMarketMutation.QuantityAdd -> order(mutation.orderNumber)
            is ClientMarketMutation.Delete -> order(mutation.orderNumber)
            is ClientMarketMutation.Upload -> {
                if (mutation.itemId <= 0) add("物品标识无效")
                if (mutation.image.bytes.isEmpty() || mutation.image.bytes.size > CLIENT_MARKET_IMAGE_MAX_BYTES) add("图片为空或超过8MiB")
                if (mutation.image.mimeType !in setOf("image/jpeg", "image/png", "image/webp")) add("只支持JPG、PNG、WebP")
                if (mutation.image.fileName.any { it.isISOControl() || it == '/' || it == '\\' }) add("图片名称无效")
            }
        }
    }
}
