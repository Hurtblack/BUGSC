package com.euedrc.bugsc.catalog

/** One import record. Ship slots are stored separately in their original order. */
data class CatalogPayload(
    val key: String, val summary: String, val detail: String,
    val orderedSlots: List<String> = emptyList(),
)
