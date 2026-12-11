package com.euedrc.bugsc.mining

import kotlin.test.*

class MiningCatalogContractTest {
    private fun parse(elements: String, compositions: String = "{}", locations: String = "[]", translations: String = "{}", locationTranslations: String = "{}") =
        MiningCatalog.parse("""{"mineableElements":$elements,"compositions":$compositions,"locations":$locations}""", translations, locationTranslations)

    @Test fun mergeUsesDisplayNamePriorityFirstTieAndRetainsEveryGuid() {
        val c = parse("""{"a":{"name":"A","rarity":"rare"},"b":{"name":"B","scanSignature":0},"c":{"name":"C","scanSignature":10},"d":{"name":"D"}}""", translations = """{"translations":{"A":"同名","B":"同名","C":"同名","D":" "}}""")
        assertEquals(4, c.elements.size)
        assertEquals(listOf("d", "b"), c.minerals.map { it.guid })
        assertEquals("b", c.minerals.single { it.displayName == "同名" }.guid)
        assertEquals(listOf("a", "b", "c"), c.aliases["同名"])
        assertEquals("D", c.elements["d"]!!.displayName)
        assertFalse(c.elements["d"]!!.isFpsOnly)
        assertEquals(2, c.search("", MiningCatalog.FPS).size)
        assertEquals(1, c.search(" b ").size)
        assertTrue(c.search("rare").isEmpty())
        assertEquals(0.0, c.elements["d"]!!.density)
        assertNull(c.elements["d"]!!.scanSignature)
    }

    @Test fun occurrenceUsesFirstPartAllDepositWeightsAndNoGroupMultiplier() {
        val c = parse("""{"a":{"name":"Ore"}}""", """{"c":{"parts":[{"elementGuid":"a","minPercent":2.82,"maxPercent":6.82,"probability":0.5},{"elementGuid":"a","minPercent":99}]}}""", """[{"locationName":"Place","system":"System","locationType":"unknown","groups":[{"groupName":"first","groupProbability":99,"deposits":[{"compositionGuid":"c","relativeProbability":2},{"presetName":"Salvage","relativeProbability":6}]}]}]""", locationTranslations = """{"locations":{"Place":" "}}""")
        assertEquals(2, c.findElementOccurrences("a").size)
        val row = c.occurrences("a").single()
        assertEquals(0.25, row.probabilityInGroup)
        assertEquals(0.125, row.overallProbability)
        assertEquals(2.82, row.minPercent)
        assertEquals(1, row.composition.minimumDistinctElements)
        assertNull(row.location.locationNameCn)
        assertNull(row.location.locationTypeCn)
        assertEquals("含量 3-7% · 组合概率 50% · 出现权重 25.0%", MiningPresenter.occurrence(row))
    }

    @Test fun duplicateNamesAndLocationsChooseHighestOverallFirstTieAndDoNotTruncate() {
        val locations = (0..70).joinToString(",", "[", "]") { i -> """{"locationName":"L$i","system":"S","groups":[{"deposits":[{"compositionGuid":"c","relativeProbability":1}]}]}""" }
        val c = parse("""{"a":{"name":"Ore"},"b":{"name":"Ore"}}""", """{"c":{"parts":[{"elementGuid":"a"},{"elementGuid":"b"}]}}""", locations)
        assertEquals(71, c.occurrences("a").size)
        assertEquals(1.0, c.occurrences("a").first().part.probability)
        assertEquals("a", c.occurrences("a").first().element.guid)
        assertTrue(c.search("L1").isEmpty())
        assertTrue(c.search("S").isEmpty())
        assertTrue(parse("{}").minerals.isEmpty())
        assertTrue(parse("""{"a":{"name":"Event"}}""").occurrences("a").isEmpty())
        assertFails { MiningCatalog.parse("broken", "{}", "{}") }
    }
    @Test fun highestLocationWinsAcrossAliasGuidsAndEqualHighestKeepsFirstSourceRow() {
        val c = parse("""{"a":{"name":"Ore"},"b":{"name":"Ore"}}""", """{"c":{"parts":[{"elementGuid":"a","probability":0.25},{"elementGuid":"b","probability":0.75}]},"d":{"parts":[{"elementGuid":"b","probability":0.75}]}}""", """[{"locationName":"Same","system":"Z","groups":[{"groupName":"first","deposits":[{"compositionGuid":"c","relativeProbability":1}]},{"groupName":"tie","deposits":[{"compositionGuid":"d","relativeProbability":1}]}]},{"locationName":"Other","system":"A","groups":[{"deposits":[{"compositionGuid":"c","relativeProbability":1}]}]}]""")
        val rows = c.occurrences("a")
        assertEquals(listOf("Other", "Same"), rows.map { it.location.locationName })
        assertEquals(0.75, rows.last().overallProbability)
        assertEquals("b", rows.last().element.guid)
        assertEquals("first", rows.last().groupName)
    }

    @Test fun nonPositiveTotalUsesOneAndOptionalFieldsUseAndroidDefaults() {
        val c = parse("""{"a":{"name":"Ore"}}""", """{"c":{"parts":[{"elementGuid":"a"}]}}""", """[{"locationName":"Zero","groups":[{"deposits":[{"compositionGuid":"c","relativeProbability":0}]}]},{"locationName":"Negative","groups":[{"deposits":[{"compositionGuid":"c","relativeProbability":-2}]}]}]""")
        assertEquals(0.0, c.findElementOccurrences("a").first().overallProbability)
        assertEquals(-2.0, c.findElementOccurrences("a").last().probabilityInGroup)
        val row = c.occurrences("a").first()
        assertEquals(1.0, row.part.probability)
        assertEquals(0.0, row.minPercent)
        assertEquals(0.0, row.maxPercent)
        assertEquals(1.0, row.location.groups.single().groupProbability)
        assertEquals(0.0, c.elements["a"]!!.optimalWindowMidpoint)
    }

    @Test fun validEmptyRequiresAllThreeDomainContainersAndInvalidSchemaFails() {
        assertTrue(MiningCatalog.parse("""{"mineableElements":{},"compositions":{},"locations":[]}""", "{}", "{}").minerals.isEmpty())
        listOf(
            "{}",
            """{"mineableElements":[],"compositions":{},"locations":[]}""",
            """{"mineableElements":{},"compositions":[],"locations":[]}""",
            """{"mineableElements":{},"compositions":{},"locations":{}}""",
            """{"mineableElements":{"a":{}},"compositions":{},"locations":[]}""",
            """{"mineableElements":{"a":{"name":null}},"compositions":{},"locations":[]}""",
            """{"mineableElements":{},"compositions":{"c":{}},"locations":[]}""",
            """{"mineableElements":{},"compositions":{"c":{"parts":[{}]}},"locations":[]}""",
        ).forEach { invalid -> assertFails("Invalid schema must fail: $invalid") { MiningCatalog.parse(invalid, "{}", "{}") } }
    }

    @Test fun rawNameSearchRetainsWhitespaceSemanticsWhilePageSearchTrims() {
        val c = parse("""{"a":{"name":"Iron","rarity":"common"},"b":{"name":"Event"}}""")
        assertTrue(c.searchElements(" Iron ").isEmpty())
        assertEquals(listOf("a"), c.search(" Iron ").map { it.guid })
        assertEquals(2, c.searchElements("  ").size)
        assertEquals("a", c.getElementByName("Iron")!!.guid)
        assertNull(c.getElementByName("iron"))
        assertEquals(listOf("b"), c.elementsByRarity(null).map { it.guid })
    }

    @Test fun requiredNamesAndElementGuidsRejectNonStringsAndBlankValues() {
        listOf("false", "42", "\" \"").forEach { invalid ->
            assertFails { parse("""{"a":{"name":$invalid}}""") }
            assertFails { parse("{}", """{"c":{"parts":[{"elementGuid":$invalid}]}}""") }
        }
        assertEquals(" Iron ", parse("""{"a":{"name":" Iron "}}""").elements["a"]!!.nameEn)
    }

}
