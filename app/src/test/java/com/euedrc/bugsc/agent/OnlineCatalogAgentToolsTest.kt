package com.euedrc.bugsc.agent

import com.euedrc.bugsc.data.OnlineCatalogDetail
import com.euedrc.bugsc.data.OnlineCatalogSearchResult
import com.euedrc.bugsc.data.OnlineComponentDetail
import com.euedrc.bugsc.data.OnlineShipDetail
import com.euedrc.bugsc.data.OnlineShipSearchResult
import com.euedrc.bugsc.data.ShipOnlineDataSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineCatalogAgentToolsTest {
    private class FakeSource : ShipOnlineDataSource {
        val queries = mutableListOf<Pair<String, String>>()

        override suspend fun searchShips(query: String, limit: Int): List<OnlineShipSearchResult> = emptyList()
        override suspend fun getShipDetail(id: String): OnlineShipDetail? = null
        override suspend fun getComponentDetail(type: String, id: String): OnlineComponentDetail? = null

        override suspend fun searchCatalog(resource: String, query: String, limit: Int): List<OnlineCatalogSearchResult> {
            queries += resource to query
            if (query.contains("维克洛") && query.contains("阿斯加德")) return emptyList()
            return when (resource) {
                "crafts" -> listOf(hit(resource, "weapon.rhino", "CF-447 犀牛", "CF-447 Rhino"))
                "mineables" -> listOf(hit(resource, "quantainium_raw", "量子矿（粗制）", "Quantainium (Raw)"))
                "missions" -> listOf(hit(resource, "Mission.WikeloAsgard", "阿斯加德的战斗改版", "Asgard Fight Mod"))
                else -> emptyList()
            }
        }

        override suspend fun getCatalogDetail(resource: String, id: String): OnlineCatalogDetail =
            OnlineCatalogDetail(
                resource,
                id,
                when (resource) {
                    "crafts" -> """{
                      "id":"weapon.rhino","name_cn":"CF-447 犀牛","name_en":"CF-447 Rhino",
                      "craft_time":2940,"version":"4.8.3-LIVE",
                      "recipe":[
                        {"slot_cn":"加固框架","name_cn":"艾格瑞金属","centi_scu":208},
                        {"slot_cn":"发射器","name_cn":"哈丹水晶","count":42}
                      ],
                      "sources":[{"mission_name":"橙色等级合约"}]
                    }"""
                    "mineables" -> """{
                      "id":"quantainium_raw","name_cn":"量子矿（粗制）","name_en":"Quantainium (Raw)",
                      "type":"飞船载具采矿","stats":{
                        "Instability":1000,"Resistance":0.95,
                        "LocationNames":["亚伦光环","莉莉娅"],
                        "CommodityPriceSell":54996,
                        "CommoditySellLocations":["微-L5 现代伊卡洛斯站"]
                      }
                    }"""
                    else -> """{
                      "id":"Mission.WikeloAsgard","name_cn":"阿斯加德的战斗改版","name_en":"Asgard Fight Mod",
                      "manufacturer":"维克洛","description_cn":"带来所需物品即可兑换飞船。","version":"4.8.3-LIVE",
                      "stats":{"Availability":{"Shareable":false,"Repeatable":true}}
                    }"""
                },
            )

        private fun hit(resource: String, id: String, cn: String, en: String) =
            OnlineCatalogSearchResult(resource, id, cn, cn, en)
    }

    @Test
    fun parsesOnlineCraftAndMiningDetails() = runBlocking {
        val source = FakeSource()
        val tools = OnlineCatalogAgentTools.create(source).associateBy { it.name }

        val craft = tools.getValue("search_blueprint").run(call("search_blueprint", "犀牛"))
        assertTrue(craft.summary.contains("49 分钟"))
        assertTrue(craft.summary.contains("艾格瑞金属 2.08 SCU"))
        assertTrue(craft.summary.contains("哈丹水晶×42"))
        assertTrue(craft.facts.any { it.label == "来源任务" && it.value.contains("橙色等级合约") })

        val mining = tools.getValue("search_mining").run(call("search_mining", "量子矿"))
        assertTrue(mining.summary.contains("亚伦光环 / 莉莉娅"))
        assertTrue(mining.summary.contains("54,996 aUEC/SCU"))
        assertTrue(mining.facts.any { it.label == "出售地点" && it.value.contains("微-L5") })
        assertTrue(mining.sources.all { it.type == "remote" })
    }

    @Test
    fun wikeloRetriesWithoutCategoryWordsAndParsesMission() = runBlocking {
        val source = FakeSource()
        val tool = OnlineCatalogAgentTools.create(source).first { it.name == "search_wikelo" }

        val result = tool.run(call("search_wikelo", "维克洛 阿斯加德怎么换"))

        assertEquals(listOf("维克洛 阿斯加德怎么换", "阿斯加德"), source.queries.map { it.second })
        assertTrue(result.summary.contains("发布方 维克洛"))
        assertTrue(result.facts.any { it.label == "可重复" && it.value == "是" })
    }

    private fun call(tool: String, query: String) = AgentToolCall(tool, mapOf("query" to query))
}
