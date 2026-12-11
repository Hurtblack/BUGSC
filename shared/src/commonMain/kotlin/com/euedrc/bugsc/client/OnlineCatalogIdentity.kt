package com.euedrc.bugsc.client

/** A local display identity; [key] stays separate from provider IDs and calculated local data. */
data class CatalogLocalIdentity(
    val resource: String,
    val key: String,
    val stableIds: List<String> = emptyList(),
    val names: List<String> = emptyList(),
)

/**
 * Attach only an unambiguous document from the same resource. Stable IDs take precedence over
 * explicit bilingual name aliases; titles, substring matches and list order are not identities.
 */
fun matchCatalogDocument(
    local: CatalogLocalIdentity,
    localIdentities: List<CatalogLocalIdentity>,
    documents: List<CatalogDocument>,
): CatalogDocument? {
    val locals = localIdentities.distinct().filter { it.resource == local.resource && it.key.isNotBlank() }
    val target = locals.singleOrNull { it.key == local.key } ?: return null
    data class Match(val local: CatalogLocalIdentity, val document: CatalogDocument, val strength: Int)
    val matches = documents.distinct().mapNotNull { document ->
        if (!catalogDocumentIsValid(document, local.resource, document.id)) return@mapNotNull null
        val id = catalogEntityIdentity(document.id)
        val stable = locals.filter { candidate -> id.isNotEmpty() && candidate.stableIds.any { catalogEntityIdentity(it) == id } }
        if (stable.isNotEmpty()) {
            stable.singleOrNull()?.let { Match(it, document, 2) }
        } else {
            val names = listOfNotNull(document.nameCn, document.nameEn).map(::catalogNameIdentity).filter(String::isNotEmpty).toSet()
            val byName = locals.filter { candidate -> candidate.names.any { catalogNameIdentity(it).let { name -> name.isNotEmpty() && name in names } } }
            byName.singleOrNull()?.let { Match(it, document, 1) }
        }
    }.filter { it.local == target }
    val strength = matches.maxOfOrNull { it.strength } ?: return null
    return matches.filter { it.strength == strength }.map { it.document }.distinct().singleOrNull()
}

private fun catalogEntityIdentity(raw: String): String = raw.trim().substringAfterLast('.').lowercase()
    .takeUnless { it.contains("uninitialized") }.orEmpty()

private fun catalogNameIdentity(raw: String): String = raw.lowercase().takeUnless { it.contains("uninitialized") }
    ?.filter(Char::isLetterOrDigit).orEmpty()
