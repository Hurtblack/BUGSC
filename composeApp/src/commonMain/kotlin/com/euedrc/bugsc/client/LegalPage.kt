@file:OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class)
package com.euedrc.bugsc.client

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.euedrc.bugsc.news.NewsContentBlock
import kotlinx.coroutines.CancellationException
import scmobiglas.composeapp.generated.resources.Res

@Composable
internal fun LegalPage(document: LegalDocument, modifier: Modifier = Modifier) {
    var blocks by remember(document) { mutableStateOf<List<NewsContentBlock>?>(null) }
    var failed by remember(document) { mutableStateOf(false) }
    var attempt by remember(document) { mutableStateOf(0) }
    val list = rememberLazyListState()
    LaunchedEffect(document, attempt) {
        failed = false
        blocks = null
        try { blocks = document.bodyBlocks(Res.readBytes("files/legal/${document.fileName}").decodeToString(throwOnInvalidSequence = true)) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed = true }
    }
    when {
        failed -> Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("文档加载失败")
            Button(onClick = { attempt++ }) { Text("重试加载文档") }
        }
        blocks == null -> Box(modifier) { Text("正在加载${document.title}") }
        else -> LazyColumn(modifier, state = list, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(blocks.orEmpty(), key = { it.key }) { block ->
                when (block) {
                    is NewsContentBlock.Heading -> Text(block.text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    is NewsContentBlock.Text -> Text(block.text, style = MaterialTheme.typography.bodyLarge)
                    is NewsContentBlock.Image -> Unit
                }
            }
        }
    }
}
