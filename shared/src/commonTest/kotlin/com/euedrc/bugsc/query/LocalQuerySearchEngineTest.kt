package com.euedrc.bugsc.query

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LocalQuerySearchEngineTest {
    private val engine = LocalQuerySearchEngine(listOf(
        QueryEntity("ship", "retribution", "惩罚者", listOf("Retribution")),
        QueryEntity("ship", "aegis-reclaimer", "回收者", listOf("Aegis Reclaimer", "Reclaimer")),
        QueryEntity("ship", "misc-starlancer-max", "星际枪骑兵 MAX", listOf("MISC Starlancer MAX")),
        QueryEntity("ship", "rsi-polaris", "北极星", listOf("Polaris")),
        QueryEntity("mining_element", "quartz", "石英", listOf("Quartz")),
        QueryEntity("mission", "mission-guid", "紧急救援", listOf("Urgent Rescue")),
    ))

    @Test fun fullWidthPunctuationAndCrossFieldAliasesMatch() {
        assertEquals("惩罚者", engine.search("ＲＥＴＲＩＢＵＴＩＯＮ").first().title)
        assertEquals("星际枪骑兵 MAX", engine.search("MISC / Starlancer-MAX").first().title)
        assertEquals("回收者", engine.search("Aegis 回收").first().title)
    }
    @Test fun boundedTyposRetainAndroidRules() {
        assertEquals("惩罚者", engine.search("Retributoin").first().title)
        assertEquals("北极星", engine.search("北级星").first().title)
        assertTrue(engine.search("石安").none { it.title == "石英" })
    }
    @Test fun deterministicExactRankingAndDistinctDestinationIdentity() {
        val same = QueryEntity("ship", "polaris", "Polaris", emptyList())
        val index = LocalQuerySearchEngine(listOf(same, same, QueryEntity("ship", "polar", "Polariz", emptyList())))
        assertEquals(listOf("polaris", "polar"), index.search("Polaris").map { it.value })
        assertEquals(index.search("Polaris"), index.search("Polaris"))
    }
    @Test fun moduleAndMissionResultsKeepCorrectDestination() {
        assertTrue(engine.search("市场").any { it.destination == QueryDestination.MARKET })
        assertEquals(QueryDestination.MISSION, engine.search("Urgent Rescue").first().destination)
        assertTrue(engine.search("  ").isEmpty())
        assertTrue(engine.search("市场", 0).isEmpty())
    }
}
