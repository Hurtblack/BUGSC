@file:OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.euedrc.bugsc.client

import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import com.euedrc.bugsc.ui.MobiIconButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.euedrc.bugsc.wb.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import scmobiglas.composeapp.generated.resources.Res

private val WbCyan = Color(0xFF21D4FF)
private val WbDiscount = Color(0xFF4ADE80)
private val WbMuted = Color(0xFF7C95A8)
private const val UPGRADES_URL = "https://robertsspaceindustries.com/en/pledge/ship-upgrades"

@Composable
fun WbPage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val session = remember { WbSession(object : WbStorage {
        override suspend fun readCache() = platformReadWbCache()
        override suspend fun readBundle() = Res.readBytes("files/wb/daily_wb.json").decodeToString()
        override suspend fun readAliases() = Res.readBytes("files/shipfit/zh_aliases.json").decodeToString()
        override suspend fun writeCacheAtomically(text: String) = platformWriteWbCache(text)
    }) }
    var snapshot by remember { mutableStateOf<WbSnapshot?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var syncing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var searchFocused by remember { mutableStateOf(false) }
    var navigationMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    suspend fun load() {
        loading = true
        try {
            snapshot = session.load()
            message = null
            failed = false
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { message = "本地数据加载失败，请重试"; failed = true }
        finally { loading = false }
    }
    suspend fun refresh() {
        focus.clearFocus()
        syncing = true
        message = null
        try {
            val fetched = withTimeout(60_000) {
                session.refresh { WbRemoteProtocol(platformWbTransport()).fetch(currentEpochSeconds(), wbGeneratedAt()) }
            }
            snapshot = fetched.snapshot
            message = if (fetched.updated) "刷新完成" else "远端数据较旧，保留当前版本"
            failed = false
        } catch (cancelled: kotlinx.coroutines.TimeoutCancellationException) {
            message = "刷新超时，已保留当前数据"; failed = true
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { message = "刷新失败，已保留当前数据"; failed = true }
        finally { syncing = false }
    }
    fun open(url: String) {
        focus.clearFocus()
        scope.launch {
            try { navigationMessage = if (platformOpenUrlAwait(url)) null else "无法打开链接，请重试" }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { navigationMessage = "无法打开链接，请重试" }
        }
    }
    LaunchedEffect(Unit) { load() }
    val filtered = remember(query, snapshot) {
        snapshot?.catalog?.items.orEmpty().filter { query.isBlank() || it.displayName.contains(query.trim(), ignoreCase = true) }
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text("返回工具")
            }
            Text("每日 WB", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Button(
                enabled = !syncing && !loading,
                onClick = { scope.launch { refresh() } },
                contentPadding = PaddingValues(horizontal = 14.dp),
            ) { Text(if (syncing) "刷新中" else "实时刷新") }
        }
        if (loading || syncing) LinearProgressIndicator(Modifier.fillMaxWidth())
        message?.let { status ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(status, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = if (failed) MaterialTheme.colorScheme.error else WbMuted)
                if (failed) TextButton(enabled = !syncing && !loading, onClick = {
                    scope.launch { if (session.lastOperation == WbOperation.LOCAL_LOAD) load() else refresh() }
                }) { Text("重试") }
            }
        }
        navigationMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    snapshot?.let {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("${it.catalog.items.size} 个限时折扣 · 来源：${it.source.label}", style = MaterialTheme.typography.labelSmall, color = WbMuted)
                            Text("更新于 ${it.catalog.generatedAt.ifBlank { "时间未知" }}", style = MaterialTheme.typography.labelSmall, color = WbMuted)
                        }
                    }
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("搜索折扣船") },
                        modifier = Modifier.fillMaxWidth().onFocusChanged { searchFocused = it.isFocused },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                        trailingIcon = if (searchFocused) {
                            {
                                if (LocalCompactIos.current) MobiIconButton("chevdown", "收起键盘", { focus.clearFocus() }, ghost = true)
                                else TextButton(onClick = { focus.clearFocus() }) { Text("收起键盘") }
                            }
                        } else null,
                    )
                }
            }
            if (snapshot != null && filtered.isEmpty()) {
                item { Text(if (query.isNotBlank()) "没有匹配的折扣船" else "暂无 WB 数据，可实时刷新重试", color = WbMuted) }
            }
            items(filtered) { item -> WbCard(item, ::open) }
        }
    }
}

@Composable
private fun WbCard(item: WbItem, open: (String) -> Unit) {
    val images = remember { CatalogImageLoader(fetch = ::platformWbThumbnail) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MobiPanel),
        shape = RoundedCornerShape(2.dp),
        border = BorderStroke(1.dp, Color(0xFF1B3145)),
    ) {
        Box {
            // Separate hit targets keep thumbnail retry and product details independent of the upgrade link.
            Box(Modifier.matchParentSize().clickable(role = Role.Button) { open(UPGRADES_URL) }
                .semantics { contentDescription = "船只升级，${item.displayName}" })
            Column(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CatalogImage(
                        listOfNotNull(item.thumbnail), "${item.displayName} WB图片",
                        Modifier.size(96.dp, 54.dp), loader = images, compactRetry = true,
                        contentScale = ContentScale.Crop,
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(item.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        if (!isIosClient) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("WB ${item.warbondPrice.wbMoney(item.currency)}", style = MaterialTheme.typography.bodySmall, color = WbDiscount, fontWeight = FontWeight.Bold)
                            val standard = item.standardPrice.wbMoney(item.currency)
                            val standardLabel = if (item.warbondPrice != null && item.standardPrice != null) {
                                standard.removePrefix("${item.currency} ")
                            } else standard
                            Text(
                                standardLabel,
                                Modifier.semantics { contentDescription = "标准价 $standard" },
                                style = MaterialTheme.typography.labelSmall,
                                color = WbMuted,
                                textDecoration = if (item.standardPrice != null) TextDecoration.LineThrough else null,
                            )
                        }
                        if (!isIosClient) item.discountPercent?.let {
                            Text("节省 ${item.savings.wbMoney(item.currency)} · $it%", style = MaterialTheme.typography.labelSmall, color = WbMuted)
                        }
                    }
                    item.url?.let { url ->
                        IconButton(onClick = { open(url) }, modifier = Modifier.size(44.dp).semantics { contentDescription = "商品详情" }) {
                            Text("↗", style = MaterialTheme.typography.titleLarge, color = WbCyan)
                        }
                    }
                }
                if (isIosClient) IosOfferPrices(item)
            }
        }
    }
}

@Composable
private fun IosOfferPrices(item: WbItem) {
    val savings = item.savings
    val premium = savings != null && savings < 0
    HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = Color(0xFF294252))
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text("WB 价 ${item.warbondPrice.wbMoney(item.currency)}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text("原价 ${item.standardPrice.wbMoney(item.currency)}", style = MaterialTheme.typography.bodySmall, color = WbMuted)
        }
        Text("${if (premium) "高于原价" else "节省"} ${savings?.let { kotlin.math.abs(it) }.wbMoney(item.currency)}",
            modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End,
            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
            color = when {
                premium -> Color(0xFFFFBE66)
                savings != null && savings > 0 -> WbDiscount
                else -> WbMuted
            })
    }
}
