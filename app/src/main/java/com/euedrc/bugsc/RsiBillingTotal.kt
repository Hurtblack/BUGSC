package com.euedrc.bugsc

import com.mohamedrejeb.ksoup.html.parser.KsoupHtmlHandler
import com.mohamedrejeb.ksoup.html.parser.KsoupHtmlOptions
import com.mohamedrejeb.ksoup.html.parser.KsoupHtmlParser

/** The billing summary puts the lifetime amount in the first child of its last spent-line. */
internal object RsiBillingTotal {
    private val usd = Regex("""(?:USD\s*)?\$\s*(\d{1,3}(?:,\d{3})+|\d+)(\.\d{1,2})?(?:\s*USD)?""")

    fun cents(html: String): Long? {
        var depth = 0
        var lineDepth = -1
        var amountDepth = -1
        var firstChild = false
        val amount = StringBuilder()
        val handler = object : KsoupHtmlHandler {
            override fun onOpenTag(name: String, attributes: Map<String, String>, isImplied: Boolean) {
                depth++
                if ("spent-line" in attributes["class"].orEmpty().split(Regex("""\s+"""))) {
                    lineDepth = depth
                    amountDepth = -1
                    firstChild = true
                    amount.clear()
                } else if (firstChild && depth == lineDepth + 1) {
                    amountDepth = depth
                    firstChild = false
                }
            }

            override fun onText(text: String) {
                if (amountDepth >= 0) amount.append(text)
            }

            override fun onCloseTag(name: String, isImplied: Boolean) {
                if (depth == amountDepth) amountDepth = -1
                if (depth == lineDepth) {
                    lineDepth = -1
                    firstChild = false
                }
                depth--
            }
        }
        KsoupHtmlParser(handler, KsoupHtmlOptions(decodeEntities = true)).end(html)
        val match = usd.matchEntire(amount.toString().replace('\u00a0', ' ').trim()) ?: return null
        val whole = match.groupValues[1].replace(",", "")
        val fraction = match.groupValues[2].removePrefix(".").padEnd(2, '0')
        return (whole + fraction).toLongOrNull()
    }
}
