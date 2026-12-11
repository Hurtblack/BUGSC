@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.euedrc.bugsc.client

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.euedrc.bugsc.data.Bug
import com.euedrc.bugsc.BugIssueCouncilFormatter
import com.euedrc.bugsc.data.BugQuery
import com.euedrc.bugsc.data.BugSort
import com.euedrc.bugsc.data.BugStore
import com.euedrc.bugsc.data.BugQueryEngine
import com.euedrc.bugsc.data.BugSession
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.platform.LocalFocusManager

private val BugPanel = Color(0xFF0D1620)
private val BugBorder = Color(0xFF1B3145)
private val BugMuted = Color(0xFF7C95A8)
private val BugCyan = Color(0xFF21D4FF)
private val BugTags = listOf("崩溃", "闪退", "黑屏", "卡顿/掉帧", "网络", "声音", "画面", "启动/登录", "任务/副本")

@Composable
fun BugExplorer(store: BugStore, modifier: Modifier = Modifier, backHandler: @Composable (Boolean, () -> Unit) -> Unit = { _, _ -> },
    copyText: ((String) -> Boolean)? = null, openUrl: (suspend (String) -> Boolean)? = null,
    listActions: @Composable () -> Unit = {},
) {
    var search by rememberSaveable { mutableStateOf("") }
    var selectedTags by rememberSaveable(stateSaver = listSaver<Set<String>, String>(save = { it.toList() }, restore = { it.toSet() })) { mutableStateOf(emptySet<String>()) }
    var sort by rememberSaveable { mutableStateOf(BugSort.UPDATED_AT) }
    var onlyFavorites by rememberSaveable { mutableStateOf(false) }
    var loadAttempt by remember { mutableStateOf(0) }
    val loaded = remember(store, loadAttempt) { runCatching { BugSession(store) } }
    val session = loaded.getOrNull()
    if (session == null) {
        Column(modifier.padding(12.dp)) {
            Text("本地 BUG 数据读取失败，原有数据未修改")
            TextButton(onClick = { loadAttempt++ }) { Text("重试") }
        }
        return
    }
    var favoriteIds by remember(session) { mutableStateOf(session.favorites) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val listState = rememberLazyListState()
    var searchFocused by remember { mutableStateOf(false) }
    val hardwareState = rememberLazyListState()
    val tagState = rememberLazyListState()
    val toggleFavorite: (String) -> Unit = { id ->
        runCatching { session.toggleFavorite(id) }.onSuccess {
            favoriteIds = session.favorites
            notice = if (id in favoriteIds) "已收藏" else "已取消收藏"
            error = null
        }.onFailure { error = "收藏保存失败，请重试" }
    }
    var gpu by rememberSaveable { mutableStateOf("不限") }
    var cpu by rememberSaveable { mutableStateOf("不限") }
    var vram by rememberSaveable { mutableStateOf(0) }
    var ram by rememberSaveable { mutableStateOf(0) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }

    val query = BugQuery(
        text = search,
        gpuVendor = gpu, cpuVendor = cpu, vramCapGB = vram, ramCapGB = ram,
        typeTags = selectedTags,
        onlyFavorites = onlyFavorites,
        sort = sort,
    )
    var catalog by remember(session) { mutableStateOf(session.bugs) }
    var operation by rememberSaveable { mutableStateOf<String?>(null) }
    val results = BugQueryEngine.filter(catalog, query, favoriteIds)
    val selected = catalog.firstOrNull { it.id == selectedId }
    backHandler(operation != null || selected != null) {
        if (operation != null) operation = null else selectedId = null
    }
    if (operation != null) {
        BugLocalOperation(
            operation = operation!!, session = session, modifier = modifier,
            onCancel = { focus.clearFocus(); operation = null },
            onSaved = { bug, message ->
                focus.clearFocus()
                catalog = session.bugs
                selectedId = bug.id
                notice = message
                operation = null
            },
        )
        return
    }
    val detailBackGesture = Modifier.pointerInput(selectedId) {
        var fromEdge = false
        var distance = 0f
        detectHorizontalDragGestures(
            onDragStart = { fromEdge = it.x < 32.dp.toPx(); distance = 0f },
            onHorizontalDrag = { change, amount -> if (fromEdge && selectedId != null) { distance += amount; change.consume() } },
            onDragEnd = { if (fromEdge && distance > 80.dp.toPx()) selectedId = null },
        )
    }

    BoxWithConstraints(modifier.fillMaxSize().then(detailBackGesture)) {
        val wide = maxWidth >= 900.dp
        val compactSearch = !wide && searchFocused && maxHeight < 440.dp
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            notice?.let { Text(it, color = BugCyan) }
            if (!wide && selected != null) {
                BugDetails(
                    bug = selected,
                    copyText = copyText, openUrl = openUrl,
                    exportCode = { id -> session.exportBugShareCode(id, bugNow()) },
                    isFavorite = selected.id in favoriteIds,
                    onToggleFavorite = toggleFavorite,
                    onBack = { selectedId = null },
                    onImport = { notice = null; operation = "import" },
                    modifier = Modifier.fillMaxSize(),
                )
                return@Column
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!compactSearch) {
                    TextButton(onClick = { focus.clearFocus(); operation = "submit"; notice = null }) { Text("本地投稿") }
                    TextButton(onClick = { focus.clearFocus(); operation = "import"; notice = null }) { Text("导入分享码") }
                }
                TextButton(onClick = { focus.clearFocus() }) { Text("收起键盘") }
            }
            BugFilters(
                search = search,
                onSearchChange = { search = it },
                selectedTags = selectedTags,
                onToggleTag = { tag ->
                    selectedTags = if (tag in selectedTags) selectedTags - tag else selectedTags + tag
                },
                sort = sort,
                onSortChange = { sort = it },
                onlyFavorites = onlyFavorites,
                onOnlyFavoritesChange = { onlyFavorites = it },
                resultCount = results.size,
                tagState = tagState,
                showTags = !compactSearch,
                onSearchFocus = { searchFocused = it },
            )

            if (!compactSearch) {
                LazyRow(state = hardwareState, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { ChoiceChip("GPU", gpu, listOf("不限", "NVIDIA", "AMD", "Intel")) { gpu = it } }
                    item { ChoiceChip("CPU", cpu, listOf("不限", "Intel", "AMD")) { cpu = it } }
                    item { ChoiceChip("显存", vram, listOf(0, 4, 6, 8, 10, 12, 16)) { vram = it } }
                    item { ChoiceChip("内存", ram, listOf(0, 8, 16, 32, 64)) { ram = it } }
                    item { TextButton(onClick = { search = ""; selectedTags = emptySet(); gpu = "不限"; cpu = "不限"; vram = 0; ram = 0; onlyFavorites = false; sort = BugSort.UPDATED_AT }) { Text("清空筛选") } }
                }
                listActions()
            }
            if (wide) {
                val detailBug = selected ?: results.firstOrNull()
                Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    BugList(
                        bugs = results,
                        listState = listState,
                        selectedId = selectedId,
                        favoriteIds = favoriteIds,
                        onSelect = { focus.clearFocus(); selectedId = it.id },
                        onToggleFavorite = toggleFavorite,
                        modifier = Modifier.weight(0.46f).fillMaxHeight(),
                    )
                    BugDetails(
                        bug = detailBug,
                        copyText = copyText, openUrl = openUrl,
                        exportCode = { id -> session.exportBugShareCode(id, bugNow()) },
                        isFavorite = detailBug?.id?.let { it in favoriteIds } == true,
                        onToggleFavorite = toggleFavorite,
                        modifier = Modifier.weight(0.54f).fillMaxHeight(),
                    )
                }
            } else {
                BugList(
                    bugs = results,
                    listState = listState,
                    selectedId = null,
                    favoriteIds = favoriteIds,
                    onSelect = { focus.clearFocus(); selectedId = it.id },
                    onToggleFavorite = toggleFavorite,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun BugFilters(
    search: String,
    onSearchChange: (String) -> Unit,
    selectedTags: Set<String>,
    onToggleTag: (String) -> Unit,
    sort: BugSort,
    onSortChange: (BugSort) -> Unit,
    onlyFavorites: Boolean,
    onOnlyFavoritesChange: (Boolean) -> Unit,
    resultCount: Int,
    tagState: androidx.compose.foundation.lazy.LazyListState,
    showTags: Boolean,
    onSearchFocus: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = search,
                onValueChange = onSearchChange,
                modifier = Modifier.weight(1f).onFocusChanged { onSearchFocus(it.isFocused) },
                singleLine = true,
                label = { Text("搜索问题、解决步骤或硬件") },
            )
            Text("$resultCount 条", color = BugCyan, fontWeight = FontWeight.Bold)
        }
        if (!showTags) return@Column
        LazyRow(state = tagState, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FilterChip(
                    selected = sort == BugSort.SEVERITY,
                    onClick = {
                        onSortChange(if (sort == BugSort.SEVERITY) BugSort.UPDATED_AT else BugSort.SEVERITY)
                    },
                    label = { Text(if (sort == BugSort.SEVERITY) "严重程度优先" else "最近更新优先") },
                )
            }
            item {
                FilterChip(
                    selected = onlyFavorites,
                    onClick = { onOnlyFavoritesChange(!onlyFavorites) },
                    label = { Text("仅收藏") },
                )
            }
            items(BugTags) { tag ->
                FilterChip(
                    selected = tag in selectedTags,
                    onClick = { onToggleTag(tag) },
                    label = { Text(tag) },
                )
            }
        }
    }
}

@Composable
private fun BugList(
    bugs: List<Bug>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    selectedId: String?,
    favoriteIds: Set<String>,
    onSelect: (Bug) -> Unit,
    onToggleFavorite: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (bugs.isEmpty()) {
        Box(modifier = modifier.background(BugPanel, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
            Text("没有符合条件的问题", color = BugMuted)
        }
        return
    }

    LazyColumn(state = listState, modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(bugs, key = Bug::id) { bug ->
            Card(
                modifier = Modifier.fillMaxWidth().clickable { onSelect(bug) },
                colors = CardDefaults.cardColors(
                    containerColor = if (bug.id == selectedId) BugBorder else BugPanel,
                ),
                shape = RoundedCornerShape(14.dp),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            bug.title,
                            modifier = Modifier.weight(1f),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        SeverityBadge(bug.severity)
                    }
                    Text(bug.summary, color = BugMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            buildHardwareSummary(bug),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelMedium,
                            color = BugCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        TextButton(onClick = { onToggleFavorite(bug.id) }) {
                            Text(if (bug.id in favoriteIds) "★" else "☆")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BugDetails(
    bug: Bug?,
    isFavorite: Boolean,
    onToggleFavorite: (String) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    onImport: (() -> Unit)? = null,
    copyText: ((String) -> Boolean)? = null,
    openUrl: (suspend (String) -> Boolean)? = null,
    exportCode: (String) -> String,
) {
    if (bug == null) {
        Box(modifier = modifier.background(BugPanel, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
            Text("选择一条问题查看解决方案", color = BugMuted)
        }
        return
    }

    var shareCode by remember(bug.id) { mutableStateOf<String?>(null) }
    var exportError by remember(bug.id) { mutableStateOf<String?>(null) }
    shareCode?.let { code -> BugShareExport(code, copyText) { shareCode = null } }
    var councilStatus by remember(bug.id) { mutableStateOf<String?>(null) }
    var openingCouncil by remember(bug.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LazyColumn(
        modifier = modifier.background(BugPanel, RoundedCornerShape(16.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    TextButton(onClick = onBack) { Text("返回") }
                    Spacer(Modifier.width(6.dp))
                }
                Text(bug.title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                SeverityBadge(bug.severity)
            }
        }
        item { Text(bug.summary, color = BugCyan) }
        item { Text("解决步骤", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        items(bug.steps.withIndex().toList()) { (index, step) ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${index + 1}.", color = BugCyan, fontWeight = FontWeight.Bold)
                Text(step, color = BugMuted)
            }
        }
        if (bug.notes.isNotBlank()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("注意事项", fontWeight = FontWeight.Bold)
                    Text(bug.notes, color = BugMuted)
                }
            }
        }
        item { Text(bug.description, color = BugMuted) }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(bug.typeTags) { tag -> AssistChip(onClick = {}, label = { Text(tag) }) }
            }
        }
        item {
            Column(
                modifier = Modifier.fillMaxWidth().background(Color(0xFF112433), RoundedCornerShape(12.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("适用配置", fontWeight = FontWeight.Bold)
                Text(buildHardwareSummary(bug), color = BugMuted)
            }
        }
        item {
            Column {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onToggleFavorite(bug.id) }) {
                        Text(if (isFavorite) "取消收藏" else "收藏")
                    }
                    TextButton(onClick = {
                        runCatching { exportCode(bug.id) }.onSuccess { shareCode = it; exportError = null }
                            .onFailure { exportError = "分享码生成失败，请重试" }
                    }) { Text("导出分享码") }
                    if (onImport != null) TextButton(onClick = onImport) { Text("导入分享码") }
                }
                exportError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
        if (copyText != null && openUrl != null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Issue Council", fontWeight = FontWeight.Bold)
                    Text("模板包含本条目的解决步骤；请在官网核对并改写为实际复现步骤，补充预期结果。登录、粘贴和提交均由你在网页完成。", color = BugMuted)
                    TextButton(onClick = {
                        val copied = runCatching { copyText(BugIssueCouncilFormatter.format(bug)) }.getOrDefault(false)
                        councilStatus = if (copied) "已复制 IC 模板，请在官网核对后提交" else "复制失败，请重试"
                    }) { Text("复制 IC 模板") }
                    TextButton(enabled = !openingCouncil, onClick = {
                        openingCouncil = true
                        scope.launch {
                            try {
                                val opened = openUrl(BugIssueCouncilFormatter.ISSUE_COUNCIL_URL)
                                councilStatus = if (opened) "已打开 Issue Council，尚未提交报告" else "无法打开 Issue Council，请重试"
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                councilStatus = "无法打开 Issue Council，请重试"
                            } finally {
                                openingCouncil = false
                            }
                        }
                    }) { Text("打开 Issue Council 官网") }
                    councilStatus?.let { Text(it, color = BugCyan) }
                }
            }
        }
        item { Spacer(Modifier.height(4.dp)) }
    }
}

@Composable
private fun SeverityBadge(severity: String) {
    val color = when (severity) {
        "high" -> Color(0xFFFF4565)
        "medium" -> Color(0xFFFF8A3D)
        "low" -> BugCyan
        else -> BugMuted
    }
    Text(
        severity.uppercase(),
        modifier = Modifier.background(color, RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 3.dp),
        color = Color(0xFF001119),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Black,
    )
}

private fun buildHardwareSummary(bug: Bug): String {
    val hardware = bug.hardware
    val gpu = hardware.gpuVendors.normalizeVendors()
    val cpu = hardware.cpuVendors.normalizeVendors()
    return "$gpu · ${hardware.vramMinGB}GB 显存 · ${hardware.ramMinGB}GB 内存 · $cpu"
}

private fun List<String>.normalizeVendors(): String =
    if (isEmpty() || "Any" in this) "不限" else joinToString("/")


@Composable
private fun <T> ChoiceChip(label: String, value: T, choices: List<T>, onChange: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        AssistChip(onClick = { expanded = true }, label = { Text("$label: ${if (value == 0) "不限" else if (value is Int) "$value GB" else value}") })
        androidx.compose.material3.DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            choices.forEach { choice ->
                androidx.compose.material3.DropdownMenuItem(text = { Text(if (choice == 0) "不限" else if (choice is Int) "$choice GB" else choice.toString()) }, onClick = { onChange(choice); expanded = false })
            }
        }
    }
}
