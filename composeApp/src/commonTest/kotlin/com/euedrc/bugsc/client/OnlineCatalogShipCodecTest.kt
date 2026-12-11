package com.euedrc.bugsc.client

import com.euedrc.bugsc.data.*
import kotlin.test.*

class OnlineCatalogShipCodecTest {
    @Test fun completePublicShipRecordRoundTripsWithoutDroppingLongPricesOrLockedEquipment() {
        val record = ShipRecord(
            ShipIdentity("ship/key", "Online", "在线", "Maker", "Role", "https://robertsspaceindustries.com/a?sig=x", null, null, "1–3", 1.5),
            ShipCommerce(Long.MAX_VALUE, 1, 2, 3, false, 4, true, listOf("A"), 5, false, listOf("B"), false, listOf("Loan")),
            ShipDimensions(10.0, 20.0, 30.0), ShipDurability(1.0, 2.0, 3.0, 4.0),
            ShipFlight(1.0, 2.0, 3.0, 4.0, ShipFlightAxis(5.0, 6.0), ShipFlightAxis(7.0, 8.0), ShipFlightAxis(9.0, 10.0)),
            ShipInsurance(1.2, 3, 4.5), ShipProtection(mapOf("physical" to 0.5), mapOf("energy" to 0.7), mapOf("em" to 0.9)),
            ShipCrossSection("mode", 1.0, 2.0, 3.0), ShipCombatOverview(4.0, 5.0, 6.0),
            listOf(ShipEquipmentSummary("guns", "gun", "WeaponGun", "Weapon", "武器", 3, 2)),
            ShipLoadoutDefinition(listOf(ShipSlotDefinition("gun", "port", itemType = "WeaponGun", size = 3, locked = true,
                children = listOf(ShipSlotDefinition("child", "sub", itemType = "PowerPlant")))), mapOf("gun" to "component"),
                listOf(ShipComponentDefinition("component", "Component", resource = "components", type = "WeaponGun", source = ShipDataSource.ONLINE, priceUec = Long.MAX_VALUE, detailLoaded = true))),
            ShipDataSource.ONLINE, "4.7", true,
        )
        val entry = OnlineCatalogCachedShip(record, 123)
        assertEquals(entry, OnlineCatalogShipCodec.decode(OnlineCatalogShipCodec.encode(entry)))
    }

    @Test fun absentOptionalFieldsAreReadableButMalformedPresentFieldsFailExplicitly() {
        val minimum = """{"schema":1,"savedAt":123,"record":{"identity":{"id":"id","name":"ship"},"source":"ONLINE"}}"""
        assertEquals("id", OnlineCatalogShipCodec.decode(minimum).record.identity.id)
        for (bad in listOf(minimum.replace("\"ONLINE\"", "12"), minimum.replace("\"name\":\"ship\"", "\"name\":null"), minimum.replace("\"source\":\"ONLINE\"", "\"source\":\"ONLINE\",\"commerce\":[]"))) {
            assertFails { OnlineCatalogShipCodec.decode(bad) }
        }
    }
}
