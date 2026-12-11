package com.euedrc.bugsc.client

import com.euedrc.bugsc.scm.ScmClientSession

data class ClientChatConversation(
    val id: Long, val otherUserId: Long, val otherUserName: String, val avatarUrl: String = "",
    val lastMessage: String = "", val lastMessageTime: String = "", val unreadCount: Int = 0,
)
data class ClientChatMessage(
    val id: Long, val fromUserId: Long, val toUserId: Long, val content: String,
    val fromUserName: String = "", val avatarUrl: String = "", val createTime: String = "", val clientMessageId: String = "",
)

/** Explicit provider boundary; no socket, ticket, endpoint or account cookie is inferred. */
interface ClientChatService {
    val available: Boolean
    suspend fun media(session: ScmClientSession, url: String): ByteArray? = null
    suspend fun conversations(session: ScmClientSession): List<ClientChatConversation>
    suspend fun conversation(session: ScmClientSession, otherUserId: Long): ClientChatConversation? = null
    suspend fun history(session: ScmClientSession, otherUserId: Long, beforeId: Long?): List<ClientChatMessage>
    suspend fun markRead(session: ScmClientSession, conversationId: Long)
    /** The provider must deduplicate the same clientMessageId within the sender's account. */
    suspend fun send(session: ScmClientSession, otherUserId: Long, content: String, clientMessageId: String): ClientChatMessage
}
