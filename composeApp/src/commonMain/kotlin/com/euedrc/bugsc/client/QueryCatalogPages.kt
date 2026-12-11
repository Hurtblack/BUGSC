@file:OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.euedrc.bugsc.client

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.euedrc.bugsc.mining.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import scmobiglas.composeapp.generated.resources.Res

@Composable
fun MineralCatalogPage(modifier: Modifier = Modifier, initialQuery: String? = null, catalogService: ClientCatalogService = ClientOnlineServices.Disabled.catalog) {
    val online = rememberOnlineCatalogEntryOwner(catalogService, OnlineCatalogEntryKind.MINING)
    var catalog by remember { mutableStateOf<MiningCatalog?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var rarity by rememberSaveable { mutableStateOf(MiningCatalog.ALL) }
    var selectedGuid by rememberSaveable { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    LaunchedEffect(initialQuery) {
        initialQuery?.let { query = it; rarity = MiningCatalog.ALL; selectedGuid = null; listState.scrollToItem(0) }
    }
    val details = rememberSaveableStateHolder()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    fun hideKeyboard() { focus.clearFocus(); keyboard?.hide() }
    LaunchedEffect(attempt) {
        error = null
        try {
            catalog = withContext(Dispatchers.Default) {
                suspend fun read(name: String) = Res.readBytes("files/mining/$name.json").decodeToString()
                MiningCatalog.parse(read("mining_data"), read("element_translations"), read("location_translations"), read("manifest"))
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "矿物加载失败" }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            error != null -> {
                Text("矿物加载失败：$error")
                Button(onClick = { attempt++ }) { Text("重试加载矿物") }
            }
            catalog == null -> {
                Text("正在加载矿物")
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            else -> {
                val current = catalog!!
                val selected = selectedGuid?.let { current.getElement(it) }
                if (selected == null) {
                    if (LocalCompactIos.current) {
                        CompactCatalogSearchField(query, { query = it }, "搜索矿物", ::hideKeyboard)
                    } else {
                        OutlinedTextField(query, { query = it }, label = { Text("搜索矿物") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        TextButton(onClick = ::hideKeyboard) { Text("收起键盘") }
                    }
                    OnlineCatalogEntryPanel(online, query, ::hideKeyboard)
                    val found = remember(current, query, rarity) { current.search(query, rarity) }
                    val version = listOfNotNull(current.gameVersion?.let { "SC $it" }, current.build?.let { "Build $it" }).joinToString(" · ")
                    val compact = LocalCompactIos.current
                    val filters = @Composable {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(MiningCatalog.ALL to "全部", "legendary" to "传说", "epic" to "史诗", "rare" to "稀有", "uncommon" to "罕见", "common" to "普通", MiningCatalog.FPS to "FPS 手持").forEach { (key, label) ->
                                FilterChip(selected = rarity == key, onClick = { rarity = key; hideKeyboard() }, label = { Text(label) }, modifier = Modifier.semantics { contentDescription = "稀有度：$label" })
                            }
                        }
                    }
                    if (!compact) {
                        filters()
                        Text(version, style = MaterialTheme.typography.bodySmall)
                        Text("${found.size} 个矿物", style = MaterialTheme.typography.bodySmall)
                    }
                    LazyColumn(Modifier.weight(1f), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (compact) item(key = "mineral-filters") {
                            Column {
                                filters()
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("${found.size} 个矿物", style = MaterialTheme.typography.bodySmall)
                                    if (version.isNotEmpty()) Text(version, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        if (found.isEmpty()) item { Text(if (current.minerals.isEmpty()) "暂无矿物数据" else "没有匹配的矿物") }
                        items(found, key = { it.guid }) { e ->
                            Card(onClick = { selectedGuid = e.guid; hideKeyboard() }, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(e.displayName)
                                    if (e.nameCn != null) Text(e.nameEn, style = MaterialTheme.typography.bodySmall)
                                    Text("${MiningPresenter.rarity(e.rarity)} · ${current.occurrences(e.guid).size} 个产地", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                } else {
                    TextButton(onClick = { selectedGuid = null }) { Text("返回列表") }
                    details.SaveableStateProvider(selected.guid) {
                        MineralDetail(current, selected, Modifier.weight(1f), online)
                    }
                }
            }
        }
    }
}

@Composable
private fun MineralDetail(catalog: MiningCatalog, e: MiningElement, modifier: Modifier, online: OnlineCatalogEntryAccess) {
    val state = rememberLazyListState()
    val rows = remember(catalog, e.guid) { catalog.occurrences(e.guid) }
    val identities = remember(catalog) { catalog.minerals.map { CatalogLocalIdentity("mineables", it.guid, listOf(it.guid), listOfNotNull(it.nameEn, it.nameCn)) } }
    val identity = identities.firstOrNull { it.key == e.guid }
    val supplement = identity?.let { onlineCatalogSupplement(online, it, identities) }
    LazyColumn(modifier.fillMaxWidth(), state = state, verticalArrangement = Arrangement.spacedBy(9.dp)) {
        item { Text(e.displayName, style = MaterialTheme.typography.titleLarge) }
        if (e.nameCn != null) item { Text(e.nameEn) }
        item { Text("稀有度：${MiningPresenter.rarity(e.rarity)}") }
        items(MiningPresenter.properties(e)) { (name, value) -> Text("$name：$value") }
        item { Text("出现地点（${rows.size}）", style = MaterialTheme.typography.titleMedium) }
        if (rows.isEmpty()) item { Text("未找到出现地点 (此矿物可能仅出现在特殊事件)") }
        rows.groupBy { it.location.systemDisplay ?: "星系未标注" }.forEach { (system, occurrences) ->
        item { Text(system, style = MaterialTheme.typography.titleSmall) }
        items(occurrences, key = { it.location.locationName }) { row ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(row.location.displayName, style = MaterialTheme.typography.titleSmall)
                    Text(listOfNotNull(row.location.systemDisplay, row.location.locationTypeCn).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    Text("组合 ${row.composition.name}", style = MaterialTheme.typography.bodySmall)
                    Text(MiningPresenter.occurrence(row), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        }
        supplement?.let { entry -> item(key = "online:supplement", contentType = "online-supplement") { OnlineCatalogSupplementView(entry) } }
    }
}
