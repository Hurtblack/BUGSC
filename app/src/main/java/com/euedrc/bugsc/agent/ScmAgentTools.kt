package com.euedrc.bugsc.agent

import com.euedrc.bugsc.market.MarketOrder
import com.euedrc.bugsc.data.AppServices
import com.euedrc.bugsc.data.AuthDataSource
import com.euedrc.bugsc.data.MarketOrderDataSource
import com.euedrc.bugsc.data.MarketPublishDataSource
import com.euedrc.bugsc.data.TransactionDataSource
import com.euedrc.bugsc.data.WarehouseDataSource
import com.euedrc.bugsc.data.WarehouseInventoryItem
import com.euedrc.bugsc.data.WarehouseInventoryPage
import com.euedrc.bugsc.data.WarehouseItemOption
import com.euedrc.bugsc.data.WarehouseLocation
import com.euedrc.bugsc.data.WarehouseQualityDraft
import com.euedrc.bugsc.data.WarehouseSellDraft
import com.euedrc.bugsc.data.WarehouseSpace
import com.euedrc.bugsc.data.WarehouseSpaceDraft
import com.euedrc.bugsc.data.WarehouseStockInDraft
import com.euedrc.bugsc.data.WarehouseStockOutDraft
import com.euedrc.bugsc.data.WarehouseStockOutReason
import com.euedrc.bugsc.data.toQualityData
import com.euedrc.bugsc.data.validate
import com.euedrc.bugsc.market.publish.ItemSearchResult
import com.euedrc.bugsc.market.publish.OwnMarketOrder
import com.euedrc.bugsc.market.publish.PublishCreatorType
import com.euedrc.bugsc.market.publish.PublishExpireTime
import com.euedrc.bugsc.market.publish.PublishOrderPage
import com.euedrc.bugsc.market.publish.PublishOrderStatus
import com.euedrc.bugsc.market.transaction.TransactionPage
import com.euedrc.bugsc.market.transaction.TransactionRecord
import com.euedrc.bugsc.scm.ScmResult
import com.euedrc.bugsc.scm.SignInSummary
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.net.URLEncoder
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.max

data class ScmMarketSearchResult(
    val orders: List<MarketOrder>,
    val total: Int? = null,
)

interface ScmAgentGateway {
    fun request(path: String): JSONObject
    fun searchItems(keyword: String): List<ItemSearchResult>
    fun searchOrders(keyword: String): List<MarketOrder>
    fun searchOrders(keyword: String, creatorType: Int?): List<MarketOrder> =
        creatorType?.let { type -> searchOrders(keyword).filter { it.creatorType == type } } ?: searchOrders(keyword)
    fun searchOrderResults(keyword: String, creatorType: Int?, limit: Int): ScmMarketSearchResult =
        ScmMarketSearchResult(searchOrders(keyword, creatorType).take(limit), null)
    fun ownOrders(pageNo: Int, pageSize: Int = 20, creatorType: PublishCreatorType? = null): PublishOrderPage =
        PublishOrderPage(emptyList(), 0L)
    fun transactionPage(pageNo: Int, pageSize: Int = 20): TransactionPage =
        TransactionPage(emptyList(), 0L)
    fun signInSummary(): SignInSummary? = null
    fun signIn(): ScmResult = ScmResult(false, "签到暂不可用", -1)
    fun updateOwnOrder(
        orderNumber: String,
        unitPrice: BigDecimal,
        remainingQuantity: Int,
        status: PublishOrderStatus,
        expireTime: PublishExpireTime,
        quality: Int?,
    ) = Unit
    fun setOwnOrderStatus(orderNumber: String, status: PublishOrderStatus) = Unit
    fun deleteOwnOrder(orderNumber: String) = Unit
    fun quantityAdd(orderNumber: String) = Unit
    fun warehouseAvailable(): Boolean = false
    fun warehouseSpaces(): List<WarehouseSpace> = emptyList()
    fun warehouseLocations(keyword: String): List<WarehouseLocation> = emptyList()
    fun warehouseInventory(pageNo: Int, pageSize: Int, spaceId: Long?, keyword: String): WarehouseInventoryPage =
        WarehouseInventoryPage(emptyList(), 0L)
    fun warehouseItems(keyword: String): List<WarehouseItemOption> = emptyList()
    fun createWarehouseSpace(draft: WarehouseSpaceDraft): WarehouseSpace? = null
    fun warehouseStockIn(draft: WarehouseStockInDraft, idempotencyKey: String) = Unit
    fun warehouseStockOut(item: WarehouseInventoryItem, draft: WarehouseStockOutDraft, idempotencyKey: String) = Unit
    fun warehouseListForSale(item: WarehouseInventoryItem, draft: WarehouseSellDraft, idempotencyKey: String): Long = 0L
}

class DefaultScmAgentGateway(
    private val auth: AuthDataSource = AppServices.auth,
    private val marketPublish: MarketPublishDataSource = AppServices.marketPublish,
    private val marketOrders: MarketOrderDataSource = AppServices.marketOrders,
    private val transactions: TransactionDataSource = AppServices.transactions,
    private val warehouse: WarehouseDataSource = AppServices.warehouse,
) : ScmAgentGateway {
    override fun request(path: String): JSONObject =
        JSONObject()

    override fun searchItems(keyword: String): List<ItemSearchResult> =
        runBlockingGateway { marketPublish.searchItems(keyword) }

    override fun searchOrders(keyword: String): List<MarketOrder> =
        searchOrderResults(keyword, creatorType = null, limit = DEFAULT_MARKET_FETCH_LIMIT).orders

    override fun searchOrders(keyword: String, creatorType: Int?): List<MarketOrder> =
        searchOrderResults(keyword, creatorType, limit = DEFAULT_MARKET_FETCH_LIMIT).orders

    override fun searchOrderResults(keyword: String, creatorType: Int?, limit: Int): ScmMarketSearchResult {
        val safeLimit = limit.coerceIn(1, MAX_MARKET_FETCH_LIMIT)
        return if (creatorType == null) {
            val sell = fetchMarketOrders(keyword, creatorType = 1, limit = safeLimit)
            val buy = fetchMarketOrders(keyword, creatorType = 0, limit = safeLimit)
            ScmMarketSearchResult(
                orders = sell.orders + buy.orders,
                total = (sell.total ?: sell.orders.size) + (buy.total ?: buy.orders.size),
            )
        } else {
            fetchMarketOrders(keyword, creatorType, safeLimit)
        }
    }

    private fun fetchMarketOrders(keyword: String, creatorType: Int, limit: Int): ScmMarketSearchResult {
        val pageSize = MARKET_PAGE_SIZE
        val pages = ceil(limit / pageSize.toDouble()).toInt().coerceIn(1, MAX_MARKET_PAGES)
        val orders = mutableListOf<MarketOrder>()
        var total: Int? = null
        for (pageNo in 1..pages) {
            val page = runBlockingGateway {
                marketOrders.fetchPage(
                    creatorType = creatorType,
                    pageNo = pageNo,
                    pageSize = pageSize,
                    keyword = keyword,
                )
            }
            total = max(total ?: 0, page.total)
            orders += page.list
            if (orders.size >= limit || page.list.isEmpty() || orders.size >= page.total) break
        }
        return ScmMarketSearchResult(orders.take(limit), total)
    }

    override fun ownOrders(pageNo: Int, pageSize: Int, creatorType: PublishCreatorType?): PublishOrderPage =
        runBlockingGateway { marketPublish.ownOrders(pageNo = pageNo, pageSize = pageSize, creatorType = creatorType) }

    override fun transactionPage(pageNo: Int, pageSize: Int): TransactionPage =
        runBlockingGateway { transactions.page(pageNo = pageNo, pageSize = pageSize) }

    override fun signInSummary(): SignInSummary? =
        runBlockingGateway { auth.signInSummary() }

    override fun signIn(): ScmResult =
        runBlockingGateway { auth.signIn() }

    override fun updateOwnOrder(
        orderNumber: String,
        unitPrice: BigDecimal,
        remainingQuantity: Int,
        status: PublishOrderStatus,
        expireTime: PublishExpireTime,
        quality: Int?,
    ) {
        runBlockingGateway { marketPublish.updateOrder(orderNumber, unitPrice, remainingQuantity, status, expireTime, quality) }
    }

    override fun setOwnOrderStatus(orderNumber: String, status: PublishOrderStatus) {
        runBlockingGateway { marketPublish.setOrderStatus(orderNumber, status) }
    }

    override fun deleteOwnOrder(orderNumber: String) {
        runBlockingGateway { marketPublish.deleteOrder(orderNumber) }
    }

    override fun quantityAdd(orderNumber: String) {
        runBlockingGateway { marketPublish.quantityAdd(orderNumber) }
    }

    override fun warehouseAvailable(): Boolean = warehouse.isAvailable

    override fun warehouseSpaces(): List<WarehouseSpace> = runBlockingGateway { warehouse.spaces() }

    override fun warehouseLocations(keyword: String): List<WarehouseLocation> =
        runBlockingGateway { warehouse.locations(keyword) }

    override fun warehouseInventory(
        pageNo: Int,
        pageSize: Int,
        spaceId: Long?,
        keyword: String,
    ): WarehouseInventoryPage = runBlockingGateway { warehouse.inventory(pageNo, pageSize, spaceId, keyword) }

    override fun warehouseItems(keyword: String): List<WarehouseItemOption> =
        runBlockingGateway { warehouse.searchItems(keyword) }

    override fun createWarehouseSpace(draft: WarehouseSpaceDraft): WarehouseSpace? =
        runBlockingGateway { warehouse.createSpace(draft) }

    override fun warehouseStockIn(draft: WarehouseStockInDraft, idempotencyKey: String) {
        runBlockingGateway { warehouse.stockIn(draft, idempotencyKey) }
    }

    override fun warehouseStockOut(
        item: WarehouseInventoryItem,
        draft: WarehouseStockOutDraft,
        idempotencyKey: String,
    ) {
        runBlockingGateway { warehouse.stockOut(item, draft, idempotencyKey) }
    }

    override fun warehouseListForSale(
        item: WarehouseInventoryItem,
        draft: WarehouseSellDraft,
        idempotencyKey: String,
    ): Long = runBlockingGateway { warehouse.listForSale(item, draft, idempotencyKey) }

    private fun <T> runBlockingGateway(block: suspend () -> T): T =
        kotlinx.coroutines.runBlocking { block() }

    private companion object {
        const val DEFAULT_MARKET_FETCH_LIMIT = 20
        const val MAX_MARKET_FETCH_LIMIT = 90
        const val MARKET_PAGE_SIZE = 20
        const val MAX_MARKET_PAGES = 5
    }
}

object ScmAgentTools {
    fun create(
        gateway: ScmAgentGateway = DefaultScmAgentGateway(),
        entityIndex: AgentEntityIndex = AgentEntityIndex(),
    ): List<AgentTool> = listOf(
        ScmBlueprintSearchTool(gateway, entityIndex),
        ScmItemSearchTool(gateway, entityIndex),
        ScmWarehouseInventoryTool(gateway, isLoggedIn = { AppServices.auth.isLoggedIn() }),
        ScmWarehouseManageTool(gateway, isLoggedIn = { AppServices.auth.isLoggedIn() }),
        ScmMyOrdersTool(gateway, isLoggedIn = { AppServices.auth.isLoggedIn() }),
        ScmManageMyOrderTool(gateway, isLoggedIn = { AppServices.auth.isLoggedIn() }),
        ScmMarketActivityTool(
            gateway = gateway,
            isLoggedIn = { AppServices.auth.isLoggedIn() },
            currentUserId = { AppServices.auth.currentUserId() },
        ),
        ScmSignInTool(gateway, isLoggedIn = { AppServices.auth.isLoggedIn() }),
        ScmMarketOrderSearchTool(gateway, entityIndex),
    )
}

class ScmWarehouseInventoryTool(
    private val gateway: ScmAgentGateway,
    private val isLoggedIn: () -> Boolean,
) : AgentTool {
    override val name: String = "list_warehouse_inventory"
    override val description: String = "查询当前 SCM 仓库、库存数量以及物品所在星球/地点"
    override val parameters: List<AgentToolParameter> = listOf(
        AgentToolParameter("query", "可选：物品名关键词；为空时查看仓库库存", required = false),
        AgentToolParameter("warehouse", "可选：仓库名称或仓库 ID", required = false),
        AgentToolParameter("page", "可选：页码，默认 1", required = false),
    )

    override suspend fun run(call: AgentToolCall): AgentToolResult {
        if (!isLoggedIn()) return warehouseProblem(call, "需要先登录 SCM，才能查看仓库库存。", confidence = 0.5f)
        if (!gateway.warehouseAvailable()) return warehouseProblem(call, "当前版本未启用 SCM 仓储接口。")
        val spaces = gateway.warehouseSpaces()
        val requestedSpace = call.args["warehouse"].orEmpty().trim()
        val space = resolveSpace(spaces, requestedSpace)
        if (requestedSpace.isNotBlank() && space == null) {
            return warehouseProblem(call, warehouseChoiceMessage("没有找到唯一的仓库“$requestedSpace”。", spaces))
        }
        val pageNo = call.args["page"].orEmpty().toIntOrNull()?.coerceAtLeast(1) ?: 1
        val query = call.args["query"].orEmpty().trim()
        val page = gateway.warehouseInventory(pageNo, 20, space?.id, query)
        if (page.items.isEmpty()) {
            val scope = space?.name?.let { "仓库“$it”" } ?: "SCM 仓库"
            val suffix = query.takeIf(String::isNotBlank)?.let { "中没有找到“$it”" } ?: "当前没有库存物品"
            return AgentToolResult(
                call = call,
                summary = "$scope$suffix。" + if (spaces.isEmpty()) " 你还没有创建仓库。" else "",
                facts = spaces.take(8).map { AgentFact("仓库", it.warehouseLabel()) },
                sources = listOf(WAREHOUSE_SOURCE),
                confidence = 0.76f,
            )
        }
        val visible = page.items.take(20)
        return AgentToolResult(
            call = call,
            summary = buildString {
                append("共 ${page.total} 项库存，第 $pageNo 页展示 ${visible.size} 项。")
                visible.forEach { item -> appendLine().append(item.warehouseInventoryLine()) }
            },
            facts = visible.flatMap { item ->
                listOf(
                    AgentFact("库存节点 ID", item.id.toString()),
                    AgentFact("物品", item.itemName),
                    AgentFact("可用数量", item.availableQuantity().toString()),
                    AgentFact("预留数量", item.reservedQuantity.toString()),
                    AgentFact("仓库", item.spaceName.ifBlank { item.spaceId.toString() }),
                    AgentFact("地点", item.locationLabel()),
                )
            },
            sources = listOf(WAREHOUSE_SOURCE),
            confidence = 0.86f,
        )
    }
}

class ScmWarehouseManageTool(
    private val gateway: ScmAgentGateway,
    private val isLoggedIn: () -> Boolean,
) : AgentTool {
    override val name: String = "manage_warehouse"
    override val description: String = "创建 SCM 仓库或管理仓库物品：入库、上架出售、出库/删除；所有写操作必须明确确认"
    override val parameters: List<AgentToolParameter> = listOf(
        AgentToolParameter("action", "必填：create_space、stock_in、sell、stock_out", required = true),
        AgentToolParameter("warehouse", "仓库名称或仓库 ID；创建仓库时填写新仓库名", required = false),
        AgentToolParameter("spaceId", "可选：明确的仓库 ID", required = false),
        AgentToolParameter("location", "创建仓库时的地点名称或地点 ID", required = false),
        AgentToolParameter("item", "入库/上架/出库的物品名称", required = false),
        AgentToolParameter("itemId", "入库时可选：明确的 SCM 物品 ID", required = false),
        AgentToolParameter("inventoryId", "上架/出库时可选：明确的库存节点 ID", required = false),
        AgentToolParameter("quantity", "入库/上架/出库数量，必须大于 0", required = false),
        AgentToolParameter("quality", "入库时可选：品质 0–1000", required = false),
        AgentToolParameter("attributes", "入库时可选：颜色、版本、状态等物品属性，最多 500 字", required = false),
        AgentToolParameter("unitPrice", "上架出售时的 aUEC 单价", required = false),
        AgentToolParameter("reason", "出库原因：physical、manufacturing、activity、discarded、lost、other", required = false),
        AgentToolParameter("note", "可选备注；出库原因 other 时必填", required = false),
        AgentToolParameter("description", "创建仓库时可选的说明", required = false),
        AgentToolParameter("isDefault", "创建仓库时可选：是否设为默认仓库", required = false),
        AgentToolParameter("confirm", "必须由用户在当前请求中明确确认后传 true/yes/确认", required = false),
    )

    override suspend fun run(call: AgentToolCall): AgentToolResult {
        if (!isLoggedIn()) return warehouseProblem(call, "需要先登录 SCM，才能管理仓库。", confidence = 0.5f)
        if (!gateway.warehouseAvailable()) return warehouseProblem(call, "当前版本未启用 SCM 仓储接口。")
        return when (normalizeWarehouseAction(call.args["action"].orEmpty())) {
            "create_space" -> createSpace(call)
            "stock_in" -> stockIn(call)
            "sell" -> sell(call)
            "stock_out" -> stockOut(call)
            else -> warehouseProblem(call, "请说明仓库操作：create_space、stock_in、sell 或 stock_out。")
        }
    }

    private fun createSpace(call: AgentToolCall): AgentToolResult {
        val name = call.args["warehouse"].orEmpty().trim()
        if (name.isBlank()) return warehouseProblem(call, "请提供要创建的仓库名称。")
        val locationText = call.args["location"].orEmpty().trim()
        if (locationText.isBlank()) return warehouseProblem(call, "请提供仓储地点名称或地点 ID。")
        val locations = gateway.warehouseLocations(locationText)
        val location = resolveLocation(locations, locationText)
            ?: return warehouseProblem(call, locationChoiceMessage("没有找到唯一的仓储地点“$locationText”。", locations))
        val draft = WarehouseSpaceDraft(
            locationId = location.id,
            name = name,
            description = call.args["description"].orEmpty().trim(),
            isDefault = warehouseConfirmed(call.args["isDefault"].orEmpty()),
        )
        if (!warehouseConfirmed(call.args["confirm"].orEmpty())) {
            return confirmRequired(call, "创建仓库“$name”，地点 ${location.locationLabel()}")
        }
        val created = gateway.createWarehouseSpace(draft)
        return AgentToolResult(
            call = call,
            summary = "已创建仓库“${created?.name ?: name}”，地点 ${created?.location?.locationLabel() ?: location.locationLabel()}。",
            facts = listOfNotNull(
                created?.id?.let { AgentFact("仓库 ID", it.toString()) },
                AgentFact("仓库", created?.name ?: name),
                AgentFact("地点", created?.location?.locationLabel() ?: location.locationLabel()),
            ),
            sources = listOf(WAREHOUSE_SOURCE),
            confidence = 0.88f,
        )
    }

    private fun stockIn(call: AgentToolCall): AgentToolResult {
        val space = requireSpace(call) ?: return spaceProblem(call)
        val itemText = call.args["item"].orEmpty().trim()
        val itemId = call.args["itemId"].orEmpty().toLongOrNull()
        if (itemText.isBlank() && itemId == null) return warehouseProblem(call, "请提供要入库的物品名称或物品 ID。")
        val options = gateway.warehouseItems(itemText)
        val item = resolveItemOption(options, itemText, itemId)
            ?: return warehouseProblem(call, itemChoiceMessage("没有找到唯一的 SCM 物品。", options))
        val quantity = call.args["quantity"].orEmpty().toLongOrNull() ?: 0L
        val qualityDraft = WarehouseQualityDraft(
            qualityText = call.args["quality"].orEmpty(),
            attributes = call.args["attributes"].orEmpty(),
        )
        val qualityValidation = qualityDraft.validate()
        if (!qualityValidation.isValid) {
            return warehouseProblem(
                call,
                listOfNotNull(qualityValidation.qualityError, qualityValidation.attributesError).joinToString("；") + "。",
            )
        }
        val draft = WarehouseStockInDraft(
            space.id,
            item.id,
            quantity,
            qualityData = qualityDraft.toQualityData(),
            note = call.args["note"].orEmpty().trim(),
        )
        val validation = draft.validate()
        if (!validation.isValid) {
            return warehouseProblem(call, listOfNotNull(validation.spaceError, validation.itemError, validation.quantityError).joinToString("；") + "。")
        }
        val operation = "将 ${item.name} ×$quantity 入库到“${space.name}”"
        if (!warehouseConfirmed(call.args["confirm"].orEmpty())) return confirmRequired(call, operation)
        gateway.warehouseStockIn(draft, UUID.randomUUID().toString())
        return warehouseSuccess(call, "已$operation。", item.name, space.warehouseLabel(), quantity)
    }

    private fun sell(call: AgentToolCall): AgentToolResult {
        val item = requireInventoryItem(call) ?: return inventoryProblem(call)
        val quantity = call.args["quantity"].orEmpty().toLongOrNull() ?: 0L
        val price = call.args["unitPrice"].orEmpty().toBigDecimalOrNull() ?: BigDecimal.ZERO
        val draft = WarehouseSellDraft(quantity, price)
        val validation = draft.validate(item.availableQuantity())
        if (!validation.isValid) {
            return warehouseProblem(call, listOfNotNull(validation.quantityError, validation.priceError).joinToString("；") + "。")
        }
        val operation = "从“${item.spaceName}”上架 ${item.itemName} ×$quantity，单价 ${formatPrice(price)} aUEC；必要时将 SCM 账号切换为仓储订单模式"
        if (!warehouseConfirmed(call.args["confirm"].orEmpty())) return confirmRequired(call, operation, item)
        val orderId = gateway.warehouseListForSale(item, draft, UUID.randomUUID().toString())
        return AgentToolResult(
            call = call,
            summary = "已$operation。" + if (orderId > 0) " 订单 ID：$orderId。" else "",
            facts = warehouseFacts(item) + listOf(AgentFact("操作", "上架出售"), AgentFact("单价", "${formatPrice(price)} aUEC")),
            sources = listOf(WAREHOUSE_SOURCE),
            confidence = 0.9f,
        )
    }

    private fun stockOut(call: AgentToolCall): AgentToolResult {
        val item = requireInventoryItem(call) ?: return inventoryProblem(call)
        val quantity = call.args["quantity"].orEmpty().toLongOrNull() ?: 0L
        val reason = normalizeStockOutReason(call.args["reason"].orEmpty())
            ?: return warehouseProblem(call, "请提供出库原因：取出使用、制造消耗、活动消耗、丢弃/删除、损坏遗失或其他。")
        val draft = WarehouseStockOutDraft(quantity, reason, call.args["note"].orEmpty().trim())
        val validation = draft.validate(item.availableQuantity())
        if (!validation.isValid) {
            return warehouseProblem(call, listOfNotNull(validation.quantityError, validation.noteError).joinToString("；") + "。")
        }
        val operation = "从“${item.spaceName}”出库 ${item.itemName} ×$quantity，原因：${reason.label}"
        if (!warehouseConfirmed(call.args["confirm"].orEmpty())) return confirmRequired(call, operation, item)
        gateway.warehouseStockOut(item, draft, UUID.randomUUID().toString())
        return AgentToolResult(
            call = call,
            summary = "已$operation。",
            facts = warehouseFacts(item) + listOf(AgentFact("操作", "出库"), AgentFact("原因", reason.label)),
            sources = listOf(WAREHOUSE_SOURCE),
            confidence = 0.9f,
        )
    }

    private fun requireSpace(call: AgentToolCall): WarehouseSpace? {
        val spaces = gateway.warehouseSpaces()
        val text = call.args["spaceId"].orEmpty().ifBlank { call.args["warehouse"].orEmpty() }
        return resolveSpace(spaces, text)
    }

    private fun spaceProblem(call: AgentToolCall): AgentToolResult =
        warehouseProblem(call, warehouseChoiceMessage("请选择唯一的目标仓库。", gateway.warehouseSpaces()))

    private fun requireInventoryItem(call: AgentToolCall): WarehouseInventoryItem? {
        val inventoryId = call.args["inventoryId"].orEmpty().toLongOrNull()
        val spaces = gateway.warehouseSpaces()
        val spaceText = call.args["spaceId"].orEmpty().ifBlank { call.args["warehouse"].orEmpty() }
        val space = resolveSpace(spaces, spaceText)
        if (spaceText.isNotBlank() && space == null) return null
        val query = call.args["item"].orEmpty().trim()
        val items = gateway.warehouseInventory(1, 100, space?.id, query).items.filter { it.availableQuantity() > 0 }
        inventoryId?.let { id -> return items.firstOrNull { it.id == id } }
        if (query.isBlank()) return null
        val exact = items.filter { warehouseTextEquals(it.itemName, query) || warehouseTextEquals(it.itemNameEn, query) }
        return (exact.ifEmpty { items }).singleOrNull()
    }

    private fun inventoryProblem(call: AgentToolCall): AgentToolResult = warehouseProblem(
        call,
        "没有找到唯一的可用库存物品。请提供物品名和仓库名；若同名物品仍有多条，请提供 inventoryId。",
    )
}

private val WAREHOUSE_SOURCE = AgentSource("SCM 仓储 API", "remote")

private fun warehouseProblem(call: AgentToolCall, summary: String, confidence: Float = 0.3f) = AgentToolResult(
    call = call,
    summary = summary,
    facts = emptyList(),
    sources = listOf(WAREHOUSE_SOURCE),
    confidence = confidence,
    error = if (confidence < 0.5f) summary else null,
)

private fun warehouseSuccess(
    call: AgentToolCall,
    summary: String,
    itemName: String,
    warehouse: String,
    quantity: Long,
) = AgentToolResult(
    call = call,
    summary = summary,
    facts = listOf(AgentFact("物品", itemName), AgentFact("仓库", warehouse), AgentFact("数量", quantity.toString())),
    sources = listOf(WAREHOUSE_SOURCE),
    confidence = 0.9f,
)

private fun confirmRequired(
    call: AgentToolCall,
    operation: String,
    item: WarehouseInventoryItem? = null,
) = AgentToolResult(
    call = call,
    summary = "即将$operation。该操作会修改 SCM 数据，请明确回复确认后再执行。",
    facts = (item?.let(::warehouseFacts).orEmpty()) + listOf(AgentFact("待执行操作", operation), AgentFact("需要确认", "是")),
    sources = listOf(WAREHOUSE_SOURCE),
    confidence = 0.7f,
)

private fun resolveSpace(spaces: List<WarehouseSpace>, raw: String): WarehouseSpace? {
    if (raw.isBlank()) return if (spaces.size == 1) spaces.single() else null
    raw.toLongOrNull()?.let { id -> spaces.firstOrNull { it.id == id }?.let { return it } }
    val exact = spaces.filter { warehouseTextEquals(it.name, raw) }
    if (exact.size == 1) return exact.single()
    return spaces.filter { AgentAliasNormalizer.compact(it.name).contains(AgentAliasNormalizer.compact(raw)) }.singleOrNull()
}

private fun resolveLocation(locations: List<WarehouseLocation>, raw: String): WarehouseLocation? {
    raw.toLongOrNull()?.let { id -> locations.firstOrNull { it.id == id }?.let { return it } }
    val exact = locations.filter {
        warehouseTextEquals(it.name, raw) || warehouseTextEquals(it.nameEn, raw) || warehouseTextEquals(it.fullPath, raw)
    }
    return (exact.ifEmpty { locations }).singleOrNull()
}

private fun resolveItemOption(items: List<WarehouseItemOption>, raw: String, id: Long?): WarehouseItemOption? {
    id?.let { target -> items.firstOrNull { it.id == target }?.let { return it } }
    val exact = items.filter { warehouseTextEquals(it.name, raw) || warehouseTextEquals(it.nameEn, raw) }
    return (exact.ifEmpty { items }).singleOrNull()
}

private fun warehouseChoiceMessage(prefix: String, spaces: List<WarehouseSpace>): String = buildString {
    append(prefix)
    spaces.take(8).forEach { appendLine().append("- ${it.id}：${it.warehouseLabel()}") }
}

private fun locationChoiceMessage(prefix: String, locations: List<WarehouseLocation>): String = buildString {
    append(prefix)
    locations.take(8).forEach { appendLine().append("- ${it.id}：${it.locationLabel()}") }
}

private fun itemChoiceMessage(prefix: String, items: List<WarehouseItemOption>): String = buildString {
    append(prefix)
    items.take(8).forEach { appendLine().append("- ${it.id}：${it.name}") }
}

private fun warehouseFacts(item: WarehouseInventoryItem): List<AgentFact> = listOf(
    AgentFact("库存节点 ID", item.id.toString()),
    AgentFact("物品", item.itemName),
    AgentFact("仓库", item.spaceName.ifBlank { item.spaceId.toString() }),
    AgentFact("地点", item.locationLabel()),
    AgentFact("当前可用", item.availableQuantity().toString()),
)

private fun WarehouseInventoryItem.availableQuantity(): Long = (quantity - reservedQuantity).coerceAtLeast(0)

private fun WarehouseInventoryItem.warehouseInventoryLine(): String =
    "$itemName，可用 ${availableQuantity()} / 总数 $quantity，预留 $reservedQuantity，仓库 ${spaceName.ifBlank { spaceId.toString() }}，地点 ${locationLabel()}（inventoryId=$id）"

private fun WarehouseInventoryItem.locationLabel(): String = location?.locationLabel().orEmpty().ifBlank { "未标注" }

private fun WarehouseSpace.warehouseLabel(): String =
    "$name · ${location?.locationLabel().orEmpty().ifBlank { "未标注地点" }}"

private fun WarehouseLocation.locationLabel(): String = fullPath.ifBlank { name.ifBlank { nameEn.ifBlank { locationCode } } }

private fun warehouseTextEquals(left: String, right: String): Boolean =
    AgentAliasNormalizer.compact(left) == AgentAliasNormalizer.compact(right)

private fun warehouseConfirmed(raw: String): Boolean =
    AgentAliasNormalizer.compact(raw) in setOf("true", "yes", "y", "1", "确认", "确定", "同意", "执行")

private fun normalizeWarehouseAction(raw: String): String? {
    val value = AgentAliasNormalizer.compact(raw)
    return when {
        value in setOf("createspace", "createwarehouse", "创建仓库", "新建仓库") -> "create_space"
        value in setOf("stockin", "入库", "录入", "录入物品") -> "stock_in"
        value in setOf("sell", "listforsale", "上架", "出售", "上架出售") -> "sell"
        value in setOf("stockout", "出库", "删除", "丢弃", "取出") -> "stock_out"
        else -> null
    }
}

private fun normalizeStockOutReason(raw: String): WarehouseStockOutReason? {
    val value = AgentAliasNormalizer.compact(raw)
    return when {
        value in setOf("physical", "physicalwithdrawal", "取出", "取出使用", "使用") -> WarehouseStockOutReason.PHYSICAL_WITHDRAWAL
        value in setOf("manufacturing", "manufacturingconsumption", "制造", "制造消耗") -> WarehouseStockOutReason.MANUFACTURING_CONSUMPTION
        value in setOf("activity", "activityconsumption", "活动", "活动消耗") -> WarehouseStockOutReason.ACTIVITY_CONSUMPTION
        value in setOf("discarded", "discard", "删除", "丢弃", "废弃") -> WarehouseStockOutReason.DISCARDED
        value in setOf("lost", "damagedorlost", "损坏", "遗失", "损坏或遗失") -> WarehouseStockOutReason.DAMAGED_OR_LOST
        value in setOf("other", "其他") -> WarehouseStockOutReason.OTHER
        else -> null
    }
}

class ScmMyOrdersTool(
    private val gateway: ScmAgentGateway,
    private val isLoggedIn: () -> Boolean,
) : AgentTool {
    override val name: String = "list_my_orders"
    override val description: String = "查询当前登录用户自己的 SCM 挂单"
    override val parameters: List<AgentToolParameter> = listOf(
        AgentToolParameter("side", "可选：sell 查询我的出售挂单；buy 查询我的求购挂单；不确定时留空", required = false),
    )

    override suspend fun run(call: AgentToolCall): AgentToolResult {
        if (!isLoggedIn()) {
            return AgentToolResult(
                call = call,
                summary = "需要先登录 SCM，才能查看我的订单。",
                facts = emptyList(),
                sources = listOf(AgentSource("SCM 我的挂单", "remote")),
                confidence = 0.5f,
            )
        }
        val creatorType = when (call.args["side"].orEmpty().trim().lowercase()) {
            "sell", "出售", "selling" -> PublishCreatorType.SELL
            "buy", "求购", "buying" -> PublishCreatorType.BUY
            else -> null
        }
        val page = gateway.ownOrders(pageNo = 1, pageSize = 5, creatorType = creatorType)
        if (page.items.isEmpty()) {
            return AgentToolResult(
                call = call,
                summary = "你当前没有 SCM 挂单。",
                facts = emptyList(),
                sources = listOf(AgentSource("SCM 我的挂单", "remote")),
                confidence = 0.7f,
            )
        }
        val visible = page.items.take(5)
        return AgentToolResult(
            call = call,
            summary = visible.joinToString("\n") { it.formatMyOrder() },
            facts = visible.flatMap {
                listOf(
                    AgentFact("我的订单", it.orderNumber),
                    AgentFact("类型", it.creatorType.label),
                    AgentFact("物品", it.itemName),
                    AgentFact("单价", "${formatPrice(it.unitPrice)} aUEC"),
                    AgentFact("数量", it.remainingQuantity.toString()),
                    AgentFact("状态", it.status.label),
                )
            },
            sources = listOf(AgentSource("SCM 我的挂单", "remote")),
            confidence = 0.82f,
        )
    }

    private fun OwnMarketOrder.formatMyOrder(): String = buildString {
        append(orderNumber)
        append("，")
        append(creatorType.label)
        append(" ")
        append(itemName)
        append("，")
        append(formatPrice(unitPrice))
        append(" aUEC ×")
        append(remainingQuantity)
        append("，")
        append(status.label)
    }
}

class ScmManageMyOrderTool(
    private val gateway: ScmAgentGateway,
    private val isLoggedIn: () -> Boolean,
) : AgentTool {
    override val name: String = "manage_my_order"
    override val description: String = "管理当前登录用户自己的 SCM 挂单：编辑、上架、下架、删除或补数量"
    override val parameters: List<AgentToolParameter> = listOf(
        AgentToolParameter("action", "必填：edit、hide、show、delete、quantity_add", required = true),
        AgentToolParameter("orderNumber", "必填：要操作的订单编号", required = true),
        AgentToolParameter("unitPrice", "编辑时可选：新的单价", required = false),
        AgentToolParameter("remainingQuantity", "编辑时可选：新的剩余数量", required = false),
        AgentToolParameter("status", "编辑时可选：visible/show 上架；hidden/hide 下架", required = false),
        AgentToolParameter("expireTime", "编辑时可选：7、14、permanent/永久；默认 7 天", required = false),
        AgentToolParameter("quality", "编辑时可选：品质 0-1000；不填则不提交品质", required = false),
        AgentToolParameter("confirm", "删除时必须为 true/yes/确认，防止误删", required = false),
    )

    override suspend fun run(call: AgentToolCall): AgentToolResult {
        if (!isLoggedIn()) {
            return AgentToolResult(
                call = call,
                summary = "需要先登录 SCM，才能修改我的订单。",
                facts = emptyList(),
                sources = listOf(AgentSource("SCM 我的挂单", "remote")),
                confidence = 0.5f,
            )
        }
        val action = normalizeAction(call.args["action"].orEmpty())
            ?: return problem(call, "请说明要执行的订单操作：edit、hide、show、delete 或 quantity_add。")
        val orderNumber = call.args["orderNumber"].orEmpty().trim()
        if (orderNumber.isBlank()) {
            return askForOrderNumber(call)
        }
        val order = findOwnOrder(orderNumber)
            ?: return problem(call, "没有在我的 SCM 挂单中找到订单 $orderNumber，请检查订单编号。")
        return when (action) {
            "hide" -> {
                gateway.setOwnOrderStatus(order.orderNumber, PublishOrderStatus.HIDDEN)
                success(call, "已下架订单 ${order.orderNumber}：${order.itemName}", order, "下架")
            }
            "show" -> {
                gateway.setOwnOrderStatus(order.orderNumber, PublishOrderStatus.VISIBLE)
                success(call, "已上架订单 ${order.orderNumber}：${order.itemName}", order, "上架")
            }
            "delete" -> delete(call, order)
            "quantity_add" -> {
                gateway.quantityAdd(order.orderNumber)
                success(call, "已为订单 ${order.orderNumber} 补数量：${order.itemName}", order, "补数量")
            }
            else -> edit(call, order)
        }
    }

    private fun edit(call: AgentToolCall, order: OwnMarketOrder): AgentToolResult {
        val nextPrice = call.args["unitPrice"]?.trim()?.takeIf(String::isNotBlank)?.toBigDecimalOrNull()
            ?: order.unitPrice
        val nextQty = call.args["remainingQuantity"]?.trim()?.takeIf(String::isNotBlank)?.toIntOrNull()
            ?: call.args["quantity"]?.trim()?.takeIf(String::isNotBlank)?.toIntOrNull()
            ?: order.remainingQuantity
        val nextStatus = call.args["status"]?.let(::normalizeStatus) ?: order.status
        val nextExpire = normalizeExpire(call.args["expireTime"].orEmpty())
        val quality = call.args["quality"]?.trim()?.takeIf(String::isNotBlank)?.toIntOrNull()
        if (nextPrice <= BigDecimal.ZERO) return problem(call, "单价必须大于 0。")
        if (nextQty <= 0) return problem(call, "数量必须大于 0。")
        if (call.args["quality"]?.isNotBlank() == true && (quality == null || quality !in 0..1000)) {
            return problem(call, "品质必须在 0 到 1000 之间。")
        }
        gateway.updateOwnOrder(
            orderNumber = order.orderNumber,
            unitPrice = nextPrice,
            remainingQuantity = nextQty,
            status = nextStatus,
            expireTime = nextExpire,
            quality = quality,
        )
        return AgentToolResult(
            call = call,
            summary = buildString {
                append("已更新订单 ${order.orderNumber}：${order.itemName}，")
                append(formatPrice(nextPrice))
                append(" aUEC ×")
                append(nextQty)
                append("，")
                append(nextStatus.label)
                append("，有效期 ")
                append(nextExpire.label)
                if (call.args["expireTime"].isNullOrBlank()) append("（未指定有效期，按默认 7 天提交）")
            },
            facts = orderFacts(order) + listOf(
                AgentFact("操作", "编辑"),
                AgentFact("新单价", "${formatPrice(nextPrice)} aUEC"),
                AgentFact("新数量", nextQty.toString()),
                AgentFact("新状态", nextStatus.label),
                AgentFact("有效期", nextExpire.label),
            ),
            sources = listOf(AgentSource("SCM 我的挂单", "remote")),
            confidence = 0.82f,
        )
    }

    private fun delete(call: AgentToolCall, order: OwnMarketOrder): AgentToolResult {
        if (!isConfirmed(call.args["confirm"].orEmpty())) {
            return AgentToolResult(
                call = call,
                summary = "删除订单 ${order.orderNumber} 是不可恢复操作。请明确确认删除后再执行，例如：确认删除订单 ${order.orderNumber}。",
                facts = orderFacts(order) + AgentFact("需要确认", "是"),
                sources = listOf(AgentSource("SCM 我的挂单", "remote")),
                confidence = 0.62f,
            )
        }
        gateway.deleteOwnOrder(order.orderNumber)
        return success(call, "已删除订单 ${order.orderNumber}：${order.itemName}", order, "删除")
    }

    private fun askForOrderNumber(call: AgentToolCall): AgentToolResult {
        val orders = gateway.ownOrders(pageNo = 1, pageSize = 5).items
        return AgentToolResult(
            call = call,
            summary = buildString {
                append("请提供要操作的订单编号。")
                if (orders.isNotEmpty()) {
                    appendLine()
                    orders.take(5).forEach { appendLine(it.formatManageLine()) }
                }
            }.trim(),
            facts = orders.take(5).map { AgentFact("我的订单", it.orderNumber) },
            sources = listOf(AgentSource("SCM 我的挂单", "remote")),
            confidence = 0.62f,
        )
    }

    private fun findOwnOrder(orderNumber: String): OwnMarketOrder? =
        gateway.ownOrders(pageNo = 1, pageSize = 100).items
            .firstOrNull { it.orderNumber.equals(orderNumber, ignoreCase = true) }

    private fun success(
        call: AgentToolCall,
        summary: String,
        order: OwnMarketOrder,
        action: String,
    ): AgentToolResult = AgentToolResult(
        call = call,
        summary = summary,
        facts = orderFacts(order) + AgentFact("操作", action),
        sources = listOf(AgentSource("SCM 我的挂单", "remote")),
        confidence = 0.84f,
    )

    private fun problem(call: AgentToolCall, summary: String): AgentToolResult =
        AgentToolResult(
            call = call,
            summary = summary,
            facts = emptyList(),
            sources = listOf(AgentSource("SCM 我的挂单", "remote")),
            confidence = 0.25f,
            error = summary,
        )

    private fun orderFacts(order: OwnMarketOrder): List<AgentFact> = listOf(
        AgentFact("订单", order.orderNumber),
        AgentFact("物品", order.itemName),
        AgentFact("类型", order.creatorType.label),
        AgentFact("当前单价", "${formatPrice(order.unitPrice)} aUEC"),
        AgentFact("当前数量", order.remainingQuantity.toString()),
        AgentFact("当前状态", order.status.label),
    )

    private fun OwnMarketOrder.formatManageLine(): String =
        "${orderNumber}，${creatorType.label} ${itemName}，${formatPrice(unitPrice)} aUEC ×$remainingQuantity，${status.label}"

    private fun normalizeAction(raw: String): String? {
        val value = AgentAliasNormalizer.compact(raw)
        return when {
            value in setOf("hide", "hidden", "off", "下架", "隐藏", "暂停") || value.contains("下架") -> "hide"
            value in setOf("show", "visible", "on", "上架", "恢复") || value.contains("上架") -> "show"
            value in setOf("delete", "remove", "删除", "删掉", "移除") || value.contains("删除") -> "delete"
            value in setOf("quantityadd", "addquantity", "补数量", "补货") || value.contains("补数量") || value.contains("补货") -> "quantity_add"
            value in setOf("edit", "update", "修改", "编辑") || value.contains("改") || value.contains("编辑") || value.contains("修改") -> "edit"
            else -> null
        }
    }

    private fun normalizeStatus(raw: String): PublishOrderStatus {
        val value = AgentAliasNormalizer.compact(raw)
        return when {
            value.contains("hide") || value.contains("hidden") || value.contains("下架") || value.contains("隐藏") -> PublishOrderStatus.HIDDEN
            else -> PublishOrderStatus.VISIBLE
        }
    }

    private fun normalizeExpire(raw: String): PublishExpireTime {
        val value = AgentAliasNormalizer.compact(raw)
        return when {
            value.contains("14") || value.contains("十四") || value.contains("两周") -> PublishExpireTime.FOURTEEN_DAYS
            value.contains("永久") || value.contains("permanent") || value.contains("forever") -> PublishExpireTime.PERMANENT
            else -> PublishExpireTime.SEVEN_DAYS
        }
    }

    private fun isConfirmed(raw: String): Boolean {
        val value = AgentAliasNormalizer.compact(raw)
        return value in setOf("true", "yes", "y", "确认", "确定", "delete", "删除")
    }
}

class ScmMarketActivityTool(
    private val gateway: ScmAgentGateway,
    private val isLoggedIn: () -> Boolean,
    private val currentUserId: () -> Long,
) : AgentTool {
    override val name: String = "list_my_market_activity"
    override val description: String = "查询我的 SCM 挂单和交易记录"
    override val parameters: List<AgentToolParameter> = emptyList()

    override suspend fun run(call: AgentToolCall): AgentToolResult {
        if (!isLoggedIn()) {
            return AgentToolResult(
                call = call,
                summary = "需要先登录 SCM，才能查看我的交易和挂单。",
                facts = emptyList(),
                sources = listOf(AgentSource("SCM 我的市场活动", "remote")),
                confidence = 0.5f,
            )
        }
        val orders = gateway.ownOrders(pageNo = 1, pageSize = 5).items
        val transactions = gateway.transactionPage(pageNo = 1, pageSize = 5).items
        val userId = currentUserId()
        return AgentToolResult(
            call = call,
            summary = buildString {
                appendLine("我的挂单")
                if (orders.isEmpty()) {
                    appendLine("暂无挂单")
                } else {
                    orders.take(5).forEach { appendLine(it.formatOwnOrder()) }
                }
                appendLine()
                appendLine("我的交易")
                if (transactions.isEmpty()) {
                    appendLine("暂无交易记录")
                } else {
                    transactions.take(5).forEach { appendLine(it.formatMyTransaction(userId)) }
                }
            }.trim(),
            facts = listOf(
                AgentFact("我的挂单数量", orders.size.toString()),
                AgentFact("我的交易数量", transactions.size.toString()),
            ) + orders.take(5).map { AgentFact("我的挂单", it.orderNumber) } +
                transactions.take(5).map { AgentFact("我的交易", it.transactionNumber) },
            sources = listOf(AgentSource("SCM 我的市场活动", "remote")),
            confidence = 0.82f,
        )
    }

    private fun OwnMarketOrder.formatOwnOrder(): String = buildString {
        append(orderNumber)
        append("，")
        append(creatorType.label)
        append(" ")
        append(itemName)
        append("，")
        append(formatPrice(unitPrice))
        append(" aUEC ×")
        append(remainingQuantity)
        append("，")
        append(status.label)
    }

    private fun TransactionRecord.formatMyTransaction(userId: Long): String {
        val sellOrder = creatorType == 1
        val buyerId = if (sellOrder) tradingerId else orderOwnerId
        val buyerName = if (sellOrder) tradingerName else orderOwnerName
        val sellerId = if (sellOrder) orderOwnerId else tradingerId
        val sellerName = if (sellOrder) orderOwnerName else tradingerName
        val role = when (userId) {
            buyerId -> "我买入"
            sellerId -> "我卖出"
            else -> if (sellOrder) "出售交易" else "求购交易"
        }
        val counterparty = when (role) {
            "我买入" -> "卖家 ${sellerName.ifBlank { sellerId.toString() }}"
            "我卖出" -> "买家 ${buyerName.ifBlank { buyerId.toString() }}"
            else -> listOf(
                "卖家 ${sellerName.ifBlank { sellerId.toString() }}",
                "买家 ${buyerName.ifBlank { buyerId.toString() }}",
            ).joinToString("，")
        }
        val location = transactionLocationName.ifBlank { locationName }
        return buildString {
            append(transactionNumber)
            append("，")
            append(role)
            append(" ")
            append(itemsName.ifBlank { "交易订单" })
            append(" ×")
            append(number)
            append("，总额 ")
            append(formatPrice(amount))
            append(" aUEC")
            append("，")
            append(counterparty)
            if (location.isNotBlank()) append("，地点 ").append(location)
            append("，")
            append(transactionStatusLabel)
        }
    }
}

class ScmSignInTool(
    private val gateway: ScmAgentGateway,
    private val isLoggedIn: () -> Boolean,
) : AgentTool {
    override val name: String = "scm_sign_in"
    override val description: String = "执行或查询 SCM 每日签到"
    override val parameters: List<AgentToolParameter> = listOf(
        AgentToolParameter("action", "sign 执行签到；status 只查询签到状态", required = false),
    )

    override suspend fun run(call: AgentToolCall): AgentToolResult {
        if (!isLoggedIn()) {
            return AgentToolResult(
                call = call,
                summary = "需要先登录 SCM，才能签到。",
                facts = emptyList(),
                sources = listOf(AgentSource("SCM 签到", "remote")),
                confidence = 0.5f,
            )
        }
        val action = call.args["action"].orEmpty().ifBlank { "sign" }.lowercase()
        val before = gateway.signInSummary()
        if (action == "status") {
            return signInResult(call, before, prefix = null, confidence = 0.78f)
        }
        if (before?.todaySignIn == true) {
            return signInResult(call, before, prefix = "今日已签到", confidence = 0.82f)
        }
        val result = gateway.signIn()
        if (!result.success) {
            return AgentToolResult(
                call = call,
                summary = result.msg.ifBlank { "签到失败" },
                facts = listOf(AgentFact("签到结果", "失败")),
                sources = listOf(AgentSource("SCM 签到", "remote")),
                confidence = 0.45f,
                error = result.msg.ifBlank { "sign in failed" },
            )
        }
        val after = gateway.signInSummary() ?: before
        return signInResult(call, after, prefix = "签到成功", confidence = 0.82f)
    }

    private fun signInResult(
        call: AgentToolCall,
        summary: SignInSummary?,
        prefix: String?,
        confidence: Float,
    ): AgentToolResult {
        val status = summary?.let {
            "连续签到 ${it.continuousDay} 天，累计 ${it.totalDay} 天，今日${if (it.todaySignIn) "已签到" else "未签到"}"
        }.orEmpty()
        return AgentToolResult(
            call = call,
            summary = listOfNotNull(prefix, status.ifBlank { null }).joinToString("，").ifBlank { prefix ?: "签到信息暂不可用" },
            facts = buildList {
                prefix?.let { add(AgentFact("签到结果", if (it.contains("成功") || it.contains("已签到")) "成功" else it)) }
                summary?.let {
                    add(AgentFact("连续签到", "${it.continuousDay} 天"))
                    add(AgentFact("累计签到", "${it.totalDay} 天"))
                    add(AgentFact("今日是否已签到", if (it.todaySignIn) "是" else "否"))
                }
            },
            sources = listOf(AgentSource("SCM 签到", "remote")),
            confidence = confidence,
        )
    }
}

class ScmBlueprintSearchTool(
    private val gateway: ScmAgentGateway,
    private val entityIndex: AgentEntityIndex = AgentEntityIndex(),
) : AgentTool {
    override val name: String = "search_scm_blueprint"
    override val description: String = "SCM 蓝图查询"

    override suspend fun run(call: AgentToolCall): AgentToolResult {
        val term = call.args["term"].orEmpty().trim()
        if (term.isBlank()) return noResult(call, "SCM 蓝图未命中")
        val list = ScmSearchTermExpander.expand(term, entityIndex)
            .asSequence()
            .map { candidate ->
                val encoded = URLEncoder.encode(candidate, "UTF-8")
                gateway.request("/product/blueprint/page?pageNo=1&pageSize=5&keyword=$encoded")
                    .optJSONObject("data")
                    ?.optJSONArray("list")
                    ?: JSONArray()
            }
            .firstOrNull { it.length() > 0 }
            ?: JSONArray()
        val items = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
        if (items.isEmpty()) return noResult(call, "SCM 蓝图未命中")
        val summaries = items.take(3).map { it.blueprintDisplayName() }
        val facts = items.take(3).flatMap { item ->
            listOfNotNull(
                AgentFact("蓝图", item.blueprintDisplayName()),
                item.optString("categoryName").takeIf(String::isNotBlank)?.let { AgentFact("分类", it) },
                item.optInt("craftTimeSeconds").takeIf { it > 0 }?.let { AgentFact("制作时间", "${it}s") },
                item.optInt("rewardMissionCount").takeIf { it > 0 }?.let { AgentFact("来源任务数", it.toString()) },
            )
        }
        return AgentToolResult(
            call = call,
            summary = summaries.joinToString("\n"),
            facts = facts,
            sources = listOf(AgentSource("SCM 蓝图 API", "remote")),
            confidence = 0.78f,
        )
    }
}

class ScmItemSearchTool(
    private val gateway: ScmAgentGateway,
    private val entityIndex: AgentEntityIndex = AgentEntityIndex(),
) : AgentTool {
    override val name: String = "search_scm_item"
    override val description: String = "SCM 物品查询"

    override suspend fun run(call: AgentToolCall): AgentToolResult {
        val term = call.args["term"].orEmpty().trim()
        if (term.isBlank()) return noResult(call, "SCM 物品未命中")
        val items = ScmSearchTermExpander.expand(term, entityIndex)
            .asSequence()
            .map { gateway.searchItems(it) }
            .firstOrNull { it.isNotEmpty() }
            ?.take(5)
            .orEmpty()
        if (items.isEmpty()) return noResult(call, "SCM 物品未命中")
        return AgentToolResult(
            call = call,
            summary = items.take(3).joinToString("\n") { it.displayName() },
            facts = items.take(3).flatMap {
                listOf(
                    AgentFact("物品", it.displayName()),
                    AgentFact("物品ID", it.id.toString()),
                )
            },
            sources = listOf(AgentSource("SCM 物品 API", "remote")),
            confidence = 0.76f,
        )
    }
}

class ScmMarketOrderSearchTool(
    private val gateway: ScmAgentGateway,
    private val entityIndex: AgentEntityIndex = AgentEntityIndex(),
) : AgentTool {
    override val name: String = "search_market"
    override val description: String = "SCM 市场订单查询"
    override val parameters: List<AgentToolParameter> = listOf(
        AgentToolParameter("query", "可选：要查询的物品名或关键词；为空时返回当前市场订单列表", required = false),
        AgentToolParameter("side", "可选：sell 查询出售挂单；buy 查询求购挂单；不确定时留空", required = false),
        AgentToolParameter("page", "可选：第几页，默认 1；用户说继续/下一页时递增", required = false),
        AgentToolParameter("limit", "可选：每页最多返回条数，默认 20，最大 30", required = false),
    )

    override suspend fun run(call: AgentToolCall): AgentToolResult {
        val term = call.args["query"].orEmpty().ifBlank { call.args["term"].orEmpty() }.trim()
        val page = call.args["page"].orEmpty().toIntOrNull()?.coerceAtLeast(1) ?: 1
        val limit = call.args["limit"].orEmpty().toIntOrNull()?.coerceIn(1, 30) ?: 20
        val fetchCount = (page * limit).coerceIn(1, 90)
        val creatorType = when (call.args["side"].orEmpty().trim().lowercase()) {
            "sell", "出售", "selling" -> 1
            "buy", "求购", "buying" -> 0
            else -> null
        }
        val searchResult = if (term.isBlank()) {
            gateway.searchOrderResults("", creatorType, fetchCount)
        } else {
            ScmSearchTermExpander.expand(term, entityIndex)
                .asSequence()
                .map { candidate -> gateway.searchOrderResults(candidate, creatorType, fetchCount) }
                .firstOrNull { it.orders.any { order -> order.remainingQuantity > 0 } }
                ?: ScmMarketSearchResult(emptyList(), 0)
        }
        val ordered = if (term.isBlank()) {
            searchResult.orders
                .filter { it.remainingQuantity > 0 }
                .sortedWith(compareBy<MarketOrder> { it.creatorType }.thenBy { it.unitPrice })
        } else {
            searchResult.orders
                .filter { it.remainingQuantity > 0 }
                .sortedBy { it.unitPrice }
        }
        val totalMatches = searchResult.total ?: ordered.size
        val orders = ordered
            .drop((page - 1) * limit)
            .take(limit)
        if (orders.isEmpty() && page > 1 && totalMatches > 0) {
            return noResult(call, "第 $page 页没有更多 SCM 市场挂单；当前共命中 $totalMatches 条。")
        }
        if (orders.isEmpty()) {
            val target = term.ifBlank {
                when (creatorType) {
                    1 -> "当前出售挂单"
                    0 -> "当前求购挂单"
                    else -> "当前市场订单"
                }
            }
            return noResult(call, "没有查到“$target”的 SCM 市场挂单。")
        }
        val visibleOrders = orders
        val participantLabel = when {
            visibleOrders.all { it.creatorType == 1 } -> "卖家"
            visibleOrders.all { it.creatorType == 0 } -> "买家"
            else -> "交易方"
        }
        val actionLabel = when (participantLabel) {
            "卖家" -> "在卖"
            "买家" -> "在收"
            else -> "挂单"
        }
        val participantCount = visibleOrders
            .map { it.nickname.ifBlank { it.creatorId.toString() } }
            .distinct()
            .size
        val shownUntil = ((page - 1) * limit) + visibleOrders.size
        val remaining = (totalMatches - shownUntil).coerceAtLeast(0)
        val summaryHeader = buildString {
            append("当前有 $participantCount 个$participantLabel$actionLabel")
            append("；共命中 $totalMatches 条，第 $page 页展示 ${visibleOrders.size} 条")
            if (remaining > 0) append("，还有 $remaining 条未显示")
        }
        return AgentToolResult(
            call = call,
            summary = (listOf(summaryHeader) + visibleOrders.map {
                buildString {
                    append(it.itemName)
                    append("，")
                    append(if (it.creatorType == 1) "出售" else "求购")
                    append(" ")
                    append(formatPrice(it.unitPrice))
                    append(" aUEC ×")
                    append(it.remainingQuantity)
                    it.nickname.takeIf(String::isNotBlank)?.let { nickname ->
                        append("，")
                        append(if (it.creatorType == 1) "卖家 " else "买家 ")
                        append(nickname)
                    }
                    it.locationName.takeIf(String::isNotBlank)?.let { location -> append("，地点 ").append(location) }
                }
            }).joinToString("\n"),
            facts = listOf(
                AgentFact("${participantLabel}数量", participantCount.toString()),
                AgentFact("命中总数", totalMatches.toString()),
                AgentFact("当前页", page.toString()),
                AgentFact("本页数量", visibleOrders.size.toString()),
                AgentFact("未显示数量", remaining.toString()),
            ) + visibleOrders.flatMap {
                listOfNotNull(
                    AgentFact("订单", it.orderNumber),
                    AgentFact("物品", it.itemName),
                    AgentFact("单价", "${formatPrice(it.unitPrice)} aUEC"),
                    AgentFact("数量", it.remainingQuantity.toString()),
                    it.nickname.takeIf(String::isNotBlank)?.let { nickname ->
                        AgentFact(if (it.creatorType == 1) "卖家" else "买家", nickname)
                    },
                    it.locationName.takeIf(String::isNotBlank)?.let { location -> AgentFact("地点", location) },
                )
            },
            sources = listOf(AgentSource("SCM 市场 API", "remote")),
            confidence = 0.72f,
        )
    }
}

private fun noResult(call: AgentToolCall, summary: String): AgentToolResult =
    AgentToolResult(
        call = call,
        summary = summary,
        facts = emptyList(),
        sources = listOf(AgentSource(summary.substringBefore("未命中"), "remote")),
        confidence = 0f,
    )

object ScmSearchTermExpander {
    private val noise = Regex(
        """(请问|帮我|查一下|查询|查|搜一下|搜|就叫|叫|名称是|名字是|物品是|东西是|你|scm|市场|订单|挂单)""",
        RegexOption.IGNORE_CASE,
    )

    fun expand(term: String, entityIndex: AgentEntityIndex): List<String> {
        val cleaned = clean(term)
        val compact = AgentAliasNormalizer.compact(cleaned)
        val candidates = LinkedHashSet<String>()
        fun add(value: String?) {
            value?.trim()?.takeIf { it.length >= 2 }?.let { candidates += it }
        }
        add(cleaned)
        add(term)
        if (compact.length >= 2) {
            entityIndex.entries.forEach { entity ->
                val values = listOf(entity.displayName, entity.value) + entity.aliases
                if (values.any { fuzzyContains(it, compact) }) {
                    add(entity.displayName)
                    add(entity.value)
                    entity.aliases.forEach(::add)
                }
            }
        }
        return candidates.toList()
    }

    fun clean(term: String): String =
        term.replace(noise, " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun fuzzyContains(value: String, compactTerm: String): Boolean {
        val compactValue = AgentAliasNormalizer.compact(value)
        return compactValue.length >= 2 &&
            (compactValue.contains(compactTerm) || compactTerm.contains(compactValue))
    }
}

private fun JSONObject.blueprintDisplayName(): String {
    val cn = optString("blueprintNameCn").trim()
    val en = optString("blueprintName").trim()
    return when {
        cn.isNotBlank() && en.isNotBlank() && cn != en -> "$cn / $en"
        cn.isNotBlank() -> cn
        else -> en
    }
}

private fun formatPrice(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString() else "%.2f".format(value)

private fun formatPrice(value: BigDecimal): String =
    value.stripTrailingZeros().toPlainString()
