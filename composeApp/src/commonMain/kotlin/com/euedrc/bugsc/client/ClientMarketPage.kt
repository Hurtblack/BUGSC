package com.euedrc.bugsc.client

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.euedrc.bugsc.scm.ScmClientSession
import com.euedrc.bugsc.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/*
 * SCM 市场页面的改版实现。
 *
 * 结构与预览稿一致：顶部范围分段、搜索行、类型分段、单面列表行、悬浮创建入口；
 * 详情页为单张 Hero 加交易信息与挂单物品分组，底部为唯一动作区。
 * 所有既有状态、校验、冻结预览与最终确认流程保持不变。
 */

@Composable
internal fun ClientMarketPage(
    service: ClientMarketService?,
    session: ScmClientSession?,
    modifier: Modifier = Modifier,
    onTrade: ((ClientTradeOffer) -> Unit)? = null,
    onContact: ((Long, String) -> Unit)? = null,
    onPickImage: (suspend () -> ClientMarketImage?)? = null,
    owner: ClientMarketOwner? = null,
    initialOwnOrders: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val state = owner ?: remember(service, session) { ClientMarketOwner(scope, service, session) }
    LaunchedEffect(state, session, initialOwnOrders) {
        state.replaceSession(session)
        if (initialOwnOrders) state.showOwn()
        else if (state.publicRequest == null && state.available) state.searchPublic()
    }
    DisposableEffect(state) { onDispose { if (owner == null) state.close() else state.leave() } }
    val focus = LocalFocusManager.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!state.available) {
            Text("当前构建未接入市场服务")
        } else {
            MarketHomeScopeTabs(state, focus)
            if (!state.signedIn) {
                MarketHomeNotice("公开市场可匿名浏览；请登录SCM账号后管理挂单。")
            }
            state.readMessage?.let { MarketHomeNotice(it, tone = MarketHomeTone.Error) }
            if (state.hasReadFailure) {
                MarketHomeSecondaryButton("重试市场读取", { state.retryRead() }, compact = true)
            }
            state.validationMessage?.let { MarketHomeNotice(it, tone = MarketHomeTone.Error) }
            state.mutationMessage?.takeUnless { state.unknownResult }
                ?.let { MarketHomeNotice(it, tone = MarketHomeTone.Success) }
            if (state.writing) {
                MarketHomeNotice("挂单操作处理中，请勿重复提交", tone = MarketHomeTone.Warn)
            }
            if (state.unknownResult) {
                MarketHomeNotice(state.unknownPrompt, tone = MarketHomeTone.Error)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MarketHomeSecondaryButton(
                        if (state.unknownImageItemId != null) "刷新图片审核状态核对结果" else "刷新我的挂单核对结果",
                        { state.refreshUnknown() },
                        compact = true,
                        enabled = !state.loading("own"),
                    )
                    MarketHomeSecondaryButton(
                        "我已核对操作结果",
                        { state.acknowledgeUnknown() },
                        compact = true,
                        enabled = state.reconciledRead,
                    )
                }
            }
            when (state.screen) {
                ClientMarketScreen.PUBLIC -> ClientMarketPublicList(state, Modifier.weight(1f))
                ClientMarketScreen.OWN -> ClientMarketOwnList(state, Modifier.weight(1f))
                ClientMarketScreen.DETAIL -> ClientMarketDetail(state, Modifier.weight(1f), onTrade, onContact)
                ClientMarketScreen.CREATE -> ClientMarketCreateForm(state, Modifier.weight(1f), onPickImage)
                ClientMarketScreen.EDIT -> ClientMarketEditForm(state, Modifier.weight(1f))
            }
        }
    }
    state.pending?.let { review -> ClientMarketConfirmDialog(state, review) }
}

/** 范围切换：公开市场与我的挂单。 */
@Composable
private fun MarketHomeScopeTabs(state: ClientMarketOwner, focus: androidx.compose.ui.focus.FocusManager) {
    if (state.screen != ClientMarketScreen.PUBLIC && state.screen != ClientMarketScreen.OWN) return
    MarketHomeSegmented(
        labels = listOf("公开市场", "我的挂单"),
        selected = if (state.screen == ClientMarketScreen.OWN) 1 else 0,
        enabled = !state.writing,
    ) { index ->
        focus.clearFocus()
        if (index == 0) state.showPublic() else state.showOwn()
    }
}

@Composable
private fun ClientMarketPublicList(owner: ClientMarketOwner, modifier: Modifier) {
    val focus = LocalFocusManager.current
    Box(modifier) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val typeFilter = @Composable { filterModifier: Modifier ->
                MarketHomeSegmented(
                    modifier = filterModifier,
                    labels = ClientMarketType.entries.map { it.label },
                    selected = ClientMarketType.entries.indexOf(owner.publicType),
                    enabled = !owner.writing,
                ) { index ->
                    owner.publicType = ClientMarketType.entries[index]
                    focus.clearFocus()
                    owner.searchPublic()
                }
            }
            if (LocalCompactIos.current) {
                CompactCatalogSearchField(
                    owner.keyword, { owner.keyword = it }, "搜索市场物品…", { focus.clearFocus() },
                    onSubmit = { focus.clearFocus(); owner.searchPublic() },
                    submitLabel = "查询市场", submitEnabled = !owner.loading("public"),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    typeFilter(Modifier.weight(1f))
                    MobiIconButton("add", "创建挂单", { focus.clearFocus(); owner.startCreate() }, enabled = owner.signedIn && !owner.writing)
                }
            } else {
                typeFilter(Modifier.fillMaxWidth())
                MobiSearchField(
                    value = owner.keyword,
                    onValueChange = { owner.keyword = it },
                    placeholder = "搜索市场物品…",
                    showGo = true,
                    onSubmit = { focus.clearFocus(); owner.searchPublic() },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MarketHomeSecondaryButton(
                        "查询市场",
                        { focus.clearFocus(); owner.searchPublic() },
                        compact = true,
                        enabled = !owner.loading("public"),
                    )
                    Spacer(Modifier.width(8.dp))
                    MarketHomeGhostButton("收起键盘", { focus.clearFocus() })
                }
            }
            if (owner.loading("public")) {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mobi.Cyan)
            }
            owner.publicRequest?.let {
                MobiText(
                    "当前结果：${it.creatorType?.label ?: "全部"} · ${it.keyword.ifBlank { "全部物品" }} · 共${owner.publicTotal}项",
                    size = 13.sp,
                    color = Mobi.T2,
                )
            }
            MarketHomeOrderList(owner, own = false, modifier = Modifier.weight(1f))
        }
        if (!LocalCompactIos.current) MarketHomeFab(
            text = "创建挂单",
            onClick = { focus.clearFocus(); owner.startCreate() },
            enabled = owner.signedIn && !owner.writing,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }
}

@Composable
private fun ClientMarketOwnList(owner: ClientMarketOwner, modifier: Modifier) {
    val focus = LocalFocusManager.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MarketHomeSegmented(
            labels = listOf("全部") + ClientMarketType.entries.map { it.label },
            selected = if (owner.ownType == null) 0 else ClientMarketType.entries.indexOf(owner.ownType) + 1,
            enabled = !owner.writing,
        ) { index ->
            owner.ownType = if (index == 0) null else ClientMarketType.entries[index - 1]
            owner.refreshOwn()
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            MarketHomeSecondaryButton(
                "刷新我的挂单",
                { focus.clearFocus(); owner.refreshOwn() },
                compact = true,
                enabled = !owner.loading("own"),
            )
            if (!LocalCompactIos.current) {
                Spacer(Modifier.width(8.dp))
                MarketHomeGhostButton("收起键盘", { focus.clearFocus() })
            }
        }
        if (owner.loading("own")) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mobi.Cyan)
        }
        owner.ownRequest?.let {
            MobiText(
                "当前结果：${it.creatorType?.label ?: "全部"} · 共${owner.ownTotal}项",
                size = 13.sp,
                color = Mobi.T2,
            )
        }
        MarketHomeOrderList(owner, own = true, modifier = Modifier.weight(1f))
    }
}

/** 列表外壳：单面承载整组挂单行，行间以细线分隔。 */
@Composable
private fun MarketHomeOrderList(owner: ClientMarketOwner, own: Boolean, modifier: Modifier = Modifier) {
    val orders = if (own) owner.ownOrders else owner.publicOrders
    val total = if (own) owner.ownTotal else owner.publicTotal
    val listState = if (own) owner.ownListState else owner.publicListState
    val requested = if (own) owner.ownRequest != null else owner.publicRequest != null
    MarketHomeListSurface(modifier.fillMaxWidth()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(bottom = 12.dp),
        ) {
            if (orders.isEmpty() && requested) {
                item(key = "market:empty", contentType = "empty") {
                    MobiText(
                        if (own) "暂无挂单" else "没有匹配的市场挂单",
                        size = 14.sp,
                        color = Mobi.T3,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            items(orders, key = { "market:${it.orderNumber}" }, contentType = { "order" }) { order ->
                MarketHomeOrderRow(owner, order, own)
                MobiDivider(indent = 12.dp)
            }
            if (orders.size < total) {
                item(key = "market:more", contentType = "more") {
                    MarketHomeSecondaryButton(
                        if (own) "加载更多我的挂单" else "加载更多市场挂单",
                        { if (own) owner.loadMoreOwn() else owner.loadMorePublic() },
                        compact = true,
                        enabled = !owner.loading("public") && !owner.loading("own"),
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }
    }
}

/** 列表行：缩略图、名称、价格、卖家与剩余数量。 */
@Composable
private fun MarketHomeOrderRow(owner: ClientMarketOwner, order: ClientMarketOrder, own: Boolean) {
    Column(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .clickable(enabled = !owner.writing) { owner.openDetail(order) },
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, top = 10.dp, end = 12.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MarketHomeThumb(Modifier.size(56.dp)) {
                    MarketMedia(
                        owner,
                        order.items.flatMap { listOf(it.thumbnailUrlHd, it.thumbnailUrl) }.take(2),
                        "${order.itemName} 市场图片",
                        Modifier.fillMaxSize(),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    MobiText(
                        order.itemName.ifBlank { order.orderNumber },
                        size = 15.sp,
                        weight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        Modifier.padding(top = 1.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        MobiText(
                            order.unitPrice.ifBlank { "未知" },
                            size = 16.sp,
                            mono = true,
                            weight = FontWeight.Medium,
                            maxLines = 1,
                        )
                        Spacer(Modifier.width(5.dp))
                        MobiText("aUEC", size = 11.sp, color = Mobi.T3)
                    }
                    MobiText(
                        marketSellerLine(order),
                        size = 12.sp,
                        color = Mobi.T3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                MobiText("×${order.remainingQuantity}", size = 13.sp, mono = true, color = Mobi.T2)
            }
            MobiText(
                "挂单编号：${order.orderNumber}",
                size = 12.sp,
                color = Mobi.T3,
                mono = true,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
            )
        }
        if (own) MarketManageActions(owner, order)
    }
}

private fun marketSellerLine(order: ClientMarketOrder): String {
    val parts = listOf(order.nickname, order.locationName).filter(String::isNotBlank)
    return if (parts.isEmpty()) "卖家信息未提供" else parts.joinToString(" · ")
}

/** 我的挂单行内动作：编辑、上下架、补数量与删除，仍需单独确认。 */
@Composable
private fun MarketManageActions(owner: ClientMarketOwner, order: ClientMarketOrder) {
    val enabled = !owner.writing && !owner.unknownResult && owner.owns(order)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        MarketHomeGhostButton("编辑挂单", { owner.startEdit(order) }, enabled = enabled)
        MarketHomeGhostButton(
            if (order.visibility == ClientMarketVisibility.VISIBLE) "下架挂单" else "上架挂单",
            {
                owner.prepare(
                    ClientMarketMutation.SetStatus(
                        order.orderNumber,
                        if (order.visibility == ClientMarketVisibility.VISIBLE) {
                            ClientMarketVisibility.HIDDEN
                        } else {
                            ClientMarketVisibility.VISIBLE
                        },
                    ),
                )
            },
            enabled = enabled,
        )
        MarketHomeGhostButton(
            "补数量",
            { owner.prepare(ClientMarketMutation.QuantityAdd(order.orderNumber)) },
            enabled = enabled,
        )
        MarketHomeGhostButton(
            "删除挂单",
            { owner.prepare(ClientMarketMutation.Delete(order.orderNumber)) },
            enabled = enabled,
        )
    }
}

@Composable
private fun ClientMarketDetail(
    owner: ClientMarketOwner,
    modifier: Modifier,
    onTrade: ((ClientTradeOffer) -> Unit)?,
    onContact: ((Long, String) -> Unit)?,
) {
    val order = owner.selectedOrder
    val creatorId = order?.creatorId
    val scope = rememberCoroutineScope()
    var linkFailure by remember(order?.orderNumber) { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MarketHomeGhostButton(
                "返回挂单列表",
                { owner.backFromDetail() },
                icon = "back",
                enabled = !owner.writing,
            )
            Spacer(Modifier.weight(1f))
            if (owner.loading("detail")) {
                LinearProgressIndicator(Modifier.width(72.dp), color = Mobi.Cyan)
            }
        }
        if (order == null) {
            MarketHomeNotice("尚未取得挂单资料", tone = MarketHomeTone.Warn)
        } else {
            LazyColumn(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "detail:header", contentType = "header") {
                    MarketHomeOrderHero(owner, order)
                }
                item(key = "detail:trade", contentType = "trade") {
                    MarketHomeGroup("交易信息") {
                        if (order.tradeDays.isNotBlank()) MarketHomeFieldRow("交易日", order.tradeDays)
                        if (order.tradeStartTime.isNotBlank() || order.tradeEndTime.isNotBlank()) {
                            MarketHomeFieldRow("交易时间", "${order.tradeStartTime} - ${order.tradeEndTime}", numeric = true)
                        }
                        if (order.createTime.isNotBlank()) MarketHomeFieldRow("发布时间", order.createTime, numeric = true)
                        if (order.expireTime.isNotBlank()) MarketHomeFieldRow("有效期至", order.expireTime, numeric = true)
                        if (order.remark.isNotBlank()) MarketHomeFieldRow("备注", order.remark)
                    }
                }
                item(key = "detail:items", contentType = "items") {
                    MarketHomeGroup("挂单物品") {
                        order.items.forEachIndexed { index, item ->
                            if (index > 0) MobiDivider(indent = 0.dp)
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                MarketHomeThumb(Modifier.size(48.dp)) {
                                    MarketMedia(
                                        owner,
                                        listOf(item.thumbnailUrlHd, item.thumbnailUrl),
                                        "${item.name} 挂单详情图片",
                                        Modifier.fillMaxSize(),
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    MobiText(
                                        item.name.ifBlank { item.itemId },
                                        size = 14.sp,
                                        weight = FontWeight.Medium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    MobiText(
                                        "数量：${item.quantity} · 单价：${item.unitPrice.ifBlank { "未知" }} aUEC",
                                        size = 13.sp,
                                        color = Mobi.T2,
                                        mono = true,
                                    )
                                    item.quality?.let { MobiText("品质：$it", size = 13.sp, color = Mobi.T2, mono = true) }
                                }
                            }
                        }
                    }
                }
                item(key = "detail:location", contentType = "location") {
                    if (order.locationName.isNotBlank() || order.locationUrl.isNotBlank()) {
                        MarketHomeGroup("交易地点") {
                            if (order.locationName.isNotBlank()) {
                                MarketHomeFieldRow("地点", order.locationName)
                            }
                            if (order.locationUrl.isNotBlank()) {
                                MarketHomeSecondaryButton(
                                    if (linkFailure) "重试打开交易地点" else "打开交易地点",
                                    {
                                        scope.launch {
                                            linkFailure = try {
                                                order.locationUrl.any { it.isWhitespace() || it.isISOControl() || it == '\\' } ||
                                                    !platformIsNewsImageUrl(order.locationUrl) ||
                                                    !platformOpenUrlAwait(order.locationUrl)
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (_: Exception) {
                                                true
                                            }
                                        }
                                    },
                                    compact = true,
                                )
                                if (linkFailure) {
                                    MarketHomeNotice("无法打开交易地点，请重试", tone = MarketHomeTone.Error)
                                }
                            }
                        }
                    }
                }
            }
            MarketHomeDetailActions(owner, order, onTrade, onContact)
        }
    }
}

/** 详情 Hero：类型、名称、价格、挂单编号与卖家。 */
@Composable
private fun MarketHomeOrderHero(owner: ClientMarketOwner, order: ClientMarketOrder) {
    MobiHero(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MobiPill(order.creatorType.label, MobiPillKind.Cyan)
            Spacer(Modifier.width(8.dp))
            MobiTag("SCM 市场")
            Spacer(Modifier.weight(1f))
            MobiPill(order.visibility.label, MobiPillKind.Muted)
        }
        MobiText(
            order.itemName.ifBlank { order.orderNumber },
            size = 19.sp,
            weight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 8.dp),
        )
        Row(
            Modifier.padding(top = 8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            MobiText(
                order.unitPrice.ifBlank { "未知" },
                size = 26.sp,
                mono = true,
                weight = FontWeight.Medium,
            )
            Spacer(Modifier.width(6.dp))
            MobiText("aUEC", size = 13.sp, color = Mobi.T2, modifier = Modifier.padding(bottom = 4.dp))
            Spacer(Modifier.weight(1f))
            MobiText(
                "剩余数量：${order.remainingQuantity}",
                size = 12.sp,
                color = Mobi.T3,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        MobiText(
            "挂单编号：${order.orderNumber}",
            size = 12.sp,
            color = Mobi.T3,
            mono = true,
            modifier = Modifier.padding(top = 6.dp),
        )
        MobiDivider(indent = 0.dp, modifier = Modifier.padding(top = 12.dp))
        Row(
            Modifier.padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MarketHomeThumb(Modifier.size(32.dp), shape = CircleShape) {
                MarketMedia(owner, listOf(order.avatar), "${order.nickname} 市场头像", Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                MobiText(
                    order.nickname.ifBlank { "卖家信息未提供" },
                    size = 14.sp,
                    weight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                MobiText(
                    marketCreatorStatus(order) + if (order.locationName.isNotBlank()) " · 交易地点 ${order.locationName}" else "",
                    size = 12.sp,
                    color = Mobi.T3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                MobiText("信用分", size = 12.sp, color = Mobi.T3)
                MobiText(
                    order.point?.toString() ?: "未提供",
                    size = 15.sp,
                    mono = true,
                    weight = FontWeight.Medium,
                )
            }
        }
    }
}

private fun marketCreatorStatus(order: ClientMarketOrder): String = when (order.creatorStatus) {
    1 -> "在线"
    2 -> "游戏中"
    3 -> "隐身"
    0 -> "离线"
    else -> "状态未知"
}

/** 详情页动作区：自己的挂单显示管理动作，其余显示联系与交易入口。 */
@Composable
private fun MarketHomeDetailActions(
    owner: ClientMarketOwner,
    order: ClientMarketOrder,
    onTrade: ((ClientTradeOffer) -> Unit)?,
    onContact: ((Long, String) -> Unit)?,
) {
    val creatorId = order.creatorId
    if (owner.owns(order)) {
        MarketManageActions(owner, order)
    } else if (creatorId != null && creatorId > 0) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (onContact != null) {
                MarketHomeSecondaryButton(
                    "联系交易者",
                    { onContact(creatorId, order.nickname) },
                    enabled = owner.signedIn,
                    modifier = Modifier.weight(1f),
                )
            }
            if (onTrade != null) {
                MarketHomePrimaryButton(
                    if (order.creatorType == ClientMarketType.SELL) "创建购买交易" else "创建出售交易",
                    { onTrade(ClientTradeOffer(order.orderNumber, order.itemName, order.remainingQuantity, order.unitPrice)) },
                    enabled = owner.signedIn && order.remainingQuantity > 0 &&
                        ClientMarketRules.positiveDecimal(order.unitPrice),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ClientMarketCreateForm(
    owner: ClientMarketOwner,
    modifier: Modifier,
    picker: (suspend () -> ClientMarketImage?)?,
) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var pickerFailure by remember { mutableStateOf(false) }
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "create:settings", contentType = "settings") {
            MarketHomeGroup("挂单设置") {
                MarketHomeChoiceLabel("挂单类型")
                MarketHomeSegmented(
                    labels = ClientMarketType.entries.map { it.label },
                    selected = ClientMarketType.entries.indexOf(owner.draft.creatorType),
                    enabled = !owner.writing,
                ) { index -> owner.draft = owner.draft.copy(creatorType = ClientMarketType.entries[index]) }
                Spacer(Modifier.height(12.dp))
                MarketHomeChoiceLabel("显示状态")
                MarketHomeSegmented(
                    labels = ClientMarketVisibility.entries.map { it.label },
                    selected = ClientMarketVisibility.entries.indexOf(owner.draft.visibility),
                    enabled = !owner.writing,
                ) { index -> owner.draft = owner.draft.copy(visibility = ClientMarketVisibility.entries[index]) }
                Spacer(Modifier.height(12.dp))
                MarketHomeChoiceLabel("有效期")
                MarketHomeSegmented(
                    labels = ClientMarketExpiry.entries.map { it.label },
                    selected = ClientMarketExpiry.entries.indexOf(owner.draft.expiry),
                    enabled = !owner.writing,
                ) { index -> owner.draft = owner.draft.copy(expiry = ClientMarketExpiry.entries[index]) }
                Spacer(Modifier.height(12.dp))
                MarketLocationChoice(owner)
            }
        }
        item(key = "create:search", contentType = "search") {
            MarketHomeGroup("选择物品") {
                MarketHomeTextField(
                    owner.itemKeyword,
                    { owner.itemKeyword = it },
                    "查找要发布的物品",
                    enabled = !owner.writing,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = {
                        focus.clearFocus()
                        owner.searchItems()
                    }),
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MarketHomeSecondaryButton(
                        "查找物品",
                        { focus.clearFocus(); owner.searchItems() },
                        compact = true,
                        enabled = !owner.loading("items") && !owner.writing,
                    )
                    Spacer(Modifier.width(8.dp))
                    MarketHomeGhostButton("收起键盘", { focus.clearFocus() })
                }
                if (owner.loading("items") || owner.loading("locations")) {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mobi.Cyan)
                }
            }
        }
        items(owner.itemResults, key = { "create:search:${it.id}" }, contentType = { "search" }) { item ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MarketHomeSecondaryButton(
                    "添加：${item.name.ifBlank { item.nameEn }}",
                    { owner.addItem(item) },
                    compact = true,
                    enabled = !owner.writing,
                )
            }
        }
        items(owner.draft.items.withIndex().toList(), key = { "create:draft:${it.value.item.id}" }, contentType = { "draft" }) { indexed ->
            val item = indexed.value
            MarketHomeGroup(item.item.name.ifBlank { item.item.nameEn }) {
                MarketHomeTextField(
                    item.quantityText,
                    { owner.changeItem(indexed.index, item.copy(quantityText = it)) },
                    "发布数量",
                    enabled = !owner.writing,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Spacer(Modifier.height(8.dp))
                MarketHomeTextField(
                    item.priceText,
                    { owner.changeItem(indexed.index, item.copy(priceText = it)) },
                    "单价 aUEC",
                    enabled = !owner.writing,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Spacer(Modifier.height(8.dp))
                MarketHomeTextField(
                    item.qualityText,
                    { owner.changeItem(indexed.index, item.copy(qualityText = it)) },
                    "品质0-1000（可选）",
                    enabled = !owner.writing,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Spacer(Modifier.height(8.dp))
                MobiText(
                    when {
                        owner.loading("image:${item.item.id}") -> "正在读取图片审核状态"
                        !owner.hasCurrentImageStatus(item.item.id) -> "图片审核状态需要刷新"
                        !owner.imageStatuses.containsKey(item.item.id) -> "图片审核状态尚未取得"
                        owner.imageStatuses[item.item.id]?.status == 0 -> "图片审核中"
                        owner.imageStatuses[item.item.id]?.status == 1 -> "已有审核通过图片，可提交更好的图片"
                        owner.imageStatuses[item.item.id]?.status == 2 -> "图片曾被拒绝，可重新提交"
                        else -> "暂无图片，可上传"
                    },
                    size = 13.sp,
                    color = Mobi.T2,
                )
                owner.imageStatuses[item.item.id]?.rejectReason?.takeIf(String::isNotBlank)?.let {
                    MobiText("拒绝原因：$it", size = 13.sp, color = Mobi.Red)
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MarketHomeGhostButton(
                        "刷新图片审核状态",
                        { owner.refreshImageStatus(item.item.id) },
                        enabled = !owner.writing,
                    )
                    MarketHomeGhostButton(
                        "移除此物品",
                        { owner.removeItem(indexed.index) },
                        enabled = !owner.writing,
                    )
                }
                Spacer(Modifier.height(8.dp))
                MarketHomeSecondaryButton(
                    "选择上传图片",
                    {
                        focus.clearFocus()
                        val pickerGeneration = owner.generation
                        scope.launch {
                            try {
                                val image = picker?.invoke() ?: return@launch
                                if (pickerGeneration != owner.generation) return@launch
                                if (image.bytes.size > CLIENT_MARKET_IMAGE_MAX_BYTES || image.bytes.isEmpty()) {
                                    pickerFailure = true
                                    return@launch
                                }
                                platformDecodeNewsImage(image.bytes, 384)
                                if (pickerGeneration != owner.generation) return@launch
                                pickerFailure = false
                                owner.prepare(ClientMarketMutation.Upload(item.item.id, image))
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                pickerFailure = true
                            }
                        }
                    },
                    compact = true,
                    enabled = picker != null && owner.canUploadImage(item.item.id),
                )
                if (picker == null) {
                    MobiText("当前版本暂不支持选择上传图片", size = 12.sp, color = Mobi.T3)
                }
            }
        }
        item(key = "create:submit", contentType = "submit") {
            if (pickerFailure) {
                MarketHomeNotice("无法读取所选图片，请选择JPG、PNG或WebP小图重试", tone = MarketHomeTone.Error)
            }
            MobiText("下一步先核对完整挂单内容，确认后才提交。", size = 13.sp, color = Mobi.T2)
            Row(verticalAlignment = Alignment.CenterVertically) {
                MarketHomePrimaryButton(
                    "预览创建挂单",
                    { focus.clearFocus(); owner.preparePublish() },
                    enabled = !owner.writing && !owner.unknownResult,
                )
                Spacer(Modifier.width(8.dp))
                MarketHomeGhostButton("收起键盘", { focus.clearFocus() })
                MarketHomeGhostButton("取消创建", { owner.showPublic() }, enabled = !owner.writing)
            }
        }
    }
}

@Composable
private fun ClientMarketEditForm(owner: ClientMarketOwner, modifier: Modifier) {
    val focus = LocalFocusManager.current
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "edit:fields", contentType = "fields") {
            MarketHomeGroup("编辑挂单 ${owner.selectedOrder?.orderNumber.orEmpty()}") {
                MobiText(
                    owner.selectedOrder?.itemName.orEmpty(),
                    size = 14.sp,
                    color = Mobi.T2,
                )
                Spacer(Modifier.height(10.dp))
                MarketHomeTextField(
                    owner.editPrice,
                    { owner.editPrice = it },
                    "修改单价 aUEC",
                    enabled = !owner.writing,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Spacer(Modifier.height(8.dp))
                MarketHomeTextField(
                    owner.editQuantity,
                    { owner.editQuantity = it },
                    "修改剩余数量",
                    enabled = !owner.writing,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Spacer(Modifier.height(8.dp))
                MarketHomeTextField(
                    owner.editQuality,
                    { owner.editQuality = it },
                    "修改品质0-1000（可选）",
                    enabled = !owner.writing,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Spacer(Modifier.height(12.dp))
                MarketHomeChoiceLabel("修改有效期")
                MarketHomeSegmented(
                    labels = ClientMarketExpiry.entries.map { it.label },
                    selected = ClientMarketExpiry.entries.indexOf(owner.editExpiry),
                    enabled = !owner.writing,
                ) { index -> owner.editExpiry = ClientMarketExpiry.entries[index] }
                Spacer(Modifier.height(10.dp))
                MobiText("保留当前${owner.selectedOrder?.visibility?.label.orEmpty()}状态", size = 13.sp, color = Mobi.T2)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                MarketHomePrimaryButton(
                    "预览修改挂单",
                    { focus.clearFocus(); owner.prepareEdit() },
                    enabled = !owner.writing && !owner.unknownResult,
                )
                Spacer(Modifier.width(8.dp))
                MarketHomeGhostButton("取消修改", { owner.showOwn() }, enabled = !owner.writing)
                MarketHomeGhostButton("收起键盘", { focus.clearFocus() })
            }
        }
    }
}

/** 表单里的小节标签。 */
@Composable
private fun MarketHomeChoiceLabel(label: String) {
    MobiText(label, size = 12.sp, color = Mobi.T2)
}

@Composable
private fun MarketLocationChoice(owner: ClientMarketOwner) {
    var expanded by remember { mutableStateOf(false) }
    val leaves = owner.locations.filter { ClientMarketRules.isLeaf(it.id, owner.locations) }
    Box {
        MarketHomeSecondaryButton(
            owner.locations.firstOrNull { it.id == owner.draft.locationId }
                ?.let { "交易地点：${marketLocationLabel(it, owner.locations)}" }
                ?: "请选择交易地点",
            { expanded = true },
            compact = true,
            enabled = !owner.writing && leaves.isNotEmpty(),
        )
        DropdownMenu(expanded, { expanded = false }) {
            leaves.forEach { location ->
                HudChoice(marketLocationLabel(location, owner.locations), owner.draft.locationId == location.id,
                    onClick = {
                        expanded = false
                        owner.draft = owner.draft.copy(locationId = location.id)
                    },
                )
            }
        }
    }
    if (leaves.isEmpty()) {
        MobiText("暂无可选交易地点", size = 13.sp, color = Mobi.T3, modifier = Modifier.padding(top = 6.dp))
    }
    MarketHomeGhostButton(
        "重新加载交易地点",
        { owner.loadLocations() },
        enabled = !owner.loading("locations"),
    )
}

private fun marketLocationLabel(location: ClientMarketLocation, locations: List<ClientMarketLocation>): String {
    val byId = locations.associateBy(ClientMarketLocation::id)
    val seen = mutableSetOf<Long>()
    val names = mutableListOf<String>()
    var current: ClientMarketLocation? = location
    while (current != null && seen.add(current.id)) {
        names += current.name.ifBlank { "地点${current.id}" }
        current = byId[current.parentId]
    }
    return names.asReversed().joinToString(" / ")
}

@Composable
private fun MarketMedia(owner: ClientMarketOwner, urls: List<String>, description: String, modifier: Modifier) {
    val epoch = owner.generation
    val loader = remember(owner, epoch) { CatalogImageLoader(fetch = { owner.media(it, epoch) }) }
    CatalogImage(urls, description, modifier, loader = loader)
}

/** 冻结预览与最终确认：确认一次即消费一次，取消不提交。 */
@Composable
private fun ClientMarketConfirmDialog(owner: ClientMarketOwner, review: ClientMarketReview) {
    val mutation = review.mutation
    val title = when (mutation) {
        is ClientMarketMutation.Create -> "确认创建挂单"
        is ClientMarketMutation.Update -> "确认修改挂单"
        is ClientMarketMutation.SetStatus -> "确认${mutation.visibility.label}挂单"
        is ClientMarketMutation.QuantityAdd -> "确认补充数量"
        is ClientMarketMutation.Delete -> "确认删除挂单"
        is ClientMarketMutation.Upload -> "确认上传图片"
    }
    AlertDialog(
        onDismissRequest = owner::cancelPreview,
        containerColor = Color(0xFF16232F),
        titleContentColor = Mobi.T1,
        textContentColor = Mobi.T2,
        shape = RoundedCornerShape(20.dp),
        tonalElevation = 0.dp,
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (mutation) {
                    is ClientMarketMutation.Create -> {
                        item(key = "review:create", contentType = "text") {
                            MobiText(
                                "${mutation.value.creatorType.label} · ${mutation.value.visibility.label} · ${mutation.value.expiry.label}",
                                size = 14.sp,
                                color = Mobi.T1,
                            )
                            MobiText(
                                "地点：${owner.locations.firstOrNull { it.id == mutation.value.locationId }?.let { marketLocationLabel(it, owner.locations) } ?: mutation.value.locationId}",
                                size = 13.sp,
                                color = Mobi.T2,
                            )
                        }
                        items(mutation.value.items, key = { "review:item:${it.item.id}" }, contentType = { "item" }) {
                            MobiText(
                                "${it.item.name} · ×${it.quantity} · 单价${it.unitPrice} aUEC · 品质${it.quality?.toString() ?: "不指定"}",
                                size = 13.sp,
                                color = Mobi.T2,
                            )
                        }
                    }
                    is ClientMarketMutation.Update -> item(key = "review:update", contentType = "text") {
                        MobiText("挂单：${mutation.orderNumber}", size = 14.sp, color = Mobi.T1)
                        MobiText(
                            "剩余${mutation.remainingQuantity} · 单价${mutation.unitPrice} aUEC · ${mutation.visibility.label} · ${mutation.expiry.label} · 品质${mutation.quality?.toString() ?: "不指定"}",
                            size = 13.sp,
                            color = Mobi.T2,
                        )
                    }
                    is ClientMarketMutation.SetStatus -> item(key = "review:status", contentType = "text") {
                        MobiText("挂单：${mutation.orderNumber}，将${mutation.visibility.label}", size = 14.sp, color = Mobi.T1)
                    }
                    is ClientMarketMutation.QuantityAdd -> item(key = "review:quantity", contentType = "text") {
                        MobiText("挂单：${mutation.orderNumber}，按服务规则补充数量", size = 14.sp, color = Mobi.T1)
                    }
                    is ClientMarketMutation.Delete -> item(key = "review:delete", contentType = "text") {
                        MobiText(
                            "将删除挂单：${mutation.orderNumber}。请核对编号，删除可能无法恢复。",
                            size = 14.sp,
                            color = Mobi.Red,
                        )
                    }
                    is ClientMarketMutation.Upload -> item(key = "review:upload", contentType = "image") {
                        MobiText("物品：${mutation.itemId} · ${mutation.image.fileName}", size = 14.sp, color = Mobi.T1)
                        var bitmap by remember(review) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
                        LaunchedEffect(review) {
                            try {
                                bitmap = platformDecodeNewsImage(mutation.image.bytes, 384)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                            }
                        }
                        bitmap?.let {
                            Image(
                                it,
                                "本次待上传图片",
                                Modifier.fillMaxWidth().height(160.dp),
                                contentScale = ContentScale.Fit,
                            )
                        }
                    }
                }
                item(key = "review:notice", contentType = "notice") {
                    MobiText(
                        "取消不会提交；结果未确认时不要重复操作，请先刷新我的挂单核对。",
                        size = 12.sp,
                        color = Mobi.T3,
                    )
                }
            }
        },
        confirmButton = {
            MarketHomePrimaryButton(title, { owner.confirm(review) }, enabled = !owner.writing, compact = true,
                destructive = review.mutation is ClientMarketMutation.Delete)
        },
        dismissButton = {
            MarketHomeGhostButton("取消", { owner.cancelPreview() })
        },
    )
}
