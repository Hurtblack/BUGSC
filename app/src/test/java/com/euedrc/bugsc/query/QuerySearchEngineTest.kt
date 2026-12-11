package com.euedrc.bugsc.query

import com.euedrc.bugsc.agent.AgentEntity
import com.euedrc.bugsc.agent.AgentEntityIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuerySearchEngineTest {
    private val engine = QuerySearchEngine(AgentEntityIndex(listOf(
        AgentEntity("ship", "retribution", "惩罚者", listOf("Retribution")),
        AgentEntity("ship", "aegis-reclaimer", "回收者", listOf("Aegis Reclaimer", "Reclaimer")),
        AgentEntity("ship", "misc-starlancer-max", "星际枪骑兵 MAX", listOf("MISC Starlancer MAX", "Starlancer MAX")),
        AgentEntity("ship", "rsi-polaris", "北极星", listOf("Polaris")),
        AgentEntity("mining_element", "quantanium", "量子矿", listOf("Quantanium")),
        AgentEntity("mining_element", "quartz", "石英", listOf("Quartz")),
    )))

    @Test fun aliasFindsShipAndRoutesToShipModule() {
        val result = engine.search("retri").first()
        assertEquals("惩罚者", result.title)
        assertEquals(QueryDestination.SHIP, result.destination)
    }

    @Test fun chineseModuleKeywordIsSearchable() {
        assertTrue(engine.search("市场").any { it.destination == QueryDestination.MARKET })
    }

    @Test fun androidInventorySearchOnlyOffersWarehouse() {
        val hits = engine.search("库存")
        assertTrue(hits.none { it.destination == QueryDestination.INVENTORY })
        assertTrue(hits.any { it.destination == QueryDestination.WAREHOUSE })
    }

    @Test fun blankQueryReturnsNothing() = assertTrue(engine.search("  ").isEmpty())

    @Test fun punctuationAndWhitespaceDifferencesAreIgnored() {
        val result = engine.search("MISC / Starlancer-MAX").first()

        assertEquals("星际枪骑兵 MAX", result.title)
    }

    @Test fun fullWidthLatinCharactersAreNormalized() {
        assertEquals("惩罚者", engine.search("ＲＥＴＲＩＢＵＴＩＯＮ").first().title)
    }

    @Test fun separatedQueryTokensCanMatchAcrossEntityAliases() {
        val result = engine.search("Aegis 回收").first()

        assertEquals("回收者", result.title)
    }

    @Test fun aSingleTypoInALongQueryStillMatches() {
        assertEquals("惩罚者", engine.search("Retributoin").first().title)
    }

    @Test fun aSingleWrongCharacterInAThreeCharacterChineseNameStillMatches() {
        assertEquals("北极星", engine.search("北级星").first().title)
    }

    @Test fun shortQueriesDoNotUseOverBroadFuzzyMatching() {
        assertTrue(engine.search("石安").none { it.title == "石英" })
    }

    @Test fun exactMatchRanksAheadOfFuzzyMatch() {
        val engine = QuerySearchEngine(AgentEntityIndex(listOf(
            AgentEntity("ship", "polaris", "北极星", listOf("Polaris")),
            AgentEntity("ship", "polar", "Polar", listOf("Polariz")),
        )))

        assertEquals("北极星", engine.search("Polaris").first().title)
    }

    @Test fun nonPositiveLimitReturnsNothing() = assertTrue(engine.search("市场", limit = 0).isEmpty())
}
