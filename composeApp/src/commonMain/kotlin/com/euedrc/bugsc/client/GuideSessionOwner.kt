package com.euedrc.bugsc.client

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.euedrc.bugsc.agent.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*

internal val LocalGuideOwner = staticCompositionLocalOf<GuideSessionOwner?> { null }
internal data class GuideToolResult(val text: String, val source: String = "本地打包数据", val found: Boolean = true, val privateData: Boolean = false)
internal fun interface GuideLocalTools { suspend fun search(name: String, term: String): GuideToolResult }

/** One process-owned session retains conversation/configuration across hosts; no account sessions. */
internal class GuideSessionOwner(
    private val scope: CoroutineScope,
    private val store: GuideStore = platformGuideStore(),
    private val request: suspend (MobiGuideSettings, String) -> HttpResult = { settings, body ->
        platformPostJson(MobiGuideProtocol.endpoint(settings), settings.apiKey, body)
    },
    private val tools: GuideLocalTools = PackagedGuideTools(),
    private val newId: () -> String = ::platformNewDeviceId,
) {
    private var history by mutableStateOf(freshHistory())
    var input by mutableStateOf("")
    var selectedLocalTool by mutableStateOf("search_ship")
    var messageScrollIndex: Int = 0
        private set
    var messageScrollOffset: Int = 0
        private set
    private var apiKeyValue by mutableStateOf("")
    var apiKey: String
        get() = apiKeyValue
        set(value) { if (value != apiKeyValue) { resetAccountSharing(); apiKeyValue = value } }
    private var baseUrlValue by mutableStateOf("https://api.deepseek.com")
    var baseUrl: String
        get() = baseUrlValue
        set(value) { if (value != baseUrlValue) { resetAccountSharing(); baseUrlValue = value } }
    private var modelValue by mutableStateOf("deepseek-chat")
    var model: String
        get() = modelValue
        set(value) { if (value != modelValue) { resetAccountSharing(); modelValue = value } }
    var busy by mutableStateOf(false)
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var storageError by mutableStateOf<String?>(null)
        private set
    val messages get() = history.conversations.first { it.id == history.activeId }.messages
    val conversations get() = history.conversations
    val activeConversationId get() = history.activeId
    private var readable = false
    private var generation = 0L
    private var revision = 0L
    private var pending: Job? = null
    private var currentPage: GuidePageLease? = null
    private val storageWrites = Mutex()
    private var configuredServices: ClientOnlineServices? = null
    private var configuredAccounts: AccountSessionOwner? = null
    private var business: GuideBusinessTools? = null
    private var unregisterBusiness: List<() -> Unit> = emptyList()
    private var unregisterPrivacy: () -> Unit = {}
    private var consentPrivacyGeneration = -1L
    private var sharingRequested by mutableStateOf(false)
    private var consentScm = com.euedrc.bugsc.scm.ScmClientSession()
    private var consentRsi = com.euedrc.bugsc.auth.RsiSession()
    private var consentEndpoint = ""
    private var consentModel = ""
    private var consentKey = ""
    private var consentContext: Any = Any()
    val accountSharingAllowed: Boolean get() = sharingRequested && configuredAccounts?.let {
        it.privacyGeneration == consentPrivacyGeneration && it.scm.session == consentScm && it.rsi.session == consentRsi && baseUrl.trim() == consentEndpoint && model.trim() == consentModel && apiKey == consentKey
    } == true
    var pendingProposal by mutableStateOf<GuideProposal?>(null); private set
    private var proposalCoordinator: GuideProposalCoordinator? = null

    fun configure(services: ClientOnlineServices, accounts: AccountSessionOwner) {
        if (configuredServices === services && configuredAccounts === accounts) return
        cancel(); resetAccountSharing(); unregisterBusiness.forEach { it() }; unregisterPrivacy()
        configuredServices = services; configuredAccounts = accounts
        business = GuideBusinessTools(services, { accounts.scm.session }, tools, { accountSharingAllowed }, GuideUtilityTools { accounts.rsi })
        registerBusinessInvalidation(services)
        unregisterPrivacy = accounts.onPrivacyInvalidation { cancel(); resetAccountSharing() }
    }
    private fun registerBusinessInvalidation(services: ClientOnlineServices) {
        unregisterBusiness.forEach { it() }
        unregisterBusiness = listOf(services.market, services.warehouse, services.transactions, services.scm.workflows).map {
            ClientBusinessOwners.register(it) { cancel(); resetAccountSharing(); registerBusinessInvalidation(services) }
        }
    }
    fun setAccountSharing(allowed: Boolean) {
        if (busy) return
        resetAccountSharing()
        if (allowed && configuredAccounts != null) {
            consentScm = configuredAccounts!!.scm.session; consentRsi = configuredAccounts!!.rsi.session
            consentPrivacyGeneration = configuredAccounts!!.privacyGeneration
            consentEndpoint = baseUrl.trim(); consentModel = model.trim(); consentKey = apiKey
            sharingRequested = true
        }
    }
    private fun resetAccountSharing() {
        sharingRequested = false; consentKey = ""; consentContext = Any()
        clearProposal()
    }
    private fun clearProposal() { pendingProposal = null; proposalCoordinator?.close(); proposalCoordinator = null }
    /** User dismissal ends the entire round's permission, including prepared business tickets. */
    fun dismissProposal() { resetAccountSharing() }
    fun proposalReviewCoordinator(): GuideProposalCoordinator? {
        if (!accountSharingAllowed || pendingProposal == null) return null
        val services = configuredServices ?: return null
        val accounts = configuredAccounts ?: return null
        proposalCoordinator?.close()
        return GuideProposalCoordinator(scope, services) { accounts.scm.session }.also { proposalCoordinator = it }
    }
    fun recordActionOutcome(outcome: GuideActionOutcome) {
        if (pendingProposal == null || !accountSharingAllowed) return
        val text = when (outcome) { is GuideActionOutcome.Confirmed -> outcome.text; is GuideActionOutcome.Rejected -> outcome.text; is GuideActionOutcome.Unknown -> outcome.text }
        append(GuideMessage("assistant", text, "实际业务操作回执", true))
        pendingProposal = null
        resetAccountSharing()
        scope.launch { saveHistory() }
    }
    val initialization = scope.launch { loadHistory() }

    private fun freshHistory(): GuideHistory {
        val id = newId()
        return GuideHistory(id, listOf(GuideConversation(id, "新会话", emptyList())))
    }

    private suspend fun loadHistory() {
        loading = true
        try {
            val restored = withContext(Dispatchers.Default) { store.read()?.let(GuideHistoryCodec::decode) }
            currentCoroutineContext().ensureActive()
            if (restored != null) {
                history = restored
                baseUrl = restored.baseUrl
                model = restored.model
            }
            readable = true
            storageError = null
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { storageError = "历史读取失败，请重试；原存档未被覆盖" }
        finally { loading = false }
    }

    private fun updateHistory(next: GuideHistory) {
        history = next.bounded()
        revision++
    }

    private fun append(raw: GuideMessage) {
        val message = if (raw.privateData) raw.copy(privateContext = consentContext) else raw
        require(message.content.isNotBlank() && message.content.length <= GUIDE_MESSAGE_MAX_CHARS)
        updateHistory(history.copy(conversations = history.conversations.map { session ->
            if (session.id != history.activeId) session else session.copy(
                title = if (session.messages.isEmpty() && message.role == "user") if (message.privateData) "账户工具会话" else message.content.lineSequence().first().take(48) else session.title,
                messages = session.messages + message,
            )
        }))
    }

    /** Writes stay serialized beyond cancellation; a newer queued snapshot wins last. */
    private suspend fun saveHistory() {
        if (!readable) return
        val snapshot = history
        val snapshotRevision = revision
        try {
            storageWrites.withLock {
                currentCoroutineContext().ensureActive()
                if (snapshotRevision != revision) return@withLock
                withContext(NonCancellable + Dispatchers.Default) { store.write(GuideHistoryCodec.encode(snapshot)) }
            }
            currentCoroutineContext().ensureActive()
            if (snapshotRevision == revision) storageError = null
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { if (snapshotRevision == revision) storageError = "历史保存失败，当前内容仅保留在本次会话；可重试保存" }
    }

    fun retryStorage(): Job? {
        if (loading || busy) return null
        return scope.launch { if (!readable) loadHistory() else saveHistory() }
    }

    fun saveSettings(): Job? {
        if (loading || busy || !readable) return null
        if (baseUrl.isBlank() || baseUrl.length > 2048 || model.isBlank() || model.length > 256) {
            error = "请填写有效的模型地址和名称"
            return null
        }
        updateHistory(history.copy(baseUrl = baseUrl.trim(), model = model.trim()))
        error = null
        return scope.launch { saveHistory() }
    }

    fun newConversation(): Job? {
        if (loading || busy || !readable) return null
        error = null
        input = ""
        resetAccountSharing()
        dismissProposal()
        if (messages.isNotEmpty()) {
            val id = newId()
            updateHistory(history.copy(activeId = id, conversations = listOf(GuideConversation(id, "新会话", emptyList())) + history.conversations))
        }
        return scope.launch { saveHistory() }
    }

    fun restore(id: String): Job? {
        if (loading || busy || !readable || history.conversations.none { it.id == id }) return null
        resetAccountSharing()
        dismissProposal()
        updateHistory(history.copy(activeId = id))
        input = ""
        error = null
        return scope.launch { saveHistory() }
    }

    fun cancel() {
        dismissProposal()
        generation++
        pending?.cancel()
        pending = null
        busy = false
        error = null
    }

    fun enterPage(): GuidePageLease {
        // A replacement may enter before the old host's disposal callback arrives.
        if (currentPage != null) cancel()
        return GuidePageLease().also { currentPage = it }
    }

    fun leavePage(page: GuidePageLease) = leavePage(page, messageScrollIndex, messageScrollOffset)

    fun leavePage(page: GuidePageLease, scrollIndex: Int, scrollOffset: Int) {
        if (currentPage !== page) return
        require(scrollIndex >= 0 && scrollOffset >= 0)
        messageScrollIndex = scrollIndex
        messageScrollOffset = scrollOffset
        currentPage = null
        cancel()
        resetAccountSharing()
    }

    private fun launchRound(question: String, action: suspend () -> Unit): Job? {
        if (loading || busy || !readable) return null
        val trimmed = question.trim()
        if (trimmed.isBlank() || trimmed.length > 8192) { error = "请输入1至8192字符的问题"; return null }
        busy = true
        error = null
        generation++
        val current = generation
        clearProposal()
        append(GuideMessage("user", trimmed, privateData = accountSharingAllowed))
        input = ""
        return scope.launch {
            try {
                saveHistory()
                action()
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: GuideFailure) { if (generation == current) error = failure.safeMessage }
            catch (_: Exception) { if (generation == current) error = "请求失败，请检查网络或配置后重试" }
            finally {
                if (generation == current) {
                    busy = false
                    pending = null
                    if (pendingProposal == null) resetAccountSharing()
                }
            }
        }.also { pending = it }
    }

    fun searchLocal(name: String, term: String = input): Job? {
        if (name !in MobiGuideProtocol.localTools) { error = "当前工具不可用"; return null }
        if (term.trim().length > 512) { error = "本地查询关键词不能超过512字符"; return null }
        return launchRound(term) {
            val result = localResult(name, term.trim())
            currentCoroutineContext().ensureActive()
            append(GuideMessage("assistant", result.text, result.source))
            saveHistory()
        }
    }

    fun send(question: String = input): Job? {
        if (apiKey.isBlank() || apiKey.length > 8192 || baseUrl.isBlank() || baseUrl.length > 2048 || model.isBlank() || model.length > 256) {
            error = "请先填写模型地址、名称和API Key，或使用下方本地查询"
            return null
        }
        val settings = MobiGuideSettings(apiKey, baseUrl.trim(), model.trim())
        // Configuration can be edited without saving, but a sent request retains its exact snapshot.
        return launchRound(question) {
            val completed = withTimeoutOrNull(120_000) {
                modelRound(settings)
                true
            } ?: false
            if (!completed) throw GuideFailure("本轮请求超时，请重试")
        }
    }

    private suspend fun localResult(name: String, term: String): GuideToolResult {
        if (name !in MobiGuideProtocol.localTools) return GuideToolResult("当前工具未接入，未执行任何操作", "工具不可用", false)
        return try {
            tools.search(name, term).also {
                currentCoroutineContext().ensureActive()
                check(it.text.isNotBlank() && it.text.length <= 12_000 && it.source.length in 1..128)
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { GuideToolResult("本地资料读取失败，请重试；未获得可靠结果", "本地资料读取失败", false) }
    }

    private suspend fun modelRound(settings: MobiGuideSettings) {
        val runtime = business
        val definitions = runtime?.definitions ?: MobiGuideProtocol.localDefinitions
        val accounts = configuredAccounts
        val roundScm = accounts?.scm?.session
        val roundRsi = accounts?.rsi?.session
        val sharedAccounts = accountSharingAllowed
        fun checkAccountBoundary() {
            if (sharedAccounts && (!accountSharingAllowed || accounts?.scm?.session != roundScm || accounts?.rsi?.session != roundRsi)) throw CancellationException("Guide consent changed")
        }
        var privateRound = sharedAccounts
        val wire = messages.takeLast(20).map { message -> buildJsonObject {
            put("role", message.role)
            val content = if (message.privateData && (!accountSharingAllowed || message.privateContext !== consentContext)) "[旧账户工具内容未向本次模型提供，请重新查询]" else message.content
            put("content", if (message.source != null) "来源：${message.source}\n$content" else content)
        } }.toMutableList()
        val seen = mutableSetOf<Pair<String, String>>()
        repeat(4) {
            checkAccountBoundary()
            val body = MobiGuideProtocol.toolRequestBody(settings, wire, definitions)
            if (body.encodeToByteArray().size > GUIDE_HISTORY_MAX_BYTES) throw GuideFailure("本轮上下文过长，请新建会话后重试")
            val response = request(settings, body)
            currentCoroutineContext().ensureActive()
            if (response.status !in 200..299) throw GuideFailure("模型请求失败（HTTP ${response.status}），请重试")
            val reply = try { withContext(Dispatchers.Default) { MobiGuideProtocol.toolResponse(response.body, definitions) } }
            catch (_: IllegalArgumentException) { throw GuideFailure("模型响应无效或超过限制，请重试") }
            currentCoroutineContext().ensureActive()
            checkAccountBoundary()
            if (reply.calls.isEmpty()) {
                append(GuideMessage("assistant", reply.content, privateData = privateRound))
                saveHistory()
                return
            }
            wire += buildJsonObject {
                put("role", "assistant")
                put("content", reply.content)
                putJsonArray("tool_calls") { reply.calls.forEach { call -> addJsonObject {
                    put("id", call.id); put("type", "function")
                    putJsonObject("function") { put("name", call.name); put("arguments", call.arguments) }
                } } }
            }
            for (call in reply.calls) {
                checkAccountBoundary()
                if (!seen.add(call.name to call.arguments)) throw GuideFailure("模型重复查询，已停止；可查看本地工具结果后重试")
                val execution = if (runtime == null) GuideToolExecution.Data(localResult(call.name, call.term)) else runtime.execute(call.name, call.values)
                currentCoroutineContext().ensureActive()
                checkAccountBoundary()
                if (execution is GuideToolExecution.Proposal) {
                    pendingProposal = execution.proposal
                    append(GuideMessage("assistant", "已生成待确认草稿：${execution.proposal.title}。尚未提交；请查看完整预览，再单独确认。", "业务待确认草稿", true))
                    saveHistory()
                    return
                }
                val result = (execution as GuideToolExecution.Data).result
                privateRound = privateRound || result.privateData
                append(GuideMessage("assistant", result.text, result.source, privateRound))
                saveHistory()
                wire += buildJsonObject {
                    put("role", "tool"); put("tool_call_id", call.id)
                    put("content", buildJsonObject {
                        put("source", result.source); put("found", result.found); put("result", result.text)
                    }.toString())
                }
            }
        }
        throw GuideFailure("已达到本轮工具查询上限；可查看本地结果后缩小问题范围")
    }
}

private class GuideFailure(val safeMessage: String) : Exception(safeMessage)
