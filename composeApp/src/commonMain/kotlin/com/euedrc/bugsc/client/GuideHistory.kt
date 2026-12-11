package com.euedrc.bugsc.client

import kotlinx.serialization.json.*

internal const val GUIDE_HISTORY_MAX_BYTES = 1024 * 1024
internal const val GUIDE_MESSAGE_MAX_CHARS = 16_384
internal data class GuideMessage(val role: String, val content: String, val source: String? = null, val privateData: Boolean = false, val privateContext: Any? = null)
internal data class GuideConversation(val id: String, val title: String, val messages: List<GuideMessage>)
internal data class GuideHistory(
    val activeId: String,
    val conversations: List<GuideConversation>,
    val baseUrl: String = "https://api.deepseek.com",
    val model: String = "deepseek-chat",
) {
    fun bounded(): GuideHistory {
        require(baseUrl.isNotBlank() && baseUrl.length <= 2048 && model.isNotBlank() && model.length <= 256)
        require(conversations.any { it.id == activeId })
        require(conversations.all { session ->
            session.id.isNotBlank() && session.id.length <= 128 && session.title.isNotBlank() && session.title.length <= 80 &&
                session.messages.all { it.role in setOf("user", "assistant") && it.content.isNotBlank() && it.content.length <= GUIDE_MESSAGE_MAX_CHARS && (it.source == null || it.source.length in 1..128) }
        })
        val ordered = conversations.filter { it.id == activeId } + conversations.filterNot { it.id == activeId }
        var next = copy(conversations = ordered.take(10).map { it.copy(messages = it.messages.takeLast(40)) })
        while (GuideHistoryCodec.encodeUnchecked(next).encodeToByteArray().size > GUIDE_HISTORY_MAX_BYTES) {
            val last = next.conversations.last()
            next = if (next.conversations.size > 1) next.copy(conversations = next.conversations.dropLast(1))
            else next.copy(conversations = listOf(last.copy(messages = last.messages.drop(1))))
        }
        return next
    }
}

/** Ordinary local conversation data. API credentials are deliberately absent from the schema. */
internal object GuideHistoryCodec {
    fun encode(value: GuideHistory): String = encodeUnchecked(value.bounded())
    fun encodeUnchecked(value: GuideHistory): String = buildJsonObject {
        put("version", 1)
        put("active", value.activeId)
        put("baseUrl", value.baseUrl)
        put("model", value.model)
        putJsonArray("conversations") {
            value.conversations.forEach { session -> addJsonObject {
                put("id", session.id); put("title", session.title)
                putJsonArray("messages") { session.messages.forEach { message -> addJsonObject {
                    put("role", message.role); put("content", if (message.privateData) "[账户工具相关内容仅保留于本进程，未写入历史正文]" else message.content)
                    message.source?.let { put("source", it) }
                } } }
            } }
        }
    }.toString()

    fun decode(raw: String): GuideHistory {
        require(raw.length <= GUIDE_HISTORY_MAX_BYTES && raw.encodeToByteArray().size <= GUIDE_HISTORY_MAX_BYTES)
        val root = Json.parseToJsonElement(raw).jsonObject
        require(root["version"]?.jsonPrimitive?.intOrNull == 1)
        fun JsonObject.string(key: String, maximum: Int, allowEmpty: Boolean = false): String {
            val text = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: error("history field")
            require(text.length <= maximum && (allowEmpty || text.isNotBlank()))
            return text
        }
        val sessions = (root["conversations"] as? JsonArray ?: error("history sessions")).also { require(it.size in 1..10) }.map { item ->
            val session = item.jsonObject
            val messages = (session["messages"] as? JsonArray ?: error("history messages")).also { require(it.size <= 40) }.map { rawMessage ->
                val message = rawMessage.jsonObject
                val role = message.string("role", 16)
                require(role in setOf("user", "assistant"))
                val source = if (message["source"] == null) null else message.string("source", 128)
                GuideMessage(role, message.string("content", GUIDE_MESSAGE_MAX_CHARS), source)
            }
            GuideConversation(session.string("id", 128), session.string("title", 80), messages)
        }
        require(sessions.map { it.id }.distinct().size == sessions.size)
        val active = root.string("active", 128)
        require(sessions.any { it.id == active })
        return GuideHistory(active, sessions, root.string("baseUrl", 2048), root.string("model", 256))
    }
}

internal interface GuideStore {
    suspend fun read(): String?
    suspend fun write(text: String)
}
internal expect fun platformGuideStore(): GuideStore

/** Bounds bytes before decoding or accumulating an untrusted local file. */
internal fun readGuideHistory(read: (ByteArray, Int, Int) -> Int): String {
    val data = ByteArray(GUIDE_HISTORY_MAX_BYTES + 1)
    var offset = 0
    while (offset < data.size) {
        val count = read(data, offset, minOf(8192, data.size - offset))
        if (count < 0) break
        check(count > 0 && count <= minOf(8192, data.size - offset))
        offset += count
        check(offset <= GUIDE_HISTORY_MAX_BYTES)
    }
    return data.decodeToString(0, offset, throwOnInvalidSequence = true)
}
