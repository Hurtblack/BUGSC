@file:OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class)
package com.euedrc.bugsc.client

import com.euedrc.bugsc.agent.*
import com.euedrc.bugsc.auth.rsiHangarMoney
import com.euedrc.bugsc.timer.*
import com.euedrc.bugsc.wb.*
import kotlinx.coroutines.*
import scmobiglas.composeapp.generated.resources.Res

internal fun guideBusinessDefinitions(): List<MobiGuideToolDefinition> {
    fun p(name: String, required: Boolean = false, choices: List<String> = emptyList()) = MobiGuideToolParameter(name, "参数 $name；数字也使用精确十进制字符串，最多512字符", required, choices)
    fun d(name: String, text: String, vararg parameters: MobiGuideToolParameter) = MobiGuideToolDefinition(name, text, parameters.toList())
    val local = MobiGuideProtocol.localDefinitions.map { it.copy(description = "${MobiGuideProtocol.localTools[it.name]}；已装配在线目录时线上优先，失败标明本地回退") }
    return local + listOf(
        d("search_local_index", "实际本地跨类索引查询", p("term", true)),
        d("search_online_ship", "线上飞船目录搜索；供应方未装配时不可用", p("query", true), p("limit")),
        d("get_online_ship_detail", "线上完整飞船资料", p("id", true)),
        d("get_online_component_detail", "规范化线上配件资料；契约不支持时明确不可用", p("type", true), p("id", true)),
        d("search_scm_blueprint", "SCM蓝图尚无可用公开契约，返回明确限制", p("term", true)),
        d("search_scm_item", "SCM物品目录名称与ID查询", p("term", true)),
        d("search_market", "SCM市场只读查询，供应方未装配不可用", p("query"), p("side", choices = listOf("buy", "sell")), p("page"), p("limit")),
        d("list_my_orders", "当前账户挂单只读查询；需本轮账户共享许可", p("side", choices = listOf("buy", "sell")), p("page"), p("limit")),
        d("list_my_market_activity", "当前账户挂单和交易状态；不含联系方式"),
        d("manage_my_order", "仅生成挂单操作待确认草稿，绝不提交；须应用内两次用户确认", p("action", true, listOf("edit", "hide", "show", "delete", "quantity_add")), p("orderNumber", true), p("unitPrice"), p("remainingQuantity"), p("status", choices = listOf("visible", "hidden", "show", "hide")), p("expireTime"), p("quality")),
        d("list_warehouse_inventory", "当前账户仓库库存只读分页，精确Long数量", p("query"), p("warehouse"), p("spaceId"), p("page")),
        d("manage_warehouse", "仅生成仓库待确认草稿，绝不提交；须应用内两次用户确认", p("action", true, listOf("create_space", "stock_in", "sell", "stock_out")), p("warehouse"), p("spaceId"), p("location"), p("item"), p("itemId"), p("inventoryId"), p("quantity"), p("quality"), p("attributes"), p("unitPrice"), p("reason", choices = listOf("physical", "manufacturing", "activity", "discarded", "lost", "other")), p("note"), p("description"), p("isDefault", choices = listOf("true", "false")), p("page"), p("query")),
        d("scm_sign_in", "status仅查询；sign只生成待用户确认签到草稿", p("action", choices = listOf("status", "sign"))),
        d("draft_scm_order", "结构化出售/求购挂单草稿；缺字段追问且绝不提交", p("query"), p("side", choices = listOf("buy", "sell")), p("item"), p("quantity"), p("unit_price"), p("quality"), p("location")),
        d("get_daily_wb", "读取并尝试刷新实际WB；显示实时/缓存/内置来源", p("query"), p("limit")),
        d("get_hangar_timer", "尝试现有上游同步并保存机库校准；失败重读本地校准并标来源，无可信校准不伪造时间"),
        d("get_rsi_inventory", "只读当前RSI机库缓存，不登录不刷新；需本轮账户共享许可", p("query"), p("type", choices = listOf("all", "ccu", "ship", "package", "paint", "item")), p("limit")),
        d("get_rsi_server_status", "读取实际RSI状态Feed；失败标缓存，非独立实时探针", p("service", choices = listOf("all", "platform", "pu", "arena"))),
        d("list_app_capabilities", "列出本次实际可调用工具和限制", p("query")),
    )
}

internal class GuideUtilityTools(private val inventory: () -> RsiAccountState? = { null }) {
    suspend fun execute(name: String, values: Map<String, String>): GuideToolResult {
        val query = (values["query"] ?: values["term"]).orEmpty().trim()
        fun result(text: String, source: String, found: Boolean = true, privateData: Boolean = false) = GuideToolResult(
            if (text.length <= 12000) text.ifBlank { "没有匹配结果" } else text.take(11800) + "\n达到本轮长度限制，仅显示部分内容；完整资料请进入对应页面。", source.take(128), found, privateData)
        return when (name) {
            "search_local_index" -> {
                val catalog = loadQueryHomeCatalog()
                val rows = catalog.engine.search(query, 12)
                result(rows.joinToString("\n") { "${it.title}；${it.subtitle}；ID ${it.value ?: "功能入口"}" } +
                    if (catalog.failedDomains.isEmpty()) "" else "\n未加载领域：${catalog.failedDomains.joinToString()}，结果不完整", "本地打包索引", rows.isNotEmpty())
            }
            "get_daily_wb" -> {
                val session = WbSession(object : WbStorage {
                    override suspend fun readCache() = platformReadWbCache()
                    override suspend fun readBundle() = Res.readBytes("files/wb/daily_wb.json").decodeToString(throwOnInvalidSequence = true)
                    override suspend fun readAliases() = Res.readBytes("files/shipfit/zh_aliases.json").decodeToString(throwOnInvalidSequence = true)
                    override suspend fun writeCacheAtomically(text: String) = platformWriteWbCache(text)
                })
                val original = session.load()
                var failed = false
                val snapshot = try { withTimeout(30000) { session.refresh { WbRemoteProtocol(platformWbTransport()).fetch(currentEpochSeconds(), wbGeneratedAt()) }.snapshot } }
                catch (timeout: TimeoutCancellationException) { failed = true; original }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { failed = true; original }
                val limit = (values["limit"]?.toIntOrNull() ?: 8).coerceIn(1, 10)
                val rows = snapshot.catalog.items.filter { query.isBlank() || it.displayName.contains(query, true) || it.nameEn.contains(query, true) }.take(limit)
                result("${if (failed) "实时刷新失败，保留实际快照；" else ""}更新于 ${snapshot.catalog.generatedAt}\n" + rows.joinToString("\n") { "${it.displayName}；WB ${it.warbondPrice.wbMoney(it.currency)}；原价 ${it.standardPrice.wbMoney(it.currency)}" }, "每日WB ${snapshot.source.label}", rows.isNotEmpty())
            }
            "get_hangar_timer" -> GuideTimerTool().execute()
            "get_rsi_server_status" -> {
                val repository = ToolStatusRepository(platformQueryToolSettings())
                var failed = false
                val reading = try { withTimeout(30000) { repository.refresh() } }
                catch (timeout: TimeoutCancellationException) { failed = true; repository.loadCache() }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { failed = true; repository.loadCache() }
                if (reading == null) result("服务状态不可用；没有可靠缓存，不推定服务正常", "RSI状态不可用", false)
                else {
                    val snapshot = reading.snapshot
                    val rows = listOf("platform" to "Platform：${snapshot.platform.label}", "pu" to "Persistent Universe：${snapshot.persistentUniverse.label}", "arena" to "Arena Commander：${snapshot.arenaCommander.label}")
                    result("${if (failed) "刷新失败，使用缓存；" else ""}Feed事件推断，非独立服务探测；更新时间epoch秒 ${snapshot.updatedAt}\n" + rows.filter { values["service"].isNullOrBlank() || values["service"] == "all" || it.first == values["service"] }.joinToString("\n") { it.second }, "RSI status feed ${if (reading.source == ToolStatusSource.FRESH) "新读取" else "缓存"}")
                }
            }
            "get_rsi_inventory" -> {
                val state = inventory()
                if (state == null || !state.session.isLoggedIn) result("请先在RSI机库登录并刷新库存", "RSI机库缓存不可用", false, true)
                else {
                    val type = values["type"] ?: "all"
                    val limit = (values["limit"]?.toIntOrNull() ?: 20).coerceIn(1, 80)
                    fun category(item: com.euedrc.bugsc.auth.RsiHangarItem): String {
                        val text = "${item.name} ${item.contains}".lowercase()
                        val upgrade = Regex("^\\s*Upgrade\\s*-\\s*(.+?)\\s+to\\s+(.+?)(?:\\s+(Warbond|Standard)\\s+Edition)?\\s*$", RegexOption.IGNORE_CASE).find(item.name)
                        return when {
                            upgrade != null -> "ccu"
                            listOf("paint", "livery", "skin", "paint pack").any { it in text } -> "paint"
                            listOf("starter pack", "package", "game package", "star citizen digital download").any { it in text } -> "package"
                            item.canUpgrade -> "ship"
                            else -> "item"
                        }
                    }
                    val matching = state.inventory.filter { (query.isBlank() || it.name.contains(query, true) || it.contains.contains(query, true)) && (type == "all" || category(it) == type) }
                    result("${if (state.inventoryComplete) "完整已读取库存" else "库存可能不完整"}；${if (state.inventoryFromCache) "恢复缓存" else "本进程读取"}；命中${matching.size}条，列前${minOf(matching.size, limit)}条\n" + matching.take(limit).joinToString("\n") { "${it.name}；${rsiHangarMoney(it)}；保险 ${it.insurance}；页码 ${it.page}；内容 ${it.contains}" }, "当前RSI机库缓存", matching.isNotEmpty(), true)
                }
            }
            else -> result("当前工具不可用", "工具不可用", false)
        }
    }
}
