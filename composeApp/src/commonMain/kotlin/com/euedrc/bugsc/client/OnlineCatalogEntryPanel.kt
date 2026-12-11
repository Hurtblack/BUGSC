package com.euedrc.bugsc.client

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun rememberOnlineCatalogEntryOwner(service: ClientCatalogService, kind: OnlineCatalogEntryKind): OnlineCatalogEntryAccess {
    val owner = remember(service, kind) { ApplicationOnlineCatalogEntry.forService(service, kind) }
    val access = remember(owner) { OnlineCatalogEntryAccess(owner) }
    DisposableEffect(access) {
        access.enter()
        onDispose { access.close() }
    }
    LaunchedEffect(access) { access.restore() }
    return access
}

/** Read-only, explicitly submitted supplementary results. Local list/detail state remains separate. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun OnlineCatalogEntryPanel(access: OnlineCatalogEntryAccess, query: String, hideKeyboard: () -> Unit, modifier: Modifier = Modifier) {
    val owner = access.owner
    var expanded by rememberSaveable(owner.kind) { mutableStateOf(false) }
    var detailId by rememberSaveable(owner.kind) { mutableStateOf<String?>(null) }
    var observedQuery by remember(access) { mutableStateOf(query) }
    LaunchedEffect(query, access) { if (observedQuery != query) { access.cancel(); observedQuery = query } }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (owner.available) TextButton(enabled = query.isNotBlank() && !owner.loading, onClick = {
                hideKeyboard(); expanded = true; access.search(query)
            }) { Text(if (owner.loading) "在线查询中" else "在线查询") }
            if (owner.loading) TextButton(onClick = { access.cancel() }) { Text("取消查询") }
            if (owner.snapshot != null) TextButton(onClick = { hideKeyboard(); expanded = !expanded }) { Text(if (expanded) "收起在线补充" else "查看在线补充") }
        }
        if (!owner.available) Text("当前客户端未接入在线目录，本地查询仍可用", style = MaterialTheme.typography.labelSmall)
        if (owner.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (!expanded && owner.message != null) TextButton(onClick = { expanded = true }) { Text("查看在线查询状态") }
    }
    if (expanded) {
        val snapshot = owner.snapshot
        AlertDialog(
            onDismissRequest = { expanded = false },
            title = { Text("在线资料补充") },
            confirmButton = { TextButton(onClick = { expanded = false }) { Text("关闭在线资料") } },
            dismissButton = {
                when {
                    owner.loading -> TextButton(onClick = { access.cancel() }) { Text("取消查询") }
                    owner.available -> TextButton(onClick = { if (owner.message != null) access.retry() else access.search(query) }) { Text(if (owner.message != null) "重试在线查询" else "刷新在线资料") }
                }
            },
            text = {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (owner.loading) item(key = "online:loading", contentType = "online-loading") { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("正在查询在线资料") }
                    owner.message?.let { message -> item(key = "online:message", contentType = "online-message") { Text(message, color = MaterialTheme.colorScheme.error) } }
                    if (snapshot == null) item(key = "online:no-snapshot", contentType = "online-no-snapshot") { Text("暂无可用在线资料，本地查询仍可用") }
                    if (snapshot != null) {
                    item(key = "online:header", contentType = "online-header") {
                        Text("在线补充 · 查询：${snapshot.query} · ${snapshot.entries.size}项（最多3项）", style = MaterialTheme.typography.labelSmall)
                        Text("本地品质曲线、矿物概率和兑换关系仍以打包数据为准。", style = MaterialTheme.typography.labelSmall)
                    }
                    if (snapshot.entries.isEmpty()) item(key = "online:empty", contentType = "online-empty") { Text("在线查询没有匹配结果") }
                    items(snapshot.entries, key = { "online:entry:${it.hit.id}" }, contentType = { "online-entry" }) { entry ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(entry.document?.title ?: entry.hit.title, style = MaterialTheme.typography.titleSmall)
                                Text(when {
                                    entry.document == null && entry.cached -> "已缓存搜索匹配（详情未提供）"
                                    entry.document == null -> "在线搜索匹配（详情未提供）"
                                    entry.cached -> "已缓存在线资料"
                                    else -> "本次在线资料"
                                }, style = MaterialTheme.typography.labelSmall)
                                val document = entry.document
                                if (document != null) {
                                    Text("来源：${document.sourceLabel}" + document.version?.let { " · $it" }.orEmpty(), style = MaterialTheme.typography.labelSmall)
                                    entry.savedAt?.let { Text("保存于 ${formatNewsTimestamp(it * 1000)}", style = MaterialTheme.typography.labelSmall) }
                                    TextButton(onClick = { detailId = if (detailId == entry.hit.id) null else entry.hit.id }) { Text(if (detailId == entry.hit.id) "收起来源详情" else "查看来源详情") }
                                    if (detailId == entry.hit.id) {
                                        if (document.facts.isEmpty() && document.sections.isEmpty()) Text("来源未提供更多详情")
                                        document.facts.forEach { Text("${it.label}：${it.value}", style = MaterialTheme.typography.bodySmall) }
                                        document.sections.forEach { Text(it.title, style = MaterialTheme.typography.titleSmall); Text(it.body, style = MaterialTheme.typography.bodySmall) }
                                    }
                                }
                            }
                        }
                    }
                    }
                }
            },
        )
    }
}
