package com.euedrc.bugsc.client

/** Public display projection. Providers keep wire JSON, HTML and transport addresses private. */
data class CatalogDocumentFact(val label: String, val value: String)
data class CatalogDocumentSection(val title: String, val body: String)
data class CatalogDocument(
    val resource: String,
    val id: String,
    val title: String,
    val sourceLabel: String,
    val version: String? = null,
    val nameCn: String? = null,
    val nameEn: String? = null,
    val facts: List<CatalogDocumentFact> = emptyList(),
    val sections: List<CatalogDocumentSection> = emptyList(),
)

sealed interface CatalogDocumentResult {
    data class Success(val document: CatalogDocument) : CatalogDocumentResult
    data object Unavailable : CatalogDocumentResult
    data object NotFound : CatalogDocumentResult
    data object QuotaExhausted : CatalogDocumentResult
    data object Busy : CatalogDocumentResult
}

enum class OnlineCatalogEntryKind(val resource: String) {
    BLUEPRINT("crafts"), MINING("mineables"), MISSION("missions"), WIKELO("missions");

    /** Same ordered fallback as Android; only an empty successful search permits the next word. */
    fun queryCandidates(raw: String): List<String> {
        val query = raw.trim()
        if (query.isEmpty()) return emptyList()
        return buildList {
            add(query)
            if (this@OnlineCatalogEntryKind == WIKELO) {
                val cleaned = query.replace(Regex("(?i)wikelo|维克洛|维科洛|兑换|百货|查询|怎么换|如何换"), " ").trim()
                if (cleaned.isNotBlank() && cleaned != query) add(cleaned)
                if (cleaned.isBlank()) add("维克洛")
            }
        }.distinct()
    }
}

/** Bound a normalized document before rendering, retaining or writing it to a public-data cache. */
fun catalogDocumentIsValid(document: CatalogDocument, resource: String, id: String): Boolean {
    fun text(value: String, limit: Int, required: Boolean = false) = value.length <= limit &&
        (!required || value.isNotBlank()) && value.none { it.isISOControl() && it != '\n' && it != '\r' && it != '\t' }
    if (document.resource != resource || document.id != id || resource !in setOf("crafts", "mineables", "missions", "components")) return false
    if (!text(id, 512, true) || !text(document.title, 1024, true) || !text(document.sourceLabel, 128, true)) return false
    if (listOfNotNull(document.nameCn, document.nameEn).any { !text(it, 1024) } || document.version?.let { !text(it, 128) } == true) return false
    if (document.facts.size > 64 || document.sections.size > 16) return false
    if (document.facts.any { !text(it.label, 256, true) || !text(it.value, 8192, true) }) return false
    if (document.sections.any { !text(it.title, 256, true) || !text(it.body, 32768, true) }) return false
    return document.facts.sumOf { it.label.length + it.value.length }.toLong() +
        document.sections.sumOf { it.title.length + it.body.length }.toLong() <= 131072L
}
