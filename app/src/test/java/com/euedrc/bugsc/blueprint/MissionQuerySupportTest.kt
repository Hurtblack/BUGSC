package com.euedrc.bugsc.blueprint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

class MissionQuerySupportTest {

    @Test
    fun `display fields prefer Chinese and expose searchable metadata`() {
        val mission = sampleMission(
            title = "[DESTINATION] Errand",
            titleCn = "[DESTINATION] 跑腿",
            factionName = "Headhunters",
            factionNameCn = "猎头帮",
            systems = listOf("Pyro"),
            locations = listOf(
                MissionLocation("Last Landings", "终末降落点", "Pyro", "派罗", "Terminus", null, "Outpost")
            ),
            destinations = listOf(
                MissionLocation("Rustville", "锈镇", "Pyro", "派罗", "Pyro I", null, "Destination")
            ),
        )

        // displayTitle 会把英文模板占位符洗成中文（cleanMissionPlaceholders）
        assertEquals("目的地 跑腿", mission.displayTitle)
        assertEquals("猎头帮", mission.displayFaction)
        assertEquals("Pyro", mission.displaySystems)
        assertTrue(mission.searchTokens.contains("猎头帮"))
        assertTrue(mission.searchTokens.contains("Last Landings"))
    }

    @Test
    fun `mission filter matches query system and faction together`() {
        val missions = listOf(
            sampleMission(titleCn = "赏金任务", factionNameCn = "猎头帮", systems = listOf("Pyro")),
            sampleMission(titleCn = "送货任务", factionNameCn = "十字军安保", systems = listOf("Stanton")),
        )

        val filtered = missions.filter { mission ->
            mission.matchesMissionQuery(query = "赏金", selectedSystem = "Pyro", selectedFaction = "猎头帮")
        }

        assertEquals(1, filtered.size)
        assertEquals("赏金任务", filtered.first().displayTitle)
    }

    @Test
    fun `mission query also matches by location and faction`() {
        val mission = sampleMission(
            titleCn = "清理据点",
            factionNameCn = "猎头帮",
            systems = listOf("Pyro"),
            locations = listOf(
                MissionLocation("Last Landings", "终末降落点", "Pyro", "派罗", "Terminus", null, "Outpost")
            ),
        )

        assertTrue(mission.matchesMissionQuery(query = "终末", selectedSystem = "__all__", selectedFaction = "__all__"))
        assertTrue(mission.matchesMissionQuery(query = "猎头", selectedSystem = "__all__", selectedFaction = "__all__"))
    }

    @Test
    fun `special filters distinguish illegal and lawful missions`() {
        val lawful = sampleMission(titleCn = "合法赏金", illegal = false)
        val illegal = sampleMission(titleCn = "非法回收", illegal = true)

        assertTrue(lawful.matchesMissionQuery("", "__all__", "__all__", MissionSpecialFilter.LAWFUL))
        assertTrue(illegal.matchesMissionQuery("", "__all__", "__all__", MissionSpecialFilter.ILLEGAL))
        assertFalse(illegal.matchesMissionQuery("", "__all__", "__all__", MissionSpecialFilter.LAWFUL))
    }

    @Test
    fun `prerequisites expose crime tags and readable location names without leaking raw json`() {
        val prerequisites = MissionPrerequisites.fromJson(
            JSONObject(
                """
                {
                  "crimeStat":{"min":0,"max":2,"includeWhenSharing":false},
                  "completedContractTags":{"tags":["tag-a"],"excludedTags":["tag-b"]},
                  "locationProperty":{"resolvedLocations":[
                    {"name":"Hurston","system":"Stanton"},
                    {"name":"Aberdeen","planet":"Hurston"}
                  ]}
                }
                """.trimIndent()
            )
        )

        assertEquals(0, prerequisites.crimeStatMin)
        assertEquals(2, prerequisites.crimeStatMax)
        assertEquals(listOf("tag-a"), prerequisites.requiredContractTags)
        assertEquals(listOf("tag-b"), prerequisites.excludedContractTags)
        assertEquals(listOf("Hurston", "Stanton", "Aberdeen"), prerequisites.locationNames)
    }

    @Test
    fun `shared query accepts lightweight indexed summaries without full locations`() {
        val summary = sampleMission(titleCn = "摘要", systems = listOf("Pyro", "Pyro"))
            .copy(locations = emptyList(), destinations = emptyList(), indexedSearchTokens = "Indexed Last Landings", rewardUec = 12)
        val richer = sampleMission(titleCn = "另一任务", systems = listOf("Stanton"))
            .copy(indexedSearchTokens = "Indexed Last Landings", rewardUec = 9007199254740993L)
        assertEquals(listOf("Pyro", "Stanton"), MissionQuery.systems(listOf(summary, richer)))
        assertEquals(listOf("猎头帮"), MissionQuery.factions(listOf(summary, richer)))
        assertEquals(listOf(9007199254740993L, 12L), MissionQuery.search(listOf(summary, richer), " last LANDINGS ").map { it.rewardUec })
        assertEquals(listOf(summary), MissionQuery.search(listOf(summary, richer), "LAST LANDINGS", "Pyro", "猎头帮", MissionSpecialFilter.LAWFUL))
    }

    private fun sampleMission(
        title: String? = null,
        titleCn: String? = null,
        factionName: String? = "Headhunters",
        factionNameCn: String? = "猎头帮",
        systems: List<String> = listOf("Pyro"),
        locations: List<MissionLocation> = emptyList(),
        destinations: List<MissionLocation> = emptyList(),
        illegal: Boolean? = false,
    ) = RewardMission(
        guid = "m1",
        debugName = "debug",
        category = "career",
        missionType = "Mercenary",
        missionTypeCn = "雇佣兵",
        title = title,
        titleCn = titleCn,
        description = null,
        descriptionCn = null,
        factionName = factionName,
        factionNameCn = factionNameCn,
        canBeShared = true,
        illegal = illegal,
        onceOnly = false,
        isCombat = true,
        timeToComplete = 10.0,
        rewardUec = 48250,
        buyIn = null,
        minStanding = null,
        maxStanding = null,
        factionRewards = emptyList(),
        availableSystems = systems,
        pyroRegion = emptyList(),
        rewardChance = null,
        locations = locations,
        destinations = destinations,
        blueprintRewards = emptyList(),
        hasPersonalCooldown = false,
        personalCooldownTime = 0,
        abandonedCooldownTime = 0,
        maxPlayersPerInstance = 1,
        availableInPrison = false,
        canReacceptAfterAbandoning = true,
        canReacceptAfterFailing = false,
        blueprints = listOf(DroppedBlueprint("Test Blueprint", 0.25)),
    )
}
