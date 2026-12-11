package com.euedrc.bugsc.wikelo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WikeloCatalogContractTest {
    @Test
    fun combinesPageFiltersWithoutMatchingAcrossFieldsOrExtraMaterialMetadata() {
        val catalog = parse(
            """
            {"prerequisites":[{"name_en":"First","branch":"prerequisite","category":"开场"}],
             "trades":[
                {"name_en":"BLUE","name_cn":"甲","branch":"vehicle","category":"乙",
                 "reward_item":"Specimen | Tag","materials":[{"name_cn":"已辨认的材料"}],"notes":"secret"},
                {"name_en":"Blue disabled","branch":"vehicle","category":"乙","available":false},
                {"name_en":"Blue wrong category","branch":"vehicle","category":"甲"},
                {"name_en":"Blue wrong branch","branch":"other","category":"乙"},
                {"name_en":"Blue unknown branch","branch":"unknown","category":"乙"}]}
            """,
            """
            {"materials":[{"name_cn":"已辨认的材料","name_en":"English-only","acquisition":["source"]}]}
            """,
        )

        assertEquals(listOf("开场", "乙", "甲"), catalog.categoriesIn(null))
        assertEquals(
            listOf("BLUE", "Blue disabled"),
            catalog.filterTrades(WikeloBranch.VEHICLE, "乙", "  bLuE  ", false).map { it.nameEn },
        )
        assertEquals(
            listOf("BLUE"),
            catalog.filterTrades(WikeloBranch.VEHICLE, "乙", "blue", true).map { it.nameEn },
        )
        assertEquals("First", catalog.trades.first().nameEn)
        assertEquals("BLUE", catalog.search("Specimen | Tag").single().nameEn)
        assertEquals("BLUE", catalog.search("已辨认").single().nameEn)
        for (query in listOf("甲|blue", "English-only", "source", "secret", "ＢＬＵＥ")) {
            assertTrue(catalog.search(query).isEmpty(), query)
        }
    }

    @Test
    fun resolvesExactIdentitiesBeforeFuzzyMatchesAndPreservesSourceRowsAndUses() {
        val catalog = parse(
            """
            {"prerequisites":[],"trades":[
                {"name_en":"Uses alloy","branch":"other","materials":[{"name_cn":"合金全套（完好）"},
                   {"name_cn":"合金"}]},
                {"name_en":"Uses exact English","branch":"vehicle","materials":[{"name_cn":"合金 Grade B"}]},
                {"name_en":"Uses placeholder","branch":"vehicle","materials":[{"name_cn":"-"}]}]}
            """,
            """
            {"materials":[
                {"name_cn":"合金","name_en":"Alloy","category":"first",
                 "acquisition":["甲","乙"],"note":"旧来源说明","synthesis":"第一份配方"},
                {"name_cn":"合金","name_en":"Alloy","category":"second",
                 "acquisition":["乙","丙"],"note":"新来源说明","synthesis":"第二份配方"},
                {"name_cn":"-","name_en":"合金 Grade B","acquisition":["独立途径"]},
                {"name_cn":"-","name_en":"Grade C","acquisition":["其他途径"]},
                {"name_cn":"-","name_en":" ","acquisition":["无身份途径"]}]}
            """,
        )

        val item = assertNotNull(catalog.materialFor("合金全套（完好）"))
        assertEquals(listOf("甲", "乙", "丙"), item.acquisition)
        assertEquals(listOf("旧来源说明", "新来源说明"), item.records.map { it.note })
        assertEquals(listOf("第一份配方", "第二份配方"), item.records.map { it.synthesis })
        assertEquals(listOf("Uses alloy"), catalog.tradesUsing(item).map { it.nameEn })
        assertEquals("合金全套（完好）", catalog.tradesUsing(item).first().materials.first().nameCn)
        val exactEnglish = assertNotNull(catalog.materialFor("合金 Grade B"))
        assertEquals(listOf("独立途径"), exactEnglish.acquisition)
        assertEquals(listOf("Uses exact English"), catalog.tradesUsing(exactEnglish).map { it.nameEn })
        assertEquals(listOf("其他途径"), catalog.acquisitionFor("Grade C"))
        assertNull(catalog.acquisitionFor("-"))
        assertNull(catalog.acquisitionFor(""))
        assertNull(catalog.acquisitionFor("套装"))
        assertEquals(5, catalog.materials.size)
        assertEquals(5, catalog.materialEntries.sumOf { it.records.size })
    }

    @Test
    fun preservesNullZeroDefaultsAndMetadataSeparately() {
        val catalog = parse(
            """
            {"meta":{"version":"LIVE V1","data_source":"PTU 1","author":"Source"},
             "system_notes":["system"],"needs_verification":["uncertain"],
             "prerequisites":[],"trades":[{"name_en":"A","branch":"vehicle","favor_cost":0,
              "reputation":{"reward":null,"required_tier":3},
              "materials":[{"name_cn":"Ore","qty":0,"unit":"scu"},{"name_cn":"Water","qty":null},
                           {"name_cn":"Unknown"}],"image_asset":"file.webp"},
             {"name_en":"B","branch":"vehicle","favor_cost":null,"reputation":{"reward":0}}]}
            """,
            """{"meta":{"note":"materials source note"},"materials":[]}""",
        )

        val (a, b) = catalog.trades
        assertTrue(a.available)
        assertFalse(a.newThisVersion)
        assertEquals(0, a.favorCost)
        assertNull(b.favorCost)
        assertNull(a.reputation.reward)
        assertEquals(0, b.reputation.reward)
        assertEquals(3, a.reputation.requiredTier)
        assertEquals(listOf(0, null, null), a.materials.map { it.qty })
        assertEquals(listOf("scu", null, null), a.materials.map { it.unit })
        assertEquals("file.webp", a.imageAsset)
        assertEquals("LIVE V1", catalog.version)
        assertEquals("PTU 1", catalog.tradeMetadata.dataSource)
        assertEquals("Source", catalog.tradeMetadata.author)
        assertEquals("materials source note", catalog.materialMetadata.note)
        assertEquals(listOf("system"), catalog.systemNotes)
        assertEquals(listOf("uncertain"), catalog.needsVerification)
    }

    @Test
    fun separatesEmptyCatalogFromInvalidSourceContainers() {
        assertTrue(parse("""{"prerequisites":[],"trades":[]}""").trades.isEmpty())
        val optionalContainers = parse("""{"prerequisites":null}""", "{}")
        assertTrue(optionalContainers.trades.isEmpty())
        assertTrue(optionalContainers.materials.isEmpty())
        assertFailsWith<IllegalArgumentException> { parse("""{"prerequisites":[],"trades":{}}""") }
        assertFailsWith<IllegalArgumentException> { parse("""{"trades":[false]}""") }
        assertFailsWith<IllegalArgumentException> {
            parse("""{"trades":[{"branch":"vehicle","materials":{}}]}""")
        }
        assertFailsWith<IllegalArgumentException> {
            parse("""{"trades":[{"branch":"vehicle","reputation":[]}]}""")
        }
        assertFailsWith<IllegalArgumentException> {
            parse("""{"trades":[]}""", """{"materials":[{"acquisition":{}}]}""")
        }
        assertFailsWith<IllegalArgumentException> { parse("""{"trades":[]}""", """{"materials":{}}""") }
        assertFailsWith<IllegalArgumentException> { parse("truncated-json") }
    }

    private fun parse(trades: String, materials: String = """{"materials":[]}"""): WikeloCatalog =
        WikeloCatalog.parse(trades, materials)
}
