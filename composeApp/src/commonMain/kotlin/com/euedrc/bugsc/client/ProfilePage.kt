@file:OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.euedrc.bugsc.client

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.euedrc.bugsc.auth.*
import com.euedrc.bugsc.ui.MobiIconButton
import com.euedrc.bugsc.ui.MobiButton
import com.euedrc.bugsc.ui.MobiDivider
import com.euedrc.bugsc.ui.MobiSurface
import com.euedrc.bugsc.ui.MobiTopBar
import kotlinx.coroutines.CancellationException

private const val HangarPreviewCount = 5
private val ProfilePanel = Color(0xFF0D1C27)
private val ProfileCyan = Color(0xFF5DE7FF)
private val ProfileMuted = Color(0xFF7C95A8)
@Composable
internal fun ProfilePage(
    owner: AccountSessionOwner,
    modifier: Modifier = Modifier,
    onOpenLegal: (String) -> Unit = {},
    onExportDiagnostics: () -> Unit = {},
    versionLabel: String = "SCMobiGlas",
    onAssetAction: ((RsiAssetAction) -> Unit)? = null,
    assetEnabled: Boolean = true,
    assetBusy: Boolean = false,
    assetStatus: String? = null,
    onOpenScmWorkflow: ((ClientScmWorkflowRoute) -> Unit)? = null,
    onOpenTransactions: (() -> Unit)? = null,
    onOpenChat: (() -> Unit)? = null,
    inventoryOnly: Boolean = false,
    onOpenBuyback: (() -> Unit)? = null,
    onOpenInventory: (() -> Unit)? = null,
    onOpenWarehouse: (() -> Unit)? = null,
) {
    val state = owner.rsi
    val session = state.session
    var username by remember(session.username) { mutableStateOf(session.username) }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var captcha by remember { mutableStateOf("") }
    var selectedId by rememberSaveable(session.username, session.isLoggedIn) { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val detailStates = rememberSaveableStateHolder()
    var loginExpanded by rememberSaveable { mutableStateOf(inventoryOnly && isIosClient) }
    var citizenExpanded by rememberSaveable { mutableStateOf(false) }
    var hangarExpanded by rememberSaveable { mutableStateOf(false) }
    val busy = state.busy
    val waitingForCode = state.waitingForCode
    val waitingForCaptcha = state.waitingForCaptcha
    val compactHangar = LocalCompactIos.current && inventoryOnly && onOpenBuyback != null
    val inventoryCountKnown = state.inventoryComplete || state.inventoryFromCache
    val inventoryLoading = state.inventoryLoading
    LaunchedEffect(session, state.cacheLoading) {
        if (session.isLoggedIn) {
            password = ""
            code = ""
            captcha = ""
            if (!state.cacheLoading) {
                if (!inventoryLoading && state.inventoryStatus == null) owner.refreshInventory()
                if (!state.profileLoading && state.profileStatus == null) owner.refreshProfile()
            }
        }
    }

    val scmSession = owner.scm.session
    val scmDraft = remember(scmSession.isLoggedIn) { ScmFormDraft(scmSession.email) }
    val selectedItem = if (session.isLoggedIn) state.inventory.firstOrNull { it.id == selectedId } else null
    if (selectedItem != null) {
        HidePrimaryNavigationForDetail()
        detailStates.SaveableStateProvider("inventory:${selectedItem.id}") {
            InventoryDetail(selectedItem, modifier, { selectedId = null }, onAssetAction, assetEnabled, assetBusy, assetStatus, onOpenBuyback?.let { { selectedId = null; it() } })
        }
        return
    }
    Box(modifier.fillMaxSize()) {
        if (!isIosClient) MobiBackdrop(Modifier.matchParentSize(), ambientLow = true)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = 680.dp).fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(top = 4.dp, bottom = if (isIosClient) 12.dp else 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (onOpenBuyback != null) {
                    item(key = "hangar:header") {
                        Row(Modifier.fillMaxWidth().padding(horizontal = clientPagePadding), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("机库", style = MaterialTheme.typography.headlineSmall)
                                if (compactHangar && session.isLoggedIn && inventoryCountKnown) {
                                    Text("${state.inventory.size} 项", color = ProfileMuted, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            if (compactHangar && session.isLoggedIn && !waitingForCode && !waitingForCaptcha) {
                                MobiIconButton("refresh", if (inventoryLoading) "同步中" else "同步机库",
                                    { owner.refreshInventory() }, enabled = !inventoryLoading)
                                Spacer(Modifier.width(8.dp))
                            }
                            if (session.isLoggedIn) OutlinedButton(onClick = onOpenBuyback) { Text("回购清单") }
                        }
                    }
                }
                if (!inventoryOnly) {
                    item(key = "account:title") {
                        MobiTopBar("个人信息", modifier = Modifier.padding(horizontal = clientPagePadding))
                    }
                    item(key = "account:identity") {
                        // A logged-out or still-restoring session must never reveal an old private snapshot.
                        ProfileHomeHero(
                            profile = state.profile.takeIf { session.isLoggedIn && !state.cacheLoading && !state.profileFromCache },
                            signedIn = session.isLoggedIn,
                            username = session.username,
                            modifier = Modifier.padding(horizontal = clientPagePadding),
                        )
                    }
                }
                item(key = "account:accounts") {
                    Column(Modifier.padding(horizontal = clientPagePadding)) {
                        if (!inventoryOnly) ProfileHomeSectionTitle("账号连接")
                        MobiSurface {
                            Column(Modifier.fillMaxWidth()) {
                                if (!session.isLoggedIn || waitingForCode || waitingForCaptcha) {
                                    val action = if (loginExpanded) "收起 RSI 登录" else "登录 RSI 账号"
                                    ProfileHomeRow("RSI 账号", action, if (loginExpanded) "收起" else "登录", icon = "hud_module", accent = true) {
                                        loginExpanded = !loginExpanded
                                    }
                                    Text(
                                        if (session.isLoggedIn) "已登录" else "未登录",
                                        color = ProfileMuted,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                                    )
                                }
                                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (session.isLoggedIn && !waitingForCode && !waitingForCaptcha) {
                                        val displayName = state.profile?.displayName?.ifBlank { session.username } ?: session.username.ifBlank { "RSI 用户" }
                                        if (compactHangar) {
                                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                                Text(displayName, Modifier.weight(1f), color = ProfileCyan)
                                                TextButton(onClick = { owner.logoutRsi() }) { Text("退出登录") }
                                            }
                                        } else {
                                            Spacer(Modifier.height(4.dp))
                                            Text("RSI 账号", style = MaterialTheme.typography.titleMedium)
                                            Text(displayName, color = ProfileCyan)
                                            if (state.profile?.displayName?.let { it.isNotBlank() && it != session.username } == true) {
                                                Text(session.username, color = ProfileMuted)
                                            }
                                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(enabled = !inventoryLoading, onClick = { owner.refreshInventory() }) { Text(if (inventoryLoading) "同步中" else "同步机库") }
                                                OutlinedButton(onClick = { owner.logoutRsi() }) { Text("退出登录") }
                                            }
                                        }
                                    } else {
                                        // 凭据读取失败时必须直接给出登录表单：
                                        // 用户此时无法恢复会话，只能重新输入凭据。
                                        if (loginExpanded || busy || waitingForCode || waitingForCaptcha || state.storageFailure != null) {
                                            OutlinedTextField(username, { username = it }, label = { Text("RSI 邮箱") }, singleLine = true, enabled = !busy && !waitingForCode, modifier = Modifier.fillMaxWidth())
                                            when {
                                                waitingForCode -> OutlinedTextField(code, { code = it }, label = { Text("邮箱二步验证码") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
                                                waitingForCaptcha -> {
                                                    OutlinedTextField(password, { password = it }, label = { Text("密码") }, singleLine = true, enabled = !busy, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                                                    state.captchaBytes?.let { bytes ->
                                                        CaptchaImage(bytes)
                                                    }
                                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                        OutlinedTextField(captcha, { captcha = it }, label = { Text("图片验证码") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
                                                        OutlinedButton(enabled = !busy, onClick = { owner.refreshCaptcha() }) { Text("换一张") }
                                                    }
                                                }
                                                else -> OutlinedTextField(password, { password = it }, label = { Text("密码") }, singleLine = true, enabled = !busy, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                                            }
                                            Button(
                                                enabled = !busy && username.isNotBlank() && when { waitingForCode -> code.isNotBlank(); waitingForCaptcha -> captcha.isNotBlank() && password.isNotBlank(); else -> password.isNotBlank() },
                                                onClick = { owner.loginRsi(username, password, code, captcha) },
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text(if (busy) "处理中" else when { waitingForCode -> "提交验证码"; waitingForCaptcha -> "提交图片验证码"; else -> "登录" }) }
                                            if (busy || waitingForCode || waitingForCaptcha) {
                                                TextButton(onClick = {
                                                    password = ""
                                                    code = ""
                                                    captcha = ""
                                                    owner.logoutRsi()
                                                }) { Text("取消登录") }
                                            }
                                            Text("密码不会保存；RSI 与 SCM 登录态彼此独立。", color = ProfileMuted, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                    state.status?.let { Text(it, color = if (session.isLoggedIn) Color(0xFF75E6A4) else MaterialTheme.colorScheme.error) }
                                    CredentialFailure(state.storageFailure, owner::retryRsiStorage)
                                    state.inventoryStatus?.let { Text(it, color = ProfileMuted) }
                                    state.cacheStatus?.let { Text(it, color = ProfileMuted) }
                                    if (state.cacheLoading) Text("正在恢复本地资料", color = ProfileMuted)
                                    if (state.profileFromCache) Text("公民资料包含本地缓存，最新信息以同步结果为准", color = ProfileMuted)
                                    if (state.inventoryFromCache) Text("显示本地缓存机库，请同步核对最新状态", color = ProfileMuted)
                                    if (state.cacheClearPending) TextButton(onClick = owner::retrySnapshotClear) { Text("重试清除本地资料缓存") }
                                }
                                if (!inventoryOnly && session.isLoggedIn) {
                                    ProfileDivider()
                                    ProfileHomeRow(if (citizenExpanded) "收起公民资料" else "查看公民资料", icon = "citizen") { citizenExpanded = !citizenExpanded }
                                }
                                if (!inventoryOnly) {
                                    ProfileDivider()
                                    if (owner.services.scm.available && owner.services.scm.workflows?.available == true && onOpenScmWorkflow != null) {
                                        if (scmSession.isLoggedIn) {
                                            ProfileHomeRow("SCM 账号", "SCM 完整资料与签到", "资料与签到", icon = "query_inventory", detail = scmSession.email.ifBlank { "用户 #${scmSession.userId}" }) {
                                                onOpenScmWorkflow(ClientScmWorkflowRoute.PROFILE)
                                            }
                                            ProfileHomeRow("修改 SCM 密码") { onOpenScmWorkflow(ClientScmWorkflowRoute.CHANGE_PASSWORD) }
                                        } else {
                                            ProfileHomeRow("SCM 账号", "登录 SCM", "登录", icon = "query_inventory", accent = true) { onOpenScmWorkflow(ClientScmWorkflowRoute.LOGIN) }
                                            FlowRow(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                TextButton(onClick = { onOpenScmWorkflow(ClientScmWorkflowRoute.REGISTER) }) { Text("注册 SCM", color = ProfileMuted) }
                                                TextButton(onClick = { onOpenScmWorkflow(ClientScmWorkflowRoute.RESET_PASSWORD) }) { Text("找回 SCM 密码", color = ProfileMuted) }
                                            }
                                        }
                                        Column(Modifier.padding(horizontal = 16.dp)) {
                                            CredentialFailure(owner.scm.storageFailure, owner::retryScmStorage)
                                            owner.scm.status?.let { Text(it, color = ProfileMuted) }
                                        }
                                    } else if (owner.services.scm.available) ScmAccountCard(owner, scmDraft)
                                    else Text("SCM：当前公开客户端未接入私有服务", color = ProfileMuted, modifier = Modifier.padding(16.dp))
                                }
                            }
                        }
                        if (!inventoryOnly && session.isLoggedIn && citizenExpanded) {
                            Spacer(Modifier.height(10.dp))
                            CitizenProfileCard(state.profile, state.profileLoading, state.profileStatus, owner::refreshProfile)
                        }
                    }
                }
                if (!inventoryOnly) {
                    item(key = "account:assets") {
                        Column(Modifier.padding(horizontal = clientPagePadding)) {
                            ProfileHomeSectionTitle("我的资产")
                            MobiSurface {
                                Column(Modifier.fillMaxWidth()) {
                                    onOpenInventory?.let { open ->
                                        val count = if (session.isLoggedIn && inventoryCountKnown) "${state.inventory.size} 项" else null
                                        ProfileHomeRow("RSI 机库", trailing = count, icon = "query_ship", onClick = open)
                                    }
                                    onOpenWarehouse?.let { open ->
                                        if (onOpenInventory != null) ProfileDivider()
                                        ProfileHomeRow("SCM 个人仓储", icon = "query_inventory", onClick = open)
                                    }
                                }
                            }
                        }
                    }
                    if (onOpenTransactions != null || onOpenChat != null) {
                        item(key = "account:scm") {
                            Column(Modifier.padding(horizontal = clientPagePadding)) {
                                ProfileHomeSectionTitle("SCM 服务")
                                MobiSurface {
                                    Column(Modifier.fillMaxWidth()) {
                                        onOpenTransactions?.let {
                                            ProfileHomeRow("我的交易", icon = "history", onClick = it)
                                        }
                                        onOpenChat?.let {
                                            if (onOpenTransactions != null) ProfileDivider()
                                            ProfileHomeRow("我的消息", icon = "chat", onClick = it)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item(key = "account:about") {
                        Column(Modifier.padding(horizontal = clientPagePadding)) {
                            ProfileHomeSectionTitle("系统")
                            MobiSurface {
                                Column(Modifier.fillMaxWidth()) {
                                    ProfileHomeRow("隐私政策") { onOpenLegal("privacy_policy.html") }
                                    ProfileDivider()
                                    ProfileHomeRow("用户协议") { onOpenLegal("user_agreement.html") }
                                    ProfileDivider()
                                    ProfileHomeRow("免责声明") { onOpenLegal("disclaimer.html") }
                                    ProfileDivider()
                                    ProfileHomeRow("导出当日诊断日志", icon = "download", onClick = onExportDiagnostics)
                                }
                            }
                            Text(versionLabel, color = ProfileMuted, style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(start = 2.dp, top = 10.dp))
                        }
                    }
                }
                if (session.isLoggedIn && (inventoryOnly || onOpenInventory == null)) {
                    if (!compactHangar) item(key = "inventory:count") { Text("RSI 机库 · ${state.inventory.size} 项", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = clientPagePadding)) }
                    if (state.inventory.isEmpty() && !inventoryLoading && (!compactHangar || inventoryCountKnown)) item(key = "inventory:empty") { Text("暂无机库物品，请同步核对最新状态。", color = ProfileMuted, modifier = Modifier.padding(horizontal = clientPagePadding)) }
                    val visible = if (hangarExpanded) state.inventory else state.inventory.take(HangarPreviewCount)
                    items(visible, key = { "inventory:${it.id}" }) { item ->
                        Box(Modifier.padding(horizontal = clientPagePadding)) { InventoryCard(item) { selectedId = item.id } }
                    }
                    if (!hangarExpanded && state.inventory.size > HangarPreviewCount) {
                        item(key = "inventory:more") {
                            MobiButton(
                                "展开全部 ${state.inventory.size} 项",
                                onClick = { hangarExpanded = true },
                                modifier = Modifier.fillMaxWidth().padding(horizontal = clientPagePadding),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileDivider() {
    MobiDivider(indent = 16.dp)
}

@Composable
private fun CredentialFailure(failure: AccountStorageFailure?, retry: () -> Unit) {
    if (failure != null) {
        Text(failure.message, color = MaterialTheme.colorScheme.error)
        TextButton(onClick = retry) { Text("重试安全存储") }
    }
}

private class ScmFormDraft(initialEmail: String) {
    var email by mutableStateOf(initialEmail)
    var password by mutableStateOf("")
    var emailCode by mutableStateOf("")
}

@Composable
private fun ScmAccountCard(owner: AccountSessionOwner, draft: ScmFormDraft) {
    val state = owner.scm
    val session = state.session
    val waitingForCode = state.waitingForCode
    val busy = state.busy
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row {
                Text("SCM 账号", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(if (session.isLoggedIn) "已登录" else "未登录", color = if (session.isLoggedIn) Color(0xFF75E6A4) else ProfileMuted)
            }
            if (session.isLoggedIn) {
                Text(session.email.ifBlank { "用户 #${session.userId}" }, color = ProfileCyan)
                OutlinedButton(
                    enabled = !busy,
                    onClick = owner::logoutScm,
                ) { Text(if (busy) "处理中" else "退出 SCM") }
            } else {
                OutlinedTextField(draft.email, { draft.email = it }, label = { Text("SCM 邮箱") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(draft.password, { draft.password = it }, label = { Text("SCM 密码") }, singleLine = true, enabled = !busy, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                if (waitingForCode) {
                    OutlinedTextField(draft.emailCode, { draft.emailCode = it }, label = { Text("邮箱验证码") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
                }
                Button(
                    enabled = !busy && draft.email.isNotBlank() && draft.password.isNotBlank() && (!waitingForCode || draft.emailCode.isNotBlank()),
                    onClick = { owner.loginScm(draft.email, draft.password, draft.emailCode) },
                ) { Text(if (busy) "处理中" else if (waitingForCode) "提交验证码" else "登录 SCM") }
                if (busy || waitingForCode) {
                    TextButton(onClick = { draft.password = ""; draft.emailCode = ""; owner.logoutScm() }) { Text("取消 SCM 登录") }
                }
                Text("密码不会保存；SCM 与 RSI 登录态彼此独立。", color = ProfileMuted, style = MaterialTheme.typography.labelSmall)
            }
            CredentialFailure(state.storageFailure, owner::retryScmStorage)
            state.status?.let { Text(it, color = if (session.isLoggedIn) Color(0xFF75E6A4) else ProfileMuted) }
        }
}

@Composable
private fun InventoryCard(item: RsiHangarItem, onOpen: () -> Unit) {
    val compact = LocalCompactIos.current
    MobiSurface(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Row(
            Modifier.fillMaxWidth().padding(if (compact) 10.dp else 16.dp),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!compact || item.imageUrl.isNotBlank()) {
                CatalogImage(listOf(item.imageUrl), "${item.name} 机库图片", Modifier.size(if (compact) 72.dp else 80.dp), compactRetry = compact)
            }
            Column(Modifier.weight(1f)) {
                Text(item.name, fontWeight = FontWeight.Bold)
                val subtitle = listOf(item.insurance, item.status).filter(String::isNotBlank).joinToString(" · ")
                if (subtitle.isNotEmpty()) Text(subtitle, color = ProfileMuted)
                Text(rsiHangarMoney(item), color = ProfileCyan)
            }
        }
    }
}

@Composable
private fun CaptchaImage(bytes: ByteArray) {
    var attempt by remember(bytes) { mutableStateOf(0) }
    var bitmap by remember(bytes) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var loading by remember(bytes) { mutableStateOf(true) }
    LaunchedEffect(bytes, attempt) {
        bitmap = null
        loading = true
        try { bitmap = platformDecodeNewsImage(bytes, 1024) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* Keep the account and challenge; retry only the local decode. */ }
        finally { loading = false }
    }
    Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
        val image = bitmap
        when {
            image != null -> Image(image, "RSI 图片验证码", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            loading -> Text("正在加载验证码图片", color = ProfileMuted)
            else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("验证码图片加载失败", color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { attempt++ }) { Text("重试验证码图片") }
            }
        }
    }
}

@Composable
private fun CitizenProfileCard(profile: RsiCitizenProfile?, loading: Boolean, status: String?, refresh: () -> Unit) {
    var copied by remember(profile?.referralCode) { mutableStateOf(false) }
    MobiSurface {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("公民资料", fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CatalogImage(listOf(profile?.avatarUrl.orEmpty()), "RSI 公民头像", Modifier.size(100.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(profile?.displayName?.ifBlank { "名称未公开" } ?: "名称未获取")
                    Text(profile?.handle?.takeIf(String::isNotBlank)?.let { "@$it" } ?: "Handle 未获取", color = ProfileMuted)
                    Text("加入时间：${profile?.enlistedAt?.ifBlank { "未公开" } ?: "未获取"}", color = ProfileMuted)
                    Text("地区：${profile?.location?.ifBlank { "未公开" } ?: "未获取"}", color = ProfileMuted)
                    Text("语言：${profile?.fluency?.ifBlank { "未公开" } ?: "未获取"}", color = ProfileMuted)
                }
            }
            val referral = profile?.referralCode.orEmpty()
            if (referral.isNotBlank()) {
                Text("招募邀请码：$referral")
                TextButton(onClick = { platformCopyText(referral); copied = true }) { Text(if (copied) "已复制招募邀请码" else "复制招募邀请码") }
            } else Text("招募邀请码：暂未获取", color = ProfileMuted)
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            status?.let { Text(it, color = ProfileMuted) }
            TextButton(enabled = !loading, onClick = refresh) { Text(if (profile == null) "重试读取公民资料" else "刷新公民资料") }
        }
    }
}

@Composable
private fun InventoryDetail(
    item: RsiHangarItem, modifier: Modifier, onBack: () -> Unit,
    onAssetAction: ((RsiAssetAction) -> Unit)?, assetEnabled: Boolean, assetBusy: Boolean, assetStatus: String?,
    onOpenBuyback: (() -> Unit)?,
) {
    val scroll = rememberLazyListState()
    val assetInteraction = remember(item.id) { RsiAssetInteraction() }
    DisposableEffect(assetInteraction) { onDispose { assetInteraction.clear() } }
    RsiAssetActionDialog(item, assetEnabled, assetBusy, onAssetAction, assetInteraction)
    LazyColumn(modifier, state = scroll, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "back") { TextButton(onClick = onBack) { Text("返回机库列表") } }
        item(key = "title") { Text(item.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        item(key = "image") { CatalogImage(listOf(item.imageUrl), "${item.name} 机库详情图片", Modifier.fillMaxWidth().height(180.dp), maxEdge = 1024) }
        item(key = "facts") {
            Card(colors = CardDefaults.cardColors(containerColor = ProfilePanel), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("可融价值：${rsiHangarMoney(item)}", color = ProfileCyan)
                    Text("物品 ID：${item.id}")
                    Text("状态：${item.status.ifBlank { "未提供" }}")
                    if (item.date.isNotBlank()) Text("创建时间：${item.date}")
                    if (item.insurance.isNotBlank()) Text("保险：${item.insurance}")
                    if (item.contains.isNotBlank()) Text("包含：${item.contains.split('#').joinToString("、")}")
                    if (item.upgradeData.isNotBlank()) Text("升级数据：已识别 CCU 数据")
                    val permissions = buildList {
                        if (item.canGift) add("可赠送")
                        if (item.canReclaim) add("可融解")
                        if (item.canUpgrade) add("可升级")
                    }
                    if (permissions.isNotEmpty()) Text("源权限：${permissions.joinToString(" · ")}", color = ProfileMuted)
                }
            }
        }
        if (onOpenBuyback != null) item(key = "buyback") { OutlinedButton(onClick = onOpenBuyback) { Text("回购清单") } }
        item(key = "actions") { RsiAssetActionsCard(item, assetEnabled, assetBusy, assetStatus, onAssetAction, assetInteraction::open) }
        if (item.subItems.isNotEmpty()) {
            item(key = "children") { Text("子物品 · ${item.subItems.size} 项", fontWeight = FontWeight.Bold) }
            items(item.subItems.size, key = { "sub:$it" }) { index ->
                val child = item.subItems[index]
                Card(colors = CardDefaults.cardColors(containerColor = ProfilePanel), shape = RoundedCornerShape(12.dp)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (child.imageUrl.isNotBlank()) CatalogImage(listOf(child.imageUrl), "${child.title} 图片", Modifier.size(100.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(child.title, fontWeight = FontWeight.Bold)
                            if (child.kind.isNotBlank()) Text(child.kind, color = ProfileMuted)
                            if (child.subtitle.isNotBlank()) Text(child.subtitle, color = ProfileMuted)
                        }
                    }
                }
            }
        }
    }
}
