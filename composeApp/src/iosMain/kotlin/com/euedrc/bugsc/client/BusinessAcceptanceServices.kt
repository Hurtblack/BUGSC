@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class, kotlin.experimental.ExperimentalNativeApi::class)
package com.euedrc.bugsc.client

import com.euedrc.bugsc.data.*
import com.euedrc.bugsc.scm.*
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSLock
import kotlin.io.encoding.Base64
import kotlin.native.Platform

/** Explicit DEBUG-only, UUID-isolated UIKit fixture. No network or production account is used. */
fun businessAcceptanceServices(): ClientOnlineServices? {
    if (!Platform.isDebugBinary) return null
    val environment = NSProcessInfo.processInfo.environment
    if (environment["SCMOBIGLAS_TEST_BUSINESS_FIXTURE"] != "1" || environment["SCMOBIGLAS_TEST_NETWORK_MODE"] != "offline") return null
    val namespace = IosSessionHooks.credentialNamespaceForAcceptance ?: return null
    if (!Regex("[0-9A-Fa-f]{8}(?:-[0-9A-Fa-f]{4}){3}-[0-9A-Fa-f]{12}").matches(namespace)) return null
    return BusinessFixtureRegistry.services.getOrPut(namespace) { BusinessFixture().services }
}

private object BusinessFixtureRegistry { val services = mutableMapOf<String, ClientOnlineServices>() }
private class BusinessFixture {
    private val image = Base64.decode("iVBORw0KGgoAAAANSUhEUgAAAEAAAAAwCAYAAAChS3wfAAAAZklEQVR42u3aIQ4AIAgFUA7mYb2pJpuBoOm/v7ERSC+xQa3wFIDTzBFVAAAAAAAAAAAAAH4DXNfPh/MAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAIcRAAAAAAAAAAAAAF0A3+Kh2dgO3DZXm2hHAAAAAElFTkSuQmCC")
    private var events = mutableMapOf<String, Int>()
    private val eventLock = NSLock()
    private fun event(name: String) {
        eventLock.lock()
        val count = try { ((events[name] ?: 0) + 1).also { events[name] = it } } finally { eventLock.unlock() }
        IosSessionHooks.businessAcceptanceEvent?.invoke(name, count)
    }
    private fun fixtureSession(email: String) = ScmClientSession(email, "synthetic-business-session", userId = 7)
    private fun media(url: String) = image.takeIf { url.startsWith("https://fixture.invalid/") }
    private var signedToday = false
    private val workflows = object : ClientScmWorkflows {
        override val available = true
        override suspend fun media(session: ScmClientSession, url: String) = media(url)
        override suspend fun captchaRequired(email: String) = true
        override suspend fun captcha() = ClientScmCaptcha("fixture-challenge", Base64.encode(image), listOf("测试"), 64, 48)
        override suspend fun verifyCaptcha(challengeId: String, points: List<ClientScmCaptchaPoint>): ClientScmVerification =
            if (challengeId == "fixture-challenge" && points.size == 1) ClientScmVerification.Verified("synthetic-proof") else ClientScmVerification.Rejected()
        override suspend fun login(session: ScmClientSession, email: String, password: String, code: String?, verification: String?): ScmLoginOutcome {
            event("workflow-login")
            return if (verification == "synthetic-proof") ScmLoginOutcome.Success("", fixtureSession(email)) else ScmLoginOutcome.NeedCaptcha("")
        }
        override suspend fun sendEmailCode(email: String, purpose: ClientScmMailPurpose, verification: String) = ClientScmWorkflowResult(verification == "synthetic-proof")
        override suspend fun register(email: String, password: String, code: String, verification: String?): ClientScmRegistration { event("workflow-register"); return ClientScmRegistration.Created(fixtureSession(email)) }
        override suspend fun resetPassword(email: String, code: String, newPassword: String) = ClientScmWorkflowResult(true).also { event("workflow-reset") }
        override suspend fun changePassword(session: ScmClientSession, oldPassword: String, newPassword: String) = ClientScmWorkflowResult(true).also { event("workflow-password") }
        override suspend fun profile(session: ScmClientSession) = ClientScmProfile(session.userId, "测试夹具·SCM公民", "https://fixture.invalid/avatar.png", session.email,
            organization = "Fixture fleet", reputationPoint = 123, orderLimit = 5, groups = listOf("测试组"))
        override suspend fun signInSummary(session: ScmClientSession) = ClientScmSignInSummary(if (signedToday) 10 else 9, 3, signedToday)
        override suspend fun signIn(session: ScmClientSession) = ClientScmWorkflowResult(true).also { signedToday = true; event("workflow-signin") }
        override suspend fun logout(session: ScmClientSession) = ClientScmWorkflowResult(true).also { event("workflow-logout") }
    }
    private var marketOrder = ClientMarketOrder("fixture-order-1", ClientMarketType.SELL, "测试夹具·市场钛", 5, "9007199254740993.29", ClientMarketVisibility.VISIBLE,
        creatorId = 8, nickname = "测试夹具·交易者", avatar = "https://fixture.invalid/avatar.png", locationName = "测试夹具·地点",
        items = listOf(ClientMarketOrderItem("1", "测试夹具·市场钛", 5, "9007199254740993.29", thumbnailUrl = "https://fixture.invalid/item.png")))
    private var ownOrder = marketOrder.copy(orderNumber = "fixture-own-1", itemName = "测试夹具·我的挂单", creatorId = 7, unitPrice = "12.50")
    private val market = object : ClientMarketService {
        override val available = true
        override suspend fun page(session: ScmClientSession?, request: ClientMarketListRequest) = ClientMarketResult.Success(ClientMarketOrderPage(listOf(marketOrder), 1))
        override suspend fun detail(session: ScmClientSession?, orderNumber: String) = ClientMarketResult.Success(if (orderNumber == ownOrder.orderNumber) ownOrder else marketOrder)
        override suspend fun ownOrders(session: ScmClientSession?, request: ClientMarketListRequest) = ClientMarketResult.Success(ClientMarketOrderPage(listOf(ownOrder), 1))
        override suspend fun searchItems(session: ScmClientSession?, keyword: String) = ClientMarketResult.Success(listOf(ClientMarketItem(1, "测试夹具·市场钛")))
        override suspend fun locations(session: ScmClientSession?) = ClientMarketResult.Success(listOf(ClientMarketLocation(1, 0, "测试夹具·地点")))
        override suspend fun media(session: ScmClientSession?, url: String): ClientMarketResult<ByteArray> = media(url)?.let { ClientMarketResult.Success(it) } ?: ClientMarketResult.Failure(ClientMarketFailure.UNAVAILABLE)
        override suspend fun imageStatus(session: ScmClientSession?, itemId: Long) = ClientMarketResult.Success<ClientMarketImageStatus?>(null)
        override suspend fun mutate(session: ScmClientSession?, mutation: ClientMarketMutation): ClientMarketResult<ClientMarketReceipt> {
            event("market-write")
            if (mutation is ClientMarketMutation.SetStatus) ownOrder = ownOrder.copy(visibility = mutation.visibility)
            return ClientMarketResult.Success(ClientMarketReceipt(orderNumber = "fixture-order-created"))
        }
    }
    private val warehouseLocation = ClientWarehouseLocation(1, "测试夹具·仓储地点", systemCode = "stanton")
    private var stock = ClientWarehouseInventoryItem(1, 1, "测试夹具·库存钛", thumbnailUrl = "https://fixture.invalid/item.png", quantity = 9007199254740993L,
        reservedQuantity = 1, spaceId = 1, spaceName = "测试夹具·仓库", location = warehouseLocation)
    private val warehouse = object : ClientWarehouseService {
        override val available = true
        override suspend fun spaces(session: ScmClientSession) = listOf(ClientWarehouseSpace(1, 1, "测试夹具·仓库", location = warehouseLocation))
        override suspend fun locations(session: ScmClientSession, keyword: String) = listOf(warehouseLocation)
        override suspend fun inventory(session: ScmClientSession, pageNo: Int, pageSize: Int, spaceId: Long?, keyword: String) = ClientWarehouseInventoryPage(listOf(stock), 1)
        override suspend fun searchItems(session: ScmClientSession, keyword: String) = listOf(ClientWarehouseItemOption(1, "测试夹具·库存钛"))
        override suspend fun createSpace(session: ScmClientSession, draft: ClientWarehouseSpaceDraft): ClientWarehouseWriteResult { event("warehouse-create"); return ClientWarehouseWriteResult.Confirmed(ClientWarehouseReceipt(ClientWarehouseSpace(2, 1, draft.name))) }
        override suspend fun stockIn(session: ScmClientSession, draft: ClientWarehouseStockInDraft, idempotencyKey: String): ClientWarehouseWriteResult { event("warehouse-in"); return ClientWarehouseWriteResult.Confirmed(ClientWarehouseReceipt()) }
        override suspend fun stockOut(session: ScmClientSession, item: ClientWarehouseInventoryItem, draft: ClientWarehouseStockOutDraft, idempotencyKey: String): ClientWarehouseWriteResult { event("warehouse-out"); stock = stock.copy(quantity = stock.quantity - draft.quantity); return ClientWarehouseWriteResult.Confirmed(ClientWarehouseReceipt()) }
        override suspend fun listForSale(session: ScmClientSession, item: ClientWarehouseInventoryItem, draft: ClientWarehouseSellDraft, idempotencyKey: String): ClientWarehouseWriteResult { event("warehouse-sale"); return ClientWarehouseWriteResult.Confirmed(ClientWarehouseReceipt(orderId = 1)) }
        override suspend fun media(session: ScmClientSession, url: String) = media(url)
    }
    private var transaction = ClientTransactionRecord("fixture-transaction-1", orderOwnerId = 8, orderOwnerName = "测试夹具·卖家", tradingerId = 7,
        creatorType = 1, itemsName = "测试夹具·交易钛", thumbnailUrl = "https://fixture.invalid/item.png", number = 2, amount = "18014398509481986.58",
        transactionStatus = 1, deliveryStatus = 0, shippingFee = "0.10")
    private val transactions = object : ClientTransactionService {
        override val available = true
        override suspend fun media(session: ScmClientSession, url: String) = media(url)
        override suspend fun page(session: ScmClientSession, pageNo: Int, status: Int?) = ClientTransactionList(listOf(transaction), 1)
        override suspend fun get(session: ScmClientSession, transactionNumber: String) = transaction.takeIf { it.transactionNumber == transactionNumber }
        override suspend fun updateStatus(session: ScmClientSession, transactionNumber: String, deliveryStatus: Int) { event("transaction-update"); transaction = transaction.copy(deliveryStatus = deliveryStatus) }
        override suspend fun addressList(session: ScmClientSession) = listOf(ClientTransactionAddress(1, 0, "测试夹具·收货地点"))
        override suspend fun checkOngoing(session: ScmClientSession, orderNumber: String) = false
        override suspend fun create(session: ScmClientSession, draft: ClientTransactionDraft): String { event("transaction-create"); return "fixture-created-transaction" }
    }
    private var messages = listOf(ClientChatMessage(1, 8, 7, "测试夹具·收到的消息", fromUserName = "测试夹具·联系人"))
    private var unread = 1
    private val chat = object : ClientChatService {
        override val available = true
        override suspend fun media(session: ScmClientSession, url: String) = media(url)
        override suspend fun conversations(session: ScmClientSession) = listOf(ClientChatConversation(1, 8, "测试夹具·联系人", "https://fixture.invalid/avatar.png", messages.last().content, unreadCount = unread))
        override suspend fun conversation(session: ScmClientSession, otherUserId: Long) = ClientChatConversation(1, otherUserId, "测试夹具·联系人")
        override suspend fun history(session: ScmClientSession, otherUserId: Long, beforeId: Long?) = if (beforeId == null) messages else emptyList()
        override suspend fun markRead(session: ScmClientSession, conversationId: Long) { unread = 0; event("chat-read") }
        override suspend fun send(session: ScmClientSession, otherUserId: Long, content: String, clientMessageId: String): ClientChatMessage {
            event("chat-send"); return ClientChatMessage(messages.size + 1L, session.userId, otherUserId, content, clientMessageId = clientMessageId).also { messages = messages + it }
        }
    }
    private val mineralCatalogDocuments = listOf(
        CatalogDocument("mineables", "7b9055e5-6d62-44dd-a725-a31d838301eb", "测试夹具·钛在线资料", "受控接口夹具·矿物",
            nameCn = "钛矿石（粗制·箱装）", nameEn = "Titanium (Ore)",
            facts = listOf(CatalogDocumentFact("验收同身份字段", "仅属于本地钛")),
            sections = listOf(CatalogDocumentSection("受控来源说明", "测试夹具·钛同身份在线补充"))),
        CatalogDocument("mineables", "fixture-unmatched-mineral-2", "测试夹具·不匹配矿物二", "受控接口夹具·矿物",
            nameCn = "测试夹具·不匹配矿物二", nameEn = "Fixture unmatched mineral two",
            facts = listOf(CatalogDocumentFact("夹具隔离字段", "不得附加到本地钛"))),
        CatalogDocument("mineables", "fixture-unmatched-mineral-3", "测试夹具·不匹配矿物三", "受控接口夹具·矿物",
            nameCn = "测试夹具·不匹配矿物三", nameEn = "Fixture unmatched mineral three",
            facts = listOf(CatalogDocumentFact("夹具隔离字段", "不得附加到本地钛"))),
    )
    private val catalog = object : ClientCatalogService {
        override val available = true
        override suspend fun search(resource: String, query: String, limit: Int): CatalogSearchResult {
            event("catalog-search")
            return CatalogSearchResult.Success(if (resource == "mineables") {
                mineralCatalogDocuments.take(limit.coerceIn(0, 3)).map { CatalogHit(it.resource, it.id, it.title, it.nameCn, it.nameEn) }
            } else listOf(CatalogHit(resource, "fixture-$resource", if (resource == "ships") "测试夹具·在线飞船" else "测试夹具·在线资料")))
        }
        override suspend fun catalogDetail(resource: String, id: String): CatalogDocumentResult {
            event("catalog-document")
            if (resource == "mineables") return mineralCatalogDocuments.firstOrNull { it.id == id }
                ?.let { CatalogDocumentResult.Success(it) } ?: CatalogDocumentResult.NotFound
            return CatalogDocumentResult.Success(CatalogDocument(resource, id, "测试夹具·在线资料", "受控接口夹具", facts = listOf(CatalogDocumentFact("来源字段", "完整保留")), sections = listOf(CatalogDocumentSection("来源详情", "这是一段受控目录说明，不能用于证明真实来源已接通。"))))
        }
        override suspend fun shipDetail(id: String): ShipCatalogDetail { event("catalog-detail"); return ShipCatalogDetail.Success(ShipRecord(ShipIdentity(id, "Fixture ship", "测试夹具·在线飞船"), commerce = ShipCommerce(storePriceCents = 6029), source = ShipDataSource.ONLINE)) }
    }
    val services = ClientOnlineServices(object : ScmAccountService {
        override val available = true
        override val workflows = this@BusinessFixture.workflows
        override suspend fun login(session: ScmClientSession, email: String, password: String, code: String): ScmLoginOutcome = ScmLoginOutcome.NeedCaptcha("测试夹具需要图片验证")
    }, catalog, market = market, transactions = transactions, chat = chat, warehouse = warehouse)
}
