package com.euedrc.bugsc.client

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Read only already-loaded documents through the current host lease; this never invokes a service. */
internal fun onlineCatalogSupplement(
    access: OnlineCatalogEntryAccess,
    local: CatalogLocalIdentity,
    identities: List<CatalogLocalIdentity>,
): OnlineCatalogEntryView? {
    val entries = access.snapshot()?.entries.orEmpty().mapNotNull { entry ->
        entry.document?.let { document -> entry.copy(document = document.copy(
            nameCn = document.nameCn?.takeIf(String::isNotBlank) ?: entry.hit.nameCn,
            nameEn = document.nameEn?.takeIf(String::isNotBlank) ?: entry.hit.nameEn,
        )) }
    }
    val matched = matchCatalogDocument(local, identities, entries.mapNotNull { it.document }) ?: return null
    return entries.firstOrNull { it.document == matched }
}

@Composable
internal fun OnlineCatalogSupplementView(entry: OnlineCatalogEntryView, modifier: Modifier = Modifier) {
    val document = entry.document ?: return
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("线上补充资料（只读）", style = MaterialTheme.typography.titleMedium)
            Text(if (entry.cached) "已缓存在线资料" else "本次在线资料", style = MaterialTheme.typography.labelSmall)
            Text("来源：${document.sourceLabel}" + document.version?.let { " · $it" }.orEmpty(), style = MaterialTheme.typography.bodySmall)
            entry.savedAt?.let { Text("保存于 ${formatNewsTimestamp(it * 1000)}", style = MaterialTheme.typography.labelSmall) }
            Text("本地品质曲线、矿物概率、任务和兑换关系保持本地打包来源。", style = MaterialTheme.typography.labelSmall)
            document.facts.forEach { Text("${it.label}：${it.value}", style = MaterialTheme.typography.bodySmall) }
            document.sections.forEach { Text(it.title, style = MaterialTheme.typography.titleSmall); Text(it.body, style = MaterialTheme.typography.bodySmall) }
            if (document.facts.isEmpty() && document.sections.isEmpty()) Text("来源未提供更多详情", style = MaterialTheme.typography.bodySmall)
        }
    }
}
