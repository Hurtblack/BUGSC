package com.euedrc.bugsc.scm

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class ScmClientSession(
    val email: String = "",
    val accessToken: String = "",
    val refreshToken: String = "",
    val expiresTime: String = "",
    val userId: Long = 0L,
    val deviceId: String = "",
) {
    val isLoggedIn: Boolean get() = accessToken.isNotBlank()
}

sealed class ScmLoginOutcome {
    data class Success(val message: String, val session: ScmClientSession) : ScmLoginOutcome()
    data class NeedEmailCode(val message: String, val invalidOrExpired: Boolean = false) : ScmLoginOutcome()
    data class NeedCaptcha(val message: String) : ScmLoginOutcome()
    data class Failure(val message: String, val code: Int = -1) : ScmLoginOutcome()
}

object ScmSessionCodec {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(session: ScmClientSession): String = buildJsonObject {
        put("email", session.email)
        put("accessToken", session.accessToken)
        put("refreshToken", session.refreshToken)
        put("expiresTime", session.expiresTime)
        put("userId", session.userId)
        put("deviceId", session.deviceId)
    }.toString()

    fun decode(raw: String): ScmClientSession? = runCatching {
        val data = json.parseToJsonElement(raw).jsonObject
        ScmClientSession(
            email = data.text("email"),
            accessToken = data.text("accessToken"),
            refreshToken = data.text("refreshToken"),
            expiresTime = data.text("expiresTime"),
            userId = data.text("userId").toLongOrNull() ?: 0L,
            deviceId = data.text("deviceId"),
        )
    }.getOrNull()
}

private fun Map<String, kotlinx.serialization.json.JsonElement>.text(key: String): String =
    this[key]?.jsonPrimitive?.contentOrNull.orEmpty()
