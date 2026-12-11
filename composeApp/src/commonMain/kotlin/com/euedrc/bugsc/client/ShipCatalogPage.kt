@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.euedrc.bugsc.client

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.euedrc.bugsc.data.ShipDataSource
import com.euedrc.bugsc.shipfit.*
import com.euedrc.bugsc.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * 飞船目录页的改版实现。
 *
 * 只替换呈现：搜索、在线目录查询、飞船详情与配装入口的状态、埋点与数据源调用保持不变。
 * 版式与 Android 端同一套：深空底 + 单面列表 + 媒体 Hero + 数据分组，
 * 面用「内描边 + 顶边受光」，圆角 12–16dp，页面横向内边距 16dp。
 */

/** 搜索结果先显示的条数，更多结果由「展开全部」给出。 */
private const val SHIP_HOME_PREVIEW_ROWS = 5

@Composable
fun ShipCatalogPage(
    modifier: Modifier = Modifier,
    catalogService: ClientCatalogService = ClientOnlineServices.Disabled.catalog,
) {
    var repository by remember { mutableStateOf<PackagedDiskCatalog?>(null) }
    var searchIndex by remember { mutableStateOf<ShipSearchResolver.Index?>(null) }
    var summaries by remember { mutableStateOf<List<ShipCard>?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedOnline by rememberSaveable { mutableStateOf(false) }
    var selectedOnlineTitle by rememberSaveable { mutableStateOf("") }
    // The expanded state belongs to the query that produced it, so a restored draft keeps its length.
    var expandedQuery by rememberSaveable { mutableStateOf<String?>(null) }
    val online = remember(catalogService) { ApplicationOnlineCatalog.forService(catalogService) }
    DisposableEffect(online) {
        val opening = online.enterPage()
        onDispose { online.leavePage(opening) }
    }
    val listState = rememberLazyListState()
    val detailStates = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    val editors = LocalShipFitEditors.current ?: remember(scope) { ShipFitEditorOwner(scope) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun hideKeyboard() { focus.clearFocus(); keyboard?.hide() }
    LaunchedEffect(online, selectedId, selectedOnline) {
        if (selectedOnline) selectedId?.let { online.restoreDetail(CatalogHit("ships", it, selectedOnlineTitle)) }
    }
    LaunchedEffect(attempt) {
        failure = null
        try {
            val catalog = PackagedDiskCatalog.open()
            val rows = catalog.ships()
            val prepared = withContext(Dispatchers.Default) { ShipSearchResolver.index(rows) }
            currentCoroutineContext().ensureActive()
            searchIndex = prepared
            summaries = rows
            repository = catalog
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) { failure = error.message ?: "飞船加载失败" }
    }
    Box(modifier.fillMaxWidth()) {
        MobiBackdrop(Modifier.matchParentSize())
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = clientPagePadding),
            verticalArrangement = Arrangement.spacedBy(Mobi.Gap),
        ) {
            val id = selectedId
            val catalog = repository
            if (id != null) {
                ShipHomeGhostButton(
                    "返回飞船列表",
                    { online.cancel(); selectedId = null; selectedOnline = false },
                    icon = "back",
                )
            } else {
                ShipHomeSearchField(
                    value = query,
                    onValueChange = { query = it; listState.requestScrollToItem(0) },
                    label = "搜索飞船",
                    editing = editing,
                    onEditingChange = { editing = it },
                    onHideKeyboard = ::hideKeyboard,
                    onClear = { query = ""; listState.requestScrollToItem(0) },
                    onSubmit = { hideKeyboard(); online.search(query) },
                )
                if (online.available) {
                    ShipHomeSecondaryButton(
                        if (online.searchLoading) "在线查询中" else "在线查询",
                        { hideKeyboard(); online.search(query) },
                        compact = true,
                        enabled = query.isNotBlank() && !online.searchLoading,
                    )
                } else {
                    ShipHomeCaption("当前客户端未接入在线目录，本地查询仍可用")
                }
                online.searchMessage?.let { ShipHomeNotice(it, tone = ShipHomeTone.Error) }
                if (online.searchLoading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mobi.Cyan)
            }
            when {
                id != null && selectedOnline -> detailStates.SaveableStateProvider("online:${id}") {
                    OnlineCatalogSelectedShip(online, CatalogHit("ships", id, selectedOnlineTitle), catalog, editors, Modifier.weight(1f))
                }
                failure != null && online.searchResult == null -> {
                    ShipHomeNotice("飞船加载失败：${failure}", tone = ShipHomeTone.Error)
                    ShipHomeSecondaryButton("重试加载飞船", { attempt++ })
                }
                (catalog == null || summaries == null) && online.searchResult == null -> {
                    MobiText("正在加载飞船", size = 14.sp, color = Mobi.T2)
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mobi.Cyan)
                }
                id != null && catalog != null -> detailStates.SaveableStateProvider(id) {
                    SelectedShipDetail(id, editors, Modifier.weight(1f), catalog)
                }
                else -> {
                    val rows = remember(searchIndex, query) { searchIndex?.search(query).orEmpty() }
                    val expanded = expandedQuery != null && expandedQuery == query
                    val visible = if (expanded) rows else rows.take(SHIP_HOME_PREVIEW_ROWS)
                    LazyColumn(
                        Modifier.weight(1f),
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(0.dp),
                    ) {
                        online.searchResult?.let { snapshot ->
                            item(key = "ship:online-note", contentType = "note") {
                                ShipHomeCaption(
                                    "${if (snapshot.source == ShipDataSource.ONLINE) "在线目录" else "上次成功在线搜索（缓存）"} · 查询：${snapshot.query} · ${snapshot.hits.size}项（最多12项）",
                                )
                            }
                            if (snapshot.hits.isEmpty()) item(key = "ship:online-empty", contentType = "empty") {
                                MobiText("在线查询没有匹配结果", size = 14.sp, color = Mobi.T2, modifier = Modifier.padding(vertical = 8.dp))
                            }
                            items(snapshot.hits, key = { "online:${it.id}" }, contentType = { "online" }) { hit ->
                                ShipSearchRow(hit.title, null, if (snapshot.source == ShipDataSource.ONLINE) "在线目录匹配" else "已缓存在线匹配") {
                                    selectedId = hit.id; selectedOnline = true; selectedOnlineTitle = hit.title
                                    hideKeyboard(); online.select(hit)
                                }
                            }
                        }
                        failure?.let { item(key = "ship:local-failure", contentType = "note") {
                            ShipHomeNotice("本地目录加载失败，可重试", tone = ShipHomeTone.Error)
                            ShipHomeSecondaryButton("重试加载飞船", { attempt++ }, compact = true)
                        } }
                        item(key = "ship:count", contentType = "note") {
                            MobiText(
                                "${rows.size} 艘飞船 · 本地打包数据",
                                size = 12.sp,
                                color = Mobi.T3,
                                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                            )
                        }
                        if (rows.isEmpty()) item(key = "ship:empty", contentType = "empty") {
                            MobiText(
                                if (summaries?.isEmpty() == true) "暂无飞船数据" else "没有匹配的本地飞船",
                                size = 14.sp,
                                color = Mobi.T2,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        }
                        itemsIndexed(visible, key = { _, ship -> ship.id }, contentType = { _, _ -> "ship" }) { index, ship ->
                            val maker = ship.manufacturer
                            if (index == 0 || maker != visible[index - 1].manufacturer) {
                                ShipHomeGroupLabel(maker ?: "制造商未提供")
                            }
                            ShipSearchRow(ship.zhName ?: ship.name, ship.name.takeIf { ship.zhName != null && it != ship.zhName }, null) {
                                online.cancel(); selectedId = ship.id; selectedOnline = false; hideKeyboard()
                            }
                        }
                        if (!expanded && rows.size > SHIP_HOME_PREVIEW_ROWS) {
                            item(key = "ship:more", contentType = "more") {
                                ShipHomeSecondaryButton(
                                    "展开全部 ${rows.size} 艘飞船",
                                    { expandedQuery = query },
                                    compact = true,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 列表行：船名、英文名与来源；整行可点。 */
@Composable
private fun ShipSearchRow(title: String, english: String?, source: String?, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        MobiText(
            title,
            size = 16.sp,
            weight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        english?.let {
            MobiText(it, size = 13.sp, color = Mobi.T2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        source?.let { MobiText(it, size = 12.sp, color = Mobi.T3) }
    }
    MobiDivider(indent = 0.dp)
}

@Composable
internal fun SelectedShipDetail(id: String, editors: ShipFitEditorOwner, modifier: Modifier, existingCatalog: PackagedDiskCatalog? = null) {
    var catalog by remember(id, existingCatalog) { mutableStateOf(existingCatalog) }
    var ship by remember(id) { mutableStateOf<ShipCard?>(null) }
    var loaded by remember(id) { mutableStateOf(false) }
    var failure by remember(id) { mutableStateOf<String?>(null) }
    var attempt by remember(id) { mutableStateOf(0) }
    var fitting by rememberSaveable(id) { mutableStateOf(false) }
    val childStates = rememberSaveableStateHolder()
    val state = rememberLazyListState()
    LaunchedEffect(existingCatalog, id, attempt) {
        failure = null
        loaded = false
        try {
            val source = existingCatalog ?: PackagedDiskCatalog.open()
            val result = source.ship(id)
            catalog = source
            currentCoroutineContext().ensureActive()
            ship = result
            loaded = true
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) { failure = error.message ?: "详情加载失败" }
    }
    when {
        failure != null -> Column(modifier) {
            ShipHomeNotice("飞船详情加载失败：${failure}", tone = ShipHomeTone.Error)
            ShipHomeSecondaryButton("重试飞船详情", { attempt++ })
        }
        !loaded -> Column(modifier) {
            MobiText("正在加载飞船详情", size = 14.sp, color = Mobi.T2)
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mobi.Cyan)
        }
        ship == null -> Column(modifier) {
            MobiText("本地未找到所选飞船", size = 14.sp, color = Mobi.T2)
            ShipHomeSecondaryButton("重试飞船详情", { attempt++ })
        }
        else -> {
            val current = ship!!
            if (fitting) {
                childStates.SaveableStateProvider("loadout") {
                    ShipLoadoutPage(checkNotNull(catalog), current, editors, { fitting = false }, modifier)
                }
                return
            }
            ShipHomeShipDetail(current, { fitting = true }, state, modifier)
        }
    }
}

/**
 * 飞船详情：媒体 Hero、事实格、基础信息与槽位分组。
 * 只展示本地目录真实提供的读数，缺字段不补默认值。
 */
@Composable
private fun ShipHomeShipDetail(
    ship: ShipCard,
    onFit: () -> Unit,
    state: LazyListState,
    modifier: Modifier = Modifier,
) {
    val facts = remember(ship) {
        buildList {
            ship.cargo?.let { add(ShipHomeFact("货舱", it)) }
            ship.salePriceCents?.let { add(ShipHomeFact("商店参考价", shipPriceText(it), numeric = true)) }
            ship.sizeClass?.let { add(ShipHomeFact("尺寸等级", it.toString())) }
            ship.crew?.let { add(ShipHomeFact("船员", it)) }
        }
    }
    val basics = remember(ship) {
        buildList {
            ship.manufacturer?.let { add("制造商" to it) }
            ship.length?.let { add("长" to "${shipNumber(it)} m") }
            ship.beam?.let { add("宽" to "${shipNumber(it)} m") }
            ship.height?.let { add("高" to "${shipNumber(it)} m") }
        }
    }
    LazyColumn(
        modifier.fillMaxWidth(),
        state = state,
        verticalArrangement = Arrangement.spacedBy(Mobi.Gap),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item(key = "ship:hero", contentType = "hero") { ShipHomeShipHero(ship) }
        item(key = "ship:actions", contentType = "actions") {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ship.officialUrl?.takeIf(String::isNotBlank)?.let {
                    ShipOfficialAction(it, Modifier.weight(1f))
                }
                ShipHomePrimaryButton("配装", onFit, Modifier.weight(1.7f))
            }
        }
        if (facts.isNotEmpty()) {
            item(key = "ship:facts", contentType = "facts") { ShipHomeFactGrid(facts) }
        }
        if (basics.isNotEmpty()) {
            item(key = "ship:basic", contentType = "basic") {
                ShipHomeGroup("基础信息") {
                    basics.forEachIndexed { index, (label, value) ->
                        if (index > 0) MobiDivider(indent = 0.dp)
                        ShipHomeKvText(label, value, numeric = label != "制造商")
                    }
                }
            }
        }
        item(key = "ship:slots", contentType = "slots") {
            ShipHomeGroup("槽位（${ship.slots.size}）") {
                ShipHomeCaption("槽位资料不代表原厂默认装备。")
                if (ship.slots.any { it.key.startsWith("wiki_weapon_") }) {
                    ShipHomeCaption("枪位来源：SC Wiki 展开枪位")
                }
                if (ship.slotPatched) ShipHomeCaption("包含本地槽位修正。")
                if (ship.slots.isEmpty()) {
                    MobiText(
                        "暂无本地槽位资料",
                        size = 13.sp,
                        color = Mobi.T2,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                } else {
                    ship.slots.forEachIndexed { index, slot ->
                        if (index > 0) MobiDivider(indent = 0.dp)
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            MobiText(
                                slot.types.joinToString(" / ") { shipSlotType(it) },
                                size = 14.sp,
                                weight = FontWeight.Medium,
                            )
                            MobiText(slot.key, size = 12.sp, color = Mobi.T2, mono = true)
                            MobiText(
                                "尺寸范围：${slot.minSize?.let { "S${it}" } ?: "未知"} – ${slot.maxSize?.let { "S${it}" } ?: "未知"}",
                                size = 12.sp,
                                color = Mobi.T3,
                            )
                        }
                    }
                }
                MobiText(
                    "槽位列表结束",
                    size = 12.sp,
                    color = Mobi.T3,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

/** 媒体 Hero：船图、名称、来源与制造商；全页只此一个 Hero。 */
@Composable
private fun ShipHomeShipHero(ship: ShipCard) {
    val urls = remember(ship.imageUrl, ship.backupImageUrl) { listOfNotNull(ship.imageUrl, ship.backupImageUrl) }
    val english = ship.name.takeIf { ship.zhName != null && it != ship.zhName }
    MobiSurface(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) {
                CatalogImage(
                    urls,
                    "${ship.name} 飞船图片",
                    Modifier
                        .fillMaxWidth()
                        .height(186.dp),
                    maxEdge = 1024,
                    contentScale = ContentScale.Crop,
                )
                Column(
                    Modifier.padding(start = 14.dp, top = 12.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            MobiText(
                                ship.zhName ?: ship.name,
                                size = 20.sp,
                                weight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (english != null) {
                                Spacer(Modifier.width(8.dp))
                                MobiText(
                                    english,
                                    size = 14.sp,
                                    color = Mobi.T2,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        MobiPill("本地打包数据", MobiPillKind.Cyan)
                    }
                    ship.manufacturer?.let { MobiText(it, size = 13.sp, color = Mobi.T2) }
                }
            }
            MobiTicks()
        }
    }
}

private fun shipNumber(value: Double): String = if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()

private fun shipPriceText(cents: Int): String = "${cents / 100}.${(cents % 100).toString().padStart(2, '0')}"


private fun shipSlotType(type: String): String = when (type) {
    "WeaponGun" -> "舰载枪炮"
    "WeaponDefensive" -> "防御武器 / 反制"
    "MissileLauncher" -> "导弹挂架"
    "Turret" -> "武器炮塔"
    "PowerPlant" -> "电源"
    "Cooler" -> "冷却器"
    "Shield" -> "护盾发生器"
    "QuantumDrive" -> "量子引擎"
    "Radar" -> "雷达"
    "UtilityTurret" -> "多用途炮塔"
    "ToolArm" -> "工具臂"
    else -> "其他槽位"
} + " (${type})"

@Composable
internal fun ShipOfficialAction(url: String, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var opening by remember(url) { mutableStateOf(false) }
    var failed by remember(url) { mutableStateOf(false) }
    Column(modifier) {
        ShipHomeSecondaryButton(
            if (opening) "正在打开飞船官网" else "打开飞船官网",
            {
                scope.launch {
                    opening = true
                    failed = false
                    try { failed = !openShipOfficialUrl(url, ::platformOpenUrlAwait) }
                    finally { opening = false }
                }
            },
            icon = "open",
            enabled = !opening,
        )
        if (failed) ShipHomeCaption("无法打开飞船官网，请重试")
    }
}
