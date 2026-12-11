package com.euedrc.bugsc.wikelo

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WikeloPackagedDataTest {
    private val catalog by lazy {
        val directory = generateSequence(File(".").canonicalFile) { it.parentFile }
            .map { it.resolve("app/src/main/assets/wikelo") }
            .first { it.isDirectory }
        WikeloCatalog.parse(
            directory.resolve("banu_trades.json").readText(),
            directory.resolve("banu_materials.json").readText(),
        )
    }

    @Test
    fun allSnapshotRowsAndMetadataRemainAccessible() {
        assertEquals(86, catalog.trades.size)
        assertEquals(listOf(1, 35, 43, 2, 5), WikeloBranch.entries.map { catalog.tradesByBranch(it).size })
        assertEquals(90, catalog.materials.size)
        assertEquals(90, catalog.materialEntries.sumOf { it.records.size })
        assertEquals(306, catalog.trades.sumOf { it.materials.size })
        assertEquals(74, catalog.filterTrades(null, null, "", true).size)
        assertEquals(11, catalog.trades.count { it.reputation.reward == null })
        assertEquals(17, catalog.trades.count { it.reputation.reward == 0 })
        assertEquals(listOf(10, 340, 999), catalog.repTiers.map { it.threshold })
        assertEquals("4.10.0 LIVE V1", catalog.version)
        assertTrue(assertNotNull(catalog.tradeMetadata.dataSource).contains("PTU 12456044"))
        assertTrue(assertNotNull(catalog.tradeMetadata.author).contains("Kitsune"))
        assertTrue(catalog.systemNotes.isNotEmpty())
        assertTrue(catalog.needsVerification.isNotEmpty())
    }

    @Test
    fun preservesCompleteTradeDetailsAndDistinctMetamaterialRecipes() {
        val pre = catalog.trades.first()
        assertEquals("维克洛来到星系", pre.nameCn)
        assertEquals(listOf(3, 1), pre.materials.map { it.qty })
        assertNull(pre.rewardItem)
        assertEquals(10, pre.reputation.reward)

        val polaris = catalog.trades.single { it.nameEn == "Now make POLARIS" }
        assertEquals("北极星 (Polaris)", polaris.rewardItem)
        assertEquals(50, polaris.favorCost)
        assertEquals(WikeloMaterialReq("人情", 50, null), polaris.materials.first())
        assertEquals(12, polaris.materials.size)
        assertEquals(WikeloMaterialReq("RCMBNT全套(共9个)", 1, null), polaris.materials.last())
        assertEquals(1000, polaris.reputation.reward)

        val idris = catalog.trades.single { it.nameCn == "伊德里斯P 维克洛战争特别版" }
        assertEquals(WikeloReputation(null, 3), idris.reputation)
        val wolf = catalog.trades.single { it.nameEn == "Extra Special Wolf" }
        val clipper = catalog.trades.single { it.nameEn == "Clipper Flight Now" }
        val wolfMaterial = assertNotNull(catalog.materialFor(wolf.materials.single().nameCn))
        val clipperMaterial = assertNotNull(catalog.materialFor(clipper.materials.single().nameCn))
        assertEquals("2scu的900Q钛 + 2scu的900Q愈金 + 4个约曼迪眼", wolfMaterial.records.single().synthesis)
        assertEquals("0.5scu的700Q稀钛铁 + 0.3scu的800Q欧拉特", clipperMaterial.records.single().synthesis)
        assertEquals(listOf("L-22头狼兑换任务获取蓝图", "蓝图合成"), clipperMaterial.acquisition)
        assertEquals(listOf(wolf), catalog.tradesUsing(wolfMaterial))
        assertEquals(listOf(clipper), catalog.tradesUsing(clipperMaterial))
        assertTrue(clipper.newThisVersion)
    }

    @Test
    fun preservesExactScuUnitsAndBothHeavyTradeRewards() {
        val caution = catalog.trades.single { it.nameCn == "ATLS 警示线涂装" }
        assertEquals(
            listOf(
                WikeloMaterialReq("量子矿", 36, "scu"),
                WikeloMaterialReq("钨", 8, "scu"),
                WikeloMaterialReq("铜", 8, "scu"),
                WikeloMaterialReq("刚玉", 8, "scu"),
            ),
            caution.materials.drop(1),
        )
        val heavy = catalog.filterTrades(WikeloBranch.OTHER, "超重", "", false)
        assertEquals(listOf("太多枪了", "又重又亮"), heavy.map { it.nameCn })
        assertEquals(listOf("世仇重机枪【雪地迷彩】", "BUL-H4超重甲套装【雪地迷彩】"), heavy.map { it.rewardItem })
        assertEquals(listOf(10, 10), heavy.map { it.reputation.reward })
    }
}
