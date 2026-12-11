package com.euedrc.bugsc

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.euedrc.bugsc.data.BlueprintEntity
import com.euedrc.bugsc.data.ComponentEntity
import com.euedrc.bugsc.data.LocalCatalogDao
import com.euedrc.bugsc.data.LocalCatalogRoomDatabase
import com.euedrc.bugsc.data.MissionBlueprintEntity
import com.euedrc.bugsc.data.MissionEntity
import com.euedrc.bugsc.data.OnlineShipRecordEntity
import com.euedrc.bugsc.data.ShipEntity
import com.euedrc.bugsc.data.ShipDataSource
import com.euedrc.bugsc.data.ShipIdentity
import com.euedrc.bugsc.data.ShipRecord
import com.euedrc.bugsc.data.ShipSlotEntity
import com.euedrc.bugsc.shipfit.RoomShipRecordCache
import com.euedrc.bugsc.shipfit.ShipFitDataRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalCatalogDatabaseTest {
    private lateinit var database: LocalCatalogRoomDatabase
    private lateinit var dao: LocalCatalogDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, LocalCatalogRoomDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = database.catalogDao()
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun shipCatalogSupportsStableIdAndLocalizedSearch() {
        dao.replaceShips(
            sourceVersion = "ship-v1",
            ships = listOf(
                ship(id = "f7a-mk2", position = 0, name = "F7A Hornet Mk II", zhName = "F7A 大黄蜂 Mk II"),
                ship(id = "carrack", position = 1, name = "Carrack", zhName = "克拉克"),
            ),
            slots = listOf(ShipSlotEntity("f7a-mk2", 0, "weapon", 3, 4, "[\"weapon\"]")),
        )

        assertEquals("ship-v1", dao.metadata(LocalCatalogDao.META_SHIPS))
        assertEquals("F7A Hornet Mk II", dao.shipById("F7A-MK2")?.name)
        assertEquals(listOf("f7a-mk2"), dao.searchShips("大黄蜂", 8).map { it.id })
        assertEquals("weapon", dao.slotsForShip("f7a-mk2").single().key)
    }

    @Test
    fun blueprintIndexOmitsPayloadButDetailKeepsIt() {
        dao.replaceBlueprints(
            "blueprint-v1",
            listOf(
                BlueprintEntity(
                    nameEn = "Pyro Multitool",
                    position = 0,
                    blueprintId = "bp-1",
                    category = "Utility",
                    craftTimeSeconds = 45,
                    missionCount = 2,
                    materialsJson = "[\"Iron\"]",
                    payloadJson = "{\"name\":\"Pyro Multitool\",\"detail\":\"large\"}",
                ),
            ),
        )

        val index = dao.blueprints().single()
        assertEquals("Pyro Multitool", index.nameEn)
        assertEquals(listOf("Pyro Multitool"), dao.searchBlueprints("multi", 8).map { it.nameEn })
        assertEquals("large", org.json.JSONObject(dao.blueprint("Pyro Multitool")!!.payloadJson).getString("detail"))
        assertNull(dao.blueprint("missing"))
    }

    @Test
    fun componentCatalogSupportsStableIdAndLocalizedSearch() {
        dao.replaceComponents(
            sourceVersion = "components-v1",
            rows = listOf(
                ComponentEntity("laser-1", 0, "Arbor Mining Laser", "MiningLaser", 1, "阿伯采矿激光器", 210.0),
                ComponentEntity("cooler-1", 1, "Bracer", "Cooler", 1, "寒索", 180.0),
            ),
        )

        assertEquals("components-v1", dao.metadata(LocalCatalogDao.META_COMPONENTS))
        assertEquals("Arbor Mining Laser", dao.componentById("LASER-1")?.name)
        assertEquals(listOf("laser-1"), dao.searchComponents("采矿", 8).map { it.id })
        assertEquals(listOf("cooler-1"), dao.searchComponents("Cooler", 8).map { it.id })
    }

    @Test
    fun packagedComponentRepositoryImportsAndQueriesRoomCatalog() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = ShipFitDataRepository(context)

        val components = repository.loadComponents()
        assertTrue(components.isNotEmpty())
        val sample = components.first()
        assertEquals(components.size, components.distinctBy { it.id }.size)
        assertEquals(sample, repository.findComponentById(sample.id))
        assertTrue(repository.searchComponents(sample.name, 20).any { it.id == sample.id })
    }

    @Test
    fun missionCatalogSupportsSummaryDetailSearchAndBlueprintRelation() {
        val mission = MissionEntity(
            guid = "mission-1",
            position = 0,
            debugName = "CollectPyroTool",
            missionType = "Collect",
            missionTypeCn = "收集",
            title = "Recover a Pyro Multitool",
            titleCn = "回收派罗多功能工具",
            factionName = "Citizens for Prosperity",
            factionNameCn = "繁荣公民会",
            canBeShared = true,
            illegal = false,
            onceOnly = false,
            isCombat = false,
            rewardUec = 18_000,
            availableSystemsJson = "[\"Pyro\"]",
            blueprintsJson = "[{\"nameEn\":\"Pyro Multitool\"}]",
            searchTokens = "recover pyro multitool 回收 派罗 多功能工具",
            payloadJson = "{\"guid\":\"mission-1\",\"objective\":\"full-detail\"}",
        )
        dao.replaceMissions(
            sourceVersion = "mission-v1",
            rows = listOf(mission),
            links = listOf(MissionBlueprintEntity("mission-1", "Pyro Multitool", 0, 0.25)),
        )

        assertEquals("mission-v1", dao.metadata(LocalCatalogDao.META_MISSIONS))
        assertEquals("mission-1", dao.missions().single().guid)
        assertEquals("mission-1", dao.searchMissions("多功能工具", 8).single().guid)
        assertEquals("mission-1", dao.missionsForBlueprint("Pyro Multitool").single().guid)
        assertNotNull(dao.mission("mission-1")?.payloadJson)
    }

    @Test
    fun newerOnlineShipResponseReplacesOldRoomRecord() {
        dao.upsertOnlineShip(
            OnlineShipRecordEntity(
                id = "rsi-polaris",
                name = "Polaris",
                nameCn = "北极星",
                searchTokens = "rsipolarispolaris北极星",
                payloadJson = "{\"version\":1}",
                savedAt = 100,
                gameVersion = "4.1.0",
            ),
        )
        dao.upsertOnlineShip(
            OnlineShipRecordEntity(
                id = "rsi-polaris",
                name = "Polaris",
                nameCn = "北极星",
                searchTokens = "rsipolarispolaris北极星",
                payloadJson = "{\"version\":2}",
                savedAt = 200,
                gameVersion = "4.1.1",
            ),
        )

        assertEquals("{\"version\":2}", dao.onlineShip("RSI-POLARIS")?.payloadJson)
        assertEquals("4.1.1", dao.findOnlineShip("北极星")?.gameVersion)
    }

    @Test
    fun roomShipCacheRoundTripsLatestSuccessfulOnlinePayload() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cache = RoomShipRecordCache(context)
        val id = "instrumented-online-ship"
        cache.put(
            ShipRecord(
                identity = ShipIdentity(id, "Old Online Name", "旧线上名称"),
                source = ShipDataSource.ONLINE,
                gameVersion = "4.1.0",
            ),
        )
        cache.put(
            ShipRecord(
                identity = ShipIdentity(id, "Updated Online Name", "新线上名称"),
                source = ShipDataSource.ONLINE,
                gameVersion = "4.1.1",
            ),
        )

        val stored = cache.get(id)
        assertEquals("Updated Online Name", stored?.identity?.name)
        assertEquals("4.1.1", stored?.gameVersion)
        assertEquals(ShipDataSource.CACHED_ONLINE, stored?.source)
        assertEquals(id, cache.find("新线上名称")?.identity?.id)
    }

    private fun ship(id: String, position: Int, name: String, zhName: String) = ShipEntity(
        id = id,
        position = position,
        name = name,
        uexId = null,
        imageUrl = null,
        backupImageUrl = null,
        size = null,
        crew = null,
        cargo = null,
        salePriceCents = null,
        officialUrl = null,
        enginePortCount = 0,
        engineSizeScore = 0,
        slotPatched = false,
        zhName = zhName,
    )
}
