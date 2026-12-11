package com.euedrc.bugsc.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BugQueryEngineTest {
    @Test
    fun searchesDescriptionsStepsAndHardwareKeywords() {
        assertEquals(listOf("bug_001"), ids(BugQuery(text = "着色器")))
        assertEquals(listOf("bug_006"), ids(BugQuery(text = "Arc")))
    }

    @Test
    fun combinesHardwareAndTypeFilters() {
        val result = BugQueryEngine.filter(
            SAMPLE_BUGS,
            BugQuery(gpuVendor = "AMD", vramCapGB = 8, typeTags = setOf("画面")),
        )
        assertEquals(listOf("bug_003", "bug_006"), result.map(Bug::id))
    }

    @Test
    fun severitySortUsesUpdatedTimeAsTieBreaker() {
        val result = BugQueryEngine.filter(SAMPLE_BUGS, BugQuery(sort = BugSort.SEVERITY))
        assertEquals(listOf("high", "high", "medium", "medium", "medium", "low"), result.map(Bug::severity))
        assertTrue(result[0].updatedAt >= result[1].updatedAt)
    }

    @Test
    fun favoritesAreFilteredByCallerOwnedIds() {
        val result = BugQueryEngine.filter(
            SAMPLE_BUGS,
            BugQuery(onlyFavorites = true),
            favoriteIds = setOf("bug_004"),
        )
        assertEquals(listOf("bug_004"), result.map(Bug::id))
    }

    private fun ids(query: BugQuery): List<String> =
        BugQueryEngine.filter(SAMPLE_BUGS, query).map(Bug::id)
}
