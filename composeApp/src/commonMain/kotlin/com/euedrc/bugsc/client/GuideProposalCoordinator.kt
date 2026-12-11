package com.euedrc.bugsc.client

import androidx.compose.runtime.*
import com.euedrc.bugsc.scm.ScmClientSession
import kotlinx.coroutines.*

internal sealed interface GuideActionOutcome {
    class Confirmed(val text: String) : GuideActionOutcome
    class Rejected(val text: String) : GuideActionOutcome
    class Unknown(val text: String = "提交结果未确认，请进入对应业务页刷新核对，勿重复提交") : GuideActionOutcome
}
internal class GuidePreparedAction internal constructor(
    internal val proposal: GuideProposal, internal val commitAction: () -> Job?,
    val preview: String,
)

/** The existing business owners alone validate and submit. UI tickets are single-use. */
internal class GuideProposalCoordinator(
    private val scope: CoroutineScope, private val services: ClientOnlineServices, private val session: () -> ScmClientSession,
) {
    var outcome by mutableStateOf<GuideActionOutcome?>(null); private set
    private var prepared: GuidePreparedAction? = null
    private var alive = true
    private val releases = listOf(services.market, services.warehouse, services.scm.workflows).map { ClientBusinessOwners.register(it, ::close) }
    private var closeOwner: () -> Unit = {}
    private fun current(proposal: GuideProposal) = alive && proposal.session == session() && proposal.session.isLoggedIn &&
        ClientBusinessOwners.isAllowed(when (proposal) { is GuideProposal.Market -> services.market; is GuideProposal.Warehouse -> services.warehouse; is GuideProposal.SignIn -> services.scm.workflows }, proposal.session)
    suspend fun prepare(proposal: GuideProposal): GuidePreparedAction? {
        if (!current(proposal)) return null
        prepared = null; closeOwner(); closeOwner = {}; outcome = null
        try {
            val action: () -> Job?
            val preview: String
            when (proposal) {
                is GuideProposal.Market -> {
                    val api = services.market?.takeIf { it.available } ?: return null
                    val owner = ClientMarketOwner(scope, api, proposal.session, onWriteResult = { actual ->
                        if (current(proposal)) outcome = when (actual) {
                            is ClientMarketResult.Success -> GuideActionOutcome.Confirmed("市场操作已由供应方确认；回执挂单 ${actual.value.orderNumber ?: "未提供编号"}；创建ID ${actual.value.createdId ?: "未提供"}")
                            is ClientMarketResult.Failure -> if (actual.reason == ClientMarketFailure.UNKNOWN_RESULT) GuideActionOutcome.Unknown() else GuideActionOutcome.Rejected("市场操作未成功：${marketFailureMessage(actual.reason)}")
                        }
                    })
                    closeOwner = owner::close
                    when (val mutation = proposal.mutation) {
                        is ClientMarketMutation.Create -> owner.loadLocations()?.join()
                        else -> {
                            val number = when (mutation) { is ClientMarketMutation.Update -> mutation.orderNumber; is ClientMarketMutation.SetStatus -> mutation.orderNumber; is ClientMarketMutation.QuantityAdd -> mutation.orderNumber; is ClientMarketMutation.Delete -> mutation.orderNumber; else -> return null }
                            val detail = api.detail(proposal.session, number)
                            currentCoroutineContext().ensureActive(); if (!current(proposal)) return null
                            val record = (detail as? ClientMarketResult.Success)?.value
                            if (record != null && record.creatorId == proposal.session.userId) owner.openOrder(record)
                            else owner.refreshOwn()?.join()
                        }
                    }
                    currentCoroutineContext().ensureActive(); if (!current(proposal) || !owner.prepare(proposal.mutation)) return null
                    val review = owner.pending ?: return null
                    preview = marketPreview(proposal.mutation)
                    action = { owner.confirm(review) }
                }
                is GuideProposal.Warehouse -> {
                    val api = services.warehouse?.takeIf { it.available && it.supportsWrites } ?: return null
                    val owner = ClientWarehouseOwner(scope, api, proposal.session,
                        writeGate = ApplicationWarehouse.gateForSession(api, proposal.session), onWriteResult = { actual ->
                            if (current(proposal)) outcome = when (actual) {
                                is ClientWarehouseWriteResult.Confirmed -> GuideActionOutcome.Confirmed("仓库操作已由供应方确认；空间ID ${actual.receipt.space?.id ?: "未提供"}；挂单ID ${actual.receipt.orderId ?: "未提供"}。请刷新库存核对")
                                is ClientWarehouseWriteResult.Rejected -> GuideActionOutcome.Rejected("仓库操作未成功：${actual.reason}")
                                ClientWarehouseWriteResult.Unknown -> GuideActionOutcome.Unknown()
                            }
                        })
                    closeOwner = owner::retire
                    owner.refresh()?.join()
                    when (val mutation = proposal.mutation) {
                        is ClientWarehouseMutation.CreateSpace -> owner.loadLocations("")?.join()
                        is ClientWarehouseMutation.StockIn -> owner.searchItems(mutation.draft.itemId.toString())?.join()
                        is ClientWarehouseMutation.StockOut -> owner.searchInventory(1, mutation.item.spaceId, mutation.item.itemName)?.join()
                        is ClientWarehouseMutation.Sell -> owner.searchInventory(1, mutation.item.spaceId, mutation.item.itemName)?.join()
                    }
                    currentCoroutineContext().ensureActive(); if (!current(proposal)) return null
                    val ticket = owner.review(proposal.mutation) ?: return null
                    preview = warehousePreview(ticket.mutation)
                    action = { owner.confirm(ticket) }
                }
                is GuideProposal.SignIn -> {
                    val api = services.scm.workflows?.takeIf { it.available } ?: return null
                    val owner = ClientScmWorkflowOwner(scope, api, proposal.session, ClientScmWorkflowRoute.PROFILE, onSignInResult = { actual ->
                        if (current(proposal)) outcome = if (actual.success) GuideActionOutcome.Confirmed("SCM供应方已确认本次签到成功") else if (actual.code == -1) GuideActionOutcome.Unknown("签到结果未确认，请进入SCM资料刷新签到状态后再决定；没有自动重试") else GuideActionOutcome.Rejected("本次签到未成功（${actual.code}）")
                    })
                    closeOwner = owner::close
                    preview = "对当前SCM账号执行每日签到。不会自动重试；结果不明确时须先核对。"
                    action = owner::signIn
                }
            }
            return GuidePreparedAction(proposal, action, preview).also { prepared = it }
        } catch (cancel: CancellationException) { closeOwner(); throw cancel }
        catch (_: Exception) { closeOwner(); return null }
    }
    fun commit(ticket: GuidePreparedAction): Job? {
        if (prepared !== ticket || !current(ticket.proposal)) return null
        prepared = null
        return ticket.commitAction()
    }
    fun close() {
        if (!alive) return
        alive = false; prepared = null; closeOwner(); releases.forEach { it() }
    }
}

private fun marketPreview(mutation: ClientMarketMutation): String = when (mutation) {
    is ClientMarketMutation.Create -> "${mutation.value.creatorType.label}；地点ID ${mutation.value.locationId}；${mutation.value.visibility.label}；${mutation.value.expiry.label}\n" + mutation.value.items.joinToString("\n") { "${it.item.name} (ID ${it.item.id}) ×${it.quantity}；单价 ${it.unitPrice} aUEC；品质 ${it.quality ?: "未指定"}" }
    is ClientMarketMutation.Update -> "编辑挂单 ${mutation.orderNumber}；单价 ${mutation.unitPrice} aUEC；数量 ${mutation.remainingQuantity}；${mutation.visibility.label}；${mutation.expiry.label}；品质 ${mutation.quality ?: "未指定"}"
    is ClientMarketMutation.SetStatus -> "挂单 ${mutation.orderNumber}：${mutation.visibility.label}"
    is ClientMarketMutation.Delete -> "删除挂单 ${mutation.orderNumber}。此操作须明确确认。"
    is ClientMarketMutation.QuantityAdd -> "为挂单 ${mutation.orderNumber} 补数量，使用供应方公开动作。"
    is ClientMarketMutation.Upload -> "不支持由模型上传图片"
}
private fun warehousePreview(mutation: ClientWarehouseMutation): String = when (mutation) {
    is ClientWarehouseMutation.CreateSpace -> "创建空间：${mutation.draft.name}；地点ID ${mutation.draft.locationId}；默认 ${mutation.draft.isDefault}；描述 ${mutation.draft.description}"
    is ClientWarehouseMutation.StockIn -> "入库：空间ID ${mutation.draft.spaceId}；物品ID ${mutation.draft.itemId}；数量 ${mutation.draft.quantity}；品质/属性 ${mutation.draft.qualityData ?: "未指定"}；备注 ${mutation.draft.note}"
    is ClientWarehouseMutation.StockOut -> "出库：${mutation.item.itemName}；库存ID ${mutation.item.id}；空间ID ${mutation.item.spaceId}；数量 ${mutation.draft.quantity}；原因 ${mutation.draft.reason.label}；备注 ${mutation.draft.note}"
    is ClientWarehouseMutation.Sell -> "上架：${mutation.item.itemName}；库存ID ${mutation.item.id}；空间ID ${mutation.item.spaceId}；数量 ${mutation.draft.quantity}；单价 ${mutation.draft.unitPrice}；有效期代码 ${mutation.draft.expireTimeType}；listed ${mutation.draft.listed}"
}
