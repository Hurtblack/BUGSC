package com.euedrc.bugsc.blueprint

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MissionBlueprintLinksTest {
    @Test fun `navigation uses GUID relation arrays independently of actual drops`() {
        val root = JSONObject("""{"blueprintMissions":{"X":["B","A","B","missing"]},"missions":{"A":{"blueprints":[{"nameEn":"X"},{"nameEn":"Y"}]},"B":{"blueprints":[]}}}""")
        val links = missionBlueprintLinks(root, setOf("A", "B"))
        assertEquals(listOf("B", "A"), links.map { it.missionGuid })
        assertTrue(links.all { it.blueprintName == "X" })
        assertEquals(listOf(0, 1), links.map { it.position })
        assertTrue(links.all { it.dropChance == null })
        val mission = RewardMission.fromJson("A", root.getJSONObject("missions").getJSONObject("A"), listOf(DroppedBlueprint("X", .25), DroppedBlueprint("Y", .5)))
        assertEquals(listOf("X", "Y"), mission.blueprints.map { it.nameEn })
    }

    @Test fun `actual drops without navigation relationships do not invent links`() {
        val root = JSONObject("""{"missions":{"A":{"blueprints":[{"nameEn":"X"}]}}}""")
        assertTrue(missionBlueprintLinks(root, setOf("A")).isEmpty())
    }
}
