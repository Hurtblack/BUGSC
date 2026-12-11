package com.euedrc.bugsc.auth

import com.mohamedrejeb.ksoup.html.parser.KsoupHtmlHandler
import com.mohamedrejeb.ksoup.html.parser.KsoupHtmlOptions
import com.mohamedrejeb.ksoup.html.parser.KsoupHtmlParser

data class BuybackPledge(
    val title: String,
    val date: String,
    val contents: String,
    val imageUrl: String?,
    val pledgeId: Long?,
    val upgrade: Boolean,
)

data class BuybackPage(val pledges: List<BuybackPledge>, val hasNext: Boolean)

data class BuybackLink(val url: String, val host: String, val path: String, val query: String?)
class BuybackFormatException(message: String) : Exception(message)

object RsiBuybackParser {
    const val HOST = "robertsspaceindustries.com"
    const val OFFICIAL_URL = "https://robertsspaceindustries.com/en/account/buy-back-pledges"
    const val PAGE_SIZE = 20
    fun pageUrl(page: Int) = "$OFFICIAL_URL?page=$page&pagesize=$PAGE_SIZE"

    private val denied = Regex("""<title[^>]*>\s*Access denied\b|data-sub-category\s*=\s*["']denied["']""", RegexOption.IGNORE_CASE)

    fun parse(html: String, page: Int, resolve: (String) -> BuybackLink?): BuybackPage {
        if (denied.containsMatchIn(html)) throw BuybackFormatException("RSI 拒绝访问回购清单")
        val reader = BuybackDocument(page, resolve)
        KsoupHtmlParser(reader, KsoupHtmlOptions(decodeEntities = true)).end(html)
        return reader.result()
    }
}

private val whitespace = Regex("""[\s\u00a0]+""")
private fun StringBuilder.clean() = toString().replace(whitespace, " ").trim()

private class BuybackRow {
    val title = StringBuilder()
    private val unlabeled = mutableListOf<StringBuilder>()
    private val fields = mutableMapOf<String, StringBuilder>()
    val label = StringBuilder()

    fun startValue(): StringBuilder {
        val key = label.clean().trimEnd(':').lowercase()
        label.clear()
        return StringBuilder().also { if (key.isEmpty()) unlabeled += it else fields[key] = it }
    }
    var imageUrl: String? = null
    var id: Long? = null
    var upgrade = false

    fun pledge(): BuybackPledge {
        if (title.isBlank()) throw BuybackFormatException("RSI 回购条目缺少名称")
        val date = fields["reclaim date"] ?: unlabeled.firstOrNull().takeIf { fields.isEmpty() }
        val contents = fields["contained"] ?: unlabeled.getOrNull(2).takeIf { fields.isEmpty() }
        return BuybackPledge(title.clean(), date?.clean().orEmpty(), contents?.clean().orEmpty(), imageUrl, id, upgrade)
    }
}

private class BuybackDocument(private val page: Int, private val resolver: (String) -> BuybackLink?) : KsoupHtmlHandler {
    private data class Frame(val row: BuybackRow?, val text: StringBuilder?, val hidden: Boolean)
    private val stack = mutableListOf<Frame>()
    private val rows = mutableListOf<BuybackRow>()
    private var hasNext = false
    private var emptyMessage = false
    private val headings = mutableListOf<StringBuilder>()
    private fun resolve(value: String?) = value?.trim()?.takeIf(String::isNotEmpty)?.let(resolver)

    override fun onOpenTag(name: String, attributes: Map<String, String>, isImplied: Boolean) {
        val parent = stack.lastOrNull()
        if (parent?.hidden == true || name in setOf("script", "style", "template", "noscript", "head")) {
            stack += Frame(null, null, true)
            return
        }
        val classes = attributes["class"].orEmpty().split(whitespace)
        val row = if (name == "article" && "pledge" in classes) BuybackRow().also(rows::add) else parent?.row
        val capture = when {
            row != null && name == "h1" -> row.title
            row != null && name == "dt" -> row.label.apply { clear() }
            row != null && name == "dd" -> row.startValue()
            row == null && name in setOf("h1", "h2", "h3") -> StringBuilder().also(headings::add)
            else -> parent?.text
        }
        stack += Frame(row, capture, false)
        if (row != null) {
            if (name == "img" && row.imageUrl == null) row.imageUrl = resolve(attributes["src"])?.url
            if ("holosmallbtn" in classes) {
                val sourceId = attributes["data-pledgeid"]?.toLongOrNull()
                row.upgrade = attributes.containsKey("data-fromshipid") || attributes.containsKey("data-toskuid")
                row.id = (sourceId ?: resolve(attributes["href"])?.takeIf { it.host == RsiBuybackParser.HOST }
                    ?.path?.trimEnd('/')?.substringAfterLast('/')?.toLongOrNull())
                    ?.takeIf { it > 0 }
            }
        } else if (name == "a" && !hasNext) {
            val href = resolve(attributes["href"]) ?: return
            if (href.host == RsiBuybackParser.HOST && href.path.trimEnd('/').endsWith("/account/buy-back-pledges")) {
                hasNext = href.query.orEmpty().split('&').any { it == "page=${page + 1}" }
            }
        }
    }

    override fun onText(text: String) {
        val frame = stack.lastOrNull() ?: return
        if (frame.hidden) return
        frame.text?.append(text)
        if (frame.row == null && empty.containsMatchIn(text.replace(whitespace, " "))) emptyMessage = true
    }

    override fun onCloseTag(name: String, isImplied: Boolean) {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
    }

    fun result(): BuybackPage {
        val buybackHeading = headings.any { heading.containsMatchIn(it.clean()) }
        if (rows.isEmpty() && !(buybackHeading && emptyMessage)) {
            throw BuybackFormatException("无法识别 RSI 回购清单，请重试或查看官网")
        }
        return BuybackPage(rows.map { it.pledge() }, hasNext)
    }

    companion object {
        private val heading = Regex("""buy[ -]?back""", RegexOption.IGNORE_CASE)
        private val empty = Regex(
            """(?:^|[.!?]\s+)(?:you (?:currently )?(?:have no|(?:do not|don't) have any)|there are (?:currently )?no|no) (?:reclaimed |buy[ -]?back |eligible |available )?pledges?\b|\bno items (?:available |eligible )?for buy[ -]?back\b""",
            RegexOption.IGNORE_CASE,
        )
    }
}
