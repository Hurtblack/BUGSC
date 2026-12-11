package com.euedrc.bugsc.client

import com.euedrc.bugsc.agent.*
import com.euedrc.bugsc.scm.ScmClientSession
import kotlinx.coroutines.*

internal sealed interface GuideToolExecution {
    class Data(val result: GuideToolResult) : GuideToolExecution
    class Proposal(val proposal: GuideProposal) : GuideToolExecution
}

/** Ephemeral typed inputs. Neither account credentials nor proposal contents are serialized. */
internal sealed class GuideProposal(internal val session: ScmClientSession, val title: String) {
    class Market(session: ScmClientSession, val mutation: ClientMarketMutation, title: String) : GuideProposal(session, title)
    class Warehouse(session: ScmClientSession, val mutation: ClientWarehouseMutation, title: String) : GuideProposal(session, title)
    class SignIn(session: ScmClientSession) : GuideProposal(session, "SCM 每日签到")
    final override fun toString(): String = "GuideProposal([pending user review])"
}

internal val GUIDE_PRIVATE_TOOLS = setOf("list_my_orders", "list_my_market_activity", "manage_my_order", "list_warehouse_inventory", "manage_warehouse", "scm_sign_in", "draft_scm_order", "get_rsi_inventory")

/** Typed public services only. The executor has no mutation invocation or HTTP implementation. */
internal class GuideBusinessTools(
    private val services: ClientOnlineServices,
    private val session: () -> ScmClientSession,
    private val local: GuideLocalTools,
    private val allowAccountTools: () -> Boolean = { false },
    private val utilities: GuideUtilityTools = GuideUtilityTools(),
) {
    val definitions: List<MobiGuideToolDefinition> get() = guideBusinessDefinitions().filter { it.name !in GUIDE_PRIVATE_TOOLS || allowAccountTools() }

    suspend fun execute(name: String, values: Map<String, String>): GuideToolExecution {
        if (name in GUIDE_PRIVATE_TOOLS && !allowAccountTools()) return data("账户工具结果共享尚未允许；未读取或提交账户数据", "账户工具未授权", false)
        val account = session()
        if (name in GUIDE_PRIVATE_TOOLS && name != "get_rsi_inventory" && (!account.isLoggedIn || account.userId <= 0)) return data("请先登录有效的 SCM 账号，再允许本轮账户工具共享后查询", "SCM 登录需要确认", false, true)
        fun current(service: Any? = null) {
            if (service != null && account.isLoggedIn && !ClientBusinessOwners.isAllowed(service, account)) throw CancellationException("Guide account changed")
            if (name in GUIDE_PRIVATE_TOOLS && name != "get_rsi_inventory" && (!allowAccountTools() || account != session() || !account.isLoggedIn || account.userId <= 0 || !ClientBusinessOwners.isAllowed(service, account))) throw CancellationException("Guide account changed")
        }
        suspend fun <T> read(service: Any?, block: suspend () -> T): T {
            current(service); currentCoroutineContext().ensureActive()
            return block().also { currentCoroutineContext().ensureActive(); current(service) }
        }
        try {
            val query = (values["query"] ?: values["term"]).orEmpty().trim()
            require(values.size <= 20 && values.all { it.key.length <= 64 && it.value.length <= 512 })
            if (name in MobiGuideProtocol.localTools || name == "search_online_ship" || name == "get_online_ship_detail" || name == "get_online_component_detail") return online(name, query, values)
            when (name) {
                "search_scm_blueprint" -> return data("当前公开契约未提供 SCM 蓝图查询；可使用 search_blueprint 的本地/在线目录资料", "工具不可用", false)
                "search_local_index", "get_daily_wb", "get_hangar_timer", "get_rsi_server_status", "get_rsi_inventory" -> {
                    current(); return GuideToolExecution.Data(utilities.execute(name, values).also { currentCoroutineContext().ensureActive(); current() })
                }
                "list_app_capabilities" -> return data(definitions.filter { query.isBlank() || it.name.contains(query, true) || it.description.contains(query, true) }.joinToString("\n") { "${it.name}：${it.description}" } + "\nSCM 蓝图暂无公开契约；未装配的线上供应方只能明确返回不可用。", "当前应用工具装配")
                "search_scm_item" -> {
                    val api = services.market?.takeIf { it.available } ?: return unavailable()
                    if (query.isBlank()) return data("请输入物品关键词", "输入待补全", false)
                    return when (val result = read(api) { api.searchItems(account.takeIf { it.isLoggedIn }, query) }) {
                        is ClientMarketResult.Success -> data(result.value.take(5).joinToString("\n") { "${it.name} / ${it.nameEn}；物品ID ${it.id}" }.ifBlank { "没有匹配物品" }, "SCM 物品查询")
                        is ClientMarketResult.Failure -> unavailable()
                    }
                }
                "search_market", "list_my_orders", "list_my_market_activity", "manage_my_order", "draft_scm_order" -> {
                    val api = services.market?.takeIf { it.available } ?: return unavailable()
                    current(api)
                    val side = when (values["side"]) { "sell" -> ClientMarketType.SELL; "buy" -> ClientMarketType.BUY; else -> null }
                    if (name == "draft_scm_order") {
                        val keyword = values["item"].orEmpty().trim()
                        if (keyword.isBlank() || side == null) return data("草稿需要明确 side（buy/sell）及 item。自然语言请求不会猜测缺失物品或方向", "SCM 草稿待补全", false, true)
                        val items = (read(api) { api.searchItems(account, keyword) } as? ClientMarketResult.Success)?.value.orEmpty()
                        val exact = items.filter { it.name.equals(keyword, true) || it.nameEn.equals(keyword, true) || it.id.toString() == keyword }
                        val item = exact.singleOrNull() ?: return data("物品未唯一确认，请提供精确名称或ID：${items.take(5).joinToString { "${it.name}(${it.id})" }}", "SCM 草稿待选择", false, true)
                        val locations = (read(api) { api.locations(account) } as? ClientMarketResult.Success)?.value.orEmpty()
                        val rawLocation = values["location"].orEmpty()
                        val location = locations.filter { it.name.equals(rawLocation, true) || it.id.toString() == rawLocation }.singleOrNull()
                            ?.takeIf { ClientMarketRules.isLeaf(it.id, locations) } ?: return data("请提供唯一且有效的交易地点", "SCM 草稿待补全", false, true)
                        val count = values["quantity"]?.toIntOrNull() ?: return data("请输入有效数量", "SCM 草稿待补全", false, true)
                        val price = values["unit_price"].orEmpty()
                        val quality = values["quality"]?.takeIf { it.isNotBlank() }?.toIntOrNull()
                        if (values["quality"].orEmpty().isNotBlank() && quality == null) return data("品质必须为0至1000整数", "SCM 草稿待补全", false, true)
                        val draft = ClientMarketPublishDraft(side, location.id, items = listOf(ClientMarketItemDraft(item, count.toString(), price, quality?.toString().orEmpty())))
                        val value = ClientMarketRules.validatePublish(draft).value ?: return data("草稿字段未通过公开规则，请核对数量、价格与品质", "SCM 草稿待补全", false, true)
                        return GuideToolExecution.Proposal(GuideProposal.Market(account, ClientMarketMutation.Create(value), "${side.label} ${item.name} ×$count；单价 $price aUEC；${location.name}"))
                    }
                    val request = ClientMarketListRequest(side, int(values, "page", 1, 1..10000), int(values, "limit", if (name == "search_market") 20 else 5, 1..30), query)
                    val result = read(api) { if (name == "search_market") api.page(account.takeIf { it.isLoggedIn }, request) else api.ownOrders(account, request) }
                    val page = (result as? ClientMarketResult.Success)?.value ?: return unavailable()
                    if (name == "manage_my_order") {
                        val number = values["orderNumber"].orEmpty()
                        var order = page.items.firstOrNull { it.orderNumber == number }
                        if (order == null) order = (read(api) { api.detail(account, number) } as? ClientMarketResult.Success)?.value?.takeIf { it.creatorId == account.userId }
                        order ?: return data("没有确认属于当前账号的该挂单，请先核对编号", "SCM 挂单待核对", false, true)
                        if (values["action"] == "edit") {
                            if (values.containsKey("remainingQuantity")) require(values["remainingQuantity"]?.toIntOrNull() != null)
                            if (values.containsKey("quality")) require(values["quality"]?.toIntOrNull()?.let { it in 0..1000 } == true)
                            if (values.containsKey("expireTime")) require(values["expireTime"] in setOf("7", "14", "permanent", "永久"))
                            if (values.containsKey("status")) require(values["status"] in setOf("hidden", "hide", "visible", "show"))
                        }
                        val mutation = when (values["action"]) {
                            "hide" -> ClientMarketMutation.SetStatus(number, ClientMarketVisibility.HIDDEN)
                            "show" -> ClientMarketMutation.SetStatus(number, ClientMarketVisibility.VISIBLE)
                            "delete" -> ClientMarketMutation.Delete(number)
                            "quantity_add" -> ClientMarketMutation.QuantityAdd(number)
                            "edit" -> ClientMarketMutation.Update(number, values["unitPrice"] ?: order.unitPrice,
                                values["remainingQuantity"]?.toIntOrNull() ?: order.remainingQuantity,
                                when (values["status"]) { "hidden", "hide" -> ClientMarketVisibility.HIDDEN; "visible", "show" -> ClientMarketVisibility.VISIBLE; else -> order.visibility },
                                when (values["expireTime"]) { "14" -> ClientMarketExpiry.FOURTEEN_DAYS; "permanent", "永久" -> ClientMarketExpiry.PERMANENT; else -> ClientMarketExpiry.SEVEN_DAYS }, values["quality"]?.toIntOrNull())
                            else -> return data("请指定 edit/hide/show/delete/quantity_add", "SCM 挂单待补全", false, true)
                        }
                        if (ClientMarketRules.validateMutation(mutation).isNotEmpty()) return data("挂单字段未通过公开规则", "SCM 挂单待补全", false, true)
                        return GuideToolExecution.Proposal(GuideProposal.Market(account, mutation, "${values["action"]} 挂单 $number：${order.itemName}"))
                    }
                    var text = "第${request.page}页，共${page.total}条；仅列本页前${minOf(page.items.size, request.pageSize)}条\n" + page.items.take(request.pageSize).joinToString("\n") { orderText(it) }
                    if (name == "list_my_market_activity") {
                        val transactions = services.transactions?.takeIf { it.available }
                        text += if (transactions == null) "\n交易记录供应方不可用" else {
                            val rows = read(transactions) { transactions.page(account, 1, null) }
                            "\n我的交易（共${rows.total}条，前5条）\n" + rows.items.take(5).joinToString("\n") { "${it.transactionNumber}；${it.itemsName} ×${it.number}；总额 ${it.amount}；交易状态 ${it.transactionStatus}；交付状态 ${it.deliveryStatus}" }
                        }
                    }
                    return data(text, if (name == "search_market") "SCM 市场" else "SCM 我的市场活动", privateData = name != "search_market")
                }
                "list_warehouse_inventory", "manage_warehouse" -> {
                    val api = services.warehouse?.takeIf { it.available } ?: return unavailable()
                    if (name == "manage_warehouse" && !api.supportsWrites) return unavailable()
                    current(api)
                    val spaces = read(api) { api.spaces(account) }
                    val warehouse = values["warehouse"].orEmpty()
                    val spaceId = values["spaceId"]?.toLongOrNull() ?: if (warehouse.isBlank()) null else spaces.filter { it.id.toString() == warehouse || it.name.equals(warehouse, true) }.singleOrNull()?.id
                    if ((warehouse.isNotBlank() || values.containsKey("spaceId")) && spaceId == null && values["action"] != "create_space") return data("仓库未唯一匹配：${spaces.take(10).joinToString { "${it.name}(${it.id})" }}", "仓库待选择", false, true)
                    if (name == "manage_warehouse") {
                        val quantity = values["quantity"]?.toLongOrNull()
                        val mutation: ClientWarehouseMutation = when (values["action"]) {
                            "create_space" -> {
                                val target = values["location"].orEmpty()
                                val location = read(api) { api.locations(account, target) }.filter { it.id.toString() == target || it.name.equals(target, true) }.singleOrNull()?.takeIf { it.warehouseEnabled }
                                    ?: return data("请指定唯一可仓储地点", "仓库待补全", false, true)
                                ClientWarehouseMutation.CreateSpace(ClientWarehouseSpaceDraft(location.id, warehouse, values["description"].orEmpty(), values["isDefault"] == "true"))
                            }
                            "stock_in" -> {
                                val target = values["itemId"] ?: values["item"].orEmpty()
                                val item = read(api) { api.searchItems(account, target) }.filter { it.id.toString() == target || it.name.equals(target, true) || it.nameEn.equals(target, true) }.singleOrNull()
                                    ?: return data("请指定唯一物品名称或ID", "仓库待补全", false, true)
                                val quality = ClientWarehouseQualityDraft(values["quality"].orEmpty(), values["attributes"].orEmpty())
                                if (ClientWarehouseRules.qualityErrors(quality).isNotEmpty()) return data("品质或属性无效", "仓库待补全", false, true)
                                ClientWarehouseMutation.StockIn(ClientWarehouseStockInDraft(spaceId, item.id, quantity ?: 0, ClientWarehouseRules.qualityData(quality), values["note"].orEmpty()))
                            }
                            "stock_out", "sell" -> {
                                val page = read(api) { api.inventory(account, int(values, "page", 1, 1..10000), 20, spaceId, query) }
                                val item = page.items.singleOrNull { it.id.toString() == values["inventoryId"] }
                                    ?: return data("请先查询库存并给出本页 inventoryId；不会猜测库存项", "仓库待核对", false, true)
                                if (values["action"] == "sell") ClientWarehouseMutation.Sell(item, ClientWarehouseSellDraft(quantity ?: 0, values["unitPrice"].orEmpty()))
                                else {
                                    val reason = when (values["reason"]) { "physical" -> ClientWarehouseStockOutReason.PHYSICAL_WITHDRAWAL; "manufacturing" -> ClientWarehouseStockOutReason.MANUFACTURING_CONSUMPTION; "activity" -> ClientWarehouseStockOutReason.ACTIVITY_CONSUMPTION; "discarded" -> ClientWarehouseStockOutReason.DISCARDED; "lost" -> ClientWarehouseStockOutReason.DAMAGED_OR_LOST; "other" -> ClientWarehouseStockOutReason.OTHER; else -> null }
                                        ?: return data("请选择公开出库原因", "仓库待补全", false, true)
                                    ClientWarehouseMutation.StockOut(item, ClientWarehouseStockOutDraft(quantity ?: 0, reason, values["note"].orEmpty()))
                                }
                            }
                            else -> return data("请指定 create_space/stock_in/stock_out/sell", "仓库待补全", false, true)
                        }
                        if (ClientWarehouseRules.validate(mutation).isNotEmpty()) return data("仓库字段未通过规则，请核对数量/价格/地点/备注", "仓库待补全", false, true)
                        return GuideToolExecution.Proposal(GuideProposal.Warehouse(account, mutation, "仓库 ${values["action"]}：数量 ${quantity ?: "--"}，请核对完整预览"))
                    }
                    val pageNo = int(values, "page", 1, 1..10000)
                    val page = read(api) { api.inventory(account, pageNo, 20, spaceId, query) }
                    return data("第${pageNo}页，共${page.total}条\n" + page.items.take(20).joinToString("\n") { "库存ID ${it.id}；${it.itemName}；总数量 ${it.quantity}，预留 ${it.reservedQuantity}，可用 ${ClientWarehouseRules.available(it)}；仓库 ${it.spaceName}(${it.spaceId})" }, "SCM 仓库", privateData = true)
                }
                "scm_sign_in" -> {
                    val api = services.scm.workflows?.takeIf { it.available } ?: return unavailable()
                    current(api)
                    if (values["action"] == "sign") return GuideToolExecution.Proposal(GuideProposal.SignIn(account))
                    val summary = read(api) { api.signInSummary(account) } ?: return unavailable()
                    return data("今日${if (summary.todaySignIn) "已" else "未"}签到；连续${summary.continuousDay}天，累计${summary.totalDay}天", "SCM 签到状态", privateData = true)
                }
                else -> return data("当前工具未接入，未执行任何操作", "工具不可用", false)
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { return data("工具读取或字段验证失败，未执行任何写操作；请核对输入后重试", "工具失败", false, name in GUIDE_PRIVATE_TOOLS) }
    }

    private suspend fun online(name: String, query: String, values: Map<String, String>): GuideToolExecution {
        val api = services.catalog
        if (!api.available) return if (name in MobiGuideProtocol.localTools) GuideToolExecution.Data(local.search(name, query)) else unavailable()
        if (name == "get_online_ship_detail") {
            val id = values["id"].orEmpty(); require(id.isNotBlank())
            return when (val result = api.shipDetail(id)) { is ShipCatalogDetail.Success -> ship(result.record, id); else -> unavailable() }
        }
        if (name == "get_online_component_detail") {
            val id = values["id"].orEmpty(); require(id.isNotBlank())
            val result = api.catalogDetail("components", id)
            return if (result is CatalogDocumentResult.Success && catalogDocumentIsValid(result.document, "components", id)) document(result.document) else unavailable()
        }
        require(query.isNotBlank())
        val kind = when (name) { "search_blueprint" -> OnlineCatalogEntryKind.BLUEPRINT; "search_mining" -> OnlineCatalogEntryKind.MINING; "search_mission" -> OnlineCatalogEntryKind.MISSION; "search_wikelo" -> OnlineCatalogEntryKind.WIKELO; else -> null }
        val resource = kind?.resource ?: "ships"
        var result: CatalogSearchResult = CatalogSearchResult.Success(emptyList())
        for (candidate in kind?.queryCandidates(query) ?: listOf(query)) {
            result = api.search(resource, candidate, int(values, "limit", 5, 1..12))
            currentCoroutineContext().ensureActive()
            if (result !is CatalogSearchResult.Success || result.items.isNotEmpty()) break
        }
        val hits = (result as? CatalogSearchResult.Success)?.items.orEmpty().filter { it.resource == resource && it.id.isNotBlank() && it.title.isNotBlank() }.take(12)
        if (name == "search_online_ship") return data(hits.joinToString("\n") { "${it.title} (${it.id})" }.ifBlank { "暂无有效在线匹配，或服务当前不可用" }, "在线飞船目录", hits.isNotEmpty())
        if (hits.isEmpty()) return GuideToolExecution.Data(local.search(name, query).let { it.copy(text = "在线目录未取得有效结果；以下为实际本地回退。\n${it.text}") })
        if (resource == "ships") {
            val detail = api.shipDetail(hits.first().id)
            currentCoroutineContext().ensureActive()
            return if (detail is ShipCatalogDetail.Success) ship(detail.record, hits.first().id) else GuideToolExecution.Data(local.search(name, query))
        }
        val docs = hits.take(3).mapNotNull { hit -> (api.catalogDetail(resource, hit.id) as? CatalogDocumentResult.Success)?.document?.takeIf { catalogDocumentIsValid(it, resource, hit.id) } }
        val localResult = local.search(name, query)
        return data((if (docs.isEmpty()) "在线搜索命中但规范详情不可用：${hits.take(5).joinToString { "${it.title}(${it.id})" }}" else docs.joinToString("\n\n") { documentText(it) }) + "\n\n本地关联快照（非当前在线字段）：\n${localResult.text}", "在线目录与本地打包数据")
    }
    private fun ship(record: com.euedrc.bugsc.data.ShipRecord, id: String): GuideToolExecution {
        require(record.identity.id == id)
        val facts = onlineCatalogShipFacts(record)
        val slots = mutableListOf<String>()
        val pending = ArrayDeque<Pair<com.euedrc.bugsc.data.ShipSlotDefinition, Int>>()
        record.loadout.slots.take(128).forEach { pending.addLast(it to 0) }
        var limited = record.loadout.slots.size > 128
        while (pending.isNotEmpty() && slots.size < 128) {
            val (slot, depth) = pending.removeFirst()
            slots += "${slot.portName}（${slot.key}）；类型 ${slot.itemType}；尺寸 ${slot.size ?: "未知"}，允许 ${slot.minSize ?: "未知"}至${slot.maxSize ?: "未知"}；数量 ${slot.count}；锁定 ${slot.locked}；默认组件 ${slot.defaultComponentId ?: record.loadout.defaultComponents[slot.key] ?: "未知"}；父挂点 ${slot.parentKey ?: "无"}"
            if (depth < 16) slot.children.take(128).forEach { pending.addLast(it to depth + 1) }
            else if (slot.children.isNotEmpty()) limited = true
            if (slot.children.size > 128) limited = true
        }
        limited = limited || pending.isNotEmpty()
        val components = record.loadout.components.take(40).map { "${it.nameCn ?: it.name}；组件ID ${it.id}；resource ${it.resource}；类型 ${it.type}；尺寸 ${it.size ?: "未知"}；等级 ${it.grade ?: "未知"}；制造商 ${it.manufacturer ?: "未知"}" }
        val equipment = record.equipmentSummary.take(40).map { "${it.nameCn ?: it.name}；类别 ${it.category}；物品ID ${it.itemId}；数量 ${it.count}；尺寸 ${it.size ?: "未知"}" }
        return data("${record.identity.nameCn ?: record.identity.name} ($id)\n" + facts.joinToString("\n") { "${it.first}：${it.second}" } +
            "\n装备概要：\n${equipment.joinToString("\n")}\n挂点结构（最多128项、16层）：\n${slots.joinToString("\n")}\n可续查组件（前40项）：\n${components.joinToString("\n")}" +
            if (limited || record.loadout.components.size > 40 || record.equipmentSummary.size > 40) "\n结构超过本轮上限；完整结构请打开飞船详情" else "", "在线飞船详情")
    }
    private fun document(value: CatalogDocument) = data(documentText(value), value.sourceLabel)
    private fun documentText(value: CatalogDocument) = value.title + "\n来源：${value.sourceLabel}；版本：${value.version ?: "未知"}\n" + value.facts.joinToString("\n") { "${it.label}：${it.value}" } + "\n" + value.sections.joinToString("\n") { "${it.title}：${it.body}" }
    private fun orderText(it: ClientMarketOrder) = "${it.orderNumber}；${it.creatorType.label} ${it.itemName} ×${it.remainingQuantity}；单价 ${it.unitPrice} aUEC；${it.visibility.label}；${it.locationName}"
    private fun int(values: Map<String, String>, key: String, default: Int, range: IntRange) = values[key]?.let { requireNotNull(it.toIntOrNull()).also { n -> require(n in range) } } ?: default
    private fun unavailable() = data("当前供应方不可用或未获得有效结果；未执行任何写操作", "工具不可用", false)
    private fun data(text: String, source: String, found: Boolean = true, privateData: Boolean = false): GuideToolExecution = GuideToolExecution.Data(GuideToolResult(
        if (text.length <= 12000) text.ifBlank { "没有匹配结果" } else text.take(11800) + "\n以上为部分结果，已达到本轮内容上限；完整结果请进入对应页面。", source.take(128), found, privateData))
}
