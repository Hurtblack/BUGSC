package com.euedrc.bugsc.shipfit

import kotlinx.serialization.json.*
import kotlin.test.*

class ShipLocalQueryTest {
    private fun card(id: String, name: String, cn: String? = null) = ShipCard(id, name, null, null, null, "166/82/35m", "6,12", "576 SCU", 97500, null, 0, 0, emptyList(), false, cn)

    @Test fun ambiguousQueriesRemainExplicitResultsAndExactMatchesLead() {
        val es = card("rsi_zeus_es", "Zeus ES", "宙斯 ES")
        val cl = card("rsi_zeus_cl", "Zeus CL", "宙斯 CL")
        assertEquals(listOf(es, cl), ShipSearchResolver.search("宙斯", listOf(es, cl)))
        assertEquals(es, ShipSearchResolver.search("RSI Zeus-ES", listOf(cl, es)).first())
        assertEquals(listOf(es), ShipSearchResolver.search("rsi_zeus_es", listOf(es, cl)))
        assertEquals(emptyList(), ShipSearchResolver.search("no-such-model", listOf(es, cl)))
    }

    @Test fun aliasesAndBlankQueriesPreserveCatalogOrderWithoutEightRowTruncation() {
        val railen = card("railen", "Railen", "瑞伦")
        listOf("锐伦", "锐轮", "Gatac 瑞伦").forEach {
            assertEquals(listOf(railen), ShipSearchResolver.search(it, listOf(railen)))
        }
        val all = (0..20).map { card("ship$it", "Ship $it") }
        assertEquals(all, ShipSearchResolver.search("  ", all))
    }

    @Test fun physicalDimensionsNeverInventASizeClassOrDefaultEquipment() {
        val record = card("rsi_polaris", "Polaris").toShipRecord()
        assertEquals("6,12", record.identity.crew)
        assertEquals(166.0, record.dimensions?.length)
        assertNull(card("rsi_polaris", "Polaris").sizeClass)
        assertTrue(record.equipmentSummary.isEmpty())
        assertTrue(record.loadout.defaultComponents.isEmpty())
    }
    @Test fun zeroNullAndPartialDimensionsStayMissingWhileCrewCsvSurvives() {
        val ship = assertNotNull(ShipCatalogImporter.uexOnlyPayload(
            """{"name":"Unknown","slug":"unknown","company":null,"crew":"6,12","scu":0.0,"size":{"length":0,"width":-1,"height":12.5}}""", null))
        assertNull(ship.manufacturer)
        assertNull(ship.sizeClass)
        assertNull(ship.length)
        assertNull(ship.beam)
        assertEquals(12.5, ship.height)
        assertNull(ship.cargo)
        assertEquals("6,12", ship.crew)
        val old = card("old", "Old").copy(size = "0/-1/12.5m", cargo = "0 SCU").toShipRecord()
        assertNull(old.dimensions?.length)
        assertNull(old.dimensions?.beam)
        assertEquals(12.5, old.dimensions?.height)
        assertNull(old.identity.cargoScu)
    }

    @Test fun mergedErkulAndUexNullUrlsRemainUnavailable() {
        val resources = mapOf(
            "shipfit/erkul_ship_slots_live.json" to """{"ships":[{"localName":"test","name":"Test","slots":[{"port":"power","types":["PowerPlant"],"minSize":1,"maxSize":1}]}]}""",
            "shipfit/uex_shipfit_dataset.json" to """{"ships":[{"slug":"test","name":"Test","url_photo":null,"url_photos":null,"url_store":null}]}""",
            "shipfit/zh_aliases.json" to """{"ships":{}}""",
        )
        val ship = ShipCatalogImporter({ resources.getValue(it) }).ships().single()
        assertNull(ship.imageUrl)
        assertNull(ship.backupImageUrl)
        assertNull(ship.officialUrl)
    }

    @Test fun onlyPositiveNumericCrewCsvIsDisplayedWithoutCollapsingTheRange() {
        fun crew(value: String) = assertNotNull(ShipCatalogImporter.uexOnlyPayload(
            """{"name":"Test","crew":"$value"}""", null)).crew
        listOf("0,0", "-1,-2", "not available", "1,unknown", "0,2", "NaN,2").forEach {
            assertNull(crew(it), "invalid crew $it")
        }
        assertEquals("6,12", crew("6,12"))
        assertEquals("1", crew("1"))
    }

    @Test fun reusableSearchIndexKeepsExactAndAliasRulesAndOriginalOrder() {
        val railen = card("railen", "Railen", "瑞伦")
        val es = card("rsi_zeus_es", "Zeus ES", "宙斯 ES")
        val cl = card("rsi_zeus_cl", "Zeus CL", "宙斯 CL")
        val index = ShipSearchResolver.index(listOf(cl, railen, es))
        assertEquals(listOf(cl, es), index.search("宙斯"))
        assertEquals(listOf(es), index.search("RSI Zeus-ES"))
        assertEquals(listOf(railen), index.search("Gatac 锐轮"))
        assertEquals(listOf(cl, railen, es), index.search(""))
        assertEquals(emptyList(), index.search("no-such-model"))
    }

    private fun imagePayload(direct: String?, gallery: List<String>): String = buildJsonObject {
        put("name", "100i"); put("slug", "orig-100i")
        put("url_photo", direct?.let(::JsonPrimitive) ?: JsonNull)
        put("url_photos", JsonArray(gallery.map(::JsonPrimitive)).toString())
    }.toString()

    @Test fun independentDirectPhotoRemainsReachableWhenTwoGalleryPhotosShareOneSource() {
        val first = "https://media.robertsspaceindustries.com/first.png?size=large"
        val second = "https://media.robertsspaceindustries.com/second.jpg"
        val direct = "https://assets.uexcorp.space/vehicles/photo.jpg?signature=fixture%2Bvalue&size=original"
        val ship = assertNotNull(ShipCatalogImporter.uexOnlyPayload(imagePayload(direct, listOf(first, second)), null))
        assertEquals(first, ship.imageUrl)
        assertEquals(direct, ship.backupImageUrl)
    }

    @Test fun mergedErkulCatalogUsesTheSameIndependentDirectBackupWithoutRewritingParameters() {
        val first = "https://media.robertsspaceindustries.com/first.png"
        val direct = "https://assets.uexcorp.space/vehicles/photo.jpg?key=fixture%2Fvalue&format=original"
        val resources = mapOf(
            "shipfit/erkul_ship_slots_live.json" to """{"ships":[{"localName":"orig-100i","name":"100i","slots":[{"port":"power","types":["PowerPlant"],"minSize":1,"maxSize":1}]}]}""",
            "shipfit/uex_shipfit_dataset.json" to buildJsonObject {
                put("ships", JsonArray(listOf(Json.parseToJsonElement(imagePayload(direct, listOf(first, "https://media.robertsspaceindustries.com/second.jpg"))))))
            }.toString(),
            "shipfit/zh_aliases.json" to """{"ships":{}}""",
        )
        val ship = ShipCatalogImporter({ resources.getValue(it) }).ships().single()
        assertEquals(first, ship.imageUrl)
        assertEquals(direct, ship.backupImageUrl)
    }

    @Test fun missingOrDuplicateDirectPhotoPreservesExistingGalleryBackup() {
        val first = "https://media.robertsspaceindustries.com/first.png?size=large"
        val second = "https://media.robertsspaceindustries.com/second.jpg?size=large"
        for (direct in listOf(null, "", "null", first)) {
            val ship = assertNotNull(ShipCatalogImporter.uexOnlyPayload(imagePayload(direct, listOf(first, second)), null))
            assertEquals(first, ship.imageUrl)
            assertEquals(second, ship.backupImageUrl)
        }
    }

}
