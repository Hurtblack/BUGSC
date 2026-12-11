@file:OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.euedrc.bugsc.client

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.euedrc.bugsc.blueprint.BlueprintSummary
import com.euedrc.bugsc.blueprint.IndexedBlueprint
import com.euedrc.bugsc.blueprint.MissionSummary
import com.euedrc.bugsc.blueprint.RewardMission
import com.euedrc.bugsc.ui.Mobi
import com.euedrc.bugsc.ui.MobiText
import kotlinx.coroutines.CancellationException

/*
 * 蓝图图鉴页的改版实现。
 *
 * 结构与预览稿一致：搜索行、分类筹码、结果列表；详情页为单块 Hero 加材料槽位、
 * 属性结果与获取任务三组信息，底部无独立动作区。
 *
 * 既有状态、事件、埋点与数据源调用保持不变：搜索、分类、详情路由与品质草稿
 * 仍由本页持有，返回与跨蓝图任务跳转的层级不变。
 */

private val blueprintCategories = linkedMapOf(
    "All" to "全部", "Armour" to "装甲", "Vehiclegear" to "载具",
    "Weapons" to "武器", "Ammo" to "弹药",
)

@Composable
fun BlueprintCatalogPage(
    modifier: Modifier = Modifier,
    initialQuery: String? = null,
    catalogService: ClientCatalogService = ClientOnlineServices.Disabled.catalog,
) {
    val online = rememberOnlineCatalogEntryOwner(catalogService, OnlineCatalogEntryKind.BLUEPRINT)
    var catalog by remember { mutableStateOf<PackagedDiskCatalog?>(null) }
    var summaries by remember { mutableStateOf(emptyList<BlueprintSummary>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    var search by rememberSaveable { mutableStateOf("") }
    var editingSearch by remember { mutableStateOf(false) }
    var category by rememberSaveable { mutableStateOf("All") }
    // Routes keep the original blueprint and mission available through reward drill-down.
    var routes by rememberSaveable { mutableStateOf(listOf<String>()) }
    var draftKeys by rememberSaveable { mutableStateOf(listOf<String>()) }
    var draftValues by rememberSaveable { mutableStateOf(listOf<Int>()) }
    // The expanded result set belongs to the query that produced it.
    var expandedQuery by rememberSaveable { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val detailStates = rememberSaveableStateHolder()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current

    fun hideKeyboard() {
        focus.clearFocus()
        keyboard?.hide()
    }

    fun draft(key: String, default: Int): Int {
        val index = draftKeys.indexOf(key)
        return if (index < 0) default else draftValues[index]
    }

    fun setDraft(key: String, value: Int) {
        val index = draftKeys.indexOf(key)
        if (index < 0) {
            draftKeys = draftKeys + key
            draftValues = draftValues + value
        } else {
            draftValues = draftValues.toMutableList().also { it[index] = value }
        }
    }

    LaunchedEffect(initialQuery) {
        initialQuery?.let {
            search = it
            category = "All"
            routes = emptyList()
            listState.scrollToItem(0)
        }
    }

    LaunchedEffect(attempt) {
        error = null
        try {
            val repository = PackagedDiskCatalog.open()
            summaries = repository.blueprints()
            catalog = repository
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "蓝图加载失败"
        }
    }

    Box(modifier.fillMaxWidth()) {
        MobiBackdrop(Modifier.matchParentSize())
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = clientPagePadding),
            verticalArrangement = Arrangement.spacedBy(Mobi.Gap),
        ) {
            if (routes.isEmpty()) {
                BlueprintHomeSearchField(
                    value = search,
                    onValueChange = { search = it; listState.requestScrollToItem(0) },
                    label = "搜索蓝图或材料",
                    editing = editingSearch,
                    onEditingChange = { editingSearch = it },
                    onHideKeyboard = ::hideKeyboard,
                    onSubmit = { hideKeyboard() },
                )
                OnlineCatalogEntryPanel(online, search, ::hideKeyboard)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    blueprintCategories.forEach { (key, label) ->
                        val selected = key == category
                        BlueprintHomeChip(
                            if (selected) "✓ $label" else label,
                            selected,
                            onClick = {
                                category = key
                                listState.requestScrollToItem(0)
                                hideKeyboard()
                            },
                        )
                    }
                }
            }
            when {
                error != null -> {
                    BlueprintHomeNotice("蓝图加载失败：$error", tone = BlueprintHomeTone.Error)
                    BlueprintHomeSecondaryButton("重试加载蓝图", { attempt++ })
                }
                catalog == null -> {
                    MobiText("正在加载蓝图", size = 14.sp, color = Mobi.T2)
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mobi.Cyan)
                }
                else -> {
                    val current = catalog!!
                    if (routes.isEmpty()) {
                        val found = remember(summaries, search, category) {
                            summaries.filter { it.matches(search, category) }.sortedBy { it.displayName }
                        }
                        val expanded = expandedQuery != null && expandedQuery == search
                        // A browsed catalog shows a short preview; an explicit search lists every hit.
                        val visible = if (search.isNotBlank() || expanded) found else found.take(BLUEPRINT_HOME_PREVIEW_ROWS)
                        Column(Modifier.weight(1f)) {
                            MobiText(
                                listOfNotNull(
                                    current.gameVersion,
                                    current.dataVersion?.let { "数据版本 $it" },
                                    "${summaries.size} 个蓝图",
                                ).joinToString(" · "),
                                size = 12.sp,
                                color = Mobi.T3,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                            LazyColumn(
                                Modifier.fillMaxWidth().weight(1f),
                                state = listState,
                                contentPadding = PaddingValues(bottom = 12.dp),
                            ) {
                                if (found.isEmpty()) {
                                    item(key = "bp:empty", contentType = "empty") {
                                        MobiText(
                                            if (summaries.isEmpty()) "暂无蓝图数据" else "没有匹配的蓝图",
                                            size = 14.sp,
                                            color = Mobi.T2,
                                            modifier = Modifier.padding(vertical = 12.dp),
                                        )
                                    }
                                }
                                items(visible, key = { it.nameEn }, contentType = { "blueprint" }) { blueprint ->
                                    BlueprintHomeResultRow(blueprint, search) {
                                        routes = listOf("B|${blueprint.nameEn}")
                                        hideKeyboard()
                                    }
                                }
                                if (search.isBlank() && !expanded && found.size > BLUEPRINT_HOME_PREVIEW_ROWS) {
                                    item(key = "bp:more", contentType = "more") {
                                        BlueprintHomeSecondaryButton(
                                            "展开全部 ${found.size} 个蓝图",
                                            { expandedQuery = search },
                                            compact = true,
                                            modifier = Modifier.padding(top = 6.dp),
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        val route = routes.lastOrNull()
                        val previous = routes.dropLast(1).lastOrNull()
                        val backLabel = when {
                            previous?.startsWith("M|") == true -> "返回任务"
                            previous != null -> "返回蓝图"
                            else -> "返回列表"
                        }
                        detailStates.SaveableStateProvider("${routes.size}:$route") {
                            BlueprintRouteDetail(
                                current,
                                route ?: "",
                                backLabel,
                                ::draft,
                                ::setDraft,
                                onBack = { routes = routes.dropLast(1) },
                                onOpen = { routes = routes + it },
                                modifier = Modifier.weight(1f),
                                online = online,
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class CatalogRouteResult(
    val blueprint: IndexedBlueprint? = null,
    val related: List<MissionSummary> = emptyList(),
    val mission: RewardMission? = null,
    val labels: Map<String, String> = emptyMap(),
    val available: Set<String> = emptySet(),
    val identity: CatalogLocalIdentity? = null,
    val identities: List<CatalogLocalIdentity> = emptyList(),
)

internal suspend fun catalogRouteIdentities(catalog: PackagedDiskCatalog, selected: CatalogLocalIdentity): List<CatalogLocalIdentity> = try {
    val identities = when (selected.resource) {
        "crafts" -> catalog.blueprints().map { CatalogLocalIdentity("crafts", it.nameEn, names = listOf(it.nameEn, it.displayName)) }
        "missions" -> {
            val missions = catalog.missions()
            val complete = missions.all { it.identity != null }
            // Every candidate gets the same complete alias projection. A historical/mixed index
            // can still match exact GUIDs, but must not claim a selected English name is unique.
            missions.map { CatalogLocalIdentity("missions", it.guid,
                if (complete) it.identity!!.stableIds else listOf(it.guid),
                if (complete) it.identity!!.names else emptyList()) }
        }
        else -> emptyList()
    }
    if (selected.resource == "missions") identities else identities.filterNot { it.key == selected.key } + selected
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    // Missing identity indexes cannot disable usable local details or justify a name-only guess.
    emptyList()
}

/**
 * 详情路由：蓝图与任务共用同一层路由，返回标签由上一层路由决定。
 * 返回动作固定在滚动区之外，读取详情末尾时仍可立即返回。
 */
@Composable
internal fun BlueprintRouteDetail(
    catalog: PackagedDiskCatalog,
    route: String,
    backLabel: String,
    draft: (String, Int) -> Int,
    setDraft: (String, Int) -> Unit,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    modifier: Modifier,
    online: OnlineCatalogEntryAccess? = null,
) {
    val state = rememberLazyListState()
    var attempt by remember(route) { mutableIntStateOf(0) }
    var detail by remember(route, attempt) { mutableStateOf<CatalogRouteResult?>(null) }
    var failure by remember(route, attempt) { mutableStateOf<String?>(null) }
    LaunchedEffect(catalog, route, attempt) {
        try {
            val key = route.substring(2)
            detail = if (route.startsWith("M|")) {
                val payload = catalog.missionWithLabels(key)
                val mission = payload?.mission
                val names = mission?.blueprints.orEmpty().map { it.nameEn }
                val identity = mission?.let {
                    CatalogLocalIdentity("missions", it.guid, listOfNotNull(it.guid, it.debugName), listOfNotNull(it.title, it.titleCn, it.debugName))
                }
                CatalogRouteResult(
                    mission = mission,
                    labels = payload?.labels.orEmpty(),
                    available = catalog.availableBlueprints(names),
                    identity = identity,
                    identities = identity?.let { catalogRouteIdentities(catalog, it) }.orEmpty(),
                )
            } else {
                val blueprint = catalog.blueprint(key)
                val guids = blueprint?.missionGuids.orEmpty()
                val identity = blueprint?.let {
                    CatalogLocalIdentity("crafts", it.blueprint.nameEn, listOf(it.blueprint.blueprintId), listOf(it.blueprint.nameEn, it.displayName(it.blueprint.nameEn)))
                }
                CatalogRouteResult(
                    blueprint = blueprint,
                    related = catalog.relatedMissions(guids),
                    identity = identity,
                    identities = identity?.let { catalogRouteIdentities(catalog, it) }.orEmpty(),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e.message ?: "详情加载失败"
        }
    }
    val result = detail
    if (result == null) {
        Column(modifier) {
            BlueprintHomeGhostButton(backLabel, onBack, icon = "back")
            if (failure == null) {
                MobiText("正在加载详情", size = 14.sp, color = Mobi.T2, modifier = Modifier.padding(top = 12.dp))
            } else {
                BlueprintHomeNotice("详情加载失败：$failure", tone = BlueprintHomeTone.Error, modifier = Modifier.padding(top = 8.dp))
                BlueprintHomeSecondaryButton("重试加载详情", { attempt++ }, compact = true, modifier = Modifier.padding(top = 8.dp))
            }
        }
        return
    }
    val supplement = if (online != null && result.identity != null) onlineCatalogSupplement(online, result.identity, result.identities) else null
    Column(modifier) {
        BlueprintHomeGhostButton(backLabel, onBack, icon = "back")
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            state = state,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp),
        ) {
            when {
                result.mission != null -> missionItems(result.labels, result.available, result.mission, onOpen)
                result.blueprint != null -> blueprintItems(result.blueprint, result.related, draft, setDraft, onOpen)
                else -> item { MobiText("来源数据未提供此详情", size = 14.sp, color = Mobi.T2) }
            }
            supplement?.let { entry ->
                item(key = "online:supplement", contentType = "online-supplement") { OnlineCatalogSupplementView(entry) }
            }
        }
    }
}
