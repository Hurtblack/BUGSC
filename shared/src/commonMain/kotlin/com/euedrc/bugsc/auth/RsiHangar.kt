package com.euedrc.bugsc.auth

import com.mohamedrejeb.ksoup.html.parser.KsoupHtmlHandler
import com.mohamedrejeb.ksoup.html.parser.KsoupHtmlOptions
import com.mohamedrejeb.ksoup.html.parser.KsoupHtmlParser
import kotlinx.serialization.Serializable

@Serializable
data class RsiHangarItem(
    val id: String,
    val name: String,
    val priceCents: Int,
    val status: String,
    val insurance: String,
    val page: Int,
    val canGift: Boolean,
    val canReclaim: Boolean,
    val canUpgrade: Boolean,
    val imageUrl: String = "",
    val date: String = "",
    val contains: String = "",
    val subItems: List<RsiHangarSubItem> = emptyList(),
    val upgradeData: String = "",
    val priceAvailable: Boolean = priceCents > 0,
)

@Serializable
data class RsiHangarSubItem(val title: String, val kind: String = "", val subtitle: String = "", val imageUrl: String = "")

/** Source cents are integers throughout; unknown prices must never become a fabricated zero. */
fun rsiHangarMoney(item: RsiHangarItem): String = if (item.priceAvailable && item.priceCents >= 0) {
    "USD ${item.priceCents / 100}.${(item.priceCents % 100).toString().padStart(2, '0')}"
} else "--"

data class RsiHangarPage(val items: List<RsiHangarItem>, val hasMore: Boolean)

enum class RsiHangarFailure { ACCESS_DENIED, HTTP_STATUS, UNRECOGNIZED_RESPONSE, INCOMPLETE }

class RsiHangarException(val failure: RsiHangarFailure, val httpStatus: Int? = null) :
    Exception(if (httpStatus == null) failure.name else "$failure ($httpStatus)")

object RsiHangarParser {
    fun decodeResponse(status: Int, body: String, page: Int): RsiHangarPage {
        if (status !in 200..299) throw RsiHangarException(RsiHangarFailure.HTTP_STATUS, status)
        val document = readDocument(body)
        val items = document.items(page)
        val last = document.maxLinkedPage
        if (last != null && last < page) throw RsiHangarException(RsiHangarFailure.INCOMPLETE)
        return RsiHangarPage(items, last == null || page < last)
    }

    fun parse(html: String, page: Int): List<RsiHangarItem> = readDocument(html).items(page)

    fun maxLinkedPage(html: String): Int? = readDocument(html).maxLinkedPage

    private fun readDocument(html: String): HangarDocument {
        val document = HangarDocument()
        if (html.firstOrNull { !it.isWhitespace() && it != '\uFEFF' } != '<') return document
        try {
            KsoupHtmlParser(document, KsoupHtmlOptions(xmlMode = false, decodeEntities = true)).end(html)
        } catch (_: Exception) {
            throw RsiHangarException(RsiHangarFailure.UNRECOGNIZED_RESPONSE)
        }
        return document
    }
}

private val whitespace = Regex("""\s+""")
private val deniedTitle = Regex("""^\s*Access denied\b""", RegexOption.IGNORE_CASE)
private val officialAuthority = Regex(
    """^(?:https:)?//(?:www\.)?robertsspaceindustries\.com(?::443)?(?=/|$)""",
    RegexOption.IGNORE_CASE,
)
private val uriScheme = Regex("""^[a-zA-Z][a-zA-Z0-9+.\-]*:""")
private val pledgeRoute = Regex("""/(?:[a-z]{2}(?:[-_][a-zA-Z]{2})?/)?account/pledges""")
private val pageParameter = Regex("""(?:^|&)page=([1-9]\d*)(?:&|$)""", RegexOption.IGNORE_CASE)

private fun isPledgeRoute(reference: String): Boolean {
    // The official request path is /en/account/pledges. A query-only reference retains that path.
    if (reference.isEmpty()) return true
    val path = when {
        reference.startsWith("//") || uriScheme.containsMatchIn(reference) -> {
            val authority = officialAuthority.find(reference) ?: return false
            reference.substring(authority.value.length)
        }
        reference.startsWith('/') -> reference
        else -> "/en/account/$reference"
    }
    if (!path.endsWith("/pledges")) return false
    val segments = mutableListOf<String>()
    for (segment in path.substring(1).split('/')) {
        when (segment) {
            "." -> Unit
            ".." -> if (segments.isNotEmpty()) segments.removeLast()
            else -> segments += segment
        }
    }
    return pledgeRoute.matches(segments.joinToString("/", prefix = "/"))
}

private fun linkedPage(href: String): Int? {
    val target = href.trim().substringBefore('#')
    val queryStart = target.indexOf('?')
    if (queryStart < 0) return null
    if (!isPledgeRoute(target.substring(0, queryStart))) return null
    return pageParameter.find(target.substring(queryStart + 1))?.groupValues?.get(1)?.toIntOrNull()
}
private val inactiveTags = setOf("script", "style", "template", "noscript", "textarea", "iframe", "xmp",
    "noembed", "noframes", "plaintext", "svg", "math")
private val insuranceText = Regex(
    """\d+\s*(?:Month|Months|Year|Years|月|年)[^#<]*Insurance|Lifetime Insurance|\bLTI\b""",
    RegexOption.IGNORE_CASE,
)
private val pledgeFields = setOf("js-pledge-id", "js-pledge-name", "js-pledge-value")

private fun priceCents(value: String): Int? {
    val cleaned = value.replace("USD", "", ignoreCase = true).replace("$", "").replace(",", "").trim()
    if (!Regex("""\d+(?:\.\d{1,2})?""").matches(cleaned)) return null
    val dollars = cleaned.substringBefore('.').toLongOrNull() ?: return null
    if (dollars > Int.MAX_VALUE / 100L) return null
    val fraction = cleaned.substringAfter('.', "").padEnd(2, '0').toInt()
    val cents = dollars * 100 + fraction
    return cents.takeIf { it <= Int.MAX_VALUE }?.toInt()
}

private class SubItemRow {
    var title = ""
    var kind = ""
    var subtitle = ""
    var imageUrl = ""
    fun item() = RsiHangarSubItem(title, kind, subtitle, imageUrl)
}

private class PledgeRow {
    var id: String? = null
    var name = ""
    var value = ""
    val status = StringBuilder()
    var insurance = ""
    var visibleInsurance = ""
    var gift = false
    var reclaim = false
    var upgrade = false
    var hasPledgeFields = false
    var imageUrl = ""
    var date = ""
    var upgradeData = ""
    val titles = mutableListOf<String>()
    val subItems = mutableListOf<SubItemRow>()

    fun item(page: Int): RsiHangarItem {
        val identity = id
        if (identity.isNullOrBlank()) throw RsiHangarException(RsiHangarFailure.UNRECOGNIZED_RESPONSE)
        val amount = priceCents(value)
        return RsiHangarItem(identity, name.substringBefore(" Contains ").trim().ifBlank { "未命名物品" },
            amount ?: 0, status.toString().replace(whitespace, " ").trim(),
            insurance.ifEmpty { visibleInsurance }, page, gift, reclaim, upgrade,
            imageUrl, date, titles.distinct().joinToString("#"),
            subItems.filter { it.title.isNotBlank() }.map { it.item() }, upgradeData, amount != null)
    }
}

private class HangarDocument : KsoupHtmlHandler {
    private data class Element(
        val name: String,
        val inactive: Boolean,
        val inHead: Boolean,
        val title: StringBuilder?,
        val row: PledgeRow?,
        val inStatus: Boolean,
        val pledgeTitle: StringBuilder? = null,
        val withImages: Boolean = false,
        val subItem: SubItemRow? = null,
        val capture: StringBuilder? = null,
        val field: String? = null,
    )

    private val open = mutableListOf<Element>()
    private val rows = mutableListOf<PledgeRow>()
    private var malformed = false
    private var denied = false
    var maxLinkedPage: Int? = null
        private set

    override fun onOpenTag(name: String, attributes: Map<String, String>, isImplied: Boolean) {
        val parent = open.lastOrNull()
        if (parent?.inactive != true && attributes["data-sub-category"].equals("denied", ignoreCase = true)) {
            denied = true
        }
        val inactive = parent?.inactive == true || name in inactiveTags
        val inHead = parent?.inHead == true || name == "head"
        val title = if (!inactive && name == "title") StringBuilder() else parent?.title
        if (inactive || inHead || title != null) {
            open += Element(name, inactive, inHead, title, null, false)
            return
        }

        val classes = attributes["class"]?.split(whitespace).orEmpty()
        val row = if ("row" in classes) PledgeRow().also(rows::add) else parent?.row
        if (name == "a") {
            linkedPage(attributes["href"].orEmpty())?.let {
                maxLinkedPage = maxOf(maxLinkedPage ?: it, it)
            }
        }
        if (classes.any { it in pledgeFields }) {
            if (row == null) {
                malformed = true
            } else {
                row.hasPledgeFields = true
                val value = attributes["value"]
                when {
                    "js-pledge-id" in classes -> {
                        if (name != "input" || row.id != null || value.isNullOrBlank()) malformed = true
                        row.id = value
                    }
                    name == "input" && "js-pledge-name" in classes -> row.name = value.orEmpty()
                    name == "input" && "js-pledge-value" in classes -> row.value = value.orEmpty()
                }
            }
        }
        if (row != null) {
            if (row.insurance.isEmpty()) row.insurance = insuranceText.find(attributes["title"].orEmpty())?.value.orEmpty()
            if ("js-gift" in classes) row.gift = true
            if ("js-reclaim" in classes) row.reclaim = true
            if ("js-apply-upgrade" in classes || "js-upgrade-data" in classes) row.upgrade = true
            if (name == "input" && "js-upgrade-data" in classes) row.upgradeData = attributes["value"].orEmpty()
        }
        val withImages = row != null && ("with-images" in classes || (parent?.withImages == true && parent.row === row))
        val subItem = when {
            !withImages -> null
            "item" in classes -> SubItemRow().also { row?.subItems?.add(it) }
            parent?.row === row -> parent?.subItem
            else -> null
        }
        if (row != null && ("image" in classes || name == "img")) {
            val image = sourceImage(attributes)
            if (image.isNotBlank()) {
                if (subItem != null && subItem.imageUrl.isEmpty()) subItem.imageUrl = image
                if (row.imageUrl.isEmpty()) row.imageUrl = image
            }
        }
        val inStatus = row != null && ("availability" in classes || (row === parent?.row && parent?.inStatus == true))
        val pledgeTitle = when {
            row == null -> null
            parent?.pledgeTitle != null && parent.row === row -> parent.pledgeTitle
            "title" in classes -> StringBuilder()
            else -> null
        }
        val field = when {
            "date-col" in classes -> "date"
            subItem != null && "kind" in classes -> "kind"
            subItem != null && "liner" in classes -> "subtitle"
            parent?.row === row -> parent?.field
            else -> null
        }
        val capture = if (field == null) null else if (field == parent?.field) parent?.capture else StringBuilder()
        open += Element(name, false, false, null, row, inStatus, pledgeTitle, withImages, subItem, capture, field)
    }

    override fun onText(text: String) {
        val current = open.lastOrNull() ?: return
        if (current.inactive) return
        current.title?.append(text)
        current.pledgeTitle?.append(text)
        current.capture?.append(text)
        if (current.inStatus) current.row?.status?.append(text)
    }

    override fun onCloseTag(name: String, isImplied: Boolean) {
        val current = open.lastOrNull() ?: return
        if (current.name != name) return
        open.removeLast()
        if (name == "title" && current.title != null && deniedTitle.containsMatchIn(current.title)) denied = true
        if (current.pledgeTitle != null && current.pledgeTitle !== open.lastOrNull()?.pledgeTitle) {
            val text = current.pledgeTitle.toString().replace(whitespace, " ").trim()
            current.row?.let { row ->
                if (text.isNotBlank()) row.titles += text
                if (row.visibleInsurance.isBlank()) row.visibleInsurance = insuranceText.find(text)?.value.orEmpty()
            }
            current.subItem?.title = text
        }
        if (current.capture != null && current.capture !== open.lastOrNull()?.capture) {
            val text = current.capture.toString().replace(whitespace, " ").trim()
            when (current.field) {
                "date" -> current.row?.date = text.removePrefix("Created:").removePrefix("Date:").trim()
                "kind" -> current.subItem?.kind = text
                "subtitle" -> current.subItem?.subtitle = text
            }
        }
    }

    fun items(page: Int): List<RsiHangarItem> {
        if (denied) throw RsiHangarException(RsiHangarFailure.ACCESS_DENIED)
        if (malformed) throw RsiHangarException(RsiHangarFailure.UNRECOGNIZED_RESPONSE)
        val items = rows.filter { it.hasPledgeFields || it.gift || it.reclaim || it.upgrade }.map { it.item(page) }
        if (items.isEmpty()) throw RsiHangarException(RsiHangarFailure.UNRECOGNIZED_RESPONSE)
        return items
    }
}

private fun sourceImage(attributes: Map<String, String>): String {
    val direct = listOf("src", "data-src", "data-original", "data-lazy").mapNotNull { attributes[it] }
    val style = attributes["style"].orEmpty()
    val background = Regex("""url\(\s*(?:"([^"]*)"|'([^']*)'|([^)]*))\s*\)""", RegexOption.IGNORE_CASE)
        .find(style)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }
    return (direct + listOfNotNull(background)).firstNotNullOfOrNull {
        normalizeRsiMediaUrl(it).takeIf(String::isNotBlank)
    }.orEmpty()
}
