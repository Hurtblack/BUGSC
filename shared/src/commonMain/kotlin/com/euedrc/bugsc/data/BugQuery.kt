package com.euedrc.bugsc.data

enum class BugSort {
    UPDATED_AT,
    SEVERITY,
}

data class BugQuery(
    val text: String = "",
    val gpuVendor: String = "不限",
    val cpuVendor: String = "不限",
    val vramCapGB: Int = 0,
    val ramCapGB: Int = 0,
    val typeTags: Set<String> = emptySet(),
    val onlyFavorites: Boolean = false,
    val sort: BugSort = BugSort.UPDATED_AT,
)

/** Shared filtering and ordering rules used by every client. */
object BugQueryEngine {
    private val severityWeight = mapOf("high" to 3, "medium" to 2, "low" to 1)

    fun filter(
        bugs: List<Bug>,
        query: BugQuery = BugQuery(),
        favoriteIds: Set<String> = emptySet(),
    ): List<Bug> {
        val normalizedText = query.text.trim().lowercase()
        val filtered = bugs.filter { bug ->
            (normalizedText.isEmpty() || matchesText(bug, normalizedText)) &&
                (query.typeTags.isEmpty() || query.typeTags.any { it in bug.typeTags }) &&
                matchesVendor(query.gpuVendor, bug.hardware.gpuVendors) &&
                matchesVendor(query.cpuVendor, bug.hardware.cpuVendors) &&
                (query.vramCapGB <= 0 || bug.hardware.vramMinGB <= query.vramCapGB) &&
                (query.ramCapGB <= 0 || bug.hardware.ramMinGB <= query.ramCapGB) &&
                (!query.onlyFavorites || bug.id in favoriteIds)
        }

        return when (query.sort) {
            BugSort.UPDATED_AT -> filtered.sortedByDescending(Bug::updatedAt)
            BugSort.SEVERITY -> filtered.sortedWith(
                compareByDescending<Bug> { severityWeight[it.severity] ?: 0 }
                    .thenByDescending(Bug::updatedAt),
            )
        }
    }

    private fun matchesText(bug: Bug, query: String): Boolean {
        val searchable = buildList {
            add(bug.title)
            add(bug.summary)
            add(bug.description)
            addAll(bug.steps)
            add(bug.notes)
            addAll(bug.typeTags)
            addAll(bug.hardwareKeywords)
            addAll(bug.hardware.gpuVendors)
            addAll(bug.hardware.cpuVendors)
            add(bug.hardware.vramMinGB.toString())
            add(bug.hardware.ramMinGB.toString())
        }.joinToString(" ").lowercase()
        return query in searchable
    }

    private fun matchesVendor(filter: String, vendors: List<String>): Boolean =
        filter.isEmpty() || filter == "不限" || filter in vendors || "Any" in vendors
}
