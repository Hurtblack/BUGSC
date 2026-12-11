package com.euedrc.bugsc.client

internal class NewsVerificationPolicy private constructor(
    val initialUrl: String,
    private val scheme: String,
    private val host: String,
    private val port: Int,
    private val allowImplicitPort: Boolean = false,
) {
    fun allowsTopLevel(raw: String): Boolean {
        if (raw.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return false
        val target = platformNewsVerificationOrigin(raw) ?: return false
        if (target.host.any { it.code > 127 }) return false
        if (!target.scheme.equals(scheme, ignoreCase = true) || !target.host.equals(host, ignoreCase = true)) return false
        return target.port == port || (allowImplicitPort && target.port == null)
    }

    companion object {
        fun production(): NewsVerificationPolicy {
            val host = "news.citizenwiki.cn"
            return NewsVerificationPolicy("https://$host/", "https", host, 443, allowImplicitPort = true)
        }

        fun loopbackForAcceptance(port: Int): NewsVerificationPolicy {
            require(port in 1..65535)
            val host = "127.0.0.1"
            return NewsVerificationPolicy("http://$host:$port/__codex_news_verification/start", "http", host, port)
        }
    }
}

internal data class NewsVerificationOrigin(val scheme: String, val host: String, val port: Int?)

/** Parses an absolute target with a host and without user information. */
internal expect fun platformNewsVerificationOrigin(raw: String): NewsVerificationOrigin?
