package com.euedrc.bugsc.client

import com.euedrc.bugsc.auth.RsiSession
import com.euedrc.bugsc.auth.RsiSessionCodec
import com.euedrc.bugsc.scm.ScmClientSession
import com.euedrc.bugsc.scm.ScmSessionCodec
import kotlinx.serialization.json.*

internal fun decodeCredentialUtf8(bytes: ByteArray): String = try {
    bytes.decodeToString(throwOnInvalidSequence = true)
} catch (_: Exception) {
    throw InvalidAccountCredential()
}

private fun credentialFields(raw: String): JsonObject = try {
    Json.parseToJsonElement(raw) as? JsonObject ?: throw InvalidAccountCredential()
} catch (_: Exception) {
    throw InvalidAccountCredential()
}

private fun JsonObject.requireStrings(vararg names: String) {
    for (name in names) {
        val field = this[name] ?: continue
        if (field !is JsonPrimitive || !field.isString) throw InvalidAccountCredential()
    }
}

internal fun decodeRsiCredential(raw: String): RsiSession {
    val fields = credentialFields(raw)
    fields.requireStrings("username", "token", "device", "accountAuth", "upgradeContext")
    val authenticated = fields["authenticated"] as? JsonPrimitive
    if (authenticated == null || authenticated.isString || authenticated.booleanOrNull != true) throw InvalidAccountCredential()
    return RsiSessionCodec.decode(raw)?.takeIf { it.isLoggedIn } ?: throw InvalidAccountCredential()
}

internal fun decodeScmCredential(raw: String): ScmClientSession {
    val fields = credentialFields(raw)
    fields.requireStrings("email", "accessToken", "refreshToken", "expiresTime", "deviceId")
    fields["userId"]?.let {
        if (it !is JsonPrimitive || it.isString || it.longOrNull == null) throw InvalidAccountCredential()
    }
    return ScmSessionCodec.decode(raw)?.takeIf { it.isLoggedIn } ?: throw InvalidAccountCredential()
}
