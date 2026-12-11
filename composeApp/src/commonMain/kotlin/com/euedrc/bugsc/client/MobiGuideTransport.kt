package com.euedrc.bugsc.client

data class HttpResult(
    val status: Int,
    val body: String,
    val newsVerificationRequired: Boolean = false,
)

data class BinaryHttpResult(
    val status: Int,
    val body: ByteArray,
    val newsVerificationRequired: Boolean = false,
)

expect fun platformOpenUrl(url: String): Boolean
expect fun platformCopyText(text: String): Boolean
expect suspend fun platformOpenUrlAwait(url: String): Boolean
expect fun secureLoadRsiSession(): String?
expect fun secureSaveRsiSession(value: String)
expect fun secureClearRsiSession()
expect fun secureLoadScmSession(): String?
expect fun secureSaveScmSession(value: String)
expect fun secureClearScmSession()
expect fun platformNewDeviceId(): String
