package com.euedrc.bugsc.client

import androidx.compose.runtime.*
import com.euedrc.bugsc.auth.*
import com.euedrc.bugsc.scm.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class RsiAccountState(
    val session: RsiSession = RsiSession(),
    val busy: Boolean = false,
    val waitingForCode: Boolean = false,
    val waitingForCaptcha: Boolean = false,
    val captchaBytes: ByteArray? = null,
    val status: String? = null,
    val inventory: List<RsiHangarItem> = emptyList(),
    val inventoryLoading: Boolean = false,
    val inventoryStatus: String? = null,
    val storageFailure: AccountStorageFailure? = null,
    val profile: RsiCitizenProfile? = null,
    val profileLoading: Boolean = false,
    val profileStatus: String? = null,
    val cacheStatus: String? = null,
    val inventoryFresh: Boolean = false,
    val cacheClearPending: Boolean = false,
    val inventoryComplete: Boolean = false,
    val assetBusy: Boolean = false,
    val assetStatus: String? = null,
    val inventoryFromCache: Boolean = false,
    val profileFromCache: Boolean = false,
    val cacheLoading: Boolean = false,
)
internal data class ScmAccountState(
    val session: ScmClientSession = ScmClientSession(),
    val busy: Boolean = false,
    val waitingForCode: Boolean = false,
    val status: String? = null,
    val storageFailure: AccountStorageFailure? = null,
)

private class AccountOperations {
    var generation = 0L
    var auth: Job? = null
    var authSequence = 0L
    var inventory: Job? = null
    var inventorySequence = 0L
    var credentialSequence = 0L
    var profile: Job? = null
    var profileSequence = 0L
    var asset: Job? = null
    var assetSequence = 0L
    var retry: (() -> Unit)? = null
    fun invalidate() {
        generation++
        authSequence++
        inventorySequence++
        credentialSequence++
        profileSequence++
        assetSequence++
        auth?.cancel()
        inventory?.cancel()
        profile?.cancel()
        asset?.cancel()
        retry = null
    }
}

// A host replacement shares outstanding logout intents with the new owner. A failed clear
// stays a clear retry and cannot be turned back into a restore of the obsolete credentials.
internal class PendingAccountClears {
    private val pending = mutableMapOf<ServiceScope, Any>()
    fun mark(account: ServiceScope): Any = Any().also { pending[account] = it }
    fun ticket(account: ServiceScope): Any? = pending[account]
    fun complete(account: ServiceScope, ticket: Any) {
        if (pending[account] === ticket) pending.remove(account)
    }
}

internal class ScmWorkflowAttempt internal constructor(
    internal val owner: Any, internal val generation: Long, internal val sequence: Long,
)

// All entry points and result publication are confined to the host UI dispatcher.
internal class AccountSessionOwner(
    private val scope: CoroutineScope,
    private val official: RsiAccountService,
    val services: ClientOnlineServices,
    private val store: AccountCredentialStore,
    private val clearScope: (ServiceScope) -> Unit,
    rsiMutex: Mutex = Mutex(),
    scmMutex: Mutex = Mutex(),
    private val pendingClears: PendingAccountClears = PendingAccountClears(),
    private val snapshotStore: AccountSnapshotStore = NoAccountSnapshots,
    private val snapshotMutex: Mutex = Mutex(),
) {
    var rsi by mutableStateOf(RsiAccountState())
        private set
    var scm by mutableStateOf(ScmAccountState())
        private set
    private val rsiOps = AccountOperations()
    private val scmOps = AccountOperations()
    private val rsiLane = CredentialLane(scope, rsiMutex)
    private val scmLane = CredentialLane(scope, scmMutex)

    private var retired = false
    var privacyGeneration by mutableStateOf(0L)
        private set
    private val privacyInvalidators = mutableListOf<() -> Unit>()
    fun onPrivacyInvalidation(callback: () -> Unit): () -> Unit {
        privacyInvalidators += callback
        return { privacyInvalidators.remove(callback) }
    }
    private fun invalidatePrivacy() {
        privacyGeneration++
        privacyInvalidators.toList().forEach { runCatching { it() } }
    }
    private val workflowIdentity = Any()
    private fun businessServices() = listOf(services.scm.workflows, services.market, services.transactions, services.chat, services.warehouse)
    private val unbindBusinesses = ClientBusinessOwners.bind(businessServices(), workflowIdentity) { expected ->
        !retired && scm.session == expected
    }
    private fun invalidateBusinesses() { ClientBusinessOwners.invalidate(*businessServices().toTypedArray()) }
    private var inventoryCommits = 0L
    private var profileCommits = 0L
    private var profileSupplementCommits = 0L

    fun retire() {
        if (retired) return
        retired = true
        invalidatePrivacy()
        privacyInvalidators.clear()
        invalidateBusinesses()
        unbindBusinesses()
        rsiOps.invalidate()
        scmOps.invalidate()
        clearScope(ServiceScope.RSI)
        if (services.scm.available) clearScope(ServiceScope.SCM)
        rsi = RsiAccountState()
        scm = ScmAccountState()
    }

    private fun credentials(
        account: ServiceScope, failure: AccountStorageFailure,
        action: suspend (current: () -> Boolean) -> Unit,
    ) {
        val isRsi = account == ServiceScope.RSI
        val ops = if (isRsi) rsiOps else scmOps
        val lane = if (isRsi) rsiLane else scmLane
        val id = ++ops.credentialSequence
        val generation = ops.generation
        val current = { id == ops.credentialSequence && generation == ops.generation }
        ops.retry = { credentials(account, failure, action) }
        // A clear queued at logout must physically run even if a newer account starts first.
        val mustRun = failure == AccountStorageFailure.CLEAR
        lane.submit({ mustRun || current() }, failure, { result ->
            if (current()) {
                if (isRsi) rsi = rsi.copy(storageFailure = result) else scm = scm.copy(storageFailure = result)
                if (result == null) ops.retry = null
            }
        }) { action(current) }
    }

    fun restore() {
        if (retired) return
        if (rsiOps.generation == 0L) {
            if (pendingClears.ticket(ServiceScope.RSI) != null) {
                clearCredential(ServiceScope.RSI)
                clearSnapshot()
            } else restoreRsi()
        }
        if (services.scm.available && scmOps.generation == 0L) {
            if (pendingClears.ticket(ServiceScope.SCM) != null) clearCredential(ServiceScope.SCM) else restoreScm()
        }
    }

    private fun restoreRsi() {
        credentials(ServiceScope.RSI, AccountStorageFailure.READ) { current ->
            val raw = store.read(ServiceScope.RSI)
            if (current() && raw != null) {
                val session = decodeRsiCredential(raw)
                rsi = RsiAccountState(session = session, cacheLoading = true)
                invalidatePrivacy()
                try { restoreSnapshot(session, current) }
                finally { if (current()) rsi = rsi.copy(cacheLoading = false) }
            }
            if (current() && raw == null) clearSnapshot()
        }
    }

    private fun restoreScm() {
        credentials(ServiceScope.SCM, AccountStorageFailure.READ) { current ->
            val raw = store.read(ServiceScope.SCM)
            if (current() && raw != null) {
                val session = decodeScmCredential(raw)
                scm = ScmAccountState(session = session)
                invalidatePrivacy()
            }
        }
    }

    fun retryRsiStorage() { rsiOps.retry?.invoke() }
    fun retryScmStorage() { scmOps.retry?.invoke() }
    private fun clearCredential(account: ServiceScope) {
        val ticket = pendingClears.mark(account)
        credentials(account, AccountStorageFailure.CLEAR) {
            store.clear(account)
            pendingClears.complete(account, ticket)
        }
    }

    private fun saveCredential(account: ServiceScope, value: String) {
        val previousClear = pendingClears.ticket(account)
        credentials(account, AccountStorageFailure.SAVE) {
            store.save(account, value)
            if (previousClear != null) pendingClears.complete(account, previousClear)
        }
    }

    fun logoutRsi() {
        if (retired) return
        rsiOps.invalidate()
        clearScope(ServiceScope.RSI)
        rsi = RsiAccountState(status = "已退出登录")
        invalidatePrivacy()
        clearCredential(ServiceScope.RSI)
        clearSnapshot()
    }

    fun logoutScm() {
        if (retired || !services.scm.available) return
        clearClientChatMemory(services.chat, scm.session)
        scmOps.invalidate()
        clearScope(ServiceScope.SCM)
        scm = ScmAccountState(status = "已退出 SCM")
        invalidatePrivacy()
        invalidateBusinesses()
        clearCredential(ServiceScope.SCM)
    }

    /** Accepts an explicit installed-provider workflow result through the existing credential lane. */
    fun beginScmWorkflow(): ScmWorkflowAttempt? {
        if (retired || !services.scm.available) return null
        scmOps.authSequence++
        scmOps.auth?.cancel()
        scm = scm.copy(busy = false)
        return ScmWorkflowAttempt(workflowIdentity, scmOps.generation, scmOps.authSequence)
    }

    fun logoutScmIfCurrent(expected: ScmClientSession): Boolean {
        if (retired || expected != scm.session || !services.scm.available) return false
        logoutScm()
        return true
    }

    fun acceptScmSession(attempt: ScmWorkflowAttempt?, session: ScmClientSession): Boolean {
        if (retired || !services.scm.available || !session.isLoggedIn || session.userId <= 0 ||
            attempt == null || attempt.owner !== workflowIdentity || attempt.generation != scmOps.generation || attempt.sequence != scmOps.authSequence) return false
        if (session.userId != scm.session.userId) {
            clearClientChatMemory(services.chat, scm.session)
        }
        scmOps.invalidate()
        clearScope(ServiceScope.SCM)
        scm = ScmAccountState(session = session, status = "已登录 SCM", storageFailure = scm.storageFailure)
        invalidatePrivacy()
        invalidateBusinesses()
        saveCredential(ServiceScope.SCM, ScmSessionCodec.encode(session))
        return true
    }

    fun loginRsi(username: String, password: String, code: String, captcha: String): Job {
        if (retired) return Job().also { it.cancel() }
        val name = username.trim()
        if (rsi.session.username != name || rsi.session.isLoggedIn) {
            logoutRsi()
            rsi = rsi.copy(session = RsiSession(username = name), status = null)
        }
        val input = RsiLoginInput(rsi.session, password, code.trim().takeIf { rsi.waitingForCode },
            captcha.takeIf { rsi.waitingForCaptcha })
        return rsiRequest("正在登录 RSI…", "登录失败") { current ->
            val outcome = official.login(input)
            if (!current()) return@rsiRequest
            when (outcome) {
                is RsiLoginOutcome.Success -> {
                    rsi = RsiAccountState(session = outcome.session, status = outcome.message, storageFailure = rsi.storageFailure)
                    invalidatePrivacy()
                    saveCredential(ServiceScope.RSI, RsiSessionCodec.encode(outcome.session))
                }
                is RsiLoginOutcome.NeedCode -> rsi = rsi.copy(session = outcome.session, waitingForCode = true,
                    waitingForCaptcha = false, captchaBytes = null, status = outcome.message)
                is RsiLoginOutcome.NeedCaptcha -> {
                    rsi = rsi.copy(session = outcome.session, waitingForCode = false, waitingForCaptcha = true,
                        captchaBytes = null, status = outcome.message)
                    if (current()) fetchCaptcha(current)
                }
                is RsiLoginOutcome.Failure -> rsi = rsi.copy(session = outcome.session, status = outcome.message)
            }
        }
    }

    fun refreshCaptcha() = rsiRequest("正在加载 RSI 图片验证码…", "验证码加载失败", ::fetchCaptcha)

    private suspend fun fetchCaptcha(current: () -> Boolean) {
        if (!current()) return
        val image = official.captcha(rsi.session)
        if (current()) rsi = rsi.copy(captchaBytes = image, status = "请输入图片中的验证码")
    }

    private fun rsiRequest(status: String, failure: String, work: suspend (() -> Boolean) -> Unit): Job {
        if (retired) return Job().also { it.cancel() }
        val id = ++rsiOps.authSequence
        rsiOps.auth?.cancel()
        val generation = rsiOps.generation
        val current = { rsiOps.authSequence == id && rsiOps.generation == generation }
        rsi = rsi.copy(busy = true, status = status)
        return scope.launch {
            try {
                if (current()) work(current)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (current()) rsi = rsi.copy(status = failure)
            } finally {
                if (current()) rsi = rsi.copy(busy = false)
            }
        }.also { rsiOps.auth = it }
    }

    val rsiGeneration get() = rsiOps.generation

    suspend fun readBuybackPage(page: Int, generation: Long): String {
        val session = rsi.session
        fun checkAccount() {
            if (retired || generation != rsiGeneration || session != rsi.session || !session.isLoggedIn) throw CancellationException()
        }
        checkAccount()
        return official.buybackHtml(session, page).also { checkAccount() }
    }

    fun refreshInventory() {
        val session = rsi.session
        if (!session.isLoggedIn) return
        val id = ++rsiOps.inventorySequence
        rsiOps.inventory?.cancel()
        val generation = rsiOps.generation
        val current = { id == rsiOps.inventorySequence && generation == rsiOps.generation }
        rsi = rsi.copy(inventoryLoading = true, inventoryStatus = "正在同步 RSI 机库…")
        rsiOps.inventory = scope.launch {
            try {
                val items = linkedMapOf<String, RsiHangarItem>()
                for (page in 1..30) {
                    if (!current()) return@launch
                    val result = official.inventoryPage(session, page)
                    if (!current()) return@launch
                    val previousSize = items.size
                    result.items.forEach { if (it.id !in items) items[it.id] = it }
                    if (!result.hasMore) {
                        inventoryCommits++
                        rsi = rsi.copy(inventory = items.values.toList(), inventoryStatus = "已同步 ${items.size} 项", inventoryFresh = true, inventoryComplete = true, inventoryFromCache = false)
                        saveSnapshot(current)
                        return@launch
                    }
                    if (previousSize == items.size) throw RsiHangarException(RsiHangarFailure.INCOMPLETE)
                }
                throw RsiHangarException(RsiHangarFailure.INCOMPLETE)
            } catch (e: CancellationException) {
                throw e
            } catch (e: RsiHangarException) {
                if (current()) rsi = rsi.copy(inventoryStatus = when (e.failure) {
                    RsiHangarFailure.ACCESS_DENIED -> "RSI 拒绝访问机库，请检查当前网络、VPN、代理或私有 DNS 设置"
                    RsiHangarFailure.HTTP_STATUS -> "RSI 机库请求失败（HTTP ${e.httpStatus}）"
                    RsiHangarFailure.UNRECOGNIZED_RESPONSE -> "无法识别 RSI 机库响应"
                    RsiHangarFailure.INCOMPLETE -> "RSI 机库分页不完整，请重试"
                })
            } catch (e: TransportException) {
                if (current()) rsi = rsi.copy(inventoryStatus = "机库同步失败：${e.failure.description}")
            } catch (_: Exception) {
                if (current()) rsi = rsi.copy(inventoryStatus = "机库同步失败")
            } finally {
                if (current()) rsi = rsi.copy(inventoryLoading = false)
            }
        }
    }

    fun refreshProfile() {
        val session = rsi.session
        if (retired || !session.isLoggedIn) return
        val id = ++rsiOps.profileSequence
        rsiOps.profile?.cancel()
        val generation = rsiOps.generation
        val current = { id == rsiOps.profileSequence && generation == rsiOps.generation }
        rsi = rsi.copy(profileLoading = true, profileStatus = "正在同步公民资料")
        rsiOps.profile = scope.launch {
            try {
                val profile = official.profile(session)
                if (!current()) return@launch
                if (profile != null) { profileCommits++; profileSupplementCommits++ }
                rsi = rsi.copy(profile = profile ?: rsi.profile, profileStatus = if (profile == null) "暂无公民资料" else "公民资料已同步",
                    profileFromCache = if (profile == null) rsi.profileFromCache else false)
                if (profile != null) saveSnapshot(current)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (partial: PartialRsiProfile) {
                if (current()) {
                    val previous = rsi.profile
                    profileCommits++
                    rsi = rsi.copy(profile = partial.account.copy(
                        avatarUrl = partial.account.avatarUrl.ifBlank { previous?.avatarUrl.orEmpty() },
                        enlistedAt = previous?.enlistedAt.orEmpty(), location = previous?.location.orEmpty(), fluency = previous?.fluency.orEmpty(),
                    ), profileStatus = "公民资料部分同步失败，已保留可用资料，可重试同步")
                    saveSnapshot(current)
                }
            }
            catch (_: Exception) { if (current()) rsi = rsi.copy(profileStatus = "公民资料同步失败，已保留可用资料") }
            finally { if (current()) rsi = rsi.copy(profileLoading = false) }
        }
    }

    private suspend fun restoreSnapshot(session: RsiSession, current: () -> Boolean) {
        val inventoryVersion = rsiOps.inventorySequence
        val profileVersion = rsiOps.profileSequence
        val committedInventory = inventoryCommits
        val committedProfile = profileCommits
        val committedSupplement = profileSupplementCommits
        try {
            snapshotMutex.withLock {
                if (!current()) return
                val raw = snapshotStore.read() ?: return
                val snapshot = withContext(Dispatchers.Default) { AccountSnapshotCodec.decode(raw) }
                if (current() && snapshot.account == session.username) {
                    val inventoryCurrent = committedInventory == inventoryCommits && snapshot.inventoryComplete
                    val profileCurrent = committedProfile == profileCommits && snapshot.profile != null
                    val supplementCurrent = !profileCurrent && committedSupplement == profileSupplementCommits && snapshot.profile != null && rsi.profile != null
                    val profile = if (profileCurrent) snapshot.profile else if (supplementCurrent) {
                        val cached = snapshot.profile!!
                        rsi.profile!!.copy(
                            avatarUrl = rsi.profile!!.avatarUrl.ifBlank { cached.avatarUrl },
                            enlistedAt = rsi.profile!!.enlistedAt.ifBlank { cached.enlistedAt },
                            location = rsi.profile!!.location.ifBlank { cached.location },
                            fluency = rsi.profile!!.fluency.ifBlank { cached.fluency },
                        )
                    } else rsi.profile
                    rsi = rsi.copy(
                        profile = profile,
                        profileStatus = if (profileCurrent && profileVersion == rsiOps.profileSequence) "已加载缓存公民资料" else rsi.profileStatus,
                        inventory = if (inventoryCurrent) snapshot.inventory else rsi.inventory,
                        inventoryStatus = if (inventoryCurrent && inventoryVersion == rsiOps.inventorySequence) "已加载缓存机库 ${snapshot.inventory.size} 项，请同步获取最新状态" else rsi.inventoryStatus,
                        inventoryFresh = if (inventoryCurrent) false else rsi.inventoryFresh,
                        inventoryComplete = if (inventoryCurrent) snapshot.inventoryComplete else rsi.inventoryComplete,
                        inventoryFromCache = if (inventoryCurrent) true else rsi.inventoryFromCache,
                        profileFromCache = if (profileCurrent || supplementCurrent) true else rsi.profileFromCache,
                    )
                }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { if (current()) rsi = rsi.copy(cacheStatus = "本地资料缓存读取失败，可重新同步") }
    }

    private fun saveSnapshot(currentRequest: () -> Boolean) {
        val generation = rsiOps.generation
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            snapshotMutex.withLock {
                if (!currentRequest() || generation != rsiOps.generation) return@withLock
                try {
                    // Cache restoration may have filled supplemental facts while this write waited.
                    val snapshot = AccountSnapshot(rsi.session.username, rsi.profile, rsi.inventory, rsi.inventoryComplete)
                    val raw = withContext(Dispatchers.Default) { AccountSnapshotCodec.encode(snapshot) }
                    if (!currentRequest() || generation != rsiOps.generation) return@withLock
                    snapshotStore.replace(raw)
                    if (currentRequest() && generation == rsiOps.generation) rsi = rsi.copy(cacheStatus = null)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { if (currentRequest() && generation == rsiOps.generation) rsi = rsi.copy(cacheStatus = "本地资料缓存保存失败，当前资料仍可查看") }
            }
        }
    }

    private fun clearSnapshot() {
        val generation = rsiOps.generation
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            snapshotMutex.withLock {
                try {
                    snapshotStore.replace(null)
                    if (generation == rsiOps.generation) rsi = rsi.copy(cacheClearPending = false, cacheStatus = null)
                }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { if (generation == rsiOps.generation) rsi = rsi.copy(cacheClearPending = true, cacheStatus = "本地资料缓存清除失败，请重试") }
            }
        }
    }

    fun retrySnapshotClear() { if (!retired && rsi.cacheClearPending) clearSnapshot() }

    fun performAssetAction(action: RsiAssetAction) {
        val session = rsi.session
        val item = rsi.inventory.firstOrNull { it.id == action.pledgeId }
        if (retired || !session.isLoggedIn || rsi.assetBusy) return
        if (!official.assetActionsAvailable || !rsi.inventoryFresh || item == null || !RsiAssetProtocol.allowed(item, action)) {
            rsi = rsi.copy(assetStatus = "当前物品状态不允许此操作，请先同步机库核对")
            return
        }
        val id = ++rsiOps.assetSequence
        val generation = rsiOps.generation
        val current = { id == rsiOps.assetSequence && generation == rsiOps.generation }
        rsi = rsi.copy(assetBusy = true, assetStatus = "正在提交机库操作")
        rsiOps.asset = scope.launch {
            try {
                val result = official.assetAction(session, action)
                if (!current()) return@launch
                rsi = rsi.copy(assetStatus = result.message, inventoryFresh = false)
                if (result.success) refreshInventory()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (current()) rsi = rsi.copy(assetStatus = "操作结果未确认，请先同步机库核对，避免重复提交", inventoryFresh = false)
            } finally { if (current()) rsi = rsi.copy(assetBusy = false) }
        }
    }

    fun loginScm(email: String, password: String, code: String) {
        if (retired || !services.scm.available) return
        val name = email.trim()
        if (scm.session.email != name || scm.session.isLoggedIn) {
            logoutScm()
            scm = scm.copy(session = ScmClientSession(email = name))
        }
        val session = scm.session
        val id = ++scmOps.authSequence
        val generation = scmOps.generation
        fun current() = id == scmOps.authSequence && generation == scmOps.generation
        scmOps.auth?.cancel()
        scm = scm.copy(busy = true, status = "正在登录 SCM…")
        scmOps.auth = scope.launch {
            try {
                if (!current()) return@launch
                val result = services.scm.login(session, name, password, code)
                if (!current()) return@launch
                when (result) {
                    ScmAccountUnavailable -> scm = scm.copy(status = "SCM 服务未启用")
                    is ScmLoginOutcome.Success -> {
                        scm = ScmAccountState(session = result.session, status = result.message, storageFailure = scm.storageFailure)
                        invalidatePrivacy()
                        invalidateBusinesses()
                        saveCredential(ServiceScope.SCM, ScmSessionCodec.encode(result.session))
                    }
                    is ScmLoginOutcome.NeedEmailCode -> scm = scm.copy(waitingForCode = true, status = result.message)
                    is ScmLoginOutcome.NeedCaptcha -> scm = scm.copy(status = result.message)
                    is ScmLoginOutcome.Failure -> scm = scm.copy(status = result.message)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (current()) scm = scm.copy(status = "SCM 登录失败")
            } finally {
                if (current()) scm = scm.copy(busy = false)
            }
        }
    }
}
