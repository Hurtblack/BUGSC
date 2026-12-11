package com.euedrc.bugsc.auth

import com.mohamedrejeb.ksoup.html.parser.KsoupHtmlHandler
import com.mohamedrejeb.ksoup.html.parser.KsoupHtmlOptions
import com.mohamedrejeb.ksoup.html.parser.KsoupHtmlParser
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable
data class RsiCitizenProfile(
    val displayName: String = "",
    val handle: String = "",
    val avatarUrl: String = "",
    val referralCode: String = "",
    val enlistedAt: String = "",
    val location: String = "",
    val fluency: String = "",
)

/** Only normalizes source media; it never generates a profile or a guessed avatar. */
fun normalizeRsiMediaUrl(raw: String): String {
    if (raw.any { it.isISOControl() || it.isWhitespace() || it == '\\' }) return ""
    val target = when {
        raw.startsWith("//") -> "https:$raw"
        raw.startsWith('/') -> "https://robertsspaceindustries.com$raw"
        else -> raw
    }
    val match = Regex("""^https://(robertsspaceindustries\.com|media\.robertsspaceindustries\.com)(?::443)?(?=/|\?|#|$)""", RegexOption.IGNORE_CASE).find(target)
        ?: return ""
    if (target.substring(match.value.length).startsWith('@')) return ""
    return target
}

object RsiCitizenProfileParser {
    fun parseAccount(text: String): RsiCitizenProfile = try {
        val account = Json.parseToJsonElement(text).jsonObject["data"]?.jsonObject?.get("account")?.jsonObject
            ?: throw IllegalArgumentException()
        fun field(name: String): String {
            val value = account[name] ?: return ""
            if (value is JsonNull) return ""
            require(value is JsonPrimitive && value.isString)
            return value.content.trim()
        }
        if (account["isAnonymous"] != null) {
            val anonymous = account.getValue("isAnonymous") as? JsonPrimitive ?: throw IllegalArgumentException()
            require(!anonymous.isString && anonymous.booleanOrNull == false)
        }
        RsiCitizenProfile(field("displayname"), field("nickname"), normalizeRsiMediaUrl(field("avatar")), field("referral_code"))
    } catch (_: Exception) {
        throw IllegalArgumentException("RSI 资料响应无效")
    }

    fun parseCitizen(html: String): RsiCitizenProfile {
        require(html.firstOrNull { !it.isWhitespace() && it != '\uFEFF' } == '<') { "RSI 公民资料响应无效" }
        val reader = CitizenDocument()
        try { KsoupHtmlParser(reader, KsoupHtmlOptions(decodeEntities = true)).end(html) }
        catch (_: Exception) { throw IllegalArgumentException("RSI 公民资料响应无效") }
        require(!reader.denied) { "RSI 公民资料来源拒绝访问" }
        return RsiCitizenProfile(avatarUrl = reader.avatar, enlistedAt = reader.values["enlisted"].orEmpty(),
            location = reader.values["location"].orEmpty(), fluency = reader.values["fluency"].orEmpty())
    }

    fun merge(account: RsiCitizenProfile, citizen: RsiCitizenProfile) = account.copy(
        avatarUrl = account.avatarUrl.ifBlank { citizen.avatarUrl },
        enlistedAt = citizen.enlistedAt, location = citizen.location, fluency = citizen.fluency,
    )
}

private class CitizenDocument : KsoupHtmlHandler {
    private data class Element(val name: String, val inactive: Boolean, val left: Boolean,
        val capture: StringBuilder? = null, val kind: String? = null)
    private val stack = mutableListOf<Element>()
    private var pending = ""
    val values = mutableMapOf<String, String>()
    var avatar = ""
    var denied = false
    private val inactive = setOf("script", "style", "template", "noscript", "textarea", "iframe", "xmp", "svg", "math")

    override fun onOpenTag(name: String, attributes: Map<String, String>, isImplied: Boolean) {
        val parent = stack.lastOrNull()
        val hidden = parent?.inactive == true || name in inactive
        if (parent?.inactive != true && attributes["data-sub-category"].equals("denied", true)) denied = true
        val classes = attributes["class"].orEmpty().split(Regex("\\s+"))
        val left = parent?.left == true || "left-col" in classes
        if (!hidden && left && name == "img" && avatar.isBlank()) {
            avatar = listOfNotNull(attributes["src"], attributes["data-src"]).firstNotNullOfOrNull {
                normalizeRsiMediaUrl(it).takeIf(String::isNotBlank)
            }.orEmpty()
        }
        val kind = if (hidden) null else when {
            name == "title" -> "document-title"
            "label" in classes -> "label"
            "value" in classes -> "value"
            else -> parent?.kind
        }
        val capture = if (kind == null) null else if (kind == parent?.kind) parent?.capture else StringBuilder()
        if (name == "br") capture?.append(' ')
        stack += Element(name, hidden, left, capture, kind)
    }

    override fun onText(text: String) { stack.lastOrNull()?.takeIf { !it.inactive }?.capture?.append(text) }

    override fun onCloseTag(name: String, isImplied: Boolean) {
        val current = stack.lastOrNull() ?: return
        if (current.name != name) return
        stack.removeLast()
        if (current.capture != null && current.capture !== stack.lastOrNull()?.capture) {
            val text = current.capture.toString().replace(Regex("\\s+"), " ").trim()
            when (current.kind) {
                "label" -> pending = text.lowercase()
                "value" -> {
                    if (pending in setOf("enlisted", "location", "fluency") && pending !in values) values[pending] = text
                    pending = ""
                }
                "document-title" -> if (text.startsWith("Access denied", true)) denied = true
            }
        }
    }
}
