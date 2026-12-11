package com.euedrc.bugsc

import com.euedrc.bugsc.auth.BuybackFormatException
import com.euedrc.bugsc.auth.BuybackLink
import com.euedrc.bugsc.auth.RsiBuybackParser
import java.net.URI

internal typealias BuybackPledge = com.euedrc.bugsc.auth.BuybackPledge
internal typealias BuybackPage = com.euedrc.bugsc.auth.BuybackPage

internal object RsiBuyback {
    fun pageUrl(page: Int) = RsiBuybackParser.pageUrl(page)
    private val official = URI(RsiBuybackParser.OFFICIAL_URL)

    fun parse(html: String, page: Int): BuybackPage = try {
        RsiBuybackParser.parse(html, page) { value ->
            val uri = runCatching {
                if (value.startsWith('?')) URI(official.toString() + value) else official.resolve(value)
            }.getOrNull()
            uri?.takeIf { it.scheme == "https" && it.host != null && it.userInfo == null }
                ?.let { BuybackLink(it.toString(), it.host, it.path, it.query) }
        }
    } catch (error: BuybackFormatException) {
        throw InventoryParseException(error.message.orEmpty())
    }
}
