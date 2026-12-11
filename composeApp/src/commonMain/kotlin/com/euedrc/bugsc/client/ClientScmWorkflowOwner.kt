package com.euedrc.bugsc.client

import androidx.compose.runtime.*
import com.euedrc.bugsc.scm.ScmClientSession
import com.euedrc.bugsc.scm.ScmLoginOutcome
import com.euedrc.bugsc.scm.ScmAccountUnavailable
import kotlinx.coroutines.*

internal data class ClientScmWorkflowState(
    val busy: Boolean = false,
    val status: String = "",
    val captcha: ClientScmCaptcha? = null,
    val points: List<ClientScmCaptchaPoint> = emptyList(),
    val captchaNeeded: Boolean = false,
    val captchaVerified: Boolean = false,
    val emailCodeSent: Boolean = false,
    val waitingForEmailCode: Boolean = false,
    val profile: ClientScmProfile? = null,
    val summary: ClientScmSignInSummary? = null,
)

/** Remote signout is independent of a page and can never publish session/UI state. */
private object ApplicationScmSignout {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    fun submit(provider: ClientScmWorkflows, oldSession: ScmClientSession): Job = scope.launch {
        try { withTimeout(5_000) { provider.logout(oldSession) } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* Local signout already completed; no response is published. */ }
    }
}

/** Page-local, temporary input. The main account owner alone persists a returned session. */
internal class ClientScmWorkflowOwner(
    private val scope: CoroutineScope,
    private val service: ClientScmWorkflows?,
    private var session: ScmClientSession,
    val route: ClientScmWorkflowRoute,
    private val onAuthenticated: (ScmClientSession) -> Unit = {},
    private val onLoggedOut: () -> Unit = {},
    private val clock: () -> Long = ::currentEpochSeconds,
    private val onSignInResult: (ClientScmWorkflowResult) -> Unit = {},
) {
    var state by mutableStateOf(ClientScmWorkflowState())
        private set
    private var emailValue by mutableStateOf(session.email)
    var email: String
        get() = emailValue
        set(value) {
            if (value == emailValue) return
            generation++; pending?.cancel(); pending = null
            emailValue = value
            verification = null
            checkedEmail = null
            code = ""
            state = state.copy(busy = false, captcha = null, points = emptyList(), captchaVerified = false, emailCodeSent = false, waitingForEmailCode = false)
        }
    var password by mutableStateOf("")
    var oldPassword by mutableStateOf("")
    var newPassword by mutableStateOf("")
    var code by mutableStateOf("")
    private var verification: String? = null
    private var checkedEmail: String? = null
    private var cooldownUntil = 0L
    private var generation = 0L
    private var pending: Job? = null
    private var closed = false
    private var unregister: () -> Unit = {}

    init {
        val release = ClientBusinessOwners.register(service, ::close)
        if (closed) release() else unregister = release
    }

    private fun sessionAllowed() = !session.isLoggedIn || ClientBusinessOwners.isAllowed(service, session)

    fun cooldownRemaining(now: Long = clock()): Int = (cooldownUntil - now).coerceIn(0L, 60L).toInt()

    private fun clearSecrets() {
        password = ""; oldPassword = ""; newPassword = ""; code = ""; verification = null
        state = state.copy(captcha = null, points = emptyList(), captchaVerified = false, waitingForEmailCode = false, emailCodeSent = false)
    }

    /** A provider may consume a proof even when its response fails or never arrives. */
    private fun consumeVerification(status: String): String? {
        val proof = verification
        verification = null
        state = state.copy(captcha = null, points = emptyList(), captchaVerified = false, status = status)
        return proof
    }

    fun replaceSession(next: ScmClientSession) {
        if (next == session) return
        generation++; pending?.cancel(); pending = null
        clearSecrets()
        session = next
        emailValue = next.email
        checkedEmail = null
        cooldownUntil = 0
        state = ClientScmWorkflowState()
    }

    fun close() {
        if (closed) return
        closed = true
        val release = unregister
        unregister = {}
        release()
        generation++; pending?.cancel(); pending = null
        clearSecrets(); emailValue = ""
        state = ClientScmWorkflowState()
    }

    private fun request(block: suspend (ClientScmWorkflows, () -> Boolean) -> Unit): Job? {
        if (closed || state.busy || !sessionAllowed()) return null
        val provider = service
        if (provider == null || !provider.available) { state = state.copy(status = "当前客户端未接入 SCM 账户工作流"); return null }
        val expected = generation
        val current = { !closed && generation == expected && sessionAllowed() }
        state = state.copy(busy = true)
        val work = scope.launch(start = CoroutineStart.LAZY) {
            try { block(provider, current) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (current()) state = state.copy(status = "请求失败，请核对当前状态后重试") }
            finally { if (current()) { state = state.copy(busy = false); pending = null } }
        }
        pending = work
        work.start()
        return work
    }

    fun start(): Job? = when (route) {
        ClientScmWorkflowRoute.REGISTER, ClientScmWorkflowRoute.RESET_PASSWORD -> loadCaptcha()
        ClientScmWorkflowRoute.PROFILE -> refreshProfile()
        else -> {
            if (service?.available != true) state = state.copy(status = "当前客户端未接入 SCM 账户工作流")
            null
        }
    }

    private suspend fun fetchCaptcha(provider: ClientScmWorkflows, current: () -> Boolean) {
        verification = null
        state = state.copy(captcha = null, points = emptyList(), captchaVerified = false, emailCodeSent = false, captchaNeeded = true, status = "正在加载点选验证码")
        val challenge = provider.captcha()
        currentCoroutineContext().ensureActive()
        if (!current()) return
        require(challenge != null && challenge.challengeId.isNotBlank() && challenge.wordList.isNotEmpty() &&
            challenge.wordList.all { it.isNotBlank() } && challenge.imageWidth > 0 && challenge.imageHeight > 0 &&
            challenge.originalImageBase64.length <= 12 * 1024 * 1024)
        state = state.copy(captcha = challenge, status = "请按提示顺序点选验证码")
    }

    fun loadCaptcha(): Job? = request { provider, current -> fetchCaptcha(provider, current) }

    fun resetCaptchaPoints() {
        if (state.busy) return
        verification = null
        state = state.copy(points = emptyList(), captchaVerified = false, status = "请重新按提示顺序点选验证码")
    }

    fun tapCaptchaPoint(point: ClientScmCaptchaPoint): Job? {
        val challenge = state.captcha ?: return null
        if (state.busy || state.captchaVerified || point.x !in 0..challenge.imageWidth || point.y !in 0..challenge.imageHeight || state.points.size >= challenge.wordList.size) return null
        val selected = state.points + point
        state = state.copy(points = selected, status = "已点选 ${selected.size}/${challenge.wordList.size}")
        if (selected.size != challenge.wordList.size) return null
        return request { provider, current ->
            val result = provider.verifyCaptcha(challenge.challengeId, selected)
            currentCoroutineContext().ensureActive()
            if (!current() || state.captcha !== challenge) return@request
            when (result) {
                is ClientScmVerification.Verified -> {
                    require(result.verification.isNotBlank())
                    verification = result.verification
                    state = state.copy(captchaVerified = true, status = "图片验证通过")
                }
                is ClientScmVerification.Rejected -> state = state.copy(status = "图片验证未通过（${result.code}），请重新点选或换一张")
            }
        }
    }

    fun sendCode(): Job? {
        if (cooldownRemaining() > 0) return null
        val target = email.trim()
        return request { provider, current ->
            if (target.isBlank()) { state = state.copy(status = "请输入邮箱"); return@request }
            if (verification.isNullOrBlank()) { state = state.copy(status = "请先完成新的图片验证码"); return@request }
            val proof = requireNotNull(consumeVerification("正在发送邮箱验证码"))
            val purpose = if (route == ClientScmWorkflowRoute.REGISTER) ClientScmMailPurpose.REGISTER else ClientScmMailPurpose.RESET_PASSWORD
            val result = provider.sendEmailCode(target, purpose, proof)
            currentCoroutineContext().ensureActive()
            if (!current()) return@request
            if (result.success) {
                verification = null
                cooldownUntil = clock() + 60
                state = state.copy(emailCodeSent = true, captcha = null, points = emptyList(), captchaVerified = false, status = "邮箱验证码已发送，请查收；无需再次完成图片验证")
            } else state = state.copy(status = "发送邮箱验证码失败（${result.code}），请完成新的图片验证码后重试")
        }
    }

    fun submit(): Job? {
        val target = email.trim()
        val secret = password
        val previous = oldPassword
        val replacement = newPassword
        val emailCode = code.trim()
        val capturedSession = session
        return request { provider, current ->
            when (route) {
                ClientScmWorkflowRoute.LOGIN -> {
                    if (target.isBlank() || secret.isBlank()) { state = state.copy(status = "请输入邮箱和密码"); return@request }
                    if (state.waitingForEmailCode && emailCode.isBlank()) { state = state.copy(status = "请输入邮箱验证码"); return@request }
                    if (checkedEmail != target) {
                        val required = try { provider.captchaRequired(target) }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { true }
                        currentCoroutineContext().ensureActive(); if (!current()) return@request
                        checkedEmail = target
                        state = state.copy(captchaNeeded = required)
                    }
                    if (state.captchaNeeded && verification.isNullOrBlank()) {
                        if (state.captcha == null) fetchCaptcha(provider, current)
                        else state = state.copy(status = "请先完成图片验证码")
                        return@request
                    }
                    val proof = consumeVerification("正在登录 SCM")
                    val result = provider.login(capturedSession.copy(email = target), target, secret,
                        emailCode.takeIf { state.waitingForEmailCode }, proof)
                    currentCoroutineContext().ensureActive(); if (!current()) return@request
                    when (result) {
                        is ScmLoginOutcome.Success -> acceptSession(result.session, target)
                        is ScmLoginOutcome.NeedEmailCode -> {
                            if (result.invalidOrExpired) code = ""
                            state = state.copy(waitingForEmailCode = true)
                            if (state.captchaNeeded) fetchCaptcha(provider, current)
                            if (current()) state = state.copy(status = (if (result.invalidOrExpired) "邮箱验证码无效或已过期，请重新输入" else "新设备登录，请输入邮箱验证码") +
                                if (state.captchaNeeded) "，并完成新的图片验证" else "")
                        }
                        is ScmLoginOutcome.NeedCaptcha -> fetchCaptcha(provider, current)
                        is ScmLoginOutcome.Failure -> state = state.copy(status = "SCM 登录失败（${result.code}），请核对输入后重试")
                        ScmAccountUnavailable -> state = state.copy(status = "当前客户端未接入 SCM 登录")
                    }
                }
                ClientScmWorkflowRoute.REGISTER -> {
                    if (target.isBlank() || secret.isBlank() || emailCode.isBlank()) { state = state.copy(status = "请输入邮箱、密码和邮箱验证码"); return@request }
                    val result = provider.register(target, secret, emailCode, verification)
                    currentCoroutineContext().ensureActive(); if (!current()) return@request
                    when (result) {
                        is ClientScmRegistration.Created -> {
                            clearSecrets()
                            val registeredSession = result.session
                            if (registeredSession != null) acceptSession(registeredSession, target)
                            else state = state.copy(status = "注册成功，请返回登录")
                        }
                        ClientScmRegistration.NeedEmailCode -> state = state.copy(status = "请输入有效邮箱验证码")
                        is ClientScmRegistration.Failure -> state = state.copy(status = "注册失败（${result.code}），请核对输入后重试")
                    }
                }
                ClientScmWorkflowRoute.RESET_PASSWORD -> {
                    if (target.isBlank() || emailCode.isBlank() || replacement.isBlank()) { state = state.copy(status = "请输入邮箱、邮箱验证码和新密码"); return@request }
                    val result = provider.resetPassword(target, emailCode, replacement)
                    currentCoroutineContext().ensureActive(); if (!current()) return@request
                    if (result.success) { clearSecrets(); state = state.copy(status = "密码重置成功，请返回登录") }
                    else state = state.copy(status = "重置密码失败（${result.code}），请重试")
                }
                ClientScmWorkflowRoute.CHANGE_PASSWORD -> {
                    if (!capturedSession.isLoggedIn) { state = state.copy(status = "请先登录 SCM"); return@request }
                    if (previous.isBlank() || replacement.isBlank()) { state = state.copy(status = "请输入旧密码和新密码"); return@request }
                    val result = provider.changePassword(capturedSession, previous, replacement)
                    currentCoroutineContext().ensureActive(); if (!current()) return@request
                    if (result.success) { clearSecrets(); state = state.copy(status = "密码修改成功") }
                    else state = state.copy(status = "修改密码失败（${result.code}），请重试")
                }
                ClientScmWorkflowRoute.PROFILE -> Unit
            }
        }
    }

    private fun acceptSession(value: ScmClientSession, target: String) {
        clearSecrets()
        if (!value.isLoggedIn || value.userId <= 0 || !value.email.trim().equals(target, true)) {
            state = state.copy(status = "返回会话与当前登录不匹配，请重新登录")
            return
        }
        state = state.copy(status = "登录成功，正在保存会话")
        onAuthenticated(value)
    }

    fun refreshProfile(): Job? {
        val captured = session
        return request { provider, current ->
            if (!captured.isLoggedIn) { state = state.copy(status = "请先登录 SCM 查看资料"); return@request }
            val profile = provider.profile(captured)
            currentCoroutineContext().ensureActive(); if (!current()) return@request
            require(profile == null || (captured.userId > 0 && profile.userId == captured.userId))
            state = state.copy(profile = profile ?: state.profile, status = if (profile == null) "暂无 SCM 用户资料" else "SCM 资料已更新")
            val summary = provider.signInSummary(captured)
            currentCoroutineContext().ensureActive(); if (!current()) return@request
            state = state.copy(summary = summary ?: state.summary)
        }
    }

    fun signIn(): Job? {
        val captured = session
        return request { provider, current ->
            if (!captured.isLoggedIn) { state = state.copy(status = "请先登录 SCM"); return@request }
            if (state.summary?.todaySignIn == true) { state = state.copy(status = "今天已签到"); return@request }
            val result = try { provider.signIn(captured) }
            catch (cancelled: CancellationException) { if (current()) runCatching { onSignInResult(ClientScmWorkflowResult(false, -1)) }; throw cancelled }
            catch (error: Exception) { if (current()) runCatching { onSignInResult(ClientScmWorkflowResult(false, -1)) }; throw error }
            currentCoroutineContext().ensureActive(); if (!current()) return@request
            runCatching { onSignInResult(result) }
            if (!result.success) { state = state.copy(status = "签到失败（${result.code}），请重试"); return@request }
            state = state.copy(status = "签到成功")
            try {
                val summary = provider.signInSummary(captured)
                currentCoroutineContext().ensureActive()
                if (current()) state = state.copy(summary = summary ?: state.summary)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (current()) state = state.copy(status = "签到成功，摘要读取失败，可刷新资料重试") }
        }
    }

    fun logout(): Job? {
        if (closed) return null
        val captured = session
        if (!captured.isLoggedIn) { state = state.copy(status = "当前未登录 SCM"); return null }
        // Invalidate all page work before a synchronous local callback can navigate/dispose us.
        generation++; pending?.cancel(); pending = null
        clearSecrets()
        session = ScmClientSession()
        emailValue = ""; checkedEmail = null; cooldownUntil = 0
        state = ClientScmWorkflowState(status = "SCM 已在本地退出")
        val provider = service
        onLoggedOut()
        return if (provider?.available == true) ApplicationScmSignout.submit(provider, captured) else null
    }
}
