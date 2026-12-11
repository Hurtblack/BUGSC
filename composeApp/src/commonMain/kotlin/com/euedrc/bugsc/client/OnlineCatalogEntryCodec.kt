package com.euedrc.bugsc.client

import kotlinx.serialization.json.*

/** A versioned, bounded public display cache, independent of provider protocols. */
internal object OnlineCatalogEntryCodec {
    fun encode(kind: OnlineCatalogEntryKind, value: OnlineCatalogEntrySnapshot): String {
        require(value.query.isNotBlank() && value.query.length <= 512 && value.entries.size <= 3)
        require(value.entries.map { it.hit.id }.distinct().size == value.entries.size)
        val result = buildJsonObject {
            put("schema", 1); put("kind", kind.name); put("query", value.query)
            putJsonArray("entries") {
                value.entries.forEach { row ->
                    val hit = row.hit
                    require(hit.resource == kind.resource && hit.id.isNotBlank() && hit.id.length <= 512 && hit.title.isNotBlank() && hit.title.length <= 1024)
                    add(buildJsonObject {
                        put("id", hit.id); put("title", hit.title)
                        hit.nameCn?.let { require(it.length <= 1024); put("nameCn", it) }
                        hit.nameEn?.let { require(it.length <= 1024); put("nameEn", it) }
                        row.document?.let { document ->
                            require(catalogDocumentIsValid(document, kind.resource, hit.id))
                            put("savedAt", requireNotNull(row.savedAt).also { require(it >= 0) })
                            putJsonObject("document") {
                                put("title", document.title); put("sourceLabel", document.sourceLabel)
                                document.version?.let { put("version", it) }; document.nameCn?.let { put("nameCn", it) }; document.nameEn?.let { put("nameEn", it) }
                                putJsonArray("facts") { document.facts.forEach { add(buildJsonObject { put("label", it.label); put("value", it.value) }) } }
                                putJsonArray("sections") { document.sections.forEach { add(buildJsonObject { put("title", it.title); put("body", it.body) }) } }
                            }
                        }
                    })
                }
            }
        }.toString()
        require(result.encodeToByteArray().size <= ONLINE_CATALOG_CACHE_MAX_BYTES)
        return result
    }

    fun decode(kind: OnlineCatalogEntryKind, raw: String): OnlineCatalogEntrySnapshot {
        require(raw.length <= ONLINE_CATALOG_CACHE_MAX_BYTES && raw.encodeToByteArray().size <= ONLINE_CATALOG_CACHE_MAX_BYTES)
        checkDepth(raw)
        val root = Json.parseToJsonElement(raw).jsonObject
        require(root.number("schema") == 1L && root.requiredText("kind") == kind.name)
        val rows = root.array("entries").map { item ->
            val row = item.jsonObject
            val hit = CatalogHit(kind.resource, row.requiredText("id"), row.requiredText("title"), row.text("nameCn"), row.text("nameEn"))
            val document = row["document"]?.takeUnless { it == JsonNull }?.jsonObject?.let { doc ->
                CatalogDocument(kind.resource, hit.id, doc.requiredText("title"), doc.requiredText("sourceLabel"), doc.text("version"), doc.text("nameCn"), doc.text("nameEn"),
                    doc.array("facts").map { fact -> fact.jsonObject.let { CatalogDocumentFact(it.requiredText("label"), it.requiredText("value")) } },
                    doc.array("sections").map { section -> section.jsonObject.let { CatalogDocumentSection(it.requiredText("title"), it.requiredText("body")) } })
            }
            OnlineCatalogEntryView(hit, document, true, if (document != null) row.number("savedAt") else null)
        }
        val value = OnlineCatalogEntrySnapshot(root.requiredText("query"), rows)
        encode(kind, value) // Validate budgets and required identity fields, including older optional omissions.
        return value
    }

    private fun JsonObject.text(key: String): String? = this[key]?.takeUnless { it == JsonNull }?.let {
        (it as? JsonPrimitive)?.takeIf { primitive -> primitive.isString }?.content ?: error("Invalid cached text")
    }
    private fun JsonObject.requiredText(key: String) = requireNotNull(text(key))
    private fun JsonObject.number(key: String): Long? = this[key]?.takeUnless { it == JsonNull }?.let {
        (it as? JsonPrimitive)?.takeUnless { primitive -> primitive.isString }?.longOrNull ?: error("Invalid cached number")
    }
    private fun JsonObject.array(key: String): JsonArray = this[key]?.let { it as? JsonArray ?: error("Invalid cached list") } ?: JsonArray(emptyList())
    private fun checkDepth(raw: String) {
        var depth = 0; var quoted = false; var escaped = false
        for (char in raw) {
            if (quoted) { if (escaped) escaped = false else if (char == '\\') escaped = true else if (char == '"') quoted = false }
            else when (char) { '"' -> quoted = true; '{', '[' -> { depth++; require(depth <= 16) }; '}', ']' -> { depth--; require(depth >= 0) } }
        }
        require(depth == 0 && !quoted)
    }
}
