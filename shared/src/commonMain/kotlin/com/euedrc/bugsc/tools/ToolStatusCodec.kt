package com.euedrc.bugsc.tools

import com.mohamedrejeb.ksoup.html.parser.KsoupHtmlHandler
import com.mohamedrejeb.ksoup.html.parser.KsoupHtmlOptions
import com.mohamedrejeb.ksoup.html.parser.KsoupHtmlParser
import kotlinx.serialization.json.*

enum class ToolServiceLevel(val label: String) { OPERATIONAL("正常"), DEGRADED("降级"), OUTAGE("中断") }
data class ToolStatusSnapshot(
    val platform: ToolServiceLevel,
    val persistentUniverse: ToolServiceLevel,
    val arenaCommander: ToolServiceLevel,
    val updatedAt: Long,
)
object ToolStatusCodec {
    fun parseFeed(xml: String, updatedAt: Long): ToolStatusSnapshot {
        require(xml.length <= 512 * 1024) { "服务状态内容过大" }
        require(updatedAt > 0) { "服务状态时间无效" }
        val feed = StatusFeedDocument()
        KsoupHtmlParser(feed, KsoupHtmlOptions(xmlMode = true, decodeEntities = true)).end(xml)
        require(feed.complete) { "服务状态格式无效" }
        var platform = ToolServiceLevel.OPERATIONAL
        var pu = ToolServiceLevel.OPERATIONAL
        var ac = ToolServiceLevel.OPERATIONAL
        fun worst(old: ToolServiceLevel, new: ToolServiceLevel) = if (new.ordinal > old.ordinal) new else old
        for ((title, description) in feed.items) {
            if (title.contains("[Resolved]", true)) break
            val heading = title.lowercase()
            val detail = description.lowercase()
            val text = "$heading $detail"
            val severity = if (listOf("maintenance", "outage", "offline", "unavailable", "servers down").any(text::contains)) {
                ToolServiceLevel.OUTAGE
            } else ToolServiceLevel.DEGRADED
            val platformIncident = heading.contains("platform") ||
                (!listOf("live service", "persistent universe", "arena commander").any(heading::contains) &&
                    listOf("launcher", "website", "spectrum", "api ").any(detail::contains))
            if (platformIncident) platform = worst(platform, severity)
            if (listOf("persistent universe", "live services", "live service", "joining shards", "player inventories").any(text::contains)) pu = worst(pu, severity)
            if (listOf("arena commander", "ac matchmaking").any(text::contains)) ac = worst(ac, severity)
        }
        return ToolStatusSnapshot(platform, pu, ac, updatedAt)
    }

    fun encode(snapshot: ToolStatusSnapshot): String = buildJsonObject {
        put("platform", snapshot.platform.name)
        put("persistentUniverse", snapshot.persistentUniverse.name)
        put("arenaCommander", snapshot.arenaCommander.name)
        put("updatedAt", snapshot.updatedAt)
    }.toString()

    fun decode(raw: String): ToolStatusSnapshot {
        require(raw.length <= 4096) { "服务状态缓存过大" }
        val json = Json.parseToJsonElement(raw) as? JsonObject ?: error("服务状态缓存格式无效")
        fun level(key: String): ToolServiceLevel {
            val value = json[key] as? JsonPrimitive ?: error("服务状态缓存格式无效")
            require(value.isString) { "服务状态缓存格式无效" }
            return ToolServiceLevel.valueOf(value.content)
        }
        val time = (json["updatedAt"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }
            ?: error("服务状态缓存时间无效")
        return ToolStatusSnapshot(level("platform"), level("persistentUniverse"), level("arenaCommander"), time)
    }
}


/** XML-mode callbacks never resolve external entities, scripts or network resources. */
private class StatusFeedDocument : KsoupHtmlHandler {
    private val stack = mutableListOf<String>()
    private var rssCount = 0
    private var channelCount = 0
    private var closedRoot = false
    private var channelTitle = false
    private var itemTitle: StringBuilder? = null
    private var itemDescription: StringBuilder? = null
    val items = mutableListOf<Pair<String, String>>()
    val complete get() = rssCount == 1 && channelCount == 1 && closedRoot && channelTitle && stack.isEmpty()

    override fun onOpenTag(name: String, attributes: Map<String, String>, isImplied: Boolean) {
        require(!isImplied && stack.size < 64) { "服务状态格式无效" }
        if (stack.isEmpty()) {
            require(name == "rss" && !closedRoot) { "服务状态格式无效" }
            rssCount++
        }
        if (name == "channel" && stack == listOf("rss")) channelCount++
        if (name == "title" && stack == listOf("rss", "channel")) channelTitle = true
        if (name == "item" && stack == listOf("rss", "channel")) {
            itemTitle = StringBuilder()
            itemDescription = StringBuilder()
        }
        stack += name
    }

    override fun onText(text: String) {
        when (stack.lastOrNull()) {
            "title" -> if (stack.size == 4 && stack[2] == "item") itemTitle?.append(text)
            "description" -> if (stack.size == 4 && stack[2] == "item") itemDescription?.append(text)
        }
    }

    override fun onCloseTag(name: String, isImplied: Boolean) {
        // XML-mode Ksoup labels a syntactically self-closed <atom:link/> as implied.
        // Permit those metadata leaves, while keeping structural truncation a failure.
        require(stack.lastOrNull() == name && (!isImplied || name !in structuralTags)) { "服务状态格式无效" }
        if (name == "item" && stack == listOf("rss", "channel", "item")) {
            items += itemTitle.toString() to itemDescription.toString()
            itemTitle = null
            itemDescription = null
        }
        stack.removeLast()
        if (name == "rss" && stack.isEmpty()) closedRoot = true
    }

    private companion object { val structuralTags = setOf("rss", "channel", "item", "title", "description") }
}
