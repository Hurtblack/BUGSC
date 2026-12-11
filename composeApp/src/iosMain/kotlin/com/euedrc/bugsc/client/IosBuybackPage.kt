@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package com.euedrc.bugsc.client

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.euedrc.bugsc.auth.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.Foundation.NSURL
import platform.SafariServices.SFSafariViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIModalPresentationFullScreen

private val officialList = NSURL.URLWithString(RsiBuybackParser.OFFICIAL_URL)!!
private fun buybackLink(reference: String): BuybackLink? {
    val link = NSURL.URLWithString(reference, relativeToURL = officialList)?.absoluteURL ?: return null
    if (link.scheme != "https" || link.user != null || link.password != null) return null
    return BuybackLink(link.absoluteString ?: return null, link.host ?: return null, link.path.orEmpty(), link.query)
}

// Safari owns any subsequent sign-in and official-site confirmation. Pass only the fixed list route.
private fun openBuybackWebsite(page: Int): Boolean {
    var presenter = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return false
    while (presenter.presentedViewController != null) presenter = presenter.presentedViewController!!
    val browser = SFSafariViewController(NSURL.URLWithString(RsiBuybackParser.pageUrl(page))!!)
    // Keep the presenting inventory at its original coordinates when Safari is dismissed.
    browser.modalPresentationStyle = UIModalPresentationFullScreen
    presenter.presentViewController(browser, animated = true, completion = null)
    return true
}

@Composable
internal actual fun PlatformBuybackPage(owner: AccountSessionOwner, modifier: Modifier) {
    val generation = owner.rsiGeneration
    key(owner, generation) {
        var target by rememberSaveable { mutableIntStateOf(1) }
        var attempt by remember { mutableIntStateOf(0) }
        var committed by remember { mutableIntStateOf(0) }
        var result by remember { mutableStateOf<BuybackPage?>(null) }
        var loading by remember { mutableStateOf(true) }
        var failure by remember { mutableStateOf<String?>(null) }
        var linkFailure by remember { mutableStateOf(false) }
        var selected by remember { mutableStateOf<BuybackPledge?>(null) }
        val list = rememberLazyListState()
        LaunchedEffect(target, attempt) {
            loading = true
            failure = null
            try {
                val html = owner.readBuybackPage(target, generation)
                val parsed = withContext(Dispatchers.Default) { RsiBuybackParser.parse(html, target, ::buybackLink) }
                if (generation != owner.rsiGeneration) return@LaunchedEffect
                result = parsed
                if (committed != target) list.requestScrollToItem(0)
                committed = target
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: BuybackFormatException) { failure = error.message }
            catch (_: Exception) { failure = "第 ${target} 页读取失败，请重试" }
            finally { loading = false }
        }

        fun open(page: Int) { linkFailure = !openBuybackWebsite(page) }
        Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("RSI · 第 ${committed.takeIf { it > 0 } ?: target} 页", Modifier.weight(1f))
                TextButton(onClick = { open(target) }) { Text("查看官网") }
                TextButton(enabled = !loading, onClick = { attempt++ }) { Text(if (failure == null) "刷新" else "重试") }
            }
            if (linkFailure) Text("无法打开官网，请重试", color = MaterialTheme.colorScheme.error)
            when {
                loading -> { Text("正在读取第 ${target} 页…"); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                failure != null -> Text(failure.orEmpty(), color = MaterialTheme.colorScheme.error)
                result?.pledges?.isEmpty() == true -> Text("暂无可回购的物品")
                else -> Text("本页 ${result?.pledges?.size ?: 0} 件", style = MaterialTheme.typography.labelMedium)
            }
            LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                items(result?.pledges.orEmpty()) { pledge ->
                    Card(onClick = { selected = pledge }) {
                        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            pledge.imageUrl?.let { CatalogImage(listOf(it), "${pledge.title} 缩略图", Modifier.size(56.dp), compactRetry = true) }
                            Column(Modifier.weight(1f)) {
                                Text(pledge.title, style = MaterialTheme.typography.titleSmall)
                                if (pledge.contents.isNotBlank()) Text(pledge.contents, style = MaterialTheme.typography.bodySmall)
                                Text(listOf(if (pledge.upgrade) "升级包" else "回购物品", pledge.date).filter(String::isNotBlank).joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
            if (committed > 1 || result?.hasNext == true) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(enabled = !loading && committed > 1, onClick = { target = committed - 1; attempt++ }) { Text("上一页") }
                TextButton(enabled = !loading && result?.hasNext == true, onClick = { target = committed + 1; attempt++ }) { Text("下一页") }
            }
        }
        selected?.let { pledge ->
            AlertDialog(onDismissRequest = { selected = null }, title = { Text(pledge.title) },
                text = { Text(listOf(pledge.contents, pledge.date, "回购条件与价格以 RSI 官网为准。").filter(String::isNotBlank).joinToString("\n\n")) },
                dismissButton = { TextButton(onClick = { selected = null }) { Text("取消") } },
                confirmButton = { TextButton(onClick = { selected = null; open(committed) }) { Text("前往官网") } })
        }
    }
}
