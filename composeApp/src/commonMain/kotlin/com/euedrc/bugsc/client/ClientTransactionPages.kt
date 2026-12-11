package com.euedrc.bugsc.client

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.euedrc.bugsc.scm.ScmClientSession
import com.euedrc.bugsc.ui.*

/*
 * 我的交易与新建交易页面的改版实现。
 *
 * 列表为单面分组行；详情为 Hero 加交易信息分组；新建交易沿用预览稿的购买表单，
 * 并保留既有冻结预览与单独最终确认。所有状态与校验逻辑保持不变。
 */

@Composable
private fun transactionOwner(service: ClientTransactionService?, session: ScmClientSession): ClientTransactionOwner {
    val scope = rememberCoroutineScope()
    val owner = remember(scope, service, session) { ClientTransactionOwner(scope, service, session) }
    DisposableEffect(owner) { onDispose { owner.dispose() } }
    return owner
}

@Composable
internal fun ClientTransactionsPage(service: ClientTransactionService?, session: ScmClientSession, modifier: Modifier = Modifier) {
    if (service?.available != true) {
        Text("当前构建未接入交易服务", modifier)
        return
    }
    if (!session.isLoggedIn || session.userId <= 0) {
        Text("请先登录 SCM 后查看交易", modifier)
        return
    }
    val owner = transactionOwner(service, session)
    val state = owner.state
    val images = remember(service, session) { CatalogImageLoader(fetch = { url -> service.media(session, url) ?: error("媒体不可用") }) }
    var confirm by remember(owner) { mutableStateOf<ClientTransactionReview?>(null) }
    LaunchedEffect(owner) { owner.refresh() }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (state.busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mobi.Cyan)
        }
        state.message?.let { MarketHomeNotice(it) }
        if (state.detailId != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MarketHomeGhostButton("返回我的交易", { owner.back() }, icon = "back", enabled = !state.busy)
                Spacer(Modifier.weight(1f))
                MarketHomeGhostButton("刷新核对交易", { owner.open(state.detailId) }, enabled = !state.busy)
            }
            val record = state.detail
            if (record == null) {
                MarketHomeNotice("未找到该交易", tone = MarketHomeTone.Error)
            } else {
                LazyColumn(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "tx:hero", contentType = "hero") {
                        MarketHomeTransactionHero(record, images)
                    }
                    item(key = "tx:trade", contentType = "trade") {
                        MarketHomeGroup("交易信息") {
                            MarketHomeFieldRow("交易号", record.transactionNumber, numeric = true)
                            MarketHomeFieldRow("数量", record.number.toString(), numeric = true)
                            MarketHomeFieldRow("交易金额", "${record.amount.ifBlank { "未提供" }} UEC", numeric = true)
                            MarketHomeFieldRow("运费", "${record.shippingFee.ifBlank { "未提供" }} UEC", numeric = true)
                            MarketHomeFieldRow("交易状态", transactionStatus(record.transactionStatus))
                            MarketHomeFieldRow("发货状态", deliveryStatus(record.deliveryStatus))
                        }
                    }
                    item(key = "tx:people", contentType = "people") {
                        MarketHomeGroup("参与者") {
                            MarketHomeFieldRow("挂单用户", record.orderOwnerName)
                            MarketHomeFieldRow("交易用户", record.tradingerName)
                            MarketHomeFieldRow("联系方式", "${record.orderOwnerMobile} / ${record.tradingerMobile}")
                        }
                    }
                    item(key = "tx:place", contentType = "place") {
                        MarketHomeGroup("地点与交付") {
                            MarketHomeFieldRow("挂单地点", record.locationName)
                            MarketHomeFieldRow("交易地点", record.transactionLocationName)
                            MarketHomeFieldRow("交付方式", if (record.deliveryMethod == 0) "面交" else "未知方式")
                        }
                    }
                    item(key = "tx:time", contentType = "time") {
                        MarketHomeGroup("时间") {
                            MarketHomeFieldRow("创建", record.createTime, numeric = true)
                            MarketHomeFieldRow("完成", record.completionTime, numeric = true)
                            MarketHomeFieldRow("取消", record.cancellationTime, numeric = true)
                            MarketHomeFieldRow("收货期限", record.receiptDeadline, numeric = true)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ClientTransactionRules.actions(record, session.userId).forEach { action ->
                        MarketHomePrimaryButton(
                            action.label,
                            { confirm = owner.review(action) },
                            enabled = !state.busy && !state.needsVerification,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        } else {
            MarketHomeSegmented(
                labels = listOf("全部", "进行中", "已完成", "已取消"),
                selected = listOf(null, 1, 2, 3).indexOf(state.filter),
                enabled = !state.busy,
            ) { index -> owner.refresh(if (index == 0) null else index) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                MarketHomeSecondaryButton(
                    "刷新我的交易",
                    { owner.refresh() },
                    compact = true,
                    enabled = !state.busy,
                )
            }
            MarketHomeListSurface(Modifier.fillMaxWidth().weight(1f)) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    if (state.rows.isEmpty() && !state.busy) {
                        item(key = "tx:empty", contentType = "empty") {
                            MobiText(
                                "没有匹配的交易",
                                size = 14.sp,
                                color = Mobi.T3,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                    items(state.rows, key = { it.transactionNumber }) { record ->
                        MarketHomeTransactionRow(record) { owner.open(record.transactionNumber) }
                        MobiDivider(indent = 12.dp)
                    }
                    if (state.rows.size < state.total) {
                        item(key = "tx:more", contentType = "more") {
                            MarketHomeSecondaryButton(
                                "加载更多交易",
                                { owner.refresh(append = true) },
                                compact = true,
                                enabled = !state.busy,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }
            }
        }
    }
    confirm?.let { ticket ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            containerColor = Color(0xFF16232F),
            titleContentColor = Mobi.T1,
            textContentColor = Mobi.T2,
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 0.dp,
            title = { Text("确认${ticket.action.label}", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(
                    Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MobiText("交易号：${ticket.number}", size = 14.sp, color = Mobi.T1)
                    MobiText(
                        if (ticket.action == ClientTransactionAction.DELIVER) "请确认已完成线下交付。" else "请确认取消这笔交易。",
                        size = 13.sp,
                        color = Mobi.T2,
                    )
                    MobiText("点击确认才会提交一次操作。", size = 13.sp, color = Mobi.T2)
                }
            },
            confirmButton = {
                MarketHomePrimaryButton(
                    "确认提交交易操作",
                    { confirm = null; owner.confirm(ticket) },
                    compact = true, destructive = ticket.action == ClientTransactionAction.CANCEL,
                )
            },
            dismissButton = {
                MarketHomeGhostButton("再想想", { confirm = null })
            },
        )
    }
}

/** 交易详情 Hero：物品、金额与状态。 */
@Composable
private fun MarketHomeTransactionHero(record: ClientTransactionRecord, images: CatalogImageLoader) {
    MobiHero(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MobiPill(transactionStatus(record.transactionStatus), MobiPillKind.Cyan)
            Spacer(Modifier.width(8.dp))
            MobiPill(deliveryStatus(record.deliveryStatus), MobiPillKind.Muted)
        }
        MobiText(
            record.itemsName,
            size = 19.sp,
            weight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 8.dp),
        )
        Row(
            Modifier.padding(top = 8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            MobiText(
                record.amount.ifBlank { "未提供" },
                size = 26.sp,
                mono = true,
                weight = FontWeight.Medium,
            )
            Spacer(Modifier.width(6.dp))
            MobiText("UEC", size = 13.sp, color = Mobi.T2, modifier = Modifier.padding(bottom = 4.dp))
            Spacer(Modifier.weight(1f))
            MobiText(
                "数量：${record.number}",
                size = 12.sp,
                color = Mobi.T3,
                mono = true,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        if (record.thumbnailUrl.isNotBlank()) {
            CatalogImage(
                listOf(record.thumbnailUrl),
                "交易物品图片",
                Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .height(160.dp),
                loader = images,
            )
        }
    }
}

/** 交易列表行：物品名、交易号、状态与金额。 */
@Composable
private fun MarketHomeTransactionRow(record: ClientTransactionRecord, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 12.dp, top = 10.dp, end = 12.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            MobiText(
                record.itemsName,
                size = 15.sp,
                weight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            MobiText(
                record.transactionNumber,
                size = 12.sp,
                color = Mobi.T3,
                mono = true,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 1.dp),
            )
            Row(
                Modifier.padding(top = 4.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                MobiPill(transactionStatus(record.transactionStatus), MobiPillKind.Cyan)
                Spacer(Modifier.width(6.dp))
                MobiPill(deliveryStatus(record.deliveryStatus), MobiPillKind.Muted)
            }
        }
        Spacer(Modifier.width(10.dp))
        MobiText(
            "${record.amount.ifBlank { "未提供" }} UEC",
            size = 14.sp,
            mono = true,
            color = Mobi.T2,
            maxLines = 1,
        )
    }
}

@Composable
internal fun ClientTradePage(
    service: ClientTransactionService?,
    session: ScmClientSession,
    offer: ClientTradeOffer,
    modifier: Modifier = Modifier,
    onOpenTransactions: () -> Unit,
) {
    if (service?.available != true) {
        Text("当前构建未接入交易服务", modifier)
        return
    }
    if (!session.isLoggedIn || session.userId <= 0) {
        Text("请先登录 SCM 后创建交易", modifier)
        return
    }
    val owner = transactionOwner(service, session)
    val state = owner.state
    val focus = LocalFocusManager.current
    var quantity by remember(offer) { mutableStateOf("1") }
    var fee by remember(offer) { mutableStateOf("0") }
    var location by remember(offer) { mutableStateOf<Long?>(null) }
    var confirmation by remember(owner, offer) { mutableStateOf<ClientTradeReview?>(null) }
    var invalid by remember(owner) { mutableStateOf(false) }
    LaunchedEffect(owner) { owner.loadTrade() }
    val leaves = state.addresses.filter { address -> state.addresses.none { it.parentId == address.id } }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (state.busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mobi.Cyan)
        }
        state.message?.let { MarketHomeNotice(it) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            MarketHomeGhostButton("查看我的交易", { onOpenTransactions() }, icon = "history")
        }
        state.createdId?.let { MarketHomeNotice("新建交易编号：$it", tone = MarketHomeTone.Success) }
        LazyColumn(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "trade:offer", contentType = "offer") {
                MarketHomeGroup("挂单") {
                    MarketHomeFieldRow("物品", offer.itemName)
                    MarketHomeFieldRow("挂单", offer.orderNumber, numeric = true)
                    MarketHomeFieldRow("单价", "${offer.unitPrice} UEC", numeric = true)
                    MarketHomeFieldRow("可交易数量", offer.maxQuantity.toString(), numeric = true)
                }
            }
            item(key = "trade:form", contentType = "form") {
                MarketHomeGroup("购买表单") {
                    MobiText("交易数量（最多 ${offer.maxQuantity} 个）", size = 12.sp, color = Mobi.T2)
                    Row(
                        Modifier.padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MarketHomeTextField(
                            quantity,
                            { quantity = it; invalid = false },
                            "交易数量",
                            modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                        Spacer(Modifier.width(10.dp))
                        MobiStepper(
                            onMinus = {
                                val current = quantity.trim().toIntOrNull() ?: 1
                                quantity = (current - 1).coerceAtLeast(1).toString()
                                invalid = false
                            },
                            onPlus = {
                                val current = quantity.trim().toIntOrNull() ?: 0
                                quantity = (current + 1).coerceAtMost(offer.maxQuantity).toString()
                                invalid = false
                            },
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    MobiText("收货位置（仅可选择末级位置）", size = 12.sp, color = Mobi.T2)
                    if (leaves.isEmpty()) {
                        MobiText("暂无可选交易位置", size = 13.sp, color = Mobi.T3, modifier = Modifier.padding(top = 6.dp))
                    } else {
                        leaves.forEach { address ->
                            val selected = location == address.id
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        location = address.id
                                        focus.clearFocus()
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                MobiIcon(
                                    if (selected) "check" else "place",
                                    size = 16.dp,
                                    color = if (selected) Mobi.Cyan else Mobi.T3,
                                )
                                Spacer(Modifier.width(10.dp))
                                MobiText(
                                    address.name,
                                    size = 14.sp,
                                    color = if (selected) Mobi.T1 else Mobi.T2,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    MarketHomeGhostButton(
                        "重新读取交易位置",
                        { owner.loadTrade() },
                        enabled = !state.busy,
                    )
                    Spacer(Modifier.height(12.dp))
                    MobiText("运费（UEC）", size = 12.sp, color = Mobi.T2)
                    MarketHomeTextField(
                        fee,
                        { fee = it; invalid = false },
                        "运费 UEC",
                        modifier = Modifier.padding(top = 6.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    Spacer(Modifier.height(12.dp))
                    MobiText("收货方式", size = 12.sp, color = Mobi.T2)
                    MobiText("面交", size = 15.sp, modifier = Modifier.padding(top = 6.dp))
                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        MobiText("物品总价（UEC）", size = 13.sp, color = Mobi.T2, modifier = Modifier.weight(1f))
                        MobiText(
                            quantity.trim().toIntOrNull()
                                ?.let { ClientTransactionRules.total(offer.unitPrice, it) }
                                ?: "--",
                            size = 20.sp,
                            mono = true,
                            weight = FontWeight.Medium,
                        )
                    }
                    MobiText("运费另列，不计入物品总价。", size = 12.sp, color = Mobi.T3, modifier = Modifier.padding(top = 2.dp))
                }
            }
            item(key = "trade:submit", contentType = "submit") {
                if (invalid) {
                    MarketHomeNotice("请核对有效数量、运费与末级位置", tone = MarketHomeTone.Error)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MarketHomePrimaryButton(
                        "核对新交易",
                        {
                            focus.clearFocus()
                            confirmation = owner.reviewTrade(offer, quantity, location, fee)
                            invalid = confirmation == null
                        },
                        enabled = !state.busy && !state.needsVerification,
                    )
                }
                MobiText("提交后若结果未确认，请先到我的交易核对，勿重复创建。", size = 13.sp, color = Mobi.T2)
                if (state.needsVerification) {
                    MarketHomeSecondaryButton(
                        "重新核对挂单是否有交易",
                        { owner.verifyTrade(offer) },
                        compact = true,
                        enabled = !state.busy,
                    )
                }
            }
        }
    }
    confirmation?.let { ticket ->
        AlertDialog(
            onDismissRequest = { confirmation = null },
            containerColor = Color(0xFF16232F),
            titleContentColor = Mobi.T1,
            textContentColor = Mobi.T2,
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 0.dp,
            title = { Text("最后确认新交易", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(
                    Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MobiText(offer.itemName, size = 14.sp, color = Mobi.T1)
                    MarketHomeFieldRow("挂单", ticket.draft.orderNumber, numeric = true)
                    MarketHomeFieldRow("数量", ticket.draft.number.toString(), numeric = true)
                    MarketHomeFieldRow(
                        "位置",
                        state.addresses.firstOrNull { it.id == ticket.draft.locationId }?.name.orEmpty(),
                    )
                    MarketHomeFieldRow("运费", "${ticket.draft.shippingFee} UEC", numeric = true)
                    MarketHomeFieldRow(
                        "物品总价",
                        "${ClientTransactionRules.total(offer.unitPrice, ticket.draft.number)} UEC",
                        numeric = true,
                    )
                    MobiText("确认后才会创建一次交易。", size = 12.sp, color = Mobi.T3)
                }
            },
            confirmButton = {
                MarketHomePrimaryButton(
                    "确认创建一次交易",
                    { confirmation = null; owner.confirmTrade(ticket) },
                    compact = true,
                )
            },
            dismissButton = {
                MarketHomeGhostButton("取消创建", { confirmation = null })
            },
        )
    }
}

private fun transactionStatus(value: Int) = when (value) {
    1 -> "进行中"
    2 -> "已完成"
    3 -> "已取消"
    else -> "未知"
}

private fun deliveryStatus(value: Int) = when (value) {
    0 -> "待同意"
    1 -> "待发货"
    2 -> "已发货"
    3 -> "已收货"
    4 -> "已取消"
    else -> "未知"
}
