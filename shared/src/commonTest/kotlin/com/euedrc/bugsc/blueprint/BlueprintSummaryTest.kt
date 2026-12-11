package com.euedrc.bugsc.blueprint

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BlueprintSummaryTest {
    private val summary = ScCraftIndexEntry(
        "Test cannon", category = "Weapons / Cannon", craftTimeSeconds = 960, missionCount = 2,
        materials = listOf("Riccite", "Riccite (Ore)", "Riccite", "Titanium"),
    ).toBlueprintSummary(mapOf("Riccite" to "愈金", "Riccite (Ore)" to "愈金矿石", "Titanium" to " ")::get)

    @Test
    fun materialHitsKeepSourceOrderAndMatchBothLanguages() {
        val both = "所需材料 · 愈金（Riccite）、愈金矿石（Riccite (Ore)）"
        assertEquals(both, summary.matchingMaterialsLabel(" rICciTe "))
        assertEquals(both, summary.matchingMaterialsLabel("愈金"))
        assertEquals("所需材料 · 愈金矿石（Riccite (Ore)）", summary.matchingMaterialsLabel("矿石"))
        assertEquals("所需材料 · Titanium", summary.matchingMaterialsLabel("Titan"))
        assertTrue(summary.matches("愈金", "Weapons"))
        assertFalse(summary.matches("愈金", "Armour"))
    }

    @Test
    fun nameAndEmptySearchesKeepCategoryAndTiming() {
        assertTrue(summary.matches("CANNON", "All"))
        assertNull(summary.matchingMaterialsLabel("cannon"))
        assertNull(summary.matchingMaterialsLabel("  "))
        assertEquals("Cannon · 2 个获取任务", summary.listMetadata(true))
        assertEquals("16 分钟", summary.craftTimeLabel())
        assertEquals("1 小时 1 秒", summary.copy(craftTimeSeconds = 3601).craftTimeLabel())
        assertNull(summary.copy(craftTimeSeconds = 0).craftTimeLabel())
    }
}
