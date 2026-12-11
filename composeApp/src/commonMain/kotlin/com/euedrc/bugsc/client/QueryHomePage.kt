@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.euedrc.bugsc.client

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import com.euedrc.bugsc.query.*
import com.euedrc.bugsc.ui.Mobi
import com.euedrc.bugsc.ui.MobiChip
import com.euedrc.bugsc.ui.MobiIcon
import com.euedrc.bugsc.ui.MobiIconButton
import com.euedrc.bugsc.ui.MobiSearchField
import com.euedrc.bugsc.ui.MobiTag
import com.euedrc.bugsc.ui.MobiText
import com.euedrc.bugsc.ui.MobiTile
import com.euedrc.bugsc.ui.MobiTopBar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * 查询首页的改版实现。
 *
 * 检索、最近搜索、失败重试与导航行为全部保留，只把呈现改成改版样式：
 * 页面底色用 MobiBackdrop，全局搜索在上，模块快捷方式是一列等宽行（行间 8dp），
 * 不用卡片堆叠。
 */

/** Keep the current result set while details or another primary tab are on screen. */
internal class QueryHomeSearchState {
    var catalog by mutableStateOf<QueryHomeCatalog?>(null)
    var result by mutableStateOf<Result?>(null)

    data class Result(val query: String, val catalog: QueryHomeCatalog?, val rows: List<QuerySearchResult>)
}

@Composable
internal fun QueryHomePage(
    search: QueryHomeSearchState,
    onOpen: (QueryDestination, String?, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    marketAvailable: Boolean = false,
    warehouseAvailable: Boolean = false,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val catalog = search.catalog
    var catalogAttempt by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(catalog == null) }
    val result = search.result
    val results = result?.rows.orEmpty()
    val moduleEngine = remember { LocalQuerySearchEngine(emptyList(), includeHangar = !isIosClient) }
    val store = remember { RecentSearchStore(platformQueryToolSettings()) }
    var recent by remember { mutableStateOf<List<String>>(emptyList()) }
    var recentAttempt by remember { mutableStateOf(0) }
    var historyFailure by rememberSaveable { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var searchFocused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    fun recordQuery(after: (() -> Unit)? = null) {
        focus.clearFocus()
        val submitted = query
        scope.launch {
            try {
                recent = withContext(Dispatchers.Default) { store.remember(submitted); store.load() }
                historyFailure = null
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { historyFailure = "最近搜索保存失败，可重试" }
            after?.invoke()
        }
    }
    LaunchedEffect(catalogAttempt) {
        if (catalogAttempt == 0 && search.catalog != null) return@LaunchedEffect
        loading = true
        try { search.catalog = loadQueryHomeCatalog() }
        finally { loading = false }
    }
    LaunchedEffect(recentAttempt) {
        try {
            recent = withContext(Dispatchers.Default) { store.load() }
            historyFailure = null
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { historyFailure = "最近搜索读取失败，可重试或清除" }
    }
    LaunchedEffect(query, catalog) {
        if (result?.query == query && result.catalog === catalog) return@LaunchedEffect
        val submitted = query
        val engine = catalog?.engine ?: moduleEngine
        val matches = withContext(Dispatchers.Default) { engine.search(submitted) }
        search.result = QueryHomeSearchState.Result(submitted, catalog, matches)
    }
    Box(modifier.fillMaxSize()) {
        if (!isIosClient) MobiBackdrop(Modifier.matchParentSize())
        Column(
            Modifier.fillMaxSize().padding(horizontal = clientPagePadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MobiTopBar("查询")
            if (isIosClient) {
                MobiSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "搜索功能、飞船、蓝图、任务和矿物",
                    modifier = Modifier.fillMaxWidth().onFocusChanged { searchFocused = it.hasFocus },
                    onSubmit = { if (query.isNotBlank()) recordQuery() },
                    showGo = query.isNotBlank(),
                    trailingActions = {
                        if (query.isNotEmpty()) {
                            MobiIconButton("close", "清空搜索", { query = ""; focus.clearFocus() }, ghost = true)
                        }
                        if (searchFocused) {
                            MobiIconButton("chevdown", "收起键盘", { focus.clearFocus() }, ghost = true)
                        }
                    },
                )
            } else {
                OutlinedTextField(
                    query, { query = it }, label = { Text("搜索功能、飞船、蓝图、任务和矿物") },
                    modifier = Modifier.fillMaxWidth().onFocusChanged { searchFocused = it.isFocused }, singleLine = true,
                    shape = RoundedCornerShape(Mobi.RoundedMd),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Mobi.Cyan,
                        unfocusedBorderColor = Mobi.Line2,
                        focusedContainerColor = Color(0x0AFFFFFF),
                        unfocusedContainerColor = Color(0x0AFFFFFF),
                        focusedTextColor = Mobi.T1,
                        unfocusedTextColor = Mobi.T1,
                        focusedLabelColor = Mobi.Cyan,
                        unfocusedLabelColor = Mobi.T2,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { recordQuery() }),
                )
                if (searchFocused || query.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { recordQuery() }, enabled = query.isNotBlank()) { Text("搜索") }
                    if (query.isNotEmpty()) TextButton(onClick = { query = ""; focus.clearFocus() }) { Text("清空搜索") }
                    if (searchFocused) TextButton(onClick = { focus.clearFocus() }) { Text("收起键盘") }
                }
            }
            if (loading) {
                Text("正在准备本地目录，功能入口已可搜索", style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            catalog?.failedDomains?.takeIf { it.isNotEmpty() }?.let { failed ->
                Text("部分本地目录无法加载：${failed.joinToString("、")}", color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { catalogAttempt++ }, enabled = !loading) { Text("重试加载查询目录") }
            }
            historyFailure?.let { failure ->
                Text(failure, color = MaterialTheme.colorScheme.error)
                FlowRow {
                    TextButton(onClick = { recentAttempt++ }) { Text("重试读取最近搜索") }
                    TextButton(onClick = { recordQuery() }, enabled = query.isNotBlank()) { Text("重试保存最近搜索") }
                    TextButton(onClick = {
                        scope.launch {
                            try {
                                withContext(Dispatchers.Default) { store.clear() }
                                recent = emptyList(); historyFailure = null
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { historyFailure = "最近搜索清除失败，可重试" }
                        }
                    }) { Text("清除最近搜索") }
                }
            }
            if (query.isBlank()) {
                LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(bottom = if (isIosClient) 12.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (recent.isNotEmpty()) {
                        item(key = "query-home:recent-header", contentType = "query-recent-header") {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                MobiText("最近搜索", size = 13.sp, color = Mobi.T2, weight = FontWeight.SemiBold, letterSpacing = 0.04.sp, modifier = Modifier.weight(1f))
                                TextButton(onClick = {
                                    scope.launch {
                                        try { withContext(Dispatchers.Default) { store.clear() }; recent = emptyList(); historyFailure = null }
                                        catch (cancelled: CancellationException) { throw cancelled }
                                        catch (_: Exception) { historyFailure = "最近搜索清除失败，可重试" }
                                    }
                                }) { Text("清除最近搜索", color = Mobi.Cyan) }
                            }
                        }
                        item(key = "query-home:recent-terms", contentType = "query-recent-entry") {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                recent.forEach { previous ->
                                    MobiChip(previous, onClick = { query = previous })
                                }
                            }
                        }
                    }
                    items(moduleEngine.modules().sortedBy { when (it.destination) {
                        QueryDestination.INVENTORY -> 5
                        QueryDestination.WAREHOUSE -> 6
                        else -> it.destination.ordinal
                    } }, key = { "query-module:${it.destination}" }, contentType = { "query-module-row" }) { result ->
                        QueryHomeModuleRow(result, marketAvailable, warehouseAvailable, onClick = { focus.clearFocus(); onOpen(result.destination, null, false) })
                    }
                }
            } else if (result?.query != query) {
                Text("正在搜索本地目录")
            } else {
                // At most twelve matches. Keep the measured rows and their touch targets together
                // when the result screen returns, including after a change in orientation.
                key(query) {
                    val resultScroll = rememberScrollState()
                    val scroll = if (result.catalog == null) rememberScrollState() else resultScroll
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(bottom = if (isIosClient) 12.dp else 0.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${results.size} 条本地结果", style = MaterialTheme.typography.bodySmall)
                        if (results.isEmpty()) Text("没有匹配的功能或本地资料")
                        results.forEach { hit ->
                            QueryHomeModuleRow(hit, marketAvailable, warehouseAvailable, onClick = {
                                val route = catalog?.routeQuery(hit)
                                val materialMode = catalog?.materialMode(hit) == true
                                recordQuery { onOpen(hit.destination, route, materialMode) }
                            })
                        }
                    }
                }
            }
        }
    }
}

/**
 * 模块快捷方式：一行等宽行，图标 + 标题 + 来源标 + 说明 + 尾部箭头。
 * 行高与行距保持 8dp，图标与来源取自统一图标表。
 */
@Composable
private fun QueryHomeModuleRow(
    result: QuerySearchResult,
    marketAvailable: Boolean,
    warehouseAvailable: Boolean,
    onClick: () -> Unit,
) {
    val enabled = when (result.destination) {
        QueryDestination.MARKET -> marketAvailable
        QueryDestination.WAREHOUSE -> warehouseAvailable
        else -> true
    }
    val (icon, summary, source) = when (result.destination) {
        QueryDestination.BLUEPRINT -> Triple("query_blueprint", "配方查询 · 品质计算器 · 获取任务", "LOCAL")
        QueryDestination.MISSION -> Triple("query_mission", "星系筛选 · 派系筛选 · 自由搜索", "MISSION")
        QueryDestination.SHIP -> Triple("query_ship", "飞船资料 · 槽位与配装查询", "LOCAL")
        QueryDestination.WIKELO -> Triple("query_wikelo", "兑换清单 · 材料反查 · 声望需求", "LOCAL")
        QueryDestination.MARKET -> Triple("query_market", "出售订单 · 求购订单 · 商品搜索", "MARKET")
        QueryDestination.INVENTORY -> Triple("query_inventory", "登录后查询账号库存 · 飞船 · 物品", "RSI")
        QueryDestination.WAREHOUSE -> Triple("query_inventory", "个人仓库 · 库存与可用数量", "SCM")
        QueryDestination.MINING -> Triple("query_mining", "矿石分布 · 出现概率 · 稀有度 · 含量范围", "LOCAL")
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clip(RoundedCornerShape(Mobi.RoundedMd))
            .drawBehind {
                val y = size.height - 0.5.dp.toPx()
                drawLine(Mobi.Line, Offset(64.dp.toPx(), y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
            }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MobiTile(icon)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MobiText(
                    result.title,
                    size = 16.sp,
                    weight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(8.dp))
                MobiTag(if (enabled) source else "未接入", color = if (enabled) Mobi.Cyan2 else Mobi.T2)
            }
            MobiText(
                if (!enabled) "当前构建未接入此服务" else if (result.value == null) summary else result.subtitle,
                size = 13.sp,
                color = Mobi.T2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        MobiIcon("chevron", size = 18.dp, color = if (enabled) Mobi.T2 else Mobi.T3)
    }
}
