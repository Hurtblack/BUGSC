package com.euedrc.bugsc.client

import androidx.compose.runtime.*
import com.euedrc.bugsc.scm.ScmClientSession
import kotlinx.coroutines.*

internal data class ClientTransactionState(
    val rows: List<ClientTransactionRecord> = emptyList(), val total: Long = 0, val page: Int = 0,
    val filter: Int? = null, val detail: ClientTransactionRecord? = null, val detailId: String? = null,
    val busy: Boolean = false, val message: String? = null, val needsVerification: Boolean = false,
    val addresses: List<ClientTransactionAddress> = emptyList(), val createdId: String? = null,
)
internal class ClientTransactionReview internal constructor(
    internal val number: String, internal val action: ClientTransactionAction, internal val revision: Long,
)
internal class ClientTradeReview internal constructor(internal val draft: ClientTransactionDraft, internal val revision: Long)

/** Process memory only: navigating away cannot erase an operation with an unknown outcome. */
private object TransactionUncertainty {
    class Lease { var inFlight = true }
    private class Entry(val service: ClientTransactionService, val userId: Long, val targets: MutableMap<String, Lease> = mutableMapOf())
    private val entries = mutableListOf<Entry>()
    private fun entry(service: ClientTransactionService?, session: ScmClientSession) = entries.firstOrNull { it.service === service && it.userId == session.userId }
    fun has(service: ClientTransactionService?, session: ScmClientSession) = entry(service, session)?.targets?.isNotEmpty() == true
    fun begin(service: ClientTransactionService, session: ScmClientSession, target: String): Lease? {
        val value = entry(service, session) ?: Entry(service, session.userId).also(entries::add)
        if (value.targets.isNotEmpty()) return null
        return Lease().also { value.targets[target] = it }
    }
    fun marker(service: ClientTransactionService?, session: ScmClientSession, target: String): Lease? =
        entry(service, session)?.targets?.get(target)?.takeUnless { it.inFlight }
    fun read(service: ClientTransactionService?, session: ScmClientSession, target: String, expected: Lease?) {
        val targets = entry(service, session)?.targets ?: return
        if (expected != null && targets[target] === expected && !expected.inFlight) targets.remove(target)
    }
    fun clear(service: ClientTransactionService?, session: ScmClientSession) { entries.removeAll { it.service === service && it.userId == session.userId } }
    fun known(service: ClientTransactionService?, session: ScmClientSession, target: String) { entry(service, session)?.targets?.remove(target) }
}
internal fun clearClientTransactionMemory(service: ClientTransactionService?, session: ScmClientSession) = TransactionUncertainty.clear(service, session)

/** Page-owned state: cancellation and confirmation never outlive the authenticated page. */
internal class ClientTransactionOwner(
    private val scope: CoroutineScope, private val service: ClientTransactionService?, private val session: ScmClientSession,
) {
    var state by mutableStateOf(ClientTransactionState(needsVerification = TransactionUncertainty.has(service, session))); private set
    private var operation: Job? = null
    private var revision = 0L
    private var alive = true
    private val unregister = ClientBusinessOwners.register(service, ::dispose)
    private var review: ClientTransactionReview? = null
    private var tradeReview: ClientTradeReview? = null
    private val enabled get() = alive && service?.available == true && session.isLoggedIn && session.userId > 0 && ClientBusinessOwners.isAllowed(service, session)
    private fun run(write: Boolean = false, writeTarget: String? = null, block: suspend (Long) -> Unit) {
        if (!enabled || state.busy) return
        val lease = if (writeTarget != null) TransactionUncertainty.begin(service!!, session, writeTarget) ?: return else null
        val generation = ++revision; review = null; tradeReview = null
        state = state.copy(busy = true, message = null)
        operation = scope.launch {
            try { block(generation) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { if (current(generation)) state = state.copy(
                message = if (write) "提交结果未确认，请先刷新核对，勿重复提交" else "交易读取失败，保留已有数据，请重试",
                needsVerification = write || state.needsVerification,
            ) }
            finally { if (current(generation)) state = state.copy(busy = false) }
        }
        if (lease != null) operation!!.invokeOnCompletion { lease.inFlight = false }
    }
    private fun current(generation: Long) = enabled && generation == revision
    fun refresh(filter: Int? = state.filter, append: Boolean = false) = run {
        require(filter == null || filter in 1..3)
        val page = if (append && filter == state.filter) state.page + 1 else 1
        val result = service!!.page(session, page, filter)
        require(result.total >= 0 && result.items.all { it.transactionNumber.isNotBlank() })
        if (current(it)) state = state.copy(rows = (if (page > 1) state.rows + result.items else result.items).distinctBy { row -> row.transactionNumber },
            total = result.total, page = page, filter = filter, message = if (result.items.isEmpty()) "没有匹配的交易" else "已读取交易")
    }
    fun open(number: String) = run {
        require(number.isNotBlank())
        val marker = TransactionUncertainty.marker(service, session, "transaction:$number")
        val record = service!!.get(session, number)
        require(record == null || record.transactionNumber == number)
        if (current(it)) {
            TransactionUncertainty.read(service, session, "transaction:$number", marker)
            state = state.copy(detail = record, detailId = number, needsVerification = TransactionUncertainty.has(service, session),
                message = if (record == null) "未找到该交易" else "已核对交易详情")
        }
    }
    fun back() { if (!state.busy) { review = null; tradeReview = null; revision++; state = state.copy(detail = null, detailId = null, message = null) } }
    fun review(action: ClientTransactionAction): ClientTransactionReview? {
        val record = state.detail ?: return null
        if (!enabled || state.busy || state.needsVerification || TransactionUncertainty.has(service, session) || action !in ClientTransactionRules.actions(record, session.userId)) return null
        return ClientTransactionReview(record.transactionNumber, action, revision).also { review = it }
    }
    fun confirm(ticket: ClientTransactionReview) {
        if (ticket !== review || ticket.revision != revision || state.needsVerification || state.busy || TransactionUncertainty.has(service, session)) return
        val record = state.detail ?: return
        if (ticket.number != record.transactionNumber || ticket.action !in ClientTransactionRules.actions(record, session.userId)) return
        review = null
        run(write = true, writeTarget = "transaction:${ticket.number}") { generation ->
            service!!.updateStatus(session, ticket.number, ticket.action.deliveryStatus)
            if (current(generation)) state = state.copy(needsVerification = true, message = "已提交，请刷新核对最新交易状态")
        }
    }
    fun loadTrade() = run { generation ->
        val addresses = service!!.addressList(session)
        require(addresses.map { it.id }.distinct().size == addresses.size)
        if (current(generation)) state = state.copy(addresses = addresses)
    }
    fun verifyTrade(offer: ClientTradeOffer) = run { generation ->
        val marker = TransactionUncertainty.marker(service, session, "order:${offer.orderNumber}")
        val ongoing = service!!.checkOngoing(session, offer.orderNumber)
        if (current(generation)) {
            if (!ongoing) TransactionUncertainty.read(service, session, "order:${offer.orderNumber}", marker)
            state = state.copy(needsVerification = TransactionUncertainty.has(service, session),
                message = if (ongoing) "已有进行中的交易，请到我的交易核对" else "未发现进行中的交易，请确认最新挂单数量后重新核对输入")
        }
    }
    fun reviewTrade(offer: ClientTradeOffer, quantity: String, location: Long?, shippingFee: String): ClientTradeReview? {
        if (!enabled || state.busy || state.needsVerification || TransactionUncertainty.has(service, session)) return null
        val draft = ClientTransactionRules.draft(offer, quantity, location, shippingFee, state.addresses) ?: return null
        return ClientTradeReview(draft, revision).also { tradeReview = it }
    }
    fun confirmTrade(ticket: ClientTradeReview) {
        if (tradeReview !== ticket || ticket.revision != revision || state.needsVerification || state.busy || TransactionUncertainty.has(service, session)) return
        tradeReview = null
        run(write = true, writeTarget = "order:${ticket.draft.orderNumber}") { generation ->
            var submitted = false
            try {
                if (service!!.checkOngoing(session, ticket.draft.orderNumber)) {
                    if (current(generation)) {
                        TransactionUncertainty.known(service, session, "order:${ticket.draft.orderNumber}")
                        state = state.copy(needsVerification = false, message = "该挂单已有进行中的交易，请到我的交易核对")
                    }
                } else {
                    submitted = true
                    val id = service.create(session, ticket.draft)
                    require(id.isNotBlank() && id.length <= 512 && id.none(Char::isISOControl))
                    if (current(generation)) {
                        TransactionUncertainty.known(service, session, "order:${ticket.draft.orderNumber}")
                        state = state.copy(createdId = id, needsVerification = true, message = "交易已创建，请到我的交易核对")
                    }
                }
            } catch (error: Exception) {
                if (!submitted && current(generation)) TransactionUncertainty.known(service, session, "order:${ticket.draft.orderNumber}")
                throw error
            }
        }
    }
    fun dispose() { alive = false; unregister(); revision++; review = null; tradeReview = null; operation?.cancel(); state = ClientTransactionState() }
}
