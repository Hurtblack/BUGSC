package com.euedrc.bugsc.auth

import kotlinx.serialization.json.*

data class RsiSession(
    val username: String = "",
    val token: String = "",
    val device: String = "",
    val accountAuth: String = "",
    val upgradeContext: String = "",
    val authenticated: Boolean = false,
) { val isLoggedIn: Boolean get() = authenticated && token.isNotBlank() }

sealed class RsiLoginOutcome {
    data class Success(val message: String, val session: RsiSession) : RsiLoginOutcome()
    data class NeedCode(val message: String, val session: RsiSession) : RsiLoginOutcome()
    data class NeedCaptcha(val message: String, val session: RsiSession) : RsiLoginOutcome()
    data class Failure(val message: String, val session: RsiSession) : RsiLoginOutcome()
}

object RsiSessionCodec {
    fun encode(session: RsiSession): String = buildJsonObject {
        put("username", session.username); put("token", session.token); put("device", session.device)
        put("accountAuth", session.accountAuth); put("upgradeContext", session.upgradeContext)
        put("authenticated", session.authenticated)
    }.toString()

    fun decode(raw: String): RsiSession? = runCatching {
        val value = Json.parseToJsonElement(raw).jsonObject
        RsiSession(
            username = value["username"]?.jsonPrimitive?.content.orEmpty(),
            token = value["token"]?.jsonPrimitive?.content.orEmpty(),
            device = value["device"]?.jsonPrimitive?.content.orEmpty(),
            accountAuth = value["accountAuth"]?.jsonPrimitive?.content.orEmpty(),
            upgradeContext = value["upgradeContext"]?.jsonPrimitive?.content.orEmpty(),
            authenticated = value["authenticated"]?.jsonPrimitive?.booleanOrNull == true,
        )
    }.getOrNull()
}

object RsiLoginProtocol {
    const val signInUrl = "https://robertsspaceindustries.com/api/launcher/v3/signin"
    const val multiStepUrl = "https://robertsspaceindustries.com/api/launcher/v3/signin/multiStep"
    private val json = Json { ignoreUnknownKeys = true }

    fun credentialsBody(username: String, password: String, captcha: String? = null): String = buildJsonObject {
        put("username", username); put("password", password)
        if (captcha.isNullOrBlank()) put("captcha", JsonNull) else put("captcha", captcha)
        put("remember", true)
    }.toString()

    fun codeBody(code: String): String = buildJsonObject {
        put("code", code); put("device_name", "SCMobiGlas"); put("device_type", "computer"); put("duration", "year")
    }.toString()

    fun parse(body: String, current: RsiSession): RsiLoginOutcome {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrElse {
            return RsiLoginOutcome.Failure("RSI 返回格式无法解析", current)
        }
        val data = root["data"] as? JsonObject
        val session = current.copy(
            token = data?.get("session_id")?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) ?: current.token,
            device = data?.get("device_id")?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) ?: current.device,
        )
        val code = root["code"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val message = root["msg"]?.jsonPrimitive?.contentOrNull.orEmpty()
        return when {
            root["success"]?.jsonPrimitive?.intOrNull == 1 || code == "ErrNoGamePackage" -> RsiLoginOutcome.Success(message.ifBlank { "登录成功" }, session.copy(authenticated = true))
            code == "ErrMultiStepRequired" -> RsiLoginOutcome.NeedCode("请输入邮箱二步验证码", session)
            code == "ErrCaptchaRequiredLauncher" -> RsiLoginOutcome.NeedCaptcha("RSI 要求图片验证码，请先在 RSI 官网完成验证", session)
            code == "ErrWrongPassword_email" -> RsiLoginOutcome.Failure("邮箱或密码错误", session)
            code == "ErrMaxThrottleLogin" -> RsiLoginOutcome.Failure("登录过于频繁，请稍后再试", session)
            else -> RsiLoginOutcome.Failure(message.ifBlank { code.ifBlank { "登录失败" } }, session)
        }
    }
}
