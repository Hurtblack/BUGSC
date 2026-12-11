package com.euedrc.bugsc

/**
 * Official RSI pages that the app opens inside its own authenticated WebView.
 * These are read/operate pages owned by RSI: the app never submits an upgrade or a
 * buy-back itself and never reports a result it did not receive from the page.
 */
object RsiOfficialPages {
    const val PLEDGES = "https://robertsspaceindustries.com/en/account/pledges"
    const val SHIP_UPGRADES = "https://robertsspaceindustries.com/en/pledge/ship-upgrades"
    const val BUY_BACK = "https://robertsspaceindustries.com/en/account/buy-back-pledges"

    fun isOfficial(url: String): Boolean {
        val host = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
        return url.startsWith("https://") &&
            (host.equals("robertsspaceindustries.com", ignoreCase = true) ||
                host.endsWith(".robertsspaceindustries.com", ignoreCase = true))
    }
}
