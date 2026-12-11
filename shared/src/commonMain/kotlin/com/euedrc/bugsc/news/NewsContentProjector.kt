package com.euedrc.bugsc.news

import com.mohamedrejeb.ksoup.annotation.ExperimentalKsoupApi
import com.mohamedrejeb.ksoup.entities.KsoupEntities
import com.mohamedrejeb.ksoup.html.parser.KsoupHtmlHandler
import com.mohamedrejeb.ksoup.html.parser.KsoupHtmlOptions
import com.mohamedrejeb.ksoup.html.parser.KsoupHtmlParser
import com.mohamedrejeb.ksoup.html.tokenizer.KsoupTokenizerCallbacks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

enum class NewsContentKind { DETAILS, SUMMARY, EMPTY }

sealed interface NewsContentBlock {
    /** Stable within an article and suitable for persisting a reader position. */
    val key: String

    data class Text(override val key: String, val text: String) : NewsContentBlock
    data class Heading(override val key: String, val level: Int, val text: String) : NewsContentBlock
    data class Image(override val key: String, val url: String, val alt: String) : NewsContentBlock
}

data class NewsContentDocument(
    val kind: NewsContentKind,
    val blocks: List<NewsContentBlock>,
    val omittedEmbeddedContent: Boolean,
)

enum class NewsContentLimit { INPUT, DEPTH, BLOCKS }

class NewsContentLimitException(val limit: NewsContentLimit) : Exception("News content exceeded $limit limit")

private const val MAX_INPUT_CHARS = 8 * 1024 * 1024
private const val MAX_DEPTH = 128
private const val MAX_BLOCKS = 4096
private val htmlOptions = KsoupHtmlOptions(xmlMode = false, decodeEntities = false)

/**
 * Details supply the body whenever they contain visible text or images. The description is a
 * fallback and remains independently available in [NewsSourceContent]. A legacy summary is plain text.
 * No source tag, attribute or external resource is executed or fetched.
 */
object NewsContentProjector {
    suspend fun project(item: NewsItem): NewsContentDocument = withContext(Dispatchers.Default) {
        ensureActive()
        val source = item.sourceContent
        if (source == null) {
            checkInputSize(item.summary.length.toLong())
            val blocks = if (item.summary.isBlank()) emptyList() else listOf(NewsContentBlock.Text("summary:0", item.summary))
            val kind = if (blocks.isEmpty()) NewsContentKind.EMPTY else NewsContentKind.SUMMARY
            ensureActive()
            return@withContext NewsContentDocument(kind, blocks, false)
        }

        var chars = source.description.length.toLong()
        checkInputSize(chars)
        for (fragment in source.detailedDescription) {
            ensureActive()
            chars += fragment.length
            checkInputSize(chars)
        }

        val blocks = mutableListOf<NewsContentBlock>()
        var omitted = false
        fun parse(html: String, key: String) {
            ensureActive()
            if (html.isEmpty()) return
            val handler = FragmentHandler(coroutineContext, key, blocks)
            // One buffer per parser. Ksoup's synchronous tokenizer checks back at event boundaries.
            handler.parse(html)
            omitted = omitted || handler.omitted
        }

        source.detailedDescription.forEachIndexed { index, html -> parse(html, "detail:$index") }
        val kind = if (blocks.isNotEmpty()) {
            NewsContentKind.DETAILS
        } else {
            parse(source.description, "description")
            if (blocks.isEmpty()) NewsContentKind.EMPTY else NewsContentKind.SUMMARY
        }
        ensureActive()
        NewsContentDocument(kind, blocks, omitted)
    }

    private fun checkInputSize(chars: Long) {
        if (chars > MAX_INPUT_CHARS) throw NewsContentLimitException(NewsContentLimit.INPUT)
    }
}

private val hiddenElements = setOf(
    "script", "style", "form", "input", "fieldset", "output",
    "frame", "frameset", "iframe", "noframes", "object", "embed", "noembed", "applet", "audio", "video", "canvas", "svg",
    "math", "template", "noscript", "head", "title", "base", "meta", "link", "source", "track", "param",
)
private val sourceClosedControls = setOf("datalist", "select", "textarea", "button")
private val paragraphElements = setOf(
    "p", "div", "article", "section", "header", "footer", "main", "aside", "nav", "address",
    "ul", "ol", "li", "dl", "dt", "dd", "blockquote", "figure", "figcaption", "pre", "hr",
    "table", "tr", "td", "th",
)

private fun headingLevel(tag: String): Int? =
    if (tag.length == 2 && tag[0] == 'h' && tag[1] in '1'..'6') tag[1].digitToInt() else null

private class FragmentHandler(
    private val context: CoroutineContext,
    private val fragmentKey: String,
    private val blocks: MutableList<NewsContentBlock>,
) : KsoupHtmlHandler {
    private class Element(val name: String)
    private val open = mutableListOf<Element>()
    // Ksoup may implicitly close one of these HTML controls on opening another control.
    // Its tokenizer still reports the actual end tag, even when the parser no longer matches it.
    private class FormControl(val element: Element, val ancestors: List<Element>) {
        var inParserStack = true
    }
    private val formControls = mutableListOf<FormControl>()
    private val text = StringBuilder()
    private var hiddenDepth = 0
    private var nextBlock = 0
    var omitted = false
        private set

    @OptIn(ExperimentalKsoupApi::class)
    fun parse(html: String) {
        val ends = object : KsoupTokenizerCallbacks {
            override fun onCloseTag(start: Int, endIndex: Int) {
                context.ensureActive()
                if (formControls.isEmpty()) return
                val length = endIndex - start
                fun matches(element: Element): Boolean = element.name.length == length &&
                    html.regionMatches(start, element.name, 0, length, ignoreCase = true)

                val ownEnd = formControls.indexOfLast { matches(it.element) }
                if (ownEnd >= 0) {
                    formControls.subList(ownEnd, formControls.size).clear()
                    return
                }

                // A source end can also unwind an ordinary ancestor of an unclosed control.
                // Compare the actual open element at that depth, including for a control that
                // Ksoup has already removed. A same-named child opened later is a different scope.
                val index = open.indexOfLast(::matches)
                if (index < 0) return
                val ancestor = open[index]
                val firstChild = formControls.indexOfFirst { it.ancestors.getOrNull(index) === ancestor }
                if (firstChild >= 0) formControls.subList(firstChild, formControls.size).clear()
            }
        }
        KsoupHtmlParser(this, htmlOptions, ends).end(html)
    }

    override fun onOpenTagName(name: String) {
        context.ensureActive()
        val depth = open.size + formControls.count { !it.inParserStack }
        if (depth >= MAX_DEPTH) throw NewsContentLimitException(NewsContentLimit.DEPTH)
    }

    override fun onAttribute(name: String, value: String, quote: String?) = context.ensureActive()
    override fun onComment(comment: String) = context.ensureActive()
    override fun onProcessingInstruction(name: String, data: String) = context.ensureActive()

    override fun onOpenTag(name: String, attributes: Map<String, String>, isImplied: Boolean) {
        context.ensureActive()
        val element = Element(name)
        if (name in sourceClosedControls) {
            omitted = true
            formControls += FormControl(element, open.toList())
        } else if (hiddenDepth == 0 && formControls.isEmpty()) {
            when {
                name in hiddenElements -> {
                    hiddenDepth = open.size + 1
                    omitted = true
                }
                name == "br" -> text.append('\n')
                name == "img" -> {
                    val url = decodeEntities(attributes["src"].orEmpty(), context).trim()
                    if (url.isNotEmpty()) {
                        flush()
                        blocks += NewsContentBlock.Image(
                            key = nextKey(),
                            url = normalizeNewsImageUrl(url),
                            alt = decodeEntities(attributes["alt"].orEmpty(), context),
                        )
                    }
                }
                name in paragraphElements || headingLevel(name) != null -> flush()
            }
        }
        open += element
    }

    override fun onCloseTag(name: String, isImplied: Boolean) {
        context.ensureActive()
        // A truncated start tag may receive an EOF close without having emitted its open event.
        val closed = open.lastOrNull() ?: return
        if (closed.name != name) return
        if (hiddenDepth == 0 && formControls.isEmpty() && (name in paragraphElements || headingLevel(name) != null)) flush()
        if (name in sourceClosedControls) {
            formControls.lastOrNull { it.element === closed }?.inParserStack = false
        }
        if (hiddenDepth == open.size) {
            // Controls opened in this omitted ancestor cannot extend its lifetime.
            formControls.clear()
            hiddenDepth = 0
        }
        open.removeLast()
    }

    override fun onText(text: String) {
        context.ensureActive()
        if (hiddenDepth == 0 && formControls.isEmpty()) this.text.append(decodeEntities(text, context))
    }

    override fun onEnd() {
        context.ensureActive()
        flush()
    }

    private fun flush() {
        if (text.isEmpty()) return
        val value = text.toString().trim()
        text.clear()
        if (value.isEmpty()) return
        val level = open.asReversed().firstNotNullOfOrNull { headingLevel(it.name) }
        val key = nextKey()
        blocks += if (level == null) NewsContentBlock.Text(key, value) else NewsContentBlock.Heading(key, level, value)
    }

    private fun nextKey(): String {
        if (blocks.size >= MAX_BLOCKS) throw NewsContentLimitException(NewsContentLimit.BLOCKS)
        return "$fragmentKey:${nextBlock++}"
    }
}

// Only the named lookup is bounded by HTML5 name length. Numeric references can have any
// number of leading zeros within the document budget. Neither path parses its output again.
private fun decodeEntities(raw: String, context: CoroutineContext): String {
    var start = raw.indexOf('&')
    if (start < 0) return raw
    return buildString(raw.length) {
        var copied = 0
        while (start >= 0) {
            context.ensureActive()
            val first = start + 1
            var end = first
            if (raw.getOrNull(first) == '#') {
                end = first + 1
                val hex = raw.getOrNull(end) == 'x' || raw.getOrNull(end) == 'X'
                if (hex) end++
                val digitsStart = end
                val radix = if (hex) 16 else 10
                var scalar = 0
                while (end < raw.length) {
                    val ch = raw[end]
                    val digit = when {
                        ch in '0'..'9' -> ch - '0'
                        hex && ch in 'a'..'f' -> ch - 'a' + 10
                        hex && ch in 'A'..'F' -> ch - 'A' + 10
                        else -> break
                    }
                    if (scalar <= 0x10FFFF) scalar = scalar * radix + digit
                    end++
                    if (end % 4096 == 0) context.ensureActive()
                }
                if (end > digitsStart && raw.getOrNull(end) == ';' && scalar in 1..0x10FFFF && scalar !in 0xD800..0xDFFF) {
                    append(raw, copied, start)
                    append(KsoupEntities.decodeHtml5("&#$scalar;"))
                    copied = end + 1
                }
            } else {
                val stop = minOf(raw.length, start + 64)
                while (end < stop) {
                    val ch = raw[end]
                    if (ch !in 'a'..'z' && ch !in 'A'..'Z' && ch !in '0'..'9') break
                    end++
                }
                if (end > first && raw.getOrNull(end) == ';') {
                    val candidate = raw.substring(start, end + 1)
                    val decoded = KsoupEntities.decodeHtml5(candidate)
                    // A legacy semicolon-less prefix alone does not identify the complete name.
                    append(raw, copied, start)
                    append(if (decoded.length > 1 && decoded.endsWith(';')) candidate else decoded)
                    copied = end + 1
                }
            }
            start = raw.indexOf('&', end)
        }
        append(raw, copied, raw.length)
    }
}
