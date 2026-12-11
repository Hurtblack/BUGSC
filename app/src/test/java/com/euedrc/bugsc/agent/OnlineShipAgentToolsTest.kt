package com.euedrc.bugsc.agent

import com.euedrc.bugsc.data.DisabledShipOnlineDataSource
import com.euedrc.bugsc.data.OnlineComponentDetail
import com.euedrc.bugsc.data.OnlineShipDetail
import com.euedrc.bugsc.data.OnlineShipSearchResult
import com.euedrc.bugsc.data.ShipOnlineDataSource
import com.euedrc.bugsc.data.ShipDataSource
import com.euedrc.bugsc.data.ShipIdentity
import com.euedrc.bugsc.data.ShipRecord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class OnlineShipAgentToolsTest {
    @Test
    fun registersSearchShipDetailAndComponentDetailTools() {
        val tools = OnlineShipAgentTools.create(DisabledShipOnlineDataSource)

        assertEquals(
            listOf("search_ship", "search_online_ship", "get_online_ship_detail", "get_online_component_detail"),
            tools.map { it.name },
        )
    }

    @Test
    fun searchReturnsDisabledMessageWhenNoOnlineSourceData() = runBlocking {
        val tool = OnlineShipSearchTool(DisabledShipOnlineDataSource)
        val result = tool.run(AgentToolCall("search_online_ship", mapOf("query" to "北极星")))

        assertTrue(result.summary.contains("未启用") || result.summary.contains("暂无线上结果"))
    }

    @Test
    fun searchFormatsOnlineShipResult() = runBlocking {
        val source = object : ShipOnlineDataSource {
            override suspend fun searchShips(query: String, limit: Int) = listOf(
                OnlineShipSearchResult("ships", "rsi-polaris", "北极星", "北极星", "Polaris"),
            )
            override suspend fun getShipDetail(id: String) =
                OnlineShipDetail(id, "北极星", "北极星", "Polaris", """{"ok":true}""")
            override suspend fun getComponentDetail(type: String, id: String) = null
        }
        val tool = OnlineShipSearchTool(source)
        val result = tool.run(AgentToolCall("search_online_ship", mapOf("query" to "北极星")))

        assertTrue(result.summary.contains("rsi-polaris"))
        assertTrue(result.summary.contains("Polaris"))
    }

    @Test
    fun legacySearchShipNameAlsoLoadsOnlineDetail() = runBlocking {
        val source = object : ShipOnlineDataSource {
            override suspend fun searchShips(query: String, limit: Int) = listOf(
                OnlineShipSearchResult("ships", "gama-railen", "锐伦", "锐伦", "Railen"),
            )
            override suspend fun getShipDetail(id: String) =
                OnlineShipDetail(id, "锐伦", "锐伦", "Railen", """{"cargo":640,"hardpoints":{}}""")
            override suspend fun getComponentDetail(type: String, id: String) = null
        }

        val result = OnlineCompleteShipTool(source).run(
            AgentToolCall("search_ship", mapOf("query" to "锐伦")),
        )

        assertEquals("search_ship", result.call.tool)
        assertTrue(result.summary.contains("锐伦"))
        assertTrue(result.summary.contains("货舱：640 SCU"))
        assertTrue(result.sources.any { it.type == "remote" })
    }

    @Test
    fun shipDetailFormatsHardpointsAndRelatedItemIds() = runBlocking {
        val source = object : ShipOnlineDataSource {
            override suspend fun searchShips(query: String, limit: Int) = emptyList<OnlineShipSearchResult>()
            override suspend fun getShipDetail(id: String) = OnlineShipDetail(
                id = id,
                title = "北极星",
                nameCn = "北极星",
                nameEn = "Polaris",
                rawJson = """{
                    "manufacturer_cn":"RSI",
                    "role":"军用",
                    "cover_image":"https://media.robertsspaceindustries.com/polaris/slideshow.jpg",
                    "hardpoints":{"torpedoes":{"label":"鱼雷","items":[{
                        "name_cn":"北极星鱼雷架","size":10,"controlled_by":"Pilot",
                        "children":[{"name_cn":"VT-T10 真理鱼雷","count":7,
                        "related":{"resource":"missiles","id":"misl_s10_ir_behr_torpedo"}}]
                    }]}}
                }""".trimIndent(),
            )
            override suspend fun getComponentDetail(type: String, id: String) = null
        }

        val result = OnlineShipDetailTool(source).run(
            AgentToolCall("get_online_ship_detail", mapOf("id" to "rsi-polaris")),
        )

        assertTrue(result.summary.contains("北极星鱼雷架"))
        assertTrue(result.summary.contains("VT-T10 真理鱼雷"))
        assertTrue(result.summary.contains("missiles/misl_s10_ir_behr_torpedo"))
        assertTrue(result.facts.any { it.label == "可继续查询的关联物品" })
        assertEquals(
            listOf("https://media.robertsspaceindustries.com/polaris/slideshow.jpg"),
            result.imageUrls,
        )
        assertTrue(result.facts.any { it.label == "官网封面图" })
    }

    @Test
    fun shipDetailPrefersResolvedBackupImageWhenRsiMediaIsUnavailable() = runBlocking {
        val record = ShipRecord(
            identity = ShipIdentity(
                id = "rsi-polaris",
                name = "Polaris",
                nameCn = "北极星",
                imageUrl = "https://media.robertsspaceindustries.com/polaris/slideshow.jpg",
                backupImageUrl = "https://assets.uexcorp.space/img/polaris.webp",
            ),
            source = ShipDataSource.ONLINE,
        )

        val result = OnlineShipDetailTool(
            source = DisabledShipOnlineDataSource,
            recordLookup = { record },
        ).run(AgentToolCall("get_online_ship_detail", mapOf("id" to "rsi-polaris")))

        assertTrue(result.summary.contains("北极星 / Polaris"))
        assertEquals(listOf("https://assets.uexcorp.space/img/polaris.webp"), result.imageUrls)
    }

    @Test
    fun componentDetailFormatsUsefulStats() = runBlocking {
        val source = object : ShipOnlineDataSource {
            override suspend fun searchShips(query: String, limit: Int) = emptyList<OnlineShipSearchResult>()
            override suspend fun getShipDetail(id: String) = null
            override suspend fun getComponentDetail(type: String, id: String) = OnlineComponentDetail(
                type = type,
                id = id,
                rawJson = """{"name_cn":"VT-T10 真理鱼雷","size":10,"stats":{"Range":40500,"Speed":270}}""",
            )
        }

        val result = OnlineComponentDetailTool(source).run(
            AgentToolCall(
                "get_online_component_detail",
                mapOf("type" to "missiles", "id" to "misl_s10_ir_behr_torpedo"),
            ),
        )

        assertTrue(result.summary.contains("VT-T10 真理鱼雷"))
        assertTrue(result.summary.contains("40500"))
        assertTrue(result.summary.contains("270"))
    }

    @Test
    fun shipDetailParsesPricingDurabilityFuelFlightAndLoanVehiclesWithUnits() = runBlocking {
        val source = object : ShipOnlineDataSource {
            override suspend fun searchShips(query: String, limit: Int) = emptyList<OnlineShipSearchResult>()
            override suspend fun getShipDetail(id: String) = OnlineShipDetail(
                id = id,
                title = "锐伦",
                nameCn = "锐伦",
                nameEn = "Railen",
                rawJson = """{
                    "manufacturer_cn":"盖塔克制造","role":"中型货运","cargo":640,
                    "length":52,"beam":53,"height":67,"version":"4.8.3-LIVE",
                    "store_price":40000,
                    "status":{"Price":40000,"CCUPrice":40000,"WBPrice":36000,
                      "HistoricalWBPrice":36000,"CCUPurchasable":true,
                      "UECPrice":null,"UECPurchasable":false,"Rentable":false,
                      "LoanVehicle":["gama-syulen","rsi-constellation-taurus"]},
                    "info":{"Cargo":640,"QuantumFuel":5.1,"HydrogenFuel":140,
                      "BodyHP":62168,"ArmorHP":11968},
                    "overview":{"MissileTotalDamage":18000,"WeaponCapacitor":10},
                    "flight":{"SCMSpeed":170,"NAVSpeed":1000,"ForwardBoost":340,
                      "ReverseBoost":190,"Pitch":{"Default":22,"Boost":26.4}},
                    "insurance":{"ManufacturerClaimTime":null,"ManufacturerClaimCost":0},
                    "hardpoints":{}
                }""".trimIndent(),
            )
            override suspend fun getComponentDetail(type: String, id: String) = null
        }

        val result = OnlineShipDetailTool(source).run(
            AgentToolCall("get_online_ship_detail", mapOf("id" to "gama-railen")),
        )

        assertTrue(result.summary.contains("官网售价：USD $400"))
        assertTrue(result.summary.contains("当前 WB：USD $360"))
        assertTrue(result.summary.contains("游戏内购买：无法购买"))
        assertTrue(result.summary.contains("游戏内租赁：无法租赁"))
        assertTrue(result.summary.contains("装甲血量：11,968"))
        assertTrue(result.summary.contains("船体血量：62,168"))
        assertTrue(result.summary.contains("量子燃料：5.1 SCU（5,100 mSCU）"))
        assertTrue(result.summary.contains("巡航速度：170 m/s"))
        assertTrue(result.summary.contains("借用载具：gama-syulen、rsi-constellation-taurus"))
        assertTrue(result.facts.any { it.label == "官网售价" && it.value == "USD $400" })
    }
}
