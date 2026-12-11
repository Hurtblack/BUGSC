@file:OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.euedrc.bugsc.client

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.euedrc.bugsc.blueprint.MissionPresenter
import com.euedrc.bugsc.blueprint.MissionSpecialFilter
import com.euedrc.bugsc.blueprint.MissionSummary
import com.euedrc.bugsc.ui.Mobi
import com.euedrc.bugsc.ui.MobiText
import kotlinx.coroutines.CancellationException

/*
 * 任务查询页的改版实现。
 *
 * 结构与预览稿一致：搜索行、筛选开关与筛选面板、结果列表；详情页为单块 Hero
 * 加报酬、前置条件、任务信息与长列表分组。
 *
 * 既有状态、事件、埋点与数据源调用保持不变：查询、筛选、折叠状态、详情路由与
 * 品质草稿仍由本页持有，筛选控件的无障碍文案保持既有形态。
 */

/** 搜索结果先显示的条数，更多结果由「展开全部」给出。 */
private const val MISSION_HOME_PREVIEW_ROWS = 5

@Composable
fun MissionCatalogPage(
    modifier: Modifier = Modifier,
    initialQuery: String? = null,
    catalogService: ClientCatalogService = ClientOnlineServices.Disabled.catalog,
) {
    val online = rememberOnlineCatalogEntryOwner(catalogService, OnlineCatalogEntryKind.MISSION)
    var catalog by remember { mutableStateOf<PackagedDiskCatalog?>(null) }
    var missions by remember { mutableStateOf(emptyList<MissionSummary>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    var search by rememberSaveable { mutableStateOf("") }
    var editingSearch by remember { mutableStateOf(false) }
    var system by rememberSaveable { mutableStateOf("__all__") }
    var faction by rememberSaveable { mutableStateOf("__all__") }
    var legality by rememberSaveable { mutableStateOf(MissionSpecialFilter.ALL.name) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var routes by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var draftKeys by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var draftValues by rememberSaveable { mutableStateOf(emptyList<Int>()) }
    // The expanded result set belongs to the query that produced it.
    var expandedQuery by rememberSaveable { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val details = rememberSaveableStateHolder()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current

    fun hideKeyboard() {
        focus.clearFocus()
        keyboard?.hide()
    }

    fun draft(key: String, default: Int): Int = draftKeys.indexOf(key).let { if (it < 0) default else draftValues[it] }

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
            system = "__all__"
            faction = "__all__"
            legality = MissionSpecialFilter.ALL.name
            routes = emptyList()
            listState.scrollToItem(0)
        }
    }

    LaunchedEffect(attempt) {
        error = null
        try {
            val repository = PackagedDiskCatalog.open()
            missions = repository.missions()
            catalog = repository
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "任务加载失败"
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
                MissionHomeSearchField(
                    value = search,
                    onValueChange = { search = it; listState.requestScrollToItem(0) },
                    label = "搜索任务",
                    editing = editingSearch,
                    onEditingChange = { editingSearch = it },
                    onHideKeyboard = ::hideKeyboard,
                    onSubmit = { hideKeyboard() },
                )
            }
            when {
                error != null -> {
                    MobiText("任务加载失败：$error", size = 14.sp, color = Mobi.Red)
                    TextButton(onClick = { attempt++ }) { Text("重试加载任务", color = Mobi.Cyan) }
                }
                catalog == null -> {
                    MobiText("正在加载任务", size = 14.sp, color = Mobi.T2)
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mobi.Cyan)
                }
                else -> {
                    val current = catalog!!
                    val systems = remember(missions) {
                        missions.flatMap { it.availableSystems }.filter(String::isNotBlank).distinct().sorted()
                    }
                    val factions = remember(missions) {
                        missions.mapNotNull { it.displayFaction }.filter(String::isNotBlank).distinct().sorted()
                    }
                    val found = remember(missions, search, system, faction, legality) {
                        missions.filter { it.matches(search, system, faction, MissionSpecialFilter.valueOf(legality)) }
                            .sortedByDescending { it.rewardUec }
                    }
                    val selections = listOfNotNull(
                        when (MissionSpecialFilter.valueOf(legality)) {
                            MissionSpecialFilter.ALL -> null
                            MissionSpecialFilter.LAWFUL -> "合法性：合法"
                            MissionSpecialFilter.ILLEGAL -> "合法性：非法"
                        },
                        system.takeUnless { it == "__all__" }?.let { "星系：$it" },
                        faction.takeUnless { it == "__all__" }?.let { "派系：$it" },
                    )
                    if (routes.isEmpty()) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(onClick = {
                                expanded = !expanded
                                hideKeyboard()
                            }) { Text(if (expanded) "收起筛选" else "展开筛选", color = Mobi.Cyan) }
                            MobiText("${found.size} / ${missions.size} 个任务", size = 12.sp, color = Mobi.T3)
                        }
                        if (selections.isNotEmpty()) {
                            MobiText(selections.joinToString(" · "), size = 12.sp, color = Mobi.T2)
                        }
                        if (expanded) {
                            MissionHomeFilterPanel(
                                legality = legality,
                                onLegality = {
                                    legality = it
                                    hideKeyboard()
                                },
                                system = system,
                                systems = systems,
                                onSystem = {
                                    system = it
                                    hideKeyboard()
                                },
                                faction = faction,
                                factions = factions,
                                onFaction = {
                                    faction = it
                                    hideKeyboard()
                                },
                            )
                        }
                        OnlineCatalogEntryPanel(online, search, ::hideKeyboard)
                        val expandedResults = expandedQuery != null && expandedQuery == search
                        // A browsed catalog shows a short preview; an explicit search lists every hit.
                        val visible = if (search.isNotBlank() || expandedResults) found else found.take(MISSION_HOME_PREVIEW_ROWS)
                        LazyColumn(
                            Modifier.weight(1f),
                            state = listState,
                            contentPadding = PaddingValues(bottom = 12.dp),
                        ) {
                            if (found.isEmpty()) {
                                item(key = "mission:empty", contentType = "empty") {
                                    MobiText(
                                        if (missions.isEmpty()) "暂无任务数据" else "没有匹配的任务",
                                        size = 14.sp,
                                        color = Mobi.T2,
                                        modifier = Modifier.padding(vertical = 12.dp),
                                    )
                                }
                            }
                            items(visible, key = { it.guid }, contentType = { "mission" }) { mission ->
                                MissionHomeResultRow(mission) {
                                    routes = listOf("M|${mission.guid}")
                                    hideKeyboard()
                                }
                            }
                            if (search.isBlank() && !expandedResults && found.size > MISSION_HOME_PREVIEW_ROWS) {
                                item(key = "mission:more", contentType = "more") {
                                    TextButton(onClick = { expandedQuery = search }) {
                                        Text("展开全部 ${found.size} 个任务", color = Mobi.Cyan)
                                    }
                                }
                            }
                        }
                    } else {
                        val route = routes.last()
                        val previous = routes.dropLast(1).lastOrNull()
                        val back = when {
                            previous == null -> "返回列表"
                            previous.startsWith("M|") -> "返回任务"
                            else -> "返回蓝图"
                        }
                        details.SaveableStateProvider("${routes.size}:$route") {
                            BlueprintRouteDetail(
                                current,
                                route,
                                back,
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

/** 任务结果行：名称、上下文、报酬与共享状态，整行可点。 */
@Composable
private fun MissionHomeResultRow(mission: MissionSummary, onOpen: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        MobiText(
            mission.displayTitle,
            size = 16.sp,
            weight = FontWeight.SemiBold,
            maxLines = 2,
        )
        val context = MissionPresenter.listContext(mission.cardSecondaryLine, mission.listFlags)
        if (context.isNotEmpty()) {
            MobiText(context, size = 13.sp, color = Mobi.T2)
        }
        Row(
            Modifier.padding(top = 4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            MobiText(
                MissionPresenter.listReward(mission.rewardUec),
                size = 14.sp,
                mono = true,
                weight = FontWeight.Medium,
                color = if (mission.rewardUec == null) Mobi.T2 else Mobi.Cyan,
            )
            Spacer(Modifier.weight(1f))
            MobiText(
                MissionPresenter.listSharing(mission.canBeShared),
                size = 13.sp,
                color = when (mission.canBeShared) {
                    true -> Mobi.Green
                    false -> Mobi.Amber
                    null -> Mobi.T2
                },
            )
        }
    }
    androidx.compose.material3.HorizontalDivider(color = Mobi.Line)
}

/** 筛选面板：合法性筹码与星系、派系下拉。筛选控件的无障碍文案保持既有形态。 */
@Composable
private fun MissionHomeFilterPanel(
    legality: String,
    onLegality: (String) -> Unit,
    system: String,
    systems: List<String>,
    onSystem: (String) -> Unit,
    faction: String,
    factions: List<String>,
    onFaction: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                MissionSpecialFilter.ALL to "全部",
                MissionSpecialFilter.LAWFUL to "合法",
                MissionSpecialFilter.ILLEGAL to "非法",
            ).forEach { (key, label) ->
                MissionHomeFilterChip(
                    text = label,
                    selected = legality == key.name,
                    description = "合法性：$label",
                ) { onLegality(key.name) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MissionFilterMenu("星系", system, systems, onSystem)
            MissionFilterMenu("派系", faction, factions, onFaction)
        }
    }
}

/** 筛选筹码：内容描述给出筛选维度与取值，避免与筛选摘要重名。 */
@Composable
private fun MissionHomeFilterChip(
    text: String,
    selected: Boolean,
    description: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) Mobi.Cyan else Color(0x0DFFFFFF))
            .border(1.dp, if (selected) Mobi.CyanDim else Mobi.Line, RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MobiText(
            text,
            size = 13.sp,
            color = if (selected) Mobi.Ink else Mobi.T1,
            weight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
private fun MissionFilterMenu(group: String, selected: String, options: List<String>, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text("$group：${selected.takeUnless { it == "__all__" } ?: "全部"}", color = Mobi.T1)
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier.heightIn(max = 320.dp).semantics { contentDescription = "${group}筛选选项" },
        ) {
            (listOf("__all__") + options).forEach { value ->
                val label = "$group：${value.takeUnless { it == "__all__" } ?: "全部"}"
                HudChoice(
                    (if (!isIosClient && value == selected) "✓ " else "") + label, active = value == selected,
                    onClick = { onSelect(value); open = false },
                    modifier = Modifier.semantics { contentDescription = label },
                )
            }
        }
    }
}
