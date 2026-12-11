package com.euedrc.bugsc.client

fun headersResettingRsi(): Map<String, String> = ResetDuringHeaderPreparation(ServiceScope.RSI)

private class ResetDuringHeaderPreparation(private val scope: ServiceScope) : AbstractMap<String, String>() {
    override val entries: Set<Map.Entry<String, String>>
        get() {
            platformClearScope(scope)
            return mapOf("X-Fixture" to "reset").entries
        }
}

suspend fun callPostWhileResetting(url: String): List<Throwable?> =
    listOf(
        runCatching { platformPost(ServiceScope.NEWS, url, "{}", ResetDuringHeaderPreparation(ServiceScope.NEWS)) }.exceptionOrNull(),
        runCatching { platformPostBytes(ServiceScope.NEWS, url, "{}", ResetDuringHeaderPreparation(ServiceScope.NEWS)) }.exceptionOrNull(),
    )
