package com.euedrc.bugsc.blueprint

import kotlinx.serialization.json.*
import kotlin.test.*

class MissionSummaryIdentityTest {
    @Test fun lightweightSummaryCarriesEveryIdentityAliasAndOlderRecordsStayExplicitlyIncomplete() {
        val payload = CatalogPayloads.missions("""{"missions":{"guid-1":{"debugName":"Mission.DebugOne","title":"Shared English title","titleCn":"独立中文标题"}}}""", "{}", "{}").single()
        val summary = Json.decodeFromString<MissionSummary>(payload.summary)
        val identity = assertNotNull(summary.identity)
        assertEquals(listOf("guid-1", "Mission.DebugOne"), identity.stableIds)
        assertEquals(listOf("Shared English title", "独立中文标题", "Mission.DebugOne"), identity.names)
        val oldRecord = JsonObject(Json.parseToJsonElement(payload.summary).jsonObject - "identity")
        assertNull(Json.decodeFromString<MissionSummary>(oldRecord.toString()).identity)
    }

    @Test fun listTermsPreserveExplicitZeroFalseAndMissingFieldsInTheIndex() {
        val source = """{"missions":{
            "zero":{"rewardUec":0,"canBeShared":false,"illegal":true},
            "large":{"rewardUec":9007199254740993,"canBeShared":true,"isCombat":true},
            "unknown":{}
        }}"""
        val summaries = CatalogPayloads.missions(source, "{}", "{}").associate { row ->
            val mission = Json.decodeFromString<MissionSummary>(row.summary)
            mission.guid to mission
        }
        fun terms(key: String): Pair<String, String> {
            val mission = summaries.getValue(key)
            return MissionPresenter.listReward(mission.rewardUec) to MissionPresenter.listSharing(mission.canBeShared)
        }
        assertEquals("报酬 0 aUEC" to "不可共享", terms("zero"))
        assertEquals("报酬 9,007,199,254,740,993 aUEC" to "可共享", terms("large"))
        assertEquals("报酬未提供" to "共享状态未知", terms("unknown"))
        assertEquals(listOf("非法"), summaries.getValue("zero").listFlags)
        assertEquals(listOf("战斗"), summaries.getValue("large").listFlags)
    }
}
