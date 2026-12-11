package com.euedrc.bugsc.shipfit

import com.euedrc.bugsc.data.ShipCommerce
import com.euedrc.bugsc.data.ShipCombatOverview
import com.euedrc.bugsc.data.ShipComponentDefinition
import com.euedrc.bugsc.data.ShipCrossSection
import com.euedrc.bugsc.data.ShipDataSource
import com.euedrc.bugsc.data.ShipEquipmentSummary
import com.euedrc.bugsc.data.ShipFlight
import com.euedrc.bugsc.data.ShipIdentity
import com.euedrc.bugsc.data.ShipLoadoutDefinition
import com.euedrc.bugsc.data.ShipProtection
import com.euedrc.bugsc.data.ShipRecord
import com.euedrc.bugsc.data.ShipSlotDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ShipRecordJsonCodecTest {
    @Test
    fun completeOnlineRecordRoundTripsAsLocalFallback() {
        val record = ShipRecord(
            identity = ShipIdentity("rsi-zeus-es", "Zeus Mk II ES", "宙斯 Mk II ES", imageUrl = "https://image"),
            commerce = ShipCommerce(storePriceCents = 17500, uecPurchaseLocations = listOf("Area18")),
            flight = ShipFlight(scmSpeed = 220.0, navSpeed = 1_050.0),
            protection = ShipProtection(body = mapOf("Physical" to 0.25), signalMultipliers = mapOf("IR" to 0.8)),
            crossSection = ShipCrossSection(mode = "AUTO", x = 9_090.0, y = 8_400.0, z = 2_350.0),
            combat = ShipCombatOverview(missileTotalDamage = 12_000.0, weaponCapacitor = 100.0),
            equipmentSummary = listOf(
                ShipEquipmentSummary("Shield", "shield-1", "Shield", "AllStop", "全面停滞", 1, 2),
            ),
            loadout = ShipLoadoutDefinition(
                slots = listOf(ShipSlotDefinition("weapon-1", "Weapon 1", itemType = "weapon_gun", size = 3)),
                defaultComponents = mapOf("weapon-1" to "laser-1"),
                components = listOf(
                    ShipComponentDefinition(
                        id = "laser-1",
                        name = "Laser",
                        resource = "weapons",
                        type = "weapon_gun",
                        size = 3,
                        source = ShipDataSource.ONLINE,
                        detailLoaded = true,
                    ),
                ),
            ),
            source = ShipDataSource.ONLINE,
            gameVersion = "4.2.0",
            localSupplemented = true,
            onlineFetchedAtMillis = 123456789L,
        )

        val restored = ShipRecordJsonCodec.decode(ShipRecordJsonCodec.encode(record))

        assertNotNull(restored)
        assertEquals(record.copy(
            source = ShipDataSource.CACHED_ONLINE,
            loadout = record.loadout.copy(
                components = record.loadout.components.map { it.copy(source = ShipDataSource.CACHED_ONLINE) },
            ),
        ), restored)
    }
}
