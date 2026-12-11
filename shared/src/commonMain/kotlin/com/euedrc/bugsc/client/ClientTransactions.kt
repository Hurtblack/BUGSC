package com.euedrc.bugsc.client

import com.euedrc.bugsc.scm.ScmClientSession

/** Public provider contract. Decimal text preserves values across the JVM/Native boundary. */
data class ClientTradeOffer(val orderNumber: String, val itemName: String, val maxQuantity: Int, val unitPrice: String)
data class ClientTransactionAddress(val id: Long, val parentId: Long, val name: String)
data class ClientTransactionDraft(val orderNumber: String, val number: Int, val locationId: Long, val shippingFee: String, val deliveryMethod: Int = 0)
data class ClientTransactionRecord(
    val transactionNumber: String,
    val orderOwnerId: Long = 0, val orderOwnerName: String = "", val orderOwnerAvatar: String = "", val orderOwnerMobile: String = "",
    val tradingerId: Long = 0, val tradingerName: String = "", val tradingerAvatar: String = "", val tradingerMobile: String = "",
    val creatorStatus: Int = 0, val creatorType: Int = -1, val itemsName: String = "", val thumbnailUrl: String = "",
    val number: Int = 0, val remainingQuantity: Int = 0, val amount: String = "", val transactionStatus: Int = 0,
    val deliveryStatus: Int = -1, val locationName: String = "", val transactionLocationName: String = "",
    val deliveryMethod: Int = 0, val shippingFee: String = "", val createTime: String = "", val completionTime: String = "",
    val cancellationTime: String = "", val receiptDeadline: String = "",
)
data class ClientTransactionList(val items: List<ClientTransactionRecord>, val total: Long)
enum class ClientTransactionAction(val deliveryStatus: Int, val label: String) { CANCEL(4, "取消交易"), DELIVER(2, "交付货物") }

/** Implementations authenticate the supplied session and validate permissions server-side. No transport is included here. */
interface ClientTransactionService {
    val available: Boolean
    suspend fun media(session: ScmClientSession, url: String): ByteArray? = null
    suspend fun page(session: ScmClientSession, pageNo: Int, status: Int?): ClientTransactionList
    suspend fun get(session: ScmClientSession, transactionNumber: String): ClientTransactionRecord?
    suspend fun updateStatus(session: ScmClientSession, transactionNumber: String, deliveryStatus: Int)
    suspend fun addressList(session: ScmClientSession): List<ClientTransactionAddress>
    suspend fun checkOngoing(session: ScmClientSession, orderNumber: String): Boolean
    suspend fun create(session: ScmClientSession, draft: ClientTransactionDraft): String
}

object ClientTransactionRules {
    fun actions(record: ClientTransactionRecord, currentUserId: Long): List<ClientTransactionAction> {
        if (currentUserId <= 0 || record.transactionStatus != 1 || record.creatorType !in 0..1) return emptyList()
        val seller = if (record.creatorType == 1) record.orderOwnerId else record.tradingerId
        val buyer = if (record.creatorType == 1) record.tradingerId else record.orderOwnerId
        return buildList {
            if (record.deliveryStatus == 0 && currentUserId == buyer) add(ClientTransactionAction.CANCEL)
            if (record.deliveryStatus == 1 && currentUserId == seller) add(ClientTransactionAction.DELIVER)
        }
    }

    fun draft(offer: ClientTradeOffer, quantity: String, location: Long?, shippingFee: String, addresses: List<ClientTransactionAddress>): ClientTransactionDraft? {
        val count = quantity.trim().toIntOrNull()?.takeIf { it in 1..offer.maxQuantity } ?: return null
        if (offer.orderNumber.isBlank() || offer.unitPrice.let(::decimalDigits) == null) return null
        val leaf = location?.takeIf { id -> addresses.any { it.id == id && id > 0 } && addresses.none { it.parentId == id } } ?: return null
        val fee = shippingFee.trim().takeIf { decimalDigits(it) != null } ?: return null
        return ClientTransactionDraft(offer.orderNumber, count, leaf, fee)
    }

    /** Nonnegative bounded decimal, including Android-compatible exponent notation; never parsed via Double. */
    private fun decimalDigits(raw: String): Pair<String, Int>? {
        if (raw.length !in 1..512) return null
        val match = Regex("\\+?([0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE]([+-]?[0-9]+))?").matchEntire(raw) ?: return null
        val coefficient = match.groupValues[1]
        val exponent = match.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: if (match.groupValues[2].isEmpty()) 0 else return null
        if (exponent !in -1024..1024) return null
        val scale = coefficient.substringAfter('.', "").length - exponent
        return coefficient.replace(".", "").trimStart('0').ifEmpty { "0" } to scale
    }

    fun total(unitPrice: String, quantity: Int): String? {
        if (quantity <= 0) return null
        val (digits, scale) = decimalDigits(unitPrice) ?: return null
        var carry = 0L
        val reversed = StringBuilder()
        digits.reversed().forEach { ch ->
            val value = (ch - '0').toLong() * quantity + carry
            reversed.append(('0'.code + (value % 10).toInt()).toChar()); carry = value / 10
        }
        while (carry > 0) { reversed.append(('0'.code + (carry % 10).toInt()).toChar()); carry /= 10 }
        val product = reversed.reverse().toString().trimStart('0').ifEmpty { "0" }
        return when {
            scale <= 0 -> product + "0".repeat(-scale)
            else -> product.padStart(scale + 1, '0').let { it.dropLast(scale) + "." + it.takeLast(scale) }
        }
    }
}
