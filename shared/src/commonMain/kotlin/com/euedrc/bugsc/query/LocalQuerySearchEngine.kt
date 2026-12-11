package com.euedrc.bugsc.query


enum class QueryDestination { BLUEPRINT, MISSION, SHIP, WIKELO, MARKET, WAREHOUSE, INVENTORY, MINING }

data class QuerySearchResult(
    val title: String,
    val subtitle: String,
    val destination: QueryDestination,
    val value: String? = null,
)

data class QueryEntity(val type: String, val value: String, val displayName: String, val aliases: List<String>)

/** Deterministic local rules shared by Android, iOS and desktop. */
class LocalQuerySearchEngine(private val entries: List<QueryEntity>, includeHangar: Boolean = true) {
    private val moduleEntries = listOf(
        ModuleEntry("蓝图图鉴", "配方 品质 制造 blueprint", QueryDestination.BLUEPRINT),
        ModuleEntry("任务查询", "任务 合约 mission contract", QueryDestination.MISSION),
        ModuleEntry("飞船查找", "飞船 舰船 配装 ship vehicle", QueryDestination.SHIP),
        ModuleEntry("维克洛兑换", "维克洛 兑换 wikelo reward", QueryDestination.WIKELO),
        ModuleEntry("SCM 市场", "市场 商品 买卖 价格 market shop", QueryDestination.MARKET),
        ModuleEntry("SCM 个人仓储", "仓储 仓库 库存 物品 地点 星图 warehouse storage starmap", QueryDestination.WAREHOUSE),
        ModuleEntry("RSI 机库库存", "机库 库存 账号 inventory hangar", QueryDestination.INVENTORY),
        ModuleEntry("矿物查询", "矿物 矿石 采矿 mining ore", QueryDestination.MINING),
    ).filter { includeHangar || it.destination != QueryDestination.INVENTORY }

    fun modules(): List<QuerySearchResult> = moduleEntries.map { QuerySearchResult(it.title, "功能入口", it.destination) }

    fun search(rawQuery: String, limit: Int = 12): List<QuerySearchResult> {
        if (limit <= 0) return emptyList()
        val query = searchText(rawQuery)
        if (query.normalized.isBlank()) return emptyList()
        val modules = moduleEntries.mapNotNull { entry ->
            val score = score(query, listOf(entry.title, entry.keywords))
            if (score == 0) null else score to QuerySearchResult(entry.title, "功能入口", entry.destination)
        }
        val entities = entries.mapNotNull { entity ->
            val destination = destination(entity.type) ?: return@mapNotNull null
            val score = score(query, listOf(entity.displayName, entity.value) + entity.aliases)
            if (score == 0) null else score to QuerySearchResult(
                title = entity.displayName,
                subtitle = label(destination),
                destination = destination,
                value = entity.value,
            )
        }
        return (modules + entities)
            .sortedWith(
                compareByDescending<Pair<Int, QuerySearchResult>> { it.first }
                    .thenBy { normalize(it.second.title).length }
                    .thenBy { normalize(it.second.title) }
                    .thenBy { it.second.destination.ordinal },
            )
            .map { it.second }
            .distinctBy { "${it.destination}:${it.value ?: it.title}" }
            .take(limit)
    }

    private fun score(query: SearchText, candidates: List<String?>): Int {
        val texts = candidates.asSequence()
            .filterNotNull()
            .map(::searchText)
            .filter { it.normalized.isNotBlank() }
            .toList()
        if (texts.isEmpty()) return 0

        val bestFieldScore = texts.maxOf { candidate -> scoreField(query, candidate) }
        val allTokensScore = if (
            query.tokens.size > 1 &&
            query.tokens.all { token -> texts.any { candidate -> candidate.tokens.any { it.startsWith(token) } } }
        ) {
            TOKEN_SET_SCORE + query.compact.length.coerceAtMost(20)
        } else {
            0
        }
        return maxOf(bestFieldScore, allTokensScore)
    }

    private fun scoreField(query: SearchText, candidate: SearchText): Int {
        val lengthBonus = query.compact.length.coerceAtMost(30)
        return when {
            candidate.normalized == query.normalized -> EXACT_SCORE + lengthBonus
            candidate.compact == query.compact -> COMPACT_EXACT_SCORE + lengthBonus
            candidate.normalized.startsWith(query.normalized) -> PREFIX_SCORE + lengthBonus
            candidate.tokens.any { it.startsWith(query.normalized) } -> TOKEN_PREFIX_SCORE + lengthBonus
            candidate.normalized.contains(query.normalized) -> SUBSTRING_SCORE + lengthBonus
            candidate.compact.contains(query.compact) -> COMPACT_SUBSTRING_SCORE + lengthBonus
            query.tokens.size > 1 && query.tokens.all { token ->
                candidate.tokens.any { it.startsWith(token) }
            } -> TOKEN_SET_SCORE + lengthBonus
            isFuzzyMatch(query.compact, candidate) -> FUZZY_SCORE + lengthBonus
            else -> 0
        }
    }

    /**
     * Typo tolerance is intentionally narrow. A one-character edit on a two-character
     * Chinese query, for example, would match far too much of the local catalog.
     */
    private fun isFuzzyMatch(query: String, candidate: SearchText): Boolean {
        val shortCjkQuery = query.length == MIN_CJK_FUZZY_LENGTH && query.all(::isCjk)
        if (query.length < MIN_FUZZY_LENGTH && !shortCjkQuery) return false
        val maxDistance = if (query.length >= 9) 2 else 1
        return candidate.fuzzyTerms.any { term ->
            if (shortCjkQuery && (term.length != query.length || !term.all(::isCjk))) return@any false
            val comparable = when {
                kotlin.math.abs(term.length - query.length) <= maxDistance -> term
                term.length > query.length -> term.take(query.length)
                else -> return@any false
            }
            damerauLevenshteinAtMost(query, comparable, maxDistance)
        }
    }

    private fun damerauLevenshteinAtMost(left: String, right: String, limit: Int): Boolean {
        if (kotlin.math.abs(left.length - right.length) > limit) return false
        var previousPrevious: IntArray? = null
        var previous = IntArray(right.length + 1) { it }
        for (leftIndex in left.indices) {
            val current = IntArray(right.length + 1)
            current[0] = leftIndex + 1
            for (rightIndex in right.indices) {
                val substitution = previous[rightIndex] + if (left[leftIndex] == right[rightIndex]) 0 else 1
                current[rightIndex + 1] = minOf(
                    current[rightIndex] + 1,
                    previous[rightIndex + 1] + 1,
                    substitution,
                )
                if (
                    leftIndex > 0 && rightIndex > 0 &&
                    left[leftIndex] == right[rightIndex - 1] &&
                    left[leftIndex - 1] == right[rightIndex]
                ) {
                    current[rightIndex + 1] = minOf(
                        current[rightIndex + 1],
                        previousPrevious!![rightIndex - 1] + 1,
                    )
                }
            }
            previousPrevious = previous
            previous = current
        }
        return previous[right.length] <= limit
    }

    private fun destination(type: String) = when (type) {
        "ship" -> QueryDestination.SHIP
        "mining_element" -> QueryDestination.MINING
        "blueprint" -> QueryDestination.BLUEPRINT
        "mission" -> QueryDestination.MISSION
        "wikelo_trade", "wikelo_material" -> QueryDestination.WIKELO
        else -> null
    }

    private fun label(destination: QueryDestination) = when (destination) {
        QueryDestination.BLUEPRINT -> "蓝图"
        QueryDestination.MISSION -> "任务"
        QueryDestination.SHIP -> "飞船"
        QueryDestination.WIKELO -> "维克洛"
        QueryDestination.MARKET -> "市场"
        QueryDestination.WAREHOUSE -> "仓储"
        QueryDestination.INVENTORY -> "机库"
        QueryDestination.MINING -> "矿物"
    }

    private data class SearchText(val normalized: String) {
        val tokens = normalized.split(' ').filter { it.isNotBlank() }
        val compact = tokens.joinToString("")
        val fuzzyTerms = (tokens + compact).filter { it.length >= MIN_CJK_FUZZY_LENGTH }.distinct()
    }

    private data class ModuleEntry(val title: String, val keywords: String, val destination: QueryDestination)

    private companion object {
        val PUNCTUATION_OR_SPACE = Regex("[\\p{P}\\p{Z}\\s]+")
        fun searchText(value: String) = SearchText(normalize(value))
        fun normalize(value: String): String = normalizeQueryCompatibility(value)
            .lowercase()
            .replace(PUNCTUATION_OR_SPACE, " ")
            .trim()
        fun isCjk(character: Char) = character in '\u3400'..'\u4DBF' ||
            character in '\u4E00'..'\u9FFF' || character in '\uF900'..'\uFAFF'

        const val MIN_CJK_FUZZY_LENGTH = 3
        const val MIN_FUZZY_LENGTH = 4
        const val EXACT_SCORE = 1_000
        const val COMPACT_EXACT_SCORE = 950
        const val PREFIX_SCORE = 850
        const val TOKEN_PREFIX_SCORE = 820
        const val SUBSTRING_SCORE = 700
        const val COMPACT_SUBSTRING_SCORE = 650
        const val TOKEN_SET_SCORE = 600
        const val FUZZY_SCORE = 400
    }
}

internal expect fun normalizeQueryCompatibility(value: String): String
