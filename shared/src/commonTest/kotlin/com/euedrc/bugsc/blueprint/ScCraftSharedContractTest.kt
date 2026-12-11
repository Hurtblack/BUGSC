package com.euedrc.bugsc.blueprint

import kotlin.test.*

class ScCraftSharedContractTest {
    @Test fun missionTypeLabelUsesSourcePriorityAndNeverEmpty() {
        val catalog = ScCraftCatalog.parse("{}", "{}", "{}", """{"missions":{"legacy":{"missionType":"Mercenary","missionTypeCn":"旧中文"},"fullEn":{"missionTypeCn":"旧中文"}}}""", """{"missions":{"legacy":{},"fullEn":{"missionType":"Investigation"},"unknown":{}}}""")
        assertEquals("旧中文", catalog.mission("legacy")!!.typeLabel)
        assertEquals("Investigation", catalog.mission("fullEn")!!.typeLabel)
        assertEquals("未知", catalog.mission("unknown")!!.typeLabel)
    }

    @Test fun androidJsonCompatibilitySkipsNullArrayEntriesAndPreservesLongIds() {
        val bp = ScCraftBlueprint.parseJson("Compatible", """{"slots":[null,17,{"slot":"FRAME","qualityEffects":[null,false],"allOptions":null}],"missions":[null,{"missionId":9007199254740993,"name":"Exact ID"}]}""")
        assertEquals(listOf("FRAME"), bp.slots.map { it.slot })
        assertTrue(bp.slots.single().qualityEffects.isEmpty())
        assertTrue(bp.slots.single().allOptions.isEmpty())
        assertEquals(9007199254740993L, bp.missions.single().missionId)
        assertTrue(ScCraftBlueprint.parseJson("Null missions", """{"missions":null}""").missions.isEmpty())
        assertTrue(MissionPrerequisites.parseJson("""{"crimeStat":null,"locality":[null,{"name":"Stanton1","nested":{"name":"Stanton2"}}]}""").displayLines().joinToString().contains("Stanton2"))
        assertTrue(MissionPrerequisites.parseJson("""{"crimeStat":null}""").isEmpty)
    }

    @Test fun missionTextCleansOnlyTemplatePlaceholdersAndPreservesBlueprintMarker() {
        assertEquals("在 指定地点 保护 货物[蓝图]", cleanMissionPlaceholders("在 [LOCATION] 保护 [OBJECTS][蓝图]"))
    }
    @Test fun prerequisitesKeepAllSourceKnownConditionsAlongsideOpaqueTags() {
        val prerequisites = MissionPrerequisites.parseJson("""{"crimeStat":{"min":0,"max":2,"includeWhenSharing":true},"completedContractTags":{"requiredCountValue":1,"tags":["opaque"]},"locality":[{"name":"Stanton1"},{"name":"Stanton4"}]}""")
        val text = prerequisites.displayLines().joinToString("\n")
        assertTrue(text.contains("0 ~ 2"))
        assertTrue(text.contains("共享"))
        assertTrue(text.contains("Stanton1") && text.contains("Stanton4"))
        assertTrue(text.contains("可读任务名暂不可用"))
        assertFalse(text.contains("opaque"))
    }

    @Test fun namedAndUnresolvedPrerequisitesKeepTheirDistinctConditions() {
        val conditions = MissionPrerequisites.parseJson(
            """{"completedContractTags":{"tags":["required","unknown"],"excludedTags":["excluded"],"requiredCountValue":1},
               "contractTitlesByTag":{"required":["任务甲","任务乙"],"excluded":["任务丙"]}}"""
        )
        val (required, excluded) = conditions.displayLines()
        assertTrue("2 项内部标记中至少满足 1 项" in required && "任务甲、任务乙" in required)
        assertTrue("另有 1 项" in required && "任务丙" !in required)
        assertTrue("需不具备" in excluded && "任务丙" in excluded && "暂不可用" !in excluded)
    }

    @Test fun androidNumberFormattingKeepsHalfUpAndMagnitudeRules() {
        assertEquals("12.3", ScCraftStatPresenter.value(12.25))
        assertEquals("-12.3", ScCraftStatPresenter.value(-12.25))
        assertEquals("1.01", ScCraftStatPresenter.value(1.005))
        assertEquals("1,235", ScCraftStatPresenter.value(1234.5))
        assertEquals("0", ScCraftStatPresenter.value(0.0))
        assertEquals("0.1235", ScCraftStatPresenter.value(.12345))
        assertEquals("+12.35", ScCraftStatPresenter.signedFixed(12.345, 2))
    }

    @Test fun closedSegmentsAndAbsolutePipsSumWithoutClamping() {
        val first = ScCraftEffect("Pips", "statname_gpp_itemresource_powergeneration", 0, 249, -2.0, -2.0)
        val next = first.copy(qualityMin = 250, qualityMax = 699, modifierAtMin = -1.0, modifierAtMax = 0.0)
        assertEquals(0.0, first.deltaAt(250))
        assertEquals(-2.0, first.deltaAt(249))
        assertEquals(-1.0, next.deltaAt(250))
        assertEquals(0.0, next.deltaAt(699))
        assertEquals(0.0, next.deltaAt(700))
        val regular = ScCraftEffect("Health", "health", 200, 800, .8, 1.2)
        assertEquals(0.0, regular.deltaAt(199))
        assertEquals(-.2, regular.deltaAt(200), 1e-12)
        assertEquals(.2, regular.deltaAt(800), 1e-12)
    }

    @Test fun optionsKeepQualityAndDefaultTo500RegardlessOfMinimum() {
        val bp = ScCraftBlueprint.parseJson("Synthetic", """{"slots":[{"slot":"FRAME","material":"Iron","quantityScu":1,"minQuality":900,"qualityEffects":[],"allOptions":[{"name":"Copper","quantityScu":2,"minQuality":750},{"name":"Beryl","quantityScu":3,"minQuality":800}]}]}""")
        val selection = ScCraftSelection(bp)
        assertEquals(500, selection.quality("FRAME"))
        selection.setQuality("FRAME", 0)
        selection.selectOption("FRAME", 1)
        assertEquals(0, selection.quality("FRAME"))
        assertEquals("Beryl", selection.option("FRAME").name)
        assertEquals(3.0, selection.option("FRAME").quantityScu)
        assertEquals(800, selection.option("FRAME").minQuality)
        assertEquals(2, bp.slots.single().allOptions.size)
    }

    @Test fun unknownBasesRemainUnavailableAndRecoilIsRelative() {
        val bp = ScCraftBlueprint.parseJson("Unknown", """{"slots":[{"slot":"FRAME","qualityEffects":[{"stat":"Mystery","statLocKey":"unknown","modifierAtMin":0.9,"modifierAtMax":1.1},{"stat":"Recoil Kick","statLocKey":"statname_gpp_weapon_recoil_kick","modifierAtMin":1.4,"modifierAtMax":0.6}]}]}""")
        val rows = ScCraftStatPresenter.rows(bp, emptyMap(), mapOf("FRAME" to 1000))
        assertEquals("暂无基准", rows.single { it.statKey == "unknown" }.base)
        val recoil = rows.single { it.statKey == "statname_gpp_weapon_recoil_kick" }
        assertEquals("+0.00%", recoil.base)
        assertEquals("-40.00%", recoil.enhanced)
        assertEquals(".", recoil.change)
        assertEquals("变化：—", recoil.changeLabel)
        val neutral = ScCraftStatPresenter.rows(bp, mapOf("unknown" to 100.0)).single { it.statKey == "unknown" }
        assertEquals("无变化", neutral.changeLabel)
    }

    @Test fun emptyTranslationFallsBackAndOptionMaterialSearchCombinesCategory() {
        val catalog = ScCraftCatalog.parse("""{"blueprints":{"Example":{"category":"Vehiclegear / Power","slots":[{"slot":"FRAME","material":"Iron","allOptions":[{"name":"Beryl","quantityScu":2,"minQuality":900}]}]}}}""", """{"items_by_en":{"Example":"","Beryl":"绿柱石"}}""", "{}", "{}", "{}")
        assertEquals(listOf("Example"), catalog.search(" 绿柱石 ", "Vehiclegear").map { it.nameEn })
        assertTrue(catalog.search("Beryl", "Armour").isEmpty())
        assertEquals("Example", catalog.displayName("Example"))
    }
}
