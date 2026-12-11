package com.euedrc.bugsc.client

import com.euedrc.bugsc.scm.ScmClientSession
import kotlinx.coroutines.*
import kotlin.test.*

class ClientChatOwnerTest {
    private val session = ScmClientSession(accessToken = "fixture", userId = 7)
    private val conversation = ClientChatConversation(1, 8, "Fixture", unreadCount = 3)
    private open class Fake : ClientChatService {
        override val available = true
        var writes = 0; var reads = 0
        override suspend fun conversations(session: ScmClientSession) = listOf(ClientChatConversation(1, 8, "Fixture", unreadCount = 3))
        override suspend fun history(session: ScmClientSession, otherUserId: Long, beforeId: Long?) = emptyList<ClientChatMessage>()
        override suspend fun markRead(session: ScmClientSession, conversationId: Long) { reads++ }
        override suspend fun send(session: ScmClientSession, otherUserId: Long, content: String, clientMessageId: String): ClientChatMessage {
            writes++; return ClientChatMessage(1, session.userId, otherUserId, content, clientMessageId = clientMessageId)
        }
    }
    @Test fun viewingInboxDoesNotMarkAnythingReadOrSend() = runBlocking {
        val service = Fake(); val owner = ClientChatOwner(this, service, session) { "id-1" }
        owner.refresh(); yield(); assertEquals(3, owner.state.unread)
        assertEquals(0, service.reads); assertEquals(0, service.writes)
        owner.open(conversation); yield(); assertEquals(1, service.reads)
    }
    @Test fun sendRequiresExplicitActionAndPreservesActualReceipt() = runBlocking {
        val service = Fake(); val owner = ClientChatOwner(this, service, session) { "id-1" }
        owner.open(conversation); yield(); owner.input = "  hello  "
        assertEquals(0, service.writes)
        owner.send(); owner.send(); yield()
        assertEquals(1, service.writes)
        assertEquals("hello", owner.state.messages.single().content)
        assertEquals("id-1", owner.state.messages.single().clientMessageId)
        assertEquals("", owner.input)
    }
    @Test fun unknownSendIsNotAutomaticallyRetriedAndRetainsDraft() = runBlocking {
        val service = object : Fake() {
            override suspend fun send(session: ScmClientSession, otherUserId: Long, content: String, clientMessageId: String): ClientChatMessage { writes++; error("secret untrusted provider text") }
        }
        val owner = ClientChatOwner(this, service, session) { "id-1" }
        owner.open(conversation); yield(); owner.input = "hello"; owner.send(); yield(); owner.send(); yield()
        assertEquals(1, service.writes); assertEquals("hello", owner.input)
        assertTrue(owner.state.sendUnconfirmed)
        assertFalse(owner.state.message.orEmpty().contains("secret"))
    }
    @Test fun disposedPageCannotPublishLateHistoryOrSendAfterLogout() = runBlocking {
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val service = object : Fake() {
            override suspend fun history(session: ScmClientSession, otherUserId: Long, beforeId: Long?): List<ClientChatMessage> {
                started.complete(Unit); withContext(NonCancellable) { release.await() }
                return listOf(ClientChatMessage(2, 8, 7, "late"))
            }
        }
        val owner = ClientChatOwner(this, service, session) { "id-1" }
        owner.open(conversation); started.await(); owner.dispose(); release.complete(Unit); yield()
        owner.input = "ignored"; owner.send(); yield()
        assertTrue(owner.state.messages.isEmpty()); assertEquals(0, service.writes)
    }
    @Test fun anotherOwnerRetainsUnconfirmedIdAcrossTokenRefreshAndDoesNotRetryInflight() = runBlocking {
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val ids = mutableListOf<String>()
        val service = object : Fake() {
            override suspend fun send(session: ScmClientSession, otherUserId: Long, content: String, clientMessageId: String): ClientChatMessage {
                writes++; ids += clientMessageId; started.complete(Unit); release.await(); error("unknown")
            }
        }
        val first = ClientChatOwner(this, service, session) { "id-original" }
        first.open(conversation); yield(); first.input = "pending"; first.send(); started.await()
        val second = ClientChatOwner(this, service, session.copy(accessToken = "renewed")) { "must-not-create" }
        second.open(conversation); yield(); second.retryUnconfirmed(); yield()
        assertEquals(listOf("id-original"), ids)
        release.complete(Unit); yield()
        assertTrue(second.state.sendUnconfirmed)
        assertEquals("pending", second.input)
    }
    @Test fun anOldHistoryResponseCannotClearAnotherOwnersNewMessageId() = runBlocking {
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        var reads = 0
        val original = ClientChatMessage(1, 7, 8, "first", clientMessageId = "id-first")
        val service = object : Fake() {
            override suspend fun history(session: ScmClientSession, otherUserId: Long, beforeId: Long?): List<ClientChatMessage> {
                reads++
                if (reads == 2) { entered.complete(Unit); withContext(NonCancellable) { release.await() } }
                return if (reads == 1) emptyList() else listOf(original)
            }
            override suspend fun send(session: ScmClientSession, otherUserId: Long, content: String, clientMessageId: String): ClientChatMessage { writes++; error("uncertain") }
        }
        val first = ClientChatOwner(this, service, session) { "id-first" }
        val stale = ClientChatOwner(this, service, session) { "unused" }
        val fresh = ClientChatOwner(this, service, session) { "id-second" }
        val reopened = ClientChatOwner(this, service, session) { "must-not-send" }
        try {
            first.open(conversation); yield(); first.input = "first"; first.send(); yield()
            stale.open(conversation); withTimeout(5000) { entered.await() }
            fresh.open(conversation); yield(); fresh.input = "second"; fresh.send(); yield()
            release.complete(Unit); yield()
            reopened.open(conversation); yield()
            assertTrue(reopened.state.sendUnconfirmed)
            assertEquals("second", reopened.input)
            reopened.send(); yield(); assertEquals(2, service.writes)
        } finally { release.complete(Unit); first.dispose(); stale.dispose(); fresh.dispose(); reopened.dispose() }
    }
}
