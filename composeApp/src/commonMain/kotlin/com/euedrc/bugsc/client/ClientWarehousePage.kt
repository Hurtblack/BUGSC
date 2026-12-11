@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.euedrc.bugsc.client

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.euedrc.bugsc.scm.ScmClientSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

private enum class ClientWarehouseForm { CREATE, STOCK_IN, STOCK_OUT, SELL }

@Composable
fun ClientWarehousePage(service: ClientWarehouseService?, session: ScmClientSession, modifier: Modifier = Modifier, onLogin: (() -> Unit)? = null) {
    val owner = remember(service, session) { ApplicationWarehouse.forSession(service, session) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    fun hideKeyboard() { focus.clearFocus(); keyboard?.hide() }
    var keyword by remember(owner) { mutableStateOf(owner.state.keyword) }
    var form by remember(owner) { mutableStateOf<ClientWarehouseForm?>(null) }
    var formItem by remember(owner) { mutableStateOf<ClientWarehouseInventoryItem?>(null) }
    var verificationOpen by remember(owner) { mutableStateOf(false) }
    var navigationFailure by remember(owner) { mutableStateOf(false) }
    DisposableEffect(owner) {
        val opening = owner.enterPage()
        onDispose { owner.leavePage(opening) }
    }
    LaunchedEffect(owner) { if (owner.enabled && !owner.state.loaded && owner.state.message == null) owner.refresh() }
    LaunchedEffect(owner, owner.needsVerification) { if (owner.needsVerification) owner.listState.animateScrollToItem(0) }
    when {
        service?.available != true -> Column(modifier) { Text("当前公开客户端未接入 SCM 仓库"); Text("仓储读取和写操作均未发起。") }
        !session.isLoggedIn || session.userId <= 0 -> Column(modifier) {
            Text("请先登录 SCM 后使用仓库")
            if (onLogin != null) Button(onClick = onLogin) { Text("登录 SCM") }
            else Text("请返回个人信息完成登录。")
        }
        else -> LazyColumn(modifier.fillMaxSize(), state = owner.listState, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text("来源：已接入的SCM仓储服务", style = MaterialTheme.typography.labelSmall)
                if (owner.state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                owner.state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                TextButton(enabled = !owner.state.busy, onClick = { owner.retryRead() }) { Text("重试读取") }
                if (owner.needsVerification) {
                    Text("有一项操作结果未确认。不会自动重试，请刷新并人工核对。", color = MaterialTheme.colorScheme.error)
                    Button(enabled = !owner.state.busy, onClick = { hideKeyboard(); owner.refresh() }) { Text("刷新核对仓库") }
                    OutlinedButton(enabled = owner.canAcknowledge, onClick = { hideKeyboard(); verificationOpen = true }) { Text("我已核对结果") }
                    if (owner.writeInFlight) Text("仍在等待原操作结束，尚不能解除锁定。", style = MaterialTheme.typography.bodySmall)
                } else if (owner.state.inventoryStale) Text("请先刷新仓库，再预览下一项操作。", style = MaterialTheme.typography.bodySmall)
            }
            item {
                ClientWarehouseChoice("库存空间", owner.state.spaceId,
                    listOf<Pair<Long?, String>>(null to "全部仓库") + owner.state.spaces.map { it.id to it.name }, !owner.state.busy) { id ->
                    hideKeyboard(); owner.searchInventory(1, id, keyword)
                }
                val searchInventory: () -> Unit = {
                    hideKeyboard()
                    owner.searchInventory(1, owner.state.spaceId, keyword)
                }
                val refreshInventory = @Composable {
                    OutlinedButton(enabled = !owner.state.busy, onClick = { hideKeyboard(); owner.refresh() }) { Text("刷新仓库") }
                }
                if (LocalCompactIos.current) {
                    CompactCatalogSearchField(
                        keyword, { keyword = it }, "搜索仓库物品", ::hideKeyboard,
                        onSubmit = searchInventory, submitLabel = "搜索库存", submitEnabled = !owner.state.busy,
                    )
                } else {
                    OutlinedTextField(keyword, { keyword = it }, label = { Text("搜索仓库物品") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { searchInventory() }),
                        modifier = Modifier.fillMaxWidth())
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(enabled = !owner.state.busy, onClick = searchInventory) { Text("搜索库存") }
                        refreshInventory()
                        TextButton(onClick = ::hideKeyboard) { Text("收起键盘") }
                    }
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (LocalCompactIos.current) refreshInventory()
                    if (service.supportsWrites) Button(enabled = owner.canWrite, onClick = { hideKeyboard(); owner.loadLocations(""); form = ClientWarehouseForm.CREATE }) { Text("创建仓库") }
                    if (service.supportsWrites) Button(enabled = owner.canWrite && owner.state.spaces.isNotEmpty(), onClick = { hideKeyboard(); form = ClientWarehouseForm.STOCK_IN }) { Text("物品入库") }
                    (if (isIosClient) "https://flowcld.xyz/starmap" else service.starMapUrl)?.let { url -> TextButton(onClick = {
                        hideKeyboard()
                        scope.launch {
                            navigationFailure = try {
                                url.any { it.isISOControl() || it.isWhitespace() || it == '\\' } || !platformIsNewsImageUrl(url) || !platformOpenUrlAwait(url)
                            } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { true }
                        }
                    }) { Text("打开来源星图") } }
                }
                if (navigationFailure) Text("无法打开来源星图，请重试", color = MaterialTheme.colorScheme.error)
            }
            if (!owner.state.loaded) item { Text(if (owner.state.busy) "正在读取仓库" else "尚未读取库存，可点击刷新仓库") }
            else {
                item {
                    Text("${owner.state.total} ITEMS · 第${owner.state.pageNo} / ${ClientWarehouseRules.pageCount(owner.state.total)}页")
                    if (owner.state.spaces.isEmpty()) Text("还没有个人仓库空间。")
                    if (owner.state.inventory.isEmpty()) Text(if (owner.state.keyword.isBlank()) "这个仓库目前没有物品" else "没有匹配的库存")
                }
                items(owner.state.inventory, key = { it.id }) { item ->
                    Card(onClick = { hideKeyboard(); owner.selectItem(item.id) }, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ClientWarehouseThumbnail(owner, item.thumbnailUrl, item.itemName, Modifier.size(90.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(item.itemName.ifBlank { item.itemNameEn })
                                Text("数量 ${item.quantity} · 已预留 ${item.reservedQuantity} · 可用 ${ClientWarehouseRules.available(item)}")
                                Text(item.location?.let(ClientWarehouseRules::locationLabel) ?: item.spaceName.ifBlank { "地点未记录" })
                                clientWarehouseQuality(item.qualityData).forEach { (label, value) -> Text("$label：$value") }
                            }
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = !owner.state.busy && owner.state.pageNo > 1, onClick = { owner.searchInventory(owner.state.pageNo - 1) }) { Text("上一页") }
                        OutlinedButton(enabled = !owner.state.busy && owner.state.pageNo < Int.MAX_VALUE && owner.state.pageNo.toLong() < ClientWarehouseRules.pageCount(owner.state.total),
                            onClick = { owner.searchInventory(owner.state.pageNo + 1) }) { Text("下一页") }
                    }
                }
            }
        }
    }
    owner.selectedItem?.let { item ->
        AlertDialog(onDismissRequest = { owner.selectItem(null) }, title = { Text(item.itemName.ifBlank { item.itemNameEn }) },
            text = { Column(Modifier.heightIn(max = 450.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ClientWarehouseThumbnail(owner, item.thumbnailUrl, item.itemName, Modifier.size(100.dp))
                Text("节点ID：${item.id}\n物品ID：${item.itemId}\n仓库ID：${item.spaceId}\n所属仓库：${item.spaceName}\n数量：${item.quantity}\n已预留：${item.reservedQuantity}\n可用：${ClientWarehouseRules.available(item)}")
                item.location?.let { Text("地点：${ClientWarehouseRules.locationLabel(it)}") }
                if (item.itemNameEn.isNotBlank()) Text("英文名：${item.itemNameEn}")
                if (item.qualityKey.isNotBlank()) Text("品质标识：${item.qualityKey}")
                clientWarehouseQuality(item.qualityData).forEach { (label, value) -> Text("$label：$value") }
                if (service?.supportsWrites == true) Button(enabled = owner.canWrite && ClientWarehouseRules.available(item) > 0, onClick = { formItem = item; owner.selectItem(null); form = ClientWarehouseForm.STOCK_OUT }) { Text("物品出库") }
                if (service?.supportsWrites == true) OutlinedButton(enabled = owner.canWrite && ClientWarehouseRules.available(item) > 0, onClick = { formItem = item; owner.selectItem(null); form = ClientWarehouseForm.SELL }) { Text("上架出售") }
            } }, confirmButton = { TextButton(onClick = { owner.selectItem(null) }) { Text("关闭详情") } })
    }
    form?.let { mode -> ClientWarehouseFormDialog(owner, mode, formItem, onClose = { form = null }) }
    owner.preview?.let { ticket ->
        AlertDialog(onDismissRequest = owner::dismissReview, title = { Text("确认仓库操作") },
            text = { Column(Modifier.heightIn(max = 450.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(clientWarehouseReviewText(ticket.mutation))
                Text("确认后将对当前SCM账号执行此操作。若结果未确认，必须刷新并人工核对，不会自动重复提交。")
            } }, confirmButton = { Button(enabled = !owner.state.busy, onClick = { hideKeyboard(); owner.confirm(ticket) }) { Text("确认提交") } },
            dismissButton = { TextButton(onClick = owner::dismissReview) { Text("取消") } })
    }
    if (verificationOpen) AlertDialog(onDismissRequest = { verificationOpen = false }, title = { Text("确认已经核对") },
        text = { Text("请确认已检查仓库和挂单的实际结果。解除锁定不会重发原操作；下一次操作需要重新预览并确认。") },
        confirmButton = { TextButton(enabled = owner.canAcknowledge, onClick = { owner.acknowledgeVerified(); verificationOpen = false }) { Text("已核对，解除锁定") } },
        dismissButton = { TextButton(onClick = { verificationOpen = false }) { Text("返回核对") } })
}

@Composable
private fun ClientWarehouseFormDialog(owner: ClientWarehouseOwner, mode: ClientWarehouseForm, item: ClientWarehouseInventoryItem?, onClose: () -> Unit) {
    var locationQuery by remember { mutableStateOf("") }
    var locationId by remember { mutableStateOf<Long?>(null) }
    var name by remember { mutableStateOf("") }; var description by remember { mutableStateOf("") }; var isDefault by remember { mutableStateOf(false) }
    var spaceId by remember { mutableStateOf(owner.state.spaceId ?: owner.state.spaces.firstOrNull()?.id) }
    var itemQuery by remember { mutableStateOf("") }; var selectedItem by remember { mutableStateOf<Long?>(null) }
    var quantity by remember { mutableStateOf("1") }; var quality by remember { mutableStateOf("") }; var attributes by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }; var unitPrice by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf(ClientWarehouseStockOutReason.PHYSICAL_WITHDRAWAL) }; var expiry by remember { mutableStateOf(0) }; var listed by remember { mutableStateOf(true) }
    var validation by remember { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current; val keyboard = LocalSoftwareKeyboardController.current
    fun hideKeyboard() { focus.clearFocus(); keyboard?.hide() }
    LaunchedEffect(owner.state.locations) { if (locationId == null) locationId = owner.state.locations.firstOrNull()?.id }
    val title = when (mode) { ClientWarehouseForm.CREATE -> "创建仓库"; ClientWarehouseForm.STOCK_IN -> "物品入库"; ClientWarehouseForm.STOCK_OUT -> "物品出库"; ClientWarehouseForm.SELL -> "上架出售" }
    AlertDialog(onDismissRequest = onClose, title = { Text(title) }, text = {
        Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (owner.state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            owner.state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            validation?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            when (mode) {
                ClientWarehouseForm.CREATE -> {
                    OutlinedTextField(locationQuery, { locationQuery = it; locationId = null }, label = { Text("搜索仓储地点") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    TextButton(enabled = !owner.state.busy, onClick = { hideKeyboard(); owner.loadLocations(locationQuery) }) { Text("读取地点") }
                    ClientWarehouseChoice("仓储可用地点", locationId, owner.state.locations.map { it.id to ClientWarehouseRules.locationLabel(it) }, !owner.state.busy) { locationId = it }
                    OutlinedTextField(name, { name = it }, label = { Text("仓库名称") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(description, { description = it }, label = { Text("仓库说明") }, modifier = Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(isDefault, { isDefault = it }); Text("设为默认仓库") }
                }
                ClientWarehouseForm.STOCK_IN -> {
                    ClientWarehouseChoice("入库空间", spaceId, owner.state.spaces.map { it.id to it.name }, !owner.state.busy) { spaceId = it }
                    OutlinedTextField(itemQuery, { itemQuery = it; selectedItem = null }, label = { Text("搜索入库物品") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    TextButton(enabled = !owner.state.busy && itemQuery.isNotBlank(), onClick = { hideKeyboard(); owner.searchItems(itemQuery) }) { Text("搜索物品") }
                    Text("匹配来源：${owner.state.itemQuery.ifBlank { "尚未搜索" }}", style = MaterialTheme.typography.labelSmall)
                    ClientWarehouseChoice("选择搜索结果", selectedItem, owner.state.itemOptions.map { it.id to it.name.ifBlank { it.nameEn } }, !owner.state.busy) { selectedItem = it }
                    OutlinedTextField(quality, { quality = it }, label = { Text("品质（可选，0–1000）") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(attributes, { attributes = it }, label = { Text("物品属性（最多500字）") }, modifier = Modifier.fillMaxWidth())
                }
                ClientWarehouseForm.STOCK_OUT -> {
                    Text("${item?.itemName.orEmpty()} · 可用 ${item?.let(ClientWarehouseRules::available) ?: 0}")
                    ClientWarehouseChoice("出库原因", reason, ClientWarehouseStockOutReason.entries.map { it to it.label }, !owner.state.busy) { reason = it }
                }
                ClientWarehouseForm.SELL -> {
                    Text("${item?.itemName.orEmpty()} · 可用 ${item?.let(ClientWarehouseRules::available) ?: 0}")
                    OutlinedTextField(unitPrice, { unitPrice = it }, label = { Text("出售单价（精确十进制）") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                    ClientWarehouseChoice("上架有效期", expiry, listOf(0 to "7 天", 1 to "14 天", 2 to "永久"), !owner.state.busy) { expiry = it }
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(listed, { listed = it }); Text("创建后立即上架") }
                    Text("同一库存节点的原品质数据会随出售操作交给来源服务，不重新编造品质。", style = MaterialTheme.typography.labelSmall)
                }
            }
            if (mode != ClientWarehouseForm.CREATE) OutlinedTextField(quantity, { quantity = it }, label = { Text("数量（正整数）") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            if (mode == ClientWarehouseForm.STOCK_IN || mode == ClientWarehouseForm.STOCK_OUT) OutlinedTextField(note, { note = it }, label = { Text("备注（其他出库原因必填）") }, modifier = Modifier.fillMaxWidth())
            TextButton(onClick = ::hideKeyboard) { Text("收起键盘") }
        }
    }, confirmButton = { Button(enabled = owner.canWrite, onClick = {
        hideKeyboard(); validation = null
        val mutation = when (mode) {
            ClientWarehouseForm.CREATE -> ClientWarehouseMutation.CreateSpace(ClientWarehouseSpaceDraft(locationId, name, description, isDefault))
            ClientWarehouseForm.STOCK_IN -> {
                val qualityDraft = ClientWarehouseQualityDraft(quality, attributes)
                val errors = ClientWarehouseRules.qualityErrors(qualityDraft)
                if (errors.isNotEmpty()) { validation = errors.joinToString("；"); return@Button }
                ClientWarehouseMutation.StockIn(ClientWarehouseStockInDraft(spaceId, selectedItem, quantity.trim().toLongOrNull() ?: 0, ClientWarehouseRules.qualityData(qualityDraft), note))
            }
            ClientWarehouseForm.STOCK_OUT -> item?.let { ClientWarehouseMutation.StockOut(it, ClientWarehouseStockOutDraft(quantity.trim().toLongOrNull() ?: 0, reason, note)) }
            ClientWarehouseForm.SELL -> item?.let { ClientWarehouseMutation.Sell(it, ClientWarehouseSellDraft(quantity.trim().toLongOrNull() ?: 0, unitPrice, expiry, listed)) }
        }
        if (mutation != null && owner.review(mutation) != null) onClose()
    }) { Text("预览$title") } }, dismissButton = { TextButton(onClick = onClose) { Text("取消") } })
}

@Composable
private fun <T> ClientWarehouseChoice(label: String, selected: T, options: List<Pair<T, String>>, enabled: Boolean, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(enabled = enabled, onClick = { open = true }) { Text("$label：${options.firstOrNull { it.first == selected }?.second ?: "请选择"}") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 300.dp)) {
            if (options.isEmpty()) DropdownMenuItem(text = { Text("暂无可选项，请先读取来源") }, enabled = false, onClick = {})
            options.forEach { (value, text) -> HudChoice(text, value == selected, onClick = { onSelect(value); open = false }) }
        }
    }
}

@Composable
private fun ClientWarehouseThumbnail(owner: ClientWarehouseOwner, url: String, description: String, modifier: Modifier) {
    var unavailable by remember(owner, url) { mutableStateOf(false) }
    val loader = remember(owner, url) { CatalogImageLoader(fetch = { candidate ->
        owner.image(candidate) ?: run { unavailable = true; error("Provider media unavailable") }
    }) }
    if (url.isBlank() || unavailable) Box(modifier, contentAlignment = Alignment.Center) { Text("暂无可用图片", style = MaterialTheme.typography.labelSmall) }
    else CatalogImage(listOf(url), "$description 仓库物品图片", modifier, loader = loader)
}

private fun clientWarehouseQuality(raw: String?): List<Pair<String, String>> {
    if (raw.isNullOrBlank()) return emptyList()
    return try {
        if (raw.length > 16_384) return listOf("品质数据" to "来源数据过长，未展开")
        val obj = Json.parseToJsonElement(raw).jsonObject
        buildList {
            (obj["quality"] as? JsonPrimitive)?.intOrNull?.let { add("品质" to it.toString()) }
            (obj["attributes"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(String::isNotBlank)?.let { add("物品属性" to it) }
        }
    } catch (_: Exception) { listOf("品质数据" to "来源格式暂无法展示，原值保留") }
}

private fun clientWarehouseReviewText(mutation: ClientWarehouseMutation): String = when (mutation) {
    is ClientWarehouseMutation.CreateSpace -> "创建仓库\n地点ID：${mutation.draft.locationId}\n名称：${mutation.draft.name}\n说明：${mutation.draft.description}\n默认仓库：${if (mutation.draft.isDefault) "是" else "否"}"
    is ClientWarehouseMutation.StockIn -> "物品入库\n仓库ID：${mutation.draft.spaceId}\n物品ID：${mutation.draft.itemId}\n数量：${mutation.draft.quantity}\n品质：${mutation.draft.qualityData ?: "未填写"}\n备注：${mutation.draft.note}"
    is ClientWarehouseMutation.StockOut -> "物品出库\n物品：${mutation.item.itemName}\n节点ID：${mutation.item.id}\n仓库ID：${mutation.item.spaceId}\n数量：${mutation.draft.quantity}\n原因：${mutation.draft.reason.label}\n备注：${mutation.draft.note}"
    is ClientWarehouseMutation.Sell -> "上架出售\n物品：${mutation.item.itemName}\n节点ID：${mutation.item.id}\n数量：${mutation.draft.quantity}\n单价：${mutation.draft.unitPrice}\n有效期：${listOf("7天", "14天", "永久")[mutation.draft.expireTimeType]}\n立即上架：${if (mutation.draft.listed) "是" else "否"}"
}
