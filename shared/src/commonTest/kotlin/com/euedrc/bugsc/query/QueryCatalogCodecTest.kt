package com.euedrc.bugsc.query

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class QueryCatalogCodecTest {
    @Test fun blueprintSearchIncludesMaterials() {
        val data = """{"blueprints":{"Gun":{"category":"Weapon","craftTimeSeconds":60,"slots":[{"slot":"FRAME","material":"Iron","quantityScu":1}],"missions":[]}}}"""
        val translations = """{"items_by_en":{"Gun":"炮"}}"""
        val items = QueryCatalogCodec.blueprints(data, translations)
        assertEquals("炮 (Gun)", items.single().displayName)
        assertEquals(1, QueryCatalogCodec.searchBlueprints(items, "Iron").size)
    }

    @Test fun missionSearchIncludesRewardBlueprint() {
        val data = """{"missionTypes":{"Mercenary":"雇佣兵"},"missions":{"id":{"title":"Job","missionType":"Mercenary","blueprints":[{"nameEn":"Gun"}]}}}"""
        assertTrue(QueryCatalogCodec.searchMissions(QueryCatalogCodec.missions(data), "Gun").isNotEmpty())
    }
}
