package com.euedrc.bugsc.auth

import com.mohamedrejeb.ksoup.html.parser.KsoupHtmlHandler
import com.mohamedrejeb.ksoup.html.parser.KsoupHtmlOptions
import com.mohamedrejeb.ksoup.html.parser.KsoupHtmlParser
import kotlinx.serialization.json.*

/** Temporary operation input; deliberately not serializable and never printable as credentials. */
sealed class RsiAssetAction {
    abstract val pledgeId: String
    data class Reclaim(override val pledgeId: String, val currentPassword: String) : RsiAssetAction() {
        override fun toString() = "RsiAssetAction.Reclaim([redacted])"
    }
    data class Gift(override val pledgeId: String, val currentPassword: String, val email: String, val name: String) : RsiAssetAction() {
        override fun toString() = "RsiAssetAction.Gift([redacted])"
    }
    data class CancelGift(override val pledgeId: String) : RsiAssetAction() {
        override fun toString() = "RsiAssetAction.CancelGift([redacted])"
    }
}

class RsiAssetRequest(val url: String, val body: String) {
    override fun toString() = "RsiAssetRequest([redacted])"
}

data class RsiAssetResult(val success: Boolean, val code: String, val message: String)

object RsiAssetProtocol {
    private fun validate(action: RsiAssetAction) {
        require(action.pledgeId.isNotBlank() && action.pledgeId.length <= 256 && action.pledgeId.none(Char::isISOControl)) { "物品 ID 无效" }
        when (action) {
            is RsiAssetAction.Reclaim -> require(action.currentPassword.isNotBlank()) { "请输入 RSI 当前密码" }
            is RsiAssetAction.Gift -> {
                require(action.currentPassword.isNotBlank()) { "请输入 RSI 当前密码" }
                require(action.email.isNotBlank() && action.email.length <= 320 && action.email.none { it.isWhitespace() || it.isISOControl() } &&
                    action.email.count { it == '@' } == 1 && !action.email.startsWith('@') && !action.email.endsWith('@')) { "请输入有效目标邮箱" }
                require(action.name.isNotBlank()) { "请输入目标称呼" }
            }
            is RsiAssetAction.CancelGift -> Unit
        }
    }

    fun request(action: RsiAssetAction): RsiAssetRequest {
        validate(action)
        val endpoint = when (action) {
            is RsiAssetAction.Reclaim -> "reclaimPledge"
            is RsiAssetAction.Gift -> "giftPledge"
            is RsiAssetAction.CancelGift -> "cancelGift"
        }
        val body = buildJsonObject {
            put("pledge_id", action.pledgeId)
            when (action) {
                is RsiAssetAction.Reclaim -> put("current_password", action.currentPassword)
                is RsiAssetAction.Gift -> {
                    put("current_password", action.currentPassword)
                    put("email", action.email)
                    put("name", action.name)
                }
                is RsiAssetAction.CancelGift -> Unit
            }
        }.toString()
        return RsiAssetRequest("https://robertsspaceindustries.com/api/account/$endpoint", body)
    }

    /** The official root page supplies CSRF. Script/template lookalikes cannot supply a header. */
    fun csrf(html: String): String {
        require(html.firstOrNull { !it.isWhitespace() && it != '\uFEFF' } == '<') { "无法读取 RSI 操作校验信息" }
        var token: String? = null
        val stack = mutableListOf<Pair<String, Boolean>>()
        val inactive = setOf("script", "style", "template", "noscript", "textarea", "iframe", "xmp", "svg", "math")
        val reader = object : KsoupHtmlHandler {
            override fun onOpenTag(name: String, attributes: Map<String, String>, isImplied: Boolean) {
                val hidden = stack.lastOrNull()?.second == true || name in inactive
                if (!hidden && name == "meta" && attributes["name"].equals("csrf-token", true)) {
                    val value = attributes["content"].orEmpty()
                    if (token == null && value.isNotBlank() && value.length <= 4096 && value.none { it.isWhitespace() || it.isISOControl() }) token = value
                }
                stack += name to hidden
            }
            override fun onCloseTag(name: String, isImplied: Boolean) {
                if (stack.lastOrNull()?.first == name) stack.removeLast()
            }
        }
        try { KsoupHtmlParser(reader, KsoupHtmlOptions(decodeEntities = true)).end(html) }
        catch (_: Exception) { throw IllegalArgumentException("无法读取 RSI 操作校验信息") }
        return token ?: throw IllegalArgumentException("无法读取 RSI 操作校验信息")
    }

    /** A server-provided message may contain account input or HTML; only a safe code is retained. */
    fun parseResponse(status: Int, body: String): RsiAssetResult {
        if (status !in 200..299) return RsiAssetResult(false, "HTTP_$status", "操作失败（HTTP $status），请刷新机库核对后再试")
        val root = try { Json.parseToJsonElement(body).jsonObject }
        catch (_: Exception) { throw IllegalArgumentException("RSI 操作响应无效，请刷新机库核对结果") }
        val success = (root["success"] as? JsonPrimitive)?.intOrNull
        require(success == 0 || success == 1) { "RSI 操作响应无效，请刷新机库核对结果" }
        val code = (root["code"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?.takeIf { Regex("[A-Za-z0-9_]{1,64}").matches(it) }
            ?: if (success == 1) "SUCCESS" else "REJECTED"
        return RsiAssetResult(success == 1, code, if (success == 1) "操作已成功，正在刷新机库" else "RSI 拒绝了此操作，请核对物品状态与输入后再试")
    }

    fun allowed(item: RsiHangarItem, action: RsiAssetAction): Boolean = item.id == action.pledgeId && when (action) {
        is RsiAssetAction.Reclaim -> item.canReclaim
        is RsiAssetAction.Gift -> item.canGift
        is RsiAssetAction.CancelGift -> item.status.contains("gift", true) && !item.status.contains("giftable", true)
    }

    internal fun check(item: RsiHangarItem, action: RsiAssetAction) {
        validate(action)
        require(allowed(item, action)) { "当前物品状态不允许此操作，请先刷新机库" }
    }
}

class RsiAssetConfirmation internal constructor(internal val action: RsiAssetAction)

/** A review ticket is bound to one immutable input and can authorize at most one submission. */
class RsiAssetConfirmationGate {
    private var current: RsiAssetConfirmation? = null
    fun prepare(item: RsiHangarItem, action: RsiAssetAction): RsiAssetConfirmation {
        RsiAssetProtocol.check(item, action)
        return RsiAssetConfirmation(action).also { current = it }
    }
    fun confirm(ticket: RsiAssetConfirmation, item: RsiHangarItem): RsiAssetAction? {
        if (current !== ticket) return null
        current = null
        return ticket.action.takeIf { RsiAssetProtocol.allowed(item, it) }
    }
    fun cancel() { current = null }
}
