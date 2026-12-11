package com.euedrc.bugsc.blueprint

import kotlin.test.*

/** Task query and blueprint navigation must project the same complete local records. */
class MissionCatalogContractTest {
    private val legacy = """{"blueprintMissions":{"Actual":["m"],"Relationship only":["m"]},"missions":{"m":{"missionType":"LegacyType","titleCn":"旧标题","illegal":true,"rewardUec":99,"blueprints":[{"nameEn":"Actual","dropChance":0.125}]},"legacy":{"title":"Legacy only"}}}"""
    private val full = """{"missions":{"m":{"title":"English title","missionType":"Delivery","illegal":false,"rewardUec":0,"timeToComplete":31.3,"locations":[{"name":"Last Landings","system":"Pyro"}],"blueprintRewards":[{"poolName":"pool","chance":0.25,"trigger":"completion"}]},"unknown":{"missionTypeCn":"燃料补给"}}}"""

    @Test fun blueprintProjectionUsesActualDropsRatherThanReverseRelationshipsAndTitleFallback() {
        val catalog = ScCraftCatalog.parse("{}", "{}", "{}", legacy, full)
        assertEquals(listOf("Actual"), catalog.mission("m")!!.blueprintRewards)
        assertEquals("燃料补给", catalog.mission("unknown")!!.title)
        assertEquals("Legacy only", catalog.mission("legacy")!!.title)
    }

    @Test fun completeCatalogPreservesPrecisionFalseZeroAndFiltersWithAndSemantics() {
        val catalog = MissionCatalog.parse(full, legacy)
        assertEquals(3, catalog.missions.size)
        val mission = catalog.mission("m")!!
        assertEquals(31.3, mission.timeToComplete)
        assertEquals(0L, mission.rewardUec)
        assertEquals(false, mission.illegal)
        assertEquals(0.125, mission.blueprints.single().dropChance)
        assertEquals("pool", mission.blueprintRewards.single().poolName)
        assertEquals(listOf("m"), catalog.search(" last LANDINGS ", "__all__", "__all__", MissionSpecialFilter.LAWFUL).map { it.guid })
        assertTrue(catalog.search("Last Landings", "Stanton", "__all__").isEmpty())
        assertTrue(catalog.search("", "__all__", "__all__", MissionSpecialFilter.ILLEGAL).none { it.guid == "unknown" })
    }

    @Test fun nullableOptionalFieldsAndExactLongValuesRemainCompatibleWithAndroidJson() {
        val catalog = MissionCatalog.parse("""{"missions":{"m":{"rewardUec":9007199254740993,"locations":[null,17,{"name":"Valid"}],"minStanding":null,"factionRewards":[null,{"amount":9007199254740993}],"availableSystems":null}}}""", "{}")
        val mission = catalog.mission("m")!!
        assertEquals(9007199254740993L, mission.rewardUec)
        assertEquals(9007199254740993L, mission.factionRewards.single().amount)
        assertEquals(listOf("Valid"), mission.locations.map { it.name })
        assertNull(mission.minStanding)
        assertTrue(mission.availableSystems.isEmpty())
    }

    @Test fun searchingExcludesDescriptionAndDropNamesAndTreatsUnknownLegalityStrictly() {
        val catalog = MissionCatalog.parse("""{"missions":{"m":{"title":"Title","description":"forbidden-description","illegal":null}}}""", """{"missions":{"m":{"blueprints":[{"nameEn":"forbidden-blueprint"}]}}}""")
        assertTrue(catalog.search("forbidden-description").isEmpty())
        assertTrue(catalog.search("forbidden-blueprint").isEmpty())
        assertEquals(1, catalog.search("").size)
        assertTrue(catalog.search("", specialFilter = MissionSpecialFilter.LAWFUL).isEmpty())
        assertTrue(catalog.search("", specialFilter = MissionSpecialFilter.ILLEGAL).isEmpty())
    }
    @Test fun prerequisitesKeepCandidateCountSeparateFromRequiredCount() {
        val conditions = MissionPrerequisites.parseJson("""{"completedContractTags":{"requiredCountValue":1,"tags":["opaque-a","opaque-b"]}}""")
        val lines = conditions.displayLines().joinToString()
        assertTrue(lines.contains("2 项内部标记中至少满足 1 项"), lines)
        assertTrue(lines.contains("可读任务名暂不可用"))
        assertFalse(lines.contains("opaque-a"))
    }

    @Test fun translatedFactionFallbackRemainsSearchableWithAndWithoutIndexedTokens() {
        val mission = MissionCatalog.parse("""{"missions":{"holiday":{"title":"Task","factionName":"HolidayOrg","factionNameCn":"","illegal":false}}}""", "{}").missions.single()
        assertEquals("光灯节", mission.displayFaction)
        assertTrue(mission.matchesMissionQuery(" 光灯节 ", "__all__", "__all__"))
        val oldSummary = mission.copy(indexedSearchTokens = "Task\nHolidayOrg\n")
        assertTrue(oldSummary.matchesMissionQuery("光灯节", "__all__", "光灯节", MissionSpecialFilter.LAWFUL))
    }

    @Test fun duplicateRelationshipGuidsKeepFirstSeenOrderWithoutChangingActualDrops() {
        val catalog = ScCraftCatalog.parse("{}", "{}", "{}", """{"blueprintMissions":{"X":["B","A","B"]},"missions":{"A":{"title":"A","blueprints":[{"nameEn":"X"},{"nameEn":"X"}]},"B":{"title":"B"}}}""", "{}")
        assertEquals(listOf("B", "A"), catalog.missionsFor("X").map { it.guid })
        assertEquals(listOf("X", "X"), catalog.missionCatalog.mission("A")!!.blueprints.map { it.nameEn })
    }

    @Test fun missingMissionRewardsSortAfterZeroAndNegativeWithoutReorderingTies() {
        val full = """{"missions":{"unknown":{"title":"a"},"zero":{"rewardUec":0},"negative":{"rewardUec":-1},"unknown2":{"title":"b"},"zero2":{"rewardUec":0}}}"""
        val missions = MissionCatalog.parse(full, "{}")
        assertEquals(listOf("zero", "zero2", "negative", "unknown", "unknown2"), missions.search().map { it.guid })
    }

}
