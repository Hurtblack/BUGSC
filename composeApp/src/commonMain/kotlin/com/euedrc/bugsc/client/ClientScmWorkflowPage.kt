@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, kotlin.io.encoding.ExperimentalEncodingApi::class)
package com.euedrc.bugsc.client

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.euedrc.bugsc.scm.ScmClientSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.io.encoding.Base64
import kotlin.math.roundToInt

@Composable
internal fun ClientScmWorkflowPage(
    service: ClientScmWorkflows?,
    session: ScmClientSession,
    route: ClientScmWorkflowRoute,
    modifier: Modifier = Modifier,
    onAuthenticated: (ScmClientSession) -> Unit = {},
    onLoggedOut: () -> Unit = {},
    onNavigate: ((ClientScmWorkflowRoute) -> Unit)? = null,
    authenticationKey: Any? = null,
) {
    val scope = rememberCoroutineScope()
    val owner = remember(service, route, authenticationKey, session) { ClientScmWorkflowOwner(scope, service, session, route,
        onAuthenticated = onAuthenticated, onLoggedOut = onLoggedOut) }
    DisposableEffect(owner) { onDispose { owner.close() } }
    LaunchedEffect(owner) { owner.start()?.join() }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun dismissKeyboard() { focus.clearFocus(force = true); keyboard?.hide() }
    var now by remember { mutableStateOf(currentEpochSeconds()) }
    LaunchedEffect(Unit) { while (true) { now = currentEpochSeconds(); delay(1000) } }
    val state = owner.state
    val profileImages = remember(service, session) { CatalogImageLoader(fetch = { url -> service?.media(session, url) ?: error("媒体不可用") }) }
    Column(modifier.imePadding().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (service?.available != true) {
            Text("当前客户端未接入 SCM 账户工作流，无法执行这些操作。")
            return@Column
        }
        if (route == ClientScmWorkflowRoute.PROFILE) {
            if (!session.isLoggedIn) Text("请先登录 SCM 查看资料")
            else {
                state.profile?.let { ClientScmProfileCard(it, profileImages) } ?: Text("尚未获取 SCM 用户资料")
                state.summary?.let { summary ->
                    Text("累计签到：${summary.totalDay} 天 · 连续签到：${summary.continuousDay} 天")
                    Text(if (summary.todaySignIn) "今天已签到" else "今天尚未签到")
                } ?: Text("尚未获取签到信息")
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !state.busy, onClick = { dismissKeyboard(); owner.refreshProfile() }) { Text("刷新 SCM 资料") }
                    OutlinedButton(enabled = !state.busy && state.summary?.todaySignIn != true, onClick = { dismissKeyboard(); owner.signIn() }) { Text("签到") }
                    OutlinedButton(onClick = { dismissKeyboard(); owner.logout() }) { Text("退出 SCM 账户") }
                }
                if (onNavigate != null) TextButton(enabled = !state.busy, onClick = { dismissKeyboard(); onNavigate(ClientScmWorkflowRoute.CHANGE_PASSWORD) }) { Text("修改密码") }
            }
        } else {
            val showEmail = route != ClientScmWorkflowRoute.CHANGE_PASSWORD
            if (showEmail) OutlinedTextField(owner.email, { owner.email = it }, label = { Text("SCM 邮箱") }, singleLine = true,
                enabled = !state.busy, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { dismissKeyboard() }), modifier = Modifier.fillMaxWidth())
            if (route == ClientScmWorkflowRoute.LOGIN || route == ClientScmWorkflowRoute.REGISTER) {
                ClientScmSecret(owner.password, { owner.password = it }, "SCM 密码", !state.busy, ::dismissKeyboard)
            }
            if (route == ClientScmWorkflowRoute.CHANGE_PASSWORD) {
                ClientScmSecret(owner.oldPassword, { owner.oldPassword = it }, "旧密码", !state.busy, ::dismissKeyboard)
            }
            if (route == ClientScmWorkflowRoute.CHANGE_PASSWORD || route == ClientScmWorkflowRoute.RESET_PASSWORD) {
                ClientScmSecret(owner.newPassword, { owner.newPassword = it }, "新密码", !state.busy, ::dismissKeyboard)
            }
            val mailFlow = route == ClientScmWorkflowRoute.REGISTER || route == ClientScmWorkflowRoute.RESET_PASSWORD
            if (mailFlow || state.captchaNeeded) ClientScmCaptchaPanel(owner)
            if (mailFlow) {
                val remaining = owner.cooldownRemaining(now)
                Button(enabled = !state.busy && remaining == 0 && state.captchaVerified && owner.email.isNotBlank(), onClick = { dismissKeyboard(); owner.sendCode() }) {
                    Text(if (remaining > 0) "重新发送（${remaining}s）" else "发送邮箱验证码")
                }
            }
            if (mailFlow || state.waitingForEmailCode) OutlinedTextField(owner.code, { owner.code = it }, label = { Text("邮箱验证码") }, singleLine = true,
                enabled = !state.busy, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { dismissKeyboard() }), modifier = Modifier.fillMaxWidth())
            Button(enabled = !state.busy && (route != ClientScmWorkflowRoute.CHANGE_PASSWORD || session.isLoggedIn), onClick = { dismissKeyboard(); owner.submit() }) {
                Text(when (route) {
                    ClientScmWorkflowRoute.LOGIN -> if (state.waitingForEmailCode) "提交邮箱验证码登录" else "登录 SCM"
                    ClientScmWorkflowRoute.REGISTER -> "确认注册"
                    ClientScmWorkflowRoute.RESET_PASSWORD -> "确认重置密码"
                    ClientScmWorkflowRoute.CHANGE_PASSWORD -> "确认修改密码"
                    else -> "提交"
                })
            }
            TextButton(onClick = ::dismissKeyboard) { Text("收起键盘") }
            Text("密码、验证码和图片校验值仅在当前页面暂存；离开页面会清理。只有成功返回并经主账户处理的会话才会保存。", style = MaterialTheme.typography.bodySmall)
            if (onNavigate != null) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (route != ClientScmWorkflowRoute.LOGIN) TextButton(enabled = !state.busy, onClick = { dismissKeyboard(); onNavigate(ClientScmWorkflowRoute.LOGIN) }) { Text("返回 SCM 登录") }
                if (route == ClientScmWorkflowRoute.LOGIN) {
                    TextButton(enabled = !state.busy, onClick = { dismissKeyboard(); onNavigate(ClientScmWorkflowRoute.REGISTER) }) { Text("注册 SCM 账户") }
                    TextButton(enabled = !state.busy, onClick = { dismissKeyboard(); onNavigate(ClientScmWorkflowRoute.RESET_PASSWORD) }) { Text("忘记密码") }
                }
            }
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.status.isNotBlank()) Text(state.status)
    }
}

@Composable
private fun ClientScmSecret(value: String, change: (String) -> Unit, label: String, enabled: Boolean, done: () -> Unit) {
    OutlinedTextField(value, change, label = { Text(label) }, singleLine = true, enabled = enabled,
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { done() }), modifier = Modifier.fillMaxWidth())
}

@Composable
private fun ClientScmCaptchaPanel(owner: ClientScmWorkflowOwner) {
    val state = owner.state
    val challenge = state.captcha
    var bitmap by remember(challenge) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(challenge) { mutableStateOf(false) }
    var size by remember(challenge) { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(challenge) {
        if (challenge == null) return@LaunchedEffect
        try {
            val bytes = withContext(Dispatchers.Default) {
                Base64.Mime.decode(challenge.originalImageBase64.substringAfter("base64,", challenge.originalImageBase64))
            }
            check(bytes.isNotEmpty() && bytes.size <= SHIP_IMAGE_MAX_BYTES)
            bitmap = platformDecodeNewsImage(bytes, 1024)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed = true }
    }
    if (state.emailCodeSent) Text("邮箱验证码已发送，无需再次完成图片验证")
    if (challenge != null) {
        Text("请依次点击：${challenge.wordList.joinToString("、")}")
        Box(Modifier.fillMaxWidth().height(180.dp).background(Color(0xFF09131D)).onSizeChanged { size = it }
            .pointerInput(challenge, bitmap, state.busy, state.captchaVerified) {
                detectTapGestures { touch ->
                    if (bitmap != null && !owner.state.busy && !owner.state.captchaVerified) {
                        ClientScmCaptchaGeometry.toOriginal(touch.x, touch.y, size.width, size.height, challenge.imageWidth, challenge.imageHeight)
                            ?.let(owner::tapCaptchaPoint)
                    }
                }
            }, contentAlignment = Alignment.Center) {
            val image = bitmap
            when {
                image != null -> Image(image, "SCM 点选验证码", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                failed -> Text("验证码图片解析失败，请换一张重试")
                else -> Text("正在解析验证码图片")
            }
            if (image != null && size.width > 0 && size.height > 0) {
                val scale = minOf(size.width.toFloat() / challenge.imageWidth, size.height.toFloat() / challenge.imageHeight)
                val left = (size.width - challenge.imageWidth * scale) / 2f
                val top = (size.height - challenge.imageHeight * scale) / 2f
                state.points.forEachIndexed { index, point ->
                    Box(Modifier.align(Alignment.TopStart).offset { IntOffset((left + point.x * scale).roundToInt() - 10.dp.roundToPx(),
                        (top + point.y * scale).roundToInt() - 10.dp.roundToPx()) }.size(20.dp).background(Color(0xFF21D4FF), CircleShape), contentAlignment = Alignment.Center) {
                        Text("${index + 1}", color = Color.Black, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        Text(if (state.captchaVerified) "图片验证通过" else "已点选 ${state.points.size}/${challenge.wordList.size}")
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(enabled = !state.busy, onClick = { owner.loadCaptcha() }) { Text("换一张验证码") }
        if (challenge != null) TextButton(enabled = !state.busy, onClick = owner::resetCaptchaPoints) { Text("重新点选") }
    }
}

@Composable
private fun ClientScmProfileCard(profile: ClientScmProfile, images: CatalogImageLoader) {
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CatalogImage(listOf(profile.avatarUrl), "SCM 用户头像", Modifier.size(100.dp), loader = images)
                Column(Modifier.weight(1f)) {
                    Text(profile.nickname.ifBlank { "SCM 用户" }, fontWeight = FontWeight.Bold)
                    Text(profile.email.ifBlank { "ID：${profile.userId}" })
                }
            }
            if (profile.mark.isNotBlank()) Text(profile.mark)
            Text("信誉积分：${profile.reputationPoint} · 订单上限：${profile.orderLimit}")
            Text("出售挂单：${profile.sellOrderCount} · 收购挂单：${profile.buyOrderCount}")
            Text("赞助等级：L${profile.sponsorLevel}")
            Text("RSI 验证：${when (profile.rsiAccurate) { 1 -> "有效"; 0 -> "失效"; else -> "未验证" }}")
            if (profile.groups.isNotEmpty()) Text("用户分组：${profile.groups.joinToString(" · ")}")
            if (profile.organization.isNotBlank()) Text("所属舰队：${profile.organization}")
            if (profile.createTime > 0) Text("注册时间：${clientScmWorkflowDate(profile.createTime)}")
        }
    }
}

internal expect fun clientScmWorkflowDate(timestamp: Long): String
