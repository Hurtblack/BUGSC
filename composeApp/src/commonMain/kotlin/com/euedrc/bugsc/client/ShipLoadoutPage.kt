@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.euedrc.bugsc.client

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.euedrc.bugsc.shipfit.*
import com.euedrc.bugsc.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/*
 * 飞船配装页的改版实现。
 *
 * 只替换呈现：草稿、存档、导入预览与写入流程完全保留。
 * 电力概览、槽位分组、组件选择器与存档区按同一套版式重排，
 * 既有文案与无障碍标签保持不变。
 */

private enum class PresetDialog { INPUT, PREVIEW, CLEAR, REPLACE }

@Composable
internal fun ShipLoadoutPage(catalog: PackagedDiskCatalog, ship: ShipCard, editors: ShipFitEditorOwner, onBack: () -> Unit, modifier: Modifier = Modifier) {
    var components by remember(ship.id) { mutableStateOf<List<FitComponent>?>(null) }
    var failure by remember(ship.id) { mutableStateOf<String?>(null) }
    var attempt by remember(ship.id) { mutableStateOf(0) }
    // Flat string lists are portable SaveableState values; empty is a valid edited draft.
    var initialized by rememberSaveable(ship.id) { mutableStateOf(false) }
    var draftEntries by rememberSaveable(ship.id) { mutableStateOf(emptyList<String>()) }
    var previousRaw by rememberSaveable(ship.id) { mutableStateOf<String?>(null) }
    var editor by remember(ship.id) { mutableStateOf<ShipFitEditor?>(null) }
    val state = editor?.state?.collectAsState()?.value
    val selected = state?.draft.orEmpty()
    val busy = state?.busy == true
    val candidate = state?.preview
    val message = state?.message.orEmpty()
    var dialog by remember(ship.id) { mutableStateOf<PresetDialog?>(null) }
    var importText by remember(ship.id) { mutableStateOf("") }
    var inputMessage by remember(ship.id) { mutableStateOf("") }
    var category by rememberSaveable(ship.id) { mutableStateOf<String?>(null) }
    var pickingSlotKey by rememberSaveable(ship.id) { mutableStateOf<String?>(null) }
    var toolsExpanded by rememberSaveable(ship.id) { mutableStateOf(false) }
    var query by rememberSaveable(ship.id) { mutableStateOf("") }
    val listState = rememberLazyListState()
    val pickerState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun dismissKeyboard() { focus.clearFocus(); keyboard?.hide() }
    fun updateDraft(next: Map<String, String>) { editor?.edit(next) }
    fun perform(after: ((ShipFitEditorState) -> Unit)? = null, action: (ShipFitSession) -> Unit) {
        val current = editor ?: return
        val pending = current.perform(action)
        // Dialog navigation belongs to this page; the write and its result belong to the editor.
        if (after != null) scope.launch { pending.join(); after(current.state.value) }
    }
    fun closeDialog() {
        if (busy) return
        dismissKeyboard()
        editor?.cancelImport()
        dialog = null
    }
    LaunchedEffect(state?.draft, state?.savedRaw) {
        if (state != null) {
            draftEntries = state.draft.entries.flatMap { listOf(it.key, it.value) }
            previousRaw = state.savedRaw
            initialized = true
        }
    }
    LaunchedEffect(catalog, ship.id, attempt) {
        failure = null
        try {
            // The global component catalog is read once per entry, never once per slot row.
            val result = catalog.components()
            currentCoroutineContext().ensureActive()
            val prior = if (initialized) draftEntries.chunked(2).associate { it[0] to it[1] } else null
            val baseline = previousRaw
            val current = editors.open(ship.id) {
                ShipFitSession(ship.id, ShipLoadoutRules.localTemplate(ship.slots, result), ship.slots,
                    result.associateBy { it.id }, emptySet(), platformShipFitStore()).also {
                    it.restore()
                    if (prior != null) it.resumeDraft(prior, baseline)
                }
            }
            editor = current
            if (current.state.value.preview != null) dialog = PresetDialog.PREVIEW
            components = result
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) { failure = error.message ?: "组件加载失败" }
    }
    Box(modifier.fillMaxWidth()) {
        MobiBackdrop(Modifier.matchParentSize())
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = clientPagePadding),
            verticalArrangement = Arrangement.spacedBy(Mobi.Gap),
        ) {
            // Kept outside both scrolling surfaces, including the long component picker.
            ShipHomeGhostButton(
                if (pickingSlotKey != null) "返回配装槽位" else "返回飞船详情",
                { dismissKeyboard(); if (pickingSlotKey != null) pickingSlotKey = null else onBack() },
                icon = "back",
                enabled = !busy,
            )
            when {
                failure != null -> {
                    ShipHomeNotice("配装组件加载失败：${failure}", tone = ShipHomeTone.Error)
                    ShipHomeSecondaryButton("重试加载组件", { attempt++ })
                }
                components == null -> {
                    MobiText("正在加载配装组件", size = 14.sp, color = Mobi.T2)
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mobi.Cyan)
                }
                else -> {
                    val rows = components!!
                    val byId = remember(rows) { rows.associateBy { it.id } }
                    val effective = remember(ship.slots, selected, byId) { ShipLoadoutRules.effectiveSlots(ship.slots, selected, byId) }
                    val categories = remember(effective) { ShipFitDisplay.topLevelCategories(effective) }
                    val activeCategory = category?.takeIf { it in categories } ?: categories.firstOrNull()
                    val categorySlots = remember(activeCategory, effective) {
                        activeCategory?.let { ShipFitDisplay.slotsInCategory(it, effective) }.orEmpty()
                    }
                    val picking = effective.firstOrNull { it.key == pickingSlotKey }
                    if (picking != null) {
                        val candidates = remember(picking, rows, query) {
                            ShipLoadoutRules.candidates(picking, rows).filter {
                                query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) || it.zhName?.contains(query.trim()) == true
                            }
                        }
                        LazyColumn(
                            Modifier.weight(1f).fillMaxWidth(),
                            state = pickerState,
                            verticalArrangement = Arrangement.spacedBy(Mobi.Gap),
                        ) {
                            item("picker-title") {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    MobiText(ship.zhName ?: ship.name, size = 18.sp, weight = FontWeight.Bold)
                                    MobiText(ShipFitDisplay.slotLabel(picking, categorySlots), size = 15.sp, weight = FontWeight.SemiBold)
                                    val installed = selected[picking.key]
                                    val current = byId[installed]?.let(ShipLoadoutRules::componentDisplayName) ?: installed
                                    MobiText(current?.let { "当前安装：${it}" } ?: "未安装组件", size = 13.sp, color = Mobi.T2)
                                }
                            }
                            item("picker-search") {
                                ShipHomeSearchField(
                                    value = query,
                                    onValueChange = { query = it },
                                    label = "搜索兼容组件",
                                    onHideKeyboard = ::dismissKeyboard,
                                    onClear = { query = "" },
                                    onSubmit = { dismissKeyboard() },
                                )
                            }
                            item("picker-controls") {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (!LocalCompactIos.current) {
                                        ShipHomeGhostButton("收起键盘", { dismissKeyboard() })
                                        Spacer(Modifier.width(10.dp))
                                    }
                                    MobiText("${candidates.size} 个兼容组件", size = 13.sp, color = Mobi.T2)
                                }
                            }
                            if (candidates.isEmpty()) item("picker-empty") {
                                MobiText(
                                    if (query.isBlank()) "该槽位没有本地兼容组件" else "没有匹配的兼容组件",
                                    size = 14.sp,
                                    color = Mobi.T2,
                                )
                            }
                            items(candidates, key = { it.id }) { component ->
                                ShipHomeComponentRow(
                                    name = ShipLoadoutRules.componentDisplayName(component),
                                    meta = "${ShipFitDisplay.categoryLabel(component.type)} · S${component.size ?: "?"}",
                                    action = if (selected[picking.key] == component.id) "当前已装" else "安装此组件",
                                    enabled = !busy,
                                    onClick = {
                                        updateDraft(ShipLoadoutRules.changeInstallation(ship.slots, selected, picking.key, component.id, byId))
                                        dismissKeyboard()
                                        pickingSlotKey = null
                                    },
                                    description = "安装组件 ${ShipLoadoutRules.componentDisplayName(component)} · S${component.size ?: "?"}",
                                )
                            }
                            item("picker-end") {
                                MobiText("兼容组件列表结束", size = 12.sp, color = Mobi.T3)
                            }
                        }
                    } else {
                        val power = remember(selected, byId) { ShipPowerCalculator.calculate(selected, byId) }
                        val summary = remember(ship.slots, selected, byId) { ShipLoadoutRules.installedSummary(ship.slots, selected, byId) }
                        // Mount only after loading: an empty loading list would clamp restored positions.
                        LazyColumn(
                            Modifier.weight(1f).fillMaxWidth(),
                            state = listState,
                            verticalArrangement = Arrangement.spacedBy(Mobi.Gap),
                            contentPadding = PaddingValues(bottom = 24.dp),
                        ) {
                            item("loadout-title") {
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    MobiText("${ship.zhName ?: ship.name} · 配装", size = 20.sp, weight = FontWeight.Bold)
                                    MobiText("本地打包数据 · 本地兼容模板；不代表原厂装备。", size = 12.sp, color = Mobi.T3)
                                }
                            }
                            item("loadout-message") {
                                if (message.isNotBlank()) ShipHomeNotice(message, tone = shipHomeMessageTone(message))
                                ShipHomeGhostButton(
                                    if (toolsExpanded) "收起存储与配船码" else "存储与配船码",
                                    { toolsExpanded = !toolsExpanded },
                                    enabled = !busy,
                                )
                            }
                            if (toolsExpanded) {
                                item("loadout-storage") {
                                    ShipHomeGroup("配装存档") {
                                        ShipHomeSecondaryButton(
                                            "重置本地兼容模板",
                                            { updateDraft(ShipLoadoutRules.localTemplate(ship.slots, rows)) },
                                            compact = true,
                                            enabled = !busy && ship.slots.isNotEmpty(),
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        if (state?.saved != true && message != "当前配装尚未保存") {
                                            MobiText("当前配装尚未保存", size = 13.sp, color = Mobi.T2, modifier = Modifier.padding(top = 8.dp))
                                        }
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            ShipHomePrimaryButton(
                                                "保存当前配装",
                                                { if (state?.damaged == true) dialog = PresetDialog.REPLACE else perform { it.save() } },
                                                Modifier.weight(1f),
                                                enabled = !busy,
                                                compact = true,
                                            )
                                            ShipHomeSecondaryButton(
                                                "恢复已保存配装",
                                                { perform { it.restore() } },
                                                Modifier.weight(1f),
                                                enabled = !busy && state?.canRestore == true,
                                                compact = true,
                                            )
                                        }
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(top = 8.dp),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            ShipHomeSecondaryButton(
                                                "清除已保存配装",
                                                { dialog = PresetDialog.CLEAR },
                                                Modifier.weight(1f),
                                                enabled = !busy && state?.savedRaw != null,
                                                compact = true,
                                            )
                                            ShipHomeSecondaryButton(
                                                "复制配船码",
                                                { editor?.copy(::platformCopyText) },
                                                Modifier.weight(1f),
                                                enabled = !busy,
                                                compact = true,
                                            )
                                        }
                                        ShipHomeSecondaryButton(
                                            "导入配船码",
                                            {
                                                importText = ""
                                                inputMessage = ""
                                                dialog = PresetDialog.INPUT
                                            },
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(top = 8.dp),
                                            enabled = !busy,
                                            compact = true,
                                        )
                                    }
                                }
                            }
                            item("loadout-power") { ShipHomePower(power) }
                            if (ship.slots.isEmpty()) item("loadout-no-slots") {
                                MobiText("暂无本地槽位资料，无法生成兼容模板或选择组件。", size = 13.sp, color = Mobi.T2)
                            } else if (categories.isEmpty()) item("loadout-no-categories") {
                                MobiText("暂无可识别的配装槽位类型", size = 13.sp, color = Mobi.T2)
                            }
                            if (categories.isNotEmpty()) {
                                item("loadout-categories") {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        MobiText("选择分类", size = 13.sp, color = Mobi.T2, weight = FontWeight.SemiBold)
                                        LazyRow(
                                            modifier = Modifier.semantics { contentDescription = "配装分类" },
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            items(categories, key = { it }) { label ->
                                                ShipHomeChip(label, activeCategory == label, onClick = { category = label })
                                            }
                                        }
                                    }
                                }
                                item("loadout-category-title") {
                                    MobiText(
                                        "${activeCategory} · ${categorySlots.size} 个槽位",
                                        size = 15.sp,
                                        weight = FontWeight.SemiBold,
                                    )
                                }
                                items(categorySlots, key = { it.key }) { slot ->
                                    val slotLabel = ShipFitDisplay.slotLabel(slot, categorySlots)
                                    val installedId = selected[slot.key]
                                    val installed = byId[installedId]
                                    ShipHomeSlotCard(
                                        label = slotLabel,
                                        installed = installed?.let(ShipLoadoutRules::componentDisplayName)
                                            ?: installedId?.let { "${it}（当前组件不可用，已保留 ID）" }
                                            ?: "未安装组件",
                                        onPick = {
                                            pickingSlotKey = slot.key
                                            query = ""
                                            // A new explicit selection starts at its search; returning via tabs keeps saved position.
                                            scope.launch { pickerState.scrollToItem(0) }
                                        },
                                        onRemove = {
                                            updateDraft(ShipLoadoutRules.changeInstallation(ship.slots, selected, slot.key, null, byId))
                                        },
                                        canRemove = installedId != null,
                                        enabled = !busy,
                                    )
                                }
                            }
                            item("loadout-summary-title") {
                                MobiText("已装组件汇总（${summary.size}）", size = 15.sp, weight = FontWeight.SemiBold)
                            }
                            if (summary.isEmpty()) item("loadout-summary-empty") {
                                MobiText("当前配置：暂无组件", size = 13.sp, color = Mobi.T2)
                            }
                            items(summary, key = { "summary:${it.slotKey}" }) { entry ->
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    MobiText("${entry.label} = ${entry.name}", size = 14.sp)
                                    if (!entry.knownSlot) MobiText("历史槽位未知，已保留：${entry.slotKey}", size = 12.sp, color = Mobi.T3)
                                    if (!entry.available) MobiText("当前组件不可用，已保留 ID", size = 12.sp, color = Mobi.T3)
                                    else if (!entry.compatible) MobiText("历史组件与当前槽位不兼容，已保留 ID", size = 12.sp, color = Mobi.T3)
                                }
                            }
                            item("loadout-summary-end") {
                                MobiText("配装汇总结束", size = 12.sp, color = Mobi.T3)
                            }
                        }
                    }
                }
            }
        }
    }
    when (dialog) {
        PresetDialog.INPUT -> AlertDialog(
            onDismissRequest = ::closeDialog, title = { Text("导入配船码") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(importText, {
                        if (it.length > ShipFitCodec.MAX_TEXT_LENGTH) {
                            inputMessage = "配船码超过允许的大小，已保留上次输入"
                        } else { importText = it; inputMessage = "" }
                    }, label = { Text("输入配船码") }, maxLines = 3, enabled = !busy)
                    ShipHomeGhostButton("收起键盘", { dismissKeyboard() })
                    if (inputMessage.isNotEmpty()) MobiText(inputMessage, size = 13.sp, color = Mobi.Red)
                }
            },
            confirmButton = { TextButton(enabled = !busy && importText.isNotBlank(), onClick = {
                dismissKeyboard()
                val raw = importText
                perform(after = { result ->
                    if (result.preview != null) dialog = PresetDialog.PREVIEW else inputMessage = result.message
                }) { it.prepareImport(raw) }
            }) { Text("预览配船码") } },
            dismissButton = { TextButton(enabled = !busy, onClick = ::closeDialog) { Text("取消") } },
        )
        PresetDialog.PREVIEW -> {
            val current = candidate
            AlertDialog(onDismissRequest = ::closeDialog, title = { Text("配船码预览") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        current?.let { preview ->
                            remember(preview) { preview.headerLines() }.forEach { MobiText(it, size = 14.sp) }
                            if (preview.payload.slots.isNotEmpty()) {
                                MobiText("槽位记录", size = 14.sp, weight = FontWeight.SemiBold)
                                remember(preview) { preview.slotTable() }.lines().forEach { line ->
                                    MobiText(line, size = 12.sp, color = Mobi.T2)
                                    MobiDivider(indent = 0.dp)
                                }
                            }
                        }
                        if (message != "配船码预览") MobiText(message, size = 13.sp, color = Mobi.T2)
                    }
                },
                confirmButton = { TextButton(enabled = !busy && current?.canApply == true, onClick = {
                    dismissKeyboard()
                    perform(after = { if (it.preview == null) dialog = null }) { it.confirmImport() }
                }) { Text("应用并保存") } },
                dismissButton = { TextButton(enabled = !busy, onClick = ::closeDialog) { Text("取消") } },
            )
        }
        PresetDialog.CLEAR, PresetDialog.REPLACE -> {
            val clear = dialog == PresetDialog.CLEAR
            AlertDialog(onDismissRequest = ::closeDialog,
                title = { Text(if (clear) "清除已保存配装？" else "覆盖无法恢复的旧存档？") },
                text = { Text(if (clear) "当前草稿将保留。" else "将以当前草稿替换该船的旧存档。") },
                confirmButton = { TextButton(enabled = !busy, onClick = {
                    dialog = null
                    perform { if (clear) it.clearSaved() else it.save(replaceDamaged = true) }
                }) { Text(if (clear) "确认清除" else "确认覆盖", color = if (isIosClient) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified) } },
                dismissButton = { TextButton(enabled = !busy, onClick = ::closeDialog) { Text("取消") } },
            )
        }
        null -> Unit
    }
}

/** 存档区提示的语气：成功、失败与中性说明分别着色。 */
private fun shipHomeMessageTone(message: String): ShipHomeTone = when {
    listOf("已保存", "已复制", "已恢复", "已清除").any { message.contains(it) } -> ShipHomeTone.Success
    listOf("失败", "无法", "损坏", "不存在").any { message.contains(it) } -> ShipHomeTone.Error
    else -> ShipHomeTone.Info
}

/** 电力概览：输出与已用是同一行，便于直接读数。 */
@Composable
private fun ShipHomePower(power: PowerSummary) {
    ShipHomeGroup("电力概览", note = "格") {
        MobiText(
            "输出 ${power.output} · 已用 ${power.consumption}",
            size = 14.sp,
            mono = true,
            weight = FontWeight.Medium,
        )
        MobiText(
            "已占 ${power.usedSegments} / ${power.totalSegments} 格 · 剩余 ${power.spareSegments} 格 · ${power.ratio}%",
            size = 13.sp,
            color = Mobi.T2,
            mono = true,
            modifier = Modifier.padding(top = 2.dp),
        )
        MobiBarTrack(
            (power.ratio / 100f).coerceIn(0f, 1f),
            Modifier.padding(top = 8.dp),
        )
        MobiText(
            if (power.consumption > power.output) "电力不足" else "电力充足",
            size = 13.sp,
            color = if (power.consumption > power.output) Mobi.Red else Mobi.Green,
            modifier = Modifier.padding(top = 6.dp),
        )
        MobiText(
            power.groups.joinToString(" · ") { (code, value) -> "${ShipFitDisplay.powerGroupLabel(code)} ${value} 格" },
            size = 12.sp,
            color = Mobi.T3,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** 槽位行：槽位名、当前组件与选择/拆除动作。 */
@Composable
private fun ShipHomeSlotCard(
    label: String,
    installed: String,
    onPick: () -> Unit,
    onRemove: () -> Unit,
    canRemove: Boolean,
    enabled: Boolean,
) {
    MobiSurface(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MobiText(label, size = 15.sp, weight = FontWeight.SemiBold)
            MobiText(installed, size = 13.sp, color = Mobi.T2)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ShipHomeSecondaryButton(
                    "选择组件",
                    onPick,
                    Modifier
                        .weight(1f)
                        .semantics { contentDescription = "选择组件：${label}" },
                    enabled = enabled,
                    compact = true,
                )
                ShipHomeSecondaryButton(
                    "拆除组件",
                    onRemove,
                    Modifier
                        .weight(1f)
                        .semantics { contentDescription = "拆除组件：${label}" },
                    enabled = enabled && canRemove,
                    compact = true,
                )
            }
        }
    }
}

/** 兼容组件行：名称、类型尺寸与安装动作。 */
@Composable
private fun ShipHomeComponentRow(
    name: String,
    meta: String,
    action: String,
    enabled: Boolean,
    onClick: () -> Unit,
    description: String,
) {
    MobiSurface(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = description }
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MobiText(name, size = 15.sp, weight = FontWeight.Medium)
            MobiText(meta, size = 13.sp, color = Mobi.T2)
            MobiText(action, size = 13.sp, color = Mobi.Cyan)
        }
    }
}
