package com.euedrc.bugsc.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineCatalogLookupTest {
    private class FakeSource : ShipOnlineDataSource {
        val queries = mutableListOf<String>()
        override suspend fun searchShips(query: String, limit: Int): List<OnlineShipSearchResult> = emptyList()
        override suspend fun getShipDetail(id: String): OnlineShipDetail? = null
        override suspend fun getComponentDetail(type: String, id: String): OnlineComponentDetail? = null
        override suspend fun searchCatalog(resource: String, query: String, limit: Int): List<OnlineCatalogSearchResult> {
            queries += query
            if (query.contains("维克洛")) return emptyList()
            return listOf(OnlineCatalogSearchResult(resource, "Mission.Asgard", "阿斯加德改版", "阿斯加德改版", "Asgard Fight Mod"))
        }
        override suspend fun getCatalogDetail(resource: String, id: String) = OnlineCatalogDetail(
            resource,
            id,
            """{"name_cn":"阿斯加德改版","name_en":"Asgard Fight Mod","manufacturer":"维克洛","description_cn":"带来材料即可兑换。","version":"4.8.3-LIVE","stats":{"Availability":{"Shareable":false,"Repeatable":true}}}""",
        )
    }

    @Test
    fun nativeWikeloLookupUsesOnlineMissionDetail() = runBlocking {
        val source = FakeSource()

        val cards = OnlineCatalogLookup.search(source, OnlineCatalogKind.WIKELO, "维克洛 阿斯加德怎么换").results

        assertEquals(listOf("维克洛 阿斯加德怎么换", "阿斯加德"), source.queries)
        assertEquals("维克洛", cards.single().subtitle)
        assertEquals("Asgard Fight Mod", cards.single().nameEn)
        assertEquals("阿斯加德改版", cards.single().nameCn)
        assertTrue(cards.single().body.contains("可重复：是"))
        assertEquals("4.8.3-LIVE", cards.single().version)
    }

    @Test
    fun catalogKeysAlignCrossSourceNamesAndMissionIds() {
        assertEquals(catalogIdentity("量子矿（粗制）"), catalogIdentity("量子矿 粗制"))
        assertEquals(
            catalogEntityKey("HH_Pyro_LastLandings_Local_1box_Single_Courier"),
            catalogEntityKey("Mission.HH_Pyro_LastLandings_Local_1box_Single_Courier"),
        )
    }
}
