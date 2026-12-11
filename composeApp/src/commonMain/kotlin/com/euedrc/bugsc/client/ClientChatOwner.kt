package com.euedrc.bugsc.client

import androidx.compose.runtime.*
import com.euedrc.bugsc.scm.ScmClientSession
import kotlinx.coroutines.*

internal data class ClientChatState(
    val conversations: List<ClientChatConversation> = emptyList(), val selected: ClientChatConversation? = null,
    val messages: List<ClientChatMessage> = emptyList(), val busy: Boolean = false, val message: String? = null,
    val sendUnconfirmed: Boolean = false, val mayHaveOlder: Boolean = true,
) {
    val unread: Long get() = conversations.sumOf { it.unreadCount.coerceAtLeast(0).toLong() }
}
private object PendingChatSends {
    private data class Entry(val service: ClientChatService, val userId: Long, val peer: Long, val id: String, var text: String, var inFlight: Boolean = false)
    private val entries = mutableListOf<Entry>()
    fun get(service: ClientChatService?, session: ScmClientSession, peer: Long): Pair<String, String>? =
        entries.firstOrNull { it.service === service && it.userId == session.userId && it.peer == peer }?.let { it.id to it.text }
    fun put(service: ClientChatService, session: ScmClientSession, peer: Long, id: String, text: String) {
        entries += Entry(service, session.userId, peer, id, text)
    }
    fun begin(service: ClientChatService?, session: ScmClientSession, peer: Long, id: String): (() -> Unit)? {
        val entry = entries.firstOrNull { it.service === service && it.userId == session.userId && it.peer == peer } ?: return null
        if (entry.id != id || entry.inFlight) return null
        entry.inFlight = true
        return { entry.inFlight = false }
    }
    fun clear(service: ClientChatService?, session: ScmClientSession, peer: Long, expectedId: String) { entries.removeAll { it.service === service && it.userId == session.userId && it.peer == peer && it.id == expectedId } }
    fun clearAccount(service: ClientChatService?, session: ScmClientSession) { entries.filter { it.service === service && it.userId == session.userId }.forEach { it.text = "" } }
}
internal fun clearClientChatMemory(service: ClientChatService?, session: ScmClientSession) = PendingChatSends.clearAccount(service, session)
internal class ClientChatOwner(
    private val scope: CoroutineScope, private val service: ClientChatService?, private val session: ScmClientSession,
    private val nextId: () -> String = ::platformNewDeviceId,
) {
    var state by mutableStateOf(ClientChatState()); private set
    var input by mutableStateOf("")
    private var generation = 0L
    private var alive = true
    private val unregister = ClientBusinessOwners.register(service, ::dispose)
    private var job: Job? = null
    private var pendingSend: Pair<String, String>? = null
    private val enabled get() = alive && service?.available == true && session.isLoggedIn && session.userId > 0 && ClientBusinessOwners.isAllowed(service, session)
    private fun current(id: Long) = enabled && generation == id
    private fun request(sending: Boolean = false, completion: (() -> Unit)? = null, action: suspend (Long) -> Unit) {
        if (!enabled || state.busy) return
        val id = ++generation
        state = state.copy(busy = true, message = null)
        job = scope.launch {
            try { action(id) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { if (current(id)) state = state.copy(message = if (sending) "发送结果未确认，请先读取最新消息核对，勿重复发送" else "消息读取失败，请重试", sendUnconfirmed = sending || state.sendUnconfirmed) }
            finally { if (current(id)) state = state.copy(busy = false) }
        }
        completion?.let { finish -> job!!.invokeOnCompletion { finish() } }
    }
    fun refresh() = request { id ->
        val rows = service!!.conversations(session)
        require(rows.all { it.id > 0 && it.otherUserId > 0 && it.otherUserId != session.userId && it.unreadCount >= 0 })
        if (current(id)) state = state.copy(conversations = rows.distinctBy { it.id })
    }
    fun open(conversation: ClientChatConversation) {
        if (!enabled || state.busy || conversation.id <= 0 || conversation.otherUserId <= 0 || conversation.otherUserId == session.userId) return
        pendingSend = PendingChatSends.get(service, session, conversation.otherUserId)
        input = pendingSend?.second.orEmpty()
        state = state.copy(selected = conversation, messages = emptyList(), sendUnconfirmed = pendingSend != null, mayHaveOlder = true)
        load()
    }
    fun openPeer(otherUserId: Long) = request { id ->
        require(otherUserId > 0 && otherUserId != session.userId)
        val conversation = service!!.conversation(session, otherUserId)
        require(conversation == null || conversation.otherUserId == otherUserId)
        if (current(id)) {
            if (conversation == null) state = state.copy(message = "当前服务无法创建该会话")
            else { state = state.copy(busy = false); open(conversation) }
        }
    }
    fun load(older: Boolean = false) = request { id ->
        val selected = state.selected ?: return@request
        val before = if (older) state.messages.minOfOrNull { it.id } else null
        val rows = service!!.history(session, selected.otherUserId, before)
        require(rows.all { it.id > 0 && ((it.fromUserId == session.userId && it.toUserId == selected.otherUserId) || (it.fromUserId == selected.otherUserId && it.toUserId == session.userId)) })
        if (!current(id)) return@request
        val all = ((if (older) state.messages else emptyList()) + rows).distinctBy { it.id }.sortedBy { it.id }
        val resolved = pendingSend?.let { pending -> all.any { it.clientMessageId == pending.first && it.fromUserId == session.userId && (pending.second.isEmpty() || it.content == pending.second) } } == true
        state = state.copy(messages = all, sendUnconfirmed = state.sendUnconfirmed && !resolved, mayHaveOlder = rows.size >= 30)
        if (resolved) {
            val pending = pendingSend!!
            PendingChatSends.clear(service, session, selected.otherUserId, pending.first)
            pendingSend = null
            if (input.trim() == pending.second) input = ""
        }
        service.markRead(session, selected.id)
        if (current(id)) state = state.copy(conversations = state.conversations.map { if (it.id == selected.id) it.copy(unreadCount = 0) else it })
    }
    fun send() {
        if (!enabled || state.busy || state.sendUnconfirmed) return
        val selected = state.selected ?: return
        PendingChatSends.get(service, session, selected.otherUserId)?.let {
            pendingSend = it
            state = state.copy(sendUnconfirmed = true, message = "该会话有发送结果未确认的消息，请先读取最新消息核对")
            return
        }
        val content = input.trim().takeIf { it.isNotEmpty() && it.length <= 2000 } ?: return
        val clientId = nextId().takeIf { it.isNotBlank() } ?: return
        pendingSend = clientId to content
        PendingChatSends.put(service!!, session, selected.otherUserId, clientId, content)
        sendPending(selected, clientId, content)
    }
    fun retryUnconfirmed() {
        if (!enabled || state.busy || !state.sendUnconfirmed) return
        val selected = state.selected ?: return
        val pending = pendingSend ?: return
        if (pending.second.isEmpty()) { state = state.copy(message = "退出前消息结果未确认，请读取最新消息核对；不会自动重发"); return }
        sendPending(selected, pending.first, pending.second)
    }
    private fun sendPending(selected: ClientChatConversation, clientId: String, content: String) {
        val completed = PendingChatSends.begin(service, session, selected.otherUserId, clientId) ?: return
        request(sending = true, completion = completed) { id ->
            val receipt = service!!.send(session, selected.otherUserId, content, clientId)
            require(receipt.id > 0 && receipt.fromUserId == session.userId && receipt.toUserId == selected.otherUserId && receipt.clientMessageId == clientId && receipt.content == content)
            require(state.messages.none { it.id == receipt.id && it != receipt })
            if (current(id)) {
                state = state.copy(messages = (state.messages + receipt).distinctBy { it.id }.sortedBy { it.id }, message = "消息已发送", sendUnconfirmed = false)
                PendingChatSends.clear(service, session, selected.otherUserId, clientId); pendingSend = null
                if (input.trim() == content) input = ""
            }
        }
    }
    fun back() { if (!state.busy) { generation++; pendingSend = null; input = ""; state = state.copy(selected = null, messages = emptyList(), sendUnconfirmed = false, message = null) } }
    fun dispose() { alive = false; unregister(); generation++; job?.cancel(); input = ""; pendingSend = null; state = ClientChatState() }
}
