@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.euedrc.bugsc.client

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.euedrc.bugsc.scm.ScmClientSession

@Composable
internal fun ClientChatPage(service: ClientChatService?, session: ScmClientSession, modifier: Modifier = Modifier, initialPeer: Long? = null) {
    if (service?.available != true) { Text("当前构建未接入消息服务", modifier); return }
    if (!session.isLoggedIn || session.userId <= 0) { Text("请先登录 SCM 后查看消息", modifier); return }
    val scope = rememberCoroutineScope()
    val owner = remember(scope, service, session) { ClientChatOwner(scope, service, session) }
    DisposableEffect(owner) { onDispose { owner.dispose() } }
    LaunchedEffect(owner, initialPeer) { if (initialPeer == null) owner.refresh() else owner.openPeer(initialPeer) }
    val state = owner.state
    val images = remember(service, session) { CatalogImageLoader(fetch = { url -> service.media(session, url) ?: error("媒体不可用") }) }
    val focus = LocalFocusManager.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.message?.let { Text(it) }
        val selected = state.selected
        if (selected == null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Text("未读：${state.unread}", Modifier.weight(1f)); TextButton(enabled = !state.busy, onClick = owner::refresh) { Text("刷新会话") } }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.conversations.isEmpty() && !state.busy) item { Text("暂无会话") }
                items(state.conversations, key = { it.id }) { conversation ->
                    Card(onClick = { owner.open(conversation) }, enabled = !state.busy) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CatalogImage(listOf(conversation.avatarUrl), "${conversation.otherUserName} 会话头像", Modifier.size(48.dp), loader = images)
                            Column(Modifier.weight(1f)) { Text(conversation.otherUserName); Text(conversation.lastMessage, maxLines = 2, overflow = TextOverflow.Ellipsis); Text("${conversation.lastMessageTime} · 未读 ${conversation.unreadCount}") }
                        }
                    }
                }
            }
        } else {
            Text(selected.otherUserName, style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = !state.busy, onClick = owner::back) { Text("返回会话列表") }
                TextButton(enabled = !state.busy, onClick = { owner.load() }) { Text("读取最新消息") }
            }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.mayHaveOlder) item { TextButton(enabled = !state.busy, onClick = { owner.load(older = true) }) { Text("读取更早消息") } }
                items(state.messages, key = { it.id }) { message ->
                    val mine = message.fromUserId == session.userId
                    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
                        Card(Modifier.fillMaxWidth(0.9f), colors = CardDefaults.cardColors(containerColor = if (mine) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant)) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(if (mine) "我" else message.fromUserName.ifBlank { selected.otherUserName }, style = MaterialTheme.typography.labelMedium)
                                Text(message.content)
                                Text(message.createTime, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
            OutlinedTextField(owner.input, { owner.input = it }, label = { Text("输入消息（最多 2000 字）") }, modifier = Modifier.fillMaxWidth(), maxLines = 3)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { focus.clearFocus() }) { Text("收起消息键盘") }
                Button(enabled = !state.busy && !state.sendUnconfirmed && owner.input.trim().length in 1..2000, onClick = { focus.clearFocus(); owner.send() }) { Text("发送消息") }
            }
            if (state.sendUnconfirmed) TextButton(enabled = !state.busy, onClick = owner::retryUnconfirmed) { Text("使用同一消息编号重试") }
        }
    }
}
