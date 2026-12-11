package com.euedrc.bugsc.client

private val acceptanceCredentialUuid = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")

internal class IosCredentialNamespace(acceptanceNamespace: String?) {
    private val serviceSuffix = acceptanceNamespace?.let {
        require(acceptanceCredentialUuid.matches(it)) { "Invalid acceptance credential namespace" }
        ".acceptance-${it.lowercase()}"
    }.orEmpty()

    fun service(account: String): String = when (account) {
        "rsi" -> "com.euedrc.scmobiglas.rsi$serviceSuffix"
        "scm" -> "com.euedrc.scmobiglas.scm$serviceSuffix"
        else -> error("Unsupported credential account")
    }
}
