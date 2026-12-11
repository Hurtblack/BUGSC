@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.euedrc.bugsc.client

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.onFocusChanged
import com.euedrc.bugsc.ui.MobiIconButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.style.TextOverflow
import com.euedrc.bugsc.agent.MobiGuideProtocol

private val GuidePanel = Color(0xFF0D1C27)
private val GuideCyan = Color(0xFF5DE7FF)
private val GuideMuted = Color(0xFF7C95A8)

@Composable
fun MobiGuidePage(modifier: Modifier = Modifier) {
    val owner = LocalGuideOwner.current ?: remember { ApplicationGuide.forHost() }
    val list = rememberLazyListState(owner.messageScrollIndex, owner.messageScrollOffset)
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun hideKeyboard() { focus.clearFocus(); keyboard?.hide() }
    var inputFocused by remember { mutableStateOf(false) }
    val compactIos = LocalCompactIos.current
    var settingsOpen by remember { mutableStateOf(false) }
    var historyOpen by remember { mutableStateOf(false) }
    var toolsOpen by remember { mutableStateOf(false) }
    var errorsOpen by remember { mutableStateOf(false) }
    var previousMessageCount by remember(owner, owner.activeConversationId) { mutableStateOf(owner.messages.size) }
    LaunchedEffect(owner, owner.activeConversationId, owner.messages.size) {
        val size = owner.messages.size
        // Preserve restored positions; only newly appended replies move into view.
        if (size > previousMessageCount) list.animateScrollToItem(size - 1)
        previousMessageCount = size
    }
    DisposableEffect(owner, list) {
        val opening = owner.enterPage()
        onDispose {
            owner.leavePage(opening, list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        }
    }
    BoxWithConstraints(modifier) {
        val compact = maxHeight < 360.dp
        val narrow = maxWidth < 600.dp
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                GuideToolbarButton(true, "新会话", !owner.busy && !owner.loading) { hideKeyboard(); owner.newConversation() }
                GuideToolbarButton(true, "历史", !owner.loading) { hideKeyboard(); historyOpen = true }
                GuideToolbarButton(true, "设置") { hideKeyboard(); settingsOpen = true }
                if (compact || narrow) {
                    Box {
                        GuideToolbarButton(true, "工具：${guideToolLabel(owner.selectedLocalTool)} ▾", !owner.busy) { hideKeyboard(); toolsOpen = true }
                        DropdownMenu(expanded = toolsOpen, onDismissRequest = { toolsOpen = false }) {
                            MobiGuideProtocol.localTools.forEach { (name, _) ->
                                HudChoice(guideToolLabel(name), owner.selectedLocalTool == name, onClick = { owner.selectedLocalTool = name; toolsOpen = false })
                            }
                        }
                    }
                    if (owner.error != null || owner.storageError != null) GuideToolbarButton(true, "查看错误") { hideKeyboard(); errorsOpen = true }
                }
                if (!compactIos) GuideToolbarButton(compact, "收起键盘") { hideKeyboard() }
            }
            if (!compact) Text("本地查询可离线使用；在线能力取决于供应方。账户工具需本轮共享许可；写操作须另行预览和确认。", color = GuideMuted, style = MaterialTheme.typography.labelSmall)
            if (owner.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            // One list call site and one state survive the compact/regular layout transition.
            LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (owner.messages.isEmpty()) item {
                    Text("输入飞船、蓝图、任务、矿物或维克洛关键词，选择本地查询；也可配置模型后发送问题。", color = GuideMuted)
                }
                itemsIndexed(owner.messages) { _, message ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (message.role == "user") Arrangement.End else Arrangement.Start) {
                        Surface(color = if (message.role == "user") GuideCyan.copy(alpha = .18f) else GuidePanel, shape = RoundedCornerShape(14.dp), modifier = Modifier.widthIn(max = 720.dp)) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                message.source?.let { Text("工具来源：$it", color = GuideCyan, style = MaterialTheme.typography.labelSmall) }
                                Text(message.content)
                            }
                        }
                    }
                }
            }
            if (!compact) {
                GuideErrors(owner)
                if (!narrow) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MobiGuideProtocol.localTools.forEach { (name, _) ->
                        FilterChip(selected = owner.selectedLocalTool == name, enabled = !owner.busy,
                            onClick = { owner.selectedLocalTool = name }, label = { Text(guideToolLabel(name)) })
                    }
                }
            }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Keep the input at the same composition position when the viewport shrinks.
                    OutlinedTextField(owner.input, { owner.input = it }, label = { Text("询问 MobiGuide") }, enabled = !owner.busy && !owner.loading,
                        singleLine = compact, maxLines = if (compact) 1 else 3,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { hideKeyboard() }),
                        modifier = Modifier.fillMaxWidth().onFocusChanged { inputFocused = it.isFocused },
                        trailingIcon = if (compactIos && inputFocused) {
                            { MobiIconButton("chevdown", "收起键盘", ::hideKeyboard, ghost = true) }
                        } else null,
                    )
                    if (!compact) GuideSendButtons(owner, false, ::hideKeyboard)
                }
                if (compact) GuideSendButtons(owner, true, ::hideKeyboard)
            }
        }
    }
    if (settingsOpen) GuideSettingsPanel(
        onDismissRequest = { settingsOpen = false }, title = { Text("模型设置") },
        text = {
            val settingsFocus = LocalFocusManager.current
            val settingsKeyboard = LocalSoftwareKeyboardController.current
            fun hideSettingsKeyboard() { settingsFocus.clearFocus(force = true); settingsKeyboard?.hide() }
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("本地查询可离线使用；在线能力取决于供应方。账户工具需本轮共享许可；写操作须另行预览和确认。\nAPI Key仅保存在当前进程内存；对话、API地址与模型名称保存在设备本地。最多保留10个会话、每个40条消息，总计1 MiB。", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(owner.baseUrl, { owner.baseUrl = it }, label = { Text("API 地址") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { hideSettingsKeyboard() }))
            OutlinedTextField(owner.model, { owner.model = it }, label = { Text("模型") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { hideSettingsKeyboard() }))
            OutlinedTextField(owner.apiKey, { owner.apiKey = it }, label = { Text("API Key（仅当前进程）") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { hideSettingsKeyboard() }))
            TextButton(onClick = ::hideSettingsKeyboard) { Text("收起设置键盘") }
            Text("默认只向模型提供公开/本地工具。允许账户工具后，当前账号的库存、挂单和交易等必要结果将发送给你配置的第三方模型服务。凭证、密码、邮箱、联系方式和私有图片地址不会发送；业务轮次正文仅本进程保留，磁盘历史显示占位。本轮完成、离页、换账号、修改模型地址/名称/API Key、新建或恢复会话会使许可失效；待确认草稿仅在当前许可内可继续。写工具仅生成草稿，仍须两次单独点击确认。", style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth().toggleable(value = owner.accountSharingAllowed, enabled = !owner.busy, role = Role.Checkbox, onValueChange = owner::setAccountSharing)) {
                Checkbox(checked = owner.accountSharingAllowed, enabled = !owner.busy, onCheckedChange = null)
                Text("允许本轮向当前模型共享必要账户工具结果")
            }
        } },
        confirmButton = { TextButton(enabled = !owner.busy && !owner.loading, onClick = { owner.saveSettings(); settingsOpen = false }) { Text("保存设置") } },
        dismissButton = { TextButton(onClick = { settingsOpen = false }) { Text("关闭") } },
    )
    GuideProposalReview(owner)
    if (historyOpen) AlertDialog(
        onDismissRequest = { historyOpen = false }, title = { Text("历史会话") },
        text = { LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(owner.conversations, key = { it.id }) { conversation ->
                TextButton(enabled = !owner.busy, onClick = { owner.restore(conversation.id); historyOpen = false }) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(conversation.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(if (conversation.id == owner.activeConversationId) "当前会话" else "点击恢复 · ${conversation.messages.size} 条消息", style = MaterialTheme.typography.labelSmall, color = GuideMuted)
                    }
                }
            }
        } },
        confirmButton = { TextButton(onClick = { historyOpen = false }) { Text("关闭") } },
    )
    if (errorsOpen) AlertDialog(
        onDismissRequest = { errorsOpen = false }, title = { Text("MobiGuide 状态") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { GuideErrors(owner) } },
        confirmButton = { TextButton(onClick = { errorsOpen = false }) { Text("关闭") } },
    )
}

private fun guideToolLabel(name: String): String = MobiGuideProtocol.localTools.getValue(name).removeSuffix("资料查询").removeSuffix("查询")

@Composable
private fun GuideToolbarButton(compact: Boolean, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    if (compact) TextButton(onClick = onClick, enabled = enabled, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) { Text(label) }
    else OutlinedButton(onClick = onClick, enabled = enabled) { Text(label) }
}

@Composable
private fun GuideSendButtons(owner: GuideSessionOwner, compact: Boolean, hideKeyboard: () -> Unit) {
    val padding = PaddingValues(horizontal = if (compact) 8.dp else 24.dp, vertical = 8.dp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
        Button(enabled = !owner.busy && !owner.loading && owner.input.isNotBlank(), contentPadding = padding, onClick = {
            hideKeyboard(); owner.searchLocal(owner.selectedLocalTool)
        }) { Text("本地查询") }
        OutlinedButton(enabled = !owner.busy && !owner.loading && owner.input.isNotBlank(), contentPadding = padding, onClick = {
            hideKeyboard(); owner.send()
        }) { Text("发送模型") }
        if (owner.busy) TextButton(onClick = { owner.cancel() }) { Text("取消请求") }
    }
}

@Composable
private fun GuideErrors(owner: GuideSessionOwner) {
    owner.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    owner.storageError?.let {
        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        TextButton(enabled = !owner.busy && !owner.loading, onClick = { owner.retryStorage() }) { Text("重试历史存储") }
    }
}

@Composable
private fun GuideSettingsPanel(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
) {
    Dialog(onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 760.dp).fillMaxWidth().fillMaxHeight(.94f).imePadding(), color = GuidePanel) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                title()
                Box(Modifier.weight(1f).fillMaxWidth()) { text() }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    dismissButton()
                    confirmButton()
                }
            }
        }
    }
}
