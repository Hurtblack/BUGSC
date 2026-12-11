package com.euedrc.bugsc.data

import org.junit.Assert.*
import org.junit.Test

class MissionIndexVersionTest {
    @Test fun `failed rebuild leaves old nonempty details and relationships unusable for current source`() {
        val persistedVersion = "old-source"
        val oldDetails = mapOf("mission" to "old-title")
        val oldRelationships = mapOf("X" to listOf("old-mission"))
        var detailRead = false
        var relationshipRead = false
        // A failed replacement transaction retains the previous rows and previous metadata.
        val currentDetail = readMatchingMissionIndex("new-source", { persistedVersion }) {
            detailRead = true
            oldDetails["mission"]
        } ?: "current-json-title"
        val currentLinks = readMatchingMissionIndex("new-source", { persistedVersion }) {
            relationshipRead = true
            oldRelationships.getValue("X")
        } ?: listOf("current-json-mission")
        assertEquals("current-json-title", currentDetail)
        assertEquals(listOf("current-json-mission"), currentLinks)
        assertFalse(detailRead)
        assertFalse(relationshipRead)
        assertFalse(oldDetails.isEmpty())
        assertFalse(oldRelationships.getValue("X").isEmpty())
    }

    @Test fun `matching source reads existing payload without parsing full documents`() {
        var payloadReads = 0
        assertEquals("indexed-payload", readMatchingMissionIndex("current", { "current" }) {
            payloadReads++
            "indexed-payload"
        })
        assertEquals(1, payloadReads)
    }
}
