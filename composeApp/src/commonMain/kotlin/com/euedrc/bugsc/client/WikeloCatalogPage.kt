package com.euedrc.bugsc.client

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.euedrc.bugsc.wikelo.WikeloBranch
import com.euedrc.bugsc.wikelo.WikeloCatalog
import com.euedrc.bugsc.wikelo.WikeloMaterialEntry
import com.euedrc.bugsc.wikelo.WikeloMaterialReq
import com.euedrc.bugsc.wikelo.WikeloMetadata
import com.euedrc.bugsc.wikelo.WikeloTrade
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

@Composable
internal fun WikeloCatalogPage(modifier: Modifier = Modifier, initialQuery: String? = null, initialMaterialMode: Boolean = false, catalogService: ClientCatalogService = ClientOnlineServices.Disabled.catalog) {
    val online = rememberOnlineCatalogEntryOwner(catalogService, OnlineCatalogEntryKind.WIKELO)
    val loader = LocalWikeloCatalogLoader.current
    var attempt by remember { mutableStateOf(0) }
    var result by remember(loader, attempt) { mutableStateOf<Result<WikeloCatalog>?>(null) }
    LaunchedEffect(loader, attempt) {
        val loaded = try {
            Result.success(loader.load())
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Result.failure(error)
        }
        currentCoroutineContext().ensureActive()
        result = loaded
    }
    val loaded = result
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            loaded == null -> {
                Text("正在加载本地维克洛数据")
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            loaded.isFailure -> {
                Text("本地维克洛数据加载失败")
                Button(onClick = { attempt++ }) { Text("重试加载维克洛数据") }
            }
            else -> WikeloBrowser(loaded.getOrThrow(), Modifier.weight(1f), initialQuery, initialMaterialMode, online)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WikeloBrowser(catalog: WikeloCatalog, modifier: Modifier, initialQuery: String?, initialMaterialMode: Boolean, online: OnlineCatalogEntryAccess) {
    val identities = remember(catalog) { catalog.trades.mapIndexed { index, trade -> CatalogLocalIdentity("missions", index.toString(), names = listOf(trade.nameEn, trade.nameCn)) } }
    var materialMode by rememberSaveable { mutableStateOf(initialMaterialMode) }
    var tradeQuery by rememberSaveable { mutableStateOf(initialQuery.orEmpty()) }
    var materialQuery by rememberSaveable { mutableStateOf(initialQuery.orEmpty()) }
    var branchKey by rememberSaveable { mutableStateOf<String?>(null) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var hideUnavailable by rememberSaveable { mutableStateOf(false) }
    var path by rememberSaveable { mutableStateOf("") }
    var appliedEntry by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val incomingEntry = initialQuery?.let { it to initialMaterialMode }
    if (incomingEntry != null && incomingEntry != appliedEntry) {
        // Apply an explicit navigation entry before choosing a provider/list for this frame.
        // A launched effect first rendered the saved/default trade browser, then replaced it
        // with the material browser during layout. A plain re-entry still restores its state.
        tradeQuery = incomingEntry.first
        materialQuery = incomingEntry.first
        branchKey = null
        category = null
        hideUnavailable = false
        path = ""
        materialMode = incomingEntry.second
        appliedEntry = incomingEntry
    }

    val branch = WikeloBranch.fromKey(branchKey)
    val screens = rememberSaveableStateHolder()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    fun hideKeyboard() {
        focus.clearFocus()
        keyboard?.hide()
    }
    fun open(route: String) {
        hideKeyboard()
        path = if (path.isEmpty()) route else "$path/$route"
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (path.isEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.Center) {
                FilterChip(
                    selected = !materialMode,
                    onClick = { hideKeyboard(); materialMode = false },
                    label = { Text("兑换清单") },
                )
                FilterChip(
                    selected = materialMode,
                    onClick = { hideKeyboard(); materialMode = true },
                    label = { Text("材料反查") },
                )
                TextButton(onClick = { open("data") }) { Text("数据说明") }
            }
            OnlineCatalogEntryPanel(online, if (materialMode) materialQuery else tradeQuery, ::hideKeyboard)
            if (materialMode) {
                screens.SaveableStateProvider("materials") {
                    val found = remember(catalog, materialQuery) { catalog.searchMaterials(materialQuery) }
                    LazyColumn(
                        Modifier.weight(1f),
                        state = rememberLazyListState(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item {
                            WikeloSearchField(materialQuery, { materialQuery = it }, "搜索维克洛材料", ::hideKeyboard)
                            Text("本地打包快照 · ${found.size} / ${catalog.materialEntries.size} 种材料")
                        }
                        if (found.isEmpty()) {
                            item { Text(if (catalog.materials.isEmpty()) "暂无本地材料数据" else "没有匹配的材料") }
                        }
                        items(found, key = WikeloMaterialEntry::sourceIndex) { material ->
                            WikeloItem(material.displayName, "${material.records.size} 条来源记录") {
                                open("material:${material.sourceIndex}")
                            }
                        }
                    }
                }
            } else {
                screens.SaveableStateProvider("trades") {
                    val found = remember(catalog, branch, category, tradeQuery, hideUnavailable) {
                        catalog.filterTrades(branch, category, tradeQuery, hideUnavailable)
                    }
                    val categories = remember(catalog, branch) { catalog.categoriesIn(branch) }
                    LazyColumn(
                        Modifier.weight(1f),
                        state = rememberLazyListState(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item {
                            WikeloSearchField(tradeQuery, { tradeQuery = it }, "搜索维克洛兑换", ::hideKeyboard)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                WikeloFilterMenu(
                                    label = branch?.labelCn ?: "全部分支",
                                    options = listOf(null to "全部分支") + WikeloBranch.entries.map { it.key to it.labelCn },
                                ) { key ->
                                    hideKeyboard()
                                    if (branchKey != key) category = null
                                    branchKey = key
                                }
                                WikeloFilterMenu(
                                    label = category ?: "全部分类",
                                    options = listOf(null to "全部分类") + categories.map { it to it },
                                ) { hideKeyboard(); category = it }
                                Row(
                                    modifier = Modifier.toggleable(
                                        value = hideUnavailable, role = Role.Checkbox,
                                        onValueChange = { hideKeyboard(); hideUnavailable = it },
                                    ).padding(vertical = 12.dp, horizontal = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(checked = hideUnavailable, onCheckedChange = null)
                                    Text("隐藏不可用")
                                }
                            }
                            Text("本地打包快照 · ${found.size} / ${catalog.trades.size} 项兑换")
                        }
                        if (found.isEmpty()) {
                            item { Text(if (catalog.trades.isEmpty()) "暂无本地兑换数据" else "没有匹配的兑换") }
                        }
                        items(found) { trade ->
                            WikeloItem(trade.displayName, listOfNotNull(
                                trade.rewardItem?.let { "奖励：$it" },
                                "${trade.branch.labelCn} · ${trade.category.ifBlank { "未标注" }}",
                                (if (trade.available) "可用" else "不可用") + (if (trade.newThisVersion) " · 新增" else ""),
                                "人情：${trade.favorCost ?: "未标注"} · ${trade.materials.size} 项材料",
                            ).joinToString("\n")) {
                                open("trade:${catalog.trades.indexOf(trade)}")
                            }
                        }
                    }
                }
            }
        } else {
            val detailPath = path
            val parentPath = path.substringBeforeLast('/', missingDelimiterValue = "")
            val backLabel = when {
                parentPath.isNotEmpty() -> "返回上一页"
                materialMode -> "返回材料列表"
                else -> "返回兑换清单"
            }
            TextButton(onClick = {
                path = parentPath
                screens.removeState(detailPath)
            }) { Text(backLabel) }
            screens.SaveableStateProvider(detailPath) {
                val parts = detailPath.substringAfterLast('/').split(':')
                val index = parts.getOrNull(1)?.toIntOrNull()
                val content = Modifier.weight(1f)
                when (parts.first()) {
                    "data" -> WikeloDataNotes(catalog, content)
                    "trade" -> {
                        val trade = index?.let(catalog.trades::getOrNull)
                        if (trade == null) Text("所选兑换在本地快照中不可用")
                        else WikeloTradeDetail(trade, content, index?.let { identities.getOrNull(it) }?.let { onlineCatalogSupplement(online, it, identities) }) { requirement ->
                            open("requirement:$index:$requirement")
                        }
                    }
                    "material" -> {
                        val entry = index?.let(catalog::materialBySourceIndex)
                        WikeloMaterialDetail(catalog, entry, null, content) { trade ->
                            open("trade:${catalog.trades.indexOf(trade)}")
                        }
                    }
                    "requirement" -> {
                        val trade = index?.let(catalog.trades::getOrNull)
                        val requirement = parts.getOrNull(2)?.toIntOrNull()?.let { trade?.materials?.getOrNull(it) }
                        WikeloMaterialDetail(catalog, requirement?.let(catalog::materialFor), requirement, content) { used ->
                            open("trade:${catalog.trades.indexOf(used)}")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WikeloSearchField(value: String, onChange: (String) -> Unit, label: String, onDone: () -> Unit) {
    if (LocalCompactIos.current) {
        CompactCatalogSearchField(value, onChange, label, onDone)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value,
            onChange,
            label = { Text(label) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onDone() }),
        )
        TextButton(onClick = onDone) { Text("收起键盘") }
    }
}

@Composable
private fun WikeloFilterMenu(label: String, options: List<Pair<String?, String>>, onSelect: (String?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) { Text(label) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for ((value, text) in options) {
                HudChoice(text, text == label, onClick = {
                    expanded = false
                    onSelect(value)
                })
            }
        }
    }
}

@Composable
private fun WikeloItem(title: String, subtitle: String? = null, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth().semantics { role = Role.Button }) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

private val WikeloTrade.displayName: String get() = nameCn.ifBlank { nameEn }

@Composable
private fun WikeloTradeDetail(trade: WikeloTrade, modifier: Modifier, supplement: OnlineCatalogEntryView?, onMaterial: (Int) -> Unit) {
    LazyColumn(
        modifier.fillMaxWidth(),
        state = rememberLazyListState(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Text(trade.displayName, style = MaterialTheme.typography.titleLarge) }
        if (trade.nameEn.isNotBlank() && trade.nameEn != trade.displayName) item { Text(trade.nameEn) }
        item { Text("清单分组：${trade.branch.labelCn} · ${trade.category.ifBlank { "未标注" }}") }
        item { Text(if (trade.available) "快照标记可用" else "快照标记不可用") }
        if (trade.newThisVersion) item { Text("快照标记新增") }
        item { Text("兑换奖励：${trade.rewardItem ?: "未列出"}") }
        item { Text("人情花费：${trade.favorCost ?: "未标注"}") }
        item { Text("声望奖励：${trade.reputation.reward ?: "未知"}") }
        item { Text("接取等级：${trade.reputation.requiredTier ?: "未标注"}") }
        trade.notes?.let { note -> item { Text("备注：$note") } }
        item { Text("所需材料（${trade.materials.size} 项）", style = MaterialTheme.typography.titleMedium) }
        itemsIndexed(trade.materials) { index, requirement ->
            val quantity = requirement.qty?.let { " ×$it${requirement.unit ?: "个"}" } ?: " · 数量未知"
            WikeloItem("材料：${requirement.nameCn}$quantity") { onMaterial(index) }
        }
        supplement?.let { entry -> item(key = "online:supplement", contentType = "online-supplement") { OnlineCatalogSupplementView(entry) } }
    }
}

@Composable
private fun WikeloMaterialDetail(
    catalog: WikeloCatalog,
    material: WikeloMaterialEntry?,
    requirement: WikeloMaterialReq?,
    modifier: Modifier,
    onTrade: (WikeloTrade) -> Unit,
) {
    val displayName = material?.displayName ?: requirement?.nameCn?.ifBlank { "名称未知" } ?: "名称未知"
    val acquisition = material?.acquisition.orEmpty()
    val usedIn = material?.let(catalog::tradesUsing).orEmpty()
    LazyColumn(
        modifier.fillMaxWidth(),
        state = rememberLazyListState(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Text("材料：$displayName", style = MaterialTheme.typography.titleLarge) }
        if (requirement != null && requirement.nameCn != displayName) {
            item { Text("原需求名：${requirement.nameCn}") }
        }
        if (acquisition.isEmpty()) item { Text("获取途径：未知") }
        else {
            item { Text("获取途径", style = MaterialTheme.typography.titleMedium) }
            items(acquisition) { source -> Text(source) }
        }
        items(material?.records.orEmpty()) { record ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    record.nameEn.takeIf { it.isNotBlank() && it != "-" && it != displayName }?.let { Text(it) }
                    if (record.category.isNotBlank()) {
                        val label = when (record.category) {
                            "wikelo_vehicle" -> "维克洛载具"
                            "wikelo_other" -> "维克洛其他"
                            else -> record.category
                        }
                        Text("材料清单：$label", style = MaterialTheme.typography.titleSmall)
                    }
                    record.note?.let { Text("备注：$it") }
                    record.synthesis?.let { Text("合成配方：$it") }
                }
            }
        }
        item { Text("使用该材料的兑换", style = MaterialTheme.typography.titleMedium) }
        if (usedIn.isEmpty()) item { Text("没有可确认的本地兑换关联") }
        items(usedIn) { trade -> WikeloItem(trade.displayName) { onTrade(trade) } }
    }
}

@Composable
private fun WikeloDataNotes(catalog: WikeloCatalog, modifier: Modifier) {
    LazyColumn(
        modifier.fillMaxWidth(),
        state = rememberLazyListState(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Text("本地打包快照", style = MaterialTheme.typography.titleLarge) }
        item { WikeloSource("兑换清单来源", catalog.tradeMetadata) }
        item { WikeloSource("材料清单来源", catalog.materialMetadata) }
        item { Text("材料来源记录：${catalog.materials.size} 条") }
        if (catalog.repTiers.isNotEmpty()) {
            item { Text("声望等级", style = MaterialTheme.typography.titleMedium) }
            items(catalog.repTiers) { tier ->
                Text("等级 ${tier.level} · ${tier.nameCn} / ${tier.nameEn} · 阈值 ${tier.threshold}")
            }
        }
        if (catalog.systemNotes.isNotEmpty()) {
            item { Text("清单说明", style = MaterialTheme.typography.titleMedium) }
            items(catalog.systemNotes) { Text(it) }
        }
        if (catalog.needsVerification.isNotEmpty()) {
            item { Text("待核实项目", style = MaterialTheme.typography.titleMedium) }
            items(catalog.needsVerification) { Text(it) }
        }
    }
}

@Composable
private fun WikeloSource(section: String, metadata: WikeloMetadata) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(section, style = MaterialTheme.typography.titleMedium)
        metadata.title?.let { Text(it) }
        metadata.version?.let { Text("清单版本：$it") }
        metadata.dataSource?.let { Text("数据来源：$it") }
        metadata.author?.let { Text("整理作者：$it") }
        metadata.note?.let { Text(it) }
    }
}
