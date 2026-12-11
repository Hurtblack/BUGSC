package com.euedrc.bugsc.shipfit

import kotlin.test.*

class ShipPowerCalculatorTest {
    private fun component(id: String, type: String, size: Int? = 1, power: Double? = null) =
        FitComponent(id, id, type, size, null, power)

    @Test fun packagedGoldenValuesUsePipsRawDoublesAndCountRepeatedInstallations() {
        val rows = listOf(component("134", "power_plant", 3, 24.0), component("155", "shield_generator", 2, 2.0),
            component("2", "weapon_gun", 2, 1.2)).associateBy { it.id }
        val result = ShipPowerCalculator.calculate(linkedMapOf("power" to "134", "shield" to "155", "left" to "2", "right" to "2", "history" to "missing"), rows)
        assertEquals(24.0, result.output)
        assertEquals(4.4, result.consumption, 0.0000001)
        assertEquals(24, result.totalSegments); assertEquals(4, result.usedSegments)
        assertEquals(16, result.ratio); assertEquals(20, result.spareSegments)
        assertEquals(listOf("WPN" to 2, "SHD" to 2, "QTM" to 0, "RDR" to 0, "COOL" to 0), result.groups)
    }

    @Test fun roundsSegmentsAndEachGroupWithTiesToEvenButLeavesRawValuesUntouched() {
        val rows = listOf(component("power", "power_plant", power = 10.5), component("gun", "weapon_gun", power = 2.5),
            component("shield", "shield_generator", power = 3.5)).associateBy { it.id }
        val result = ShipPowerCalculator.calculate(mapOf("power" to "power", "gun" to "gun", "shield" to "shield"), rows)
        assertEquals(10.5, result.output); assertEquals(6.0, result.consumption)
        assertEquals(10, result.totalSegments); assertEquals(6, result.usedSegments)
        assertEquals(60, result.ratio); assertEquals(4, result.spareSegments)
        assertEquals(listOf("WPN" to 2, "SHD" to 4, "QTM" to 0, "RDR" to 0, "COOL" to 0), result.groups)
    }

    @Test fun zeroOutputKeepsConsumptionAndOverflowCapsRatioAndSpare() {
        val gun = component("gun", "weapon_gun", power = 1000.0)
        val noPlant = ShipPowerCalculator.calculate(mapOf("gun" to "gun"), mapOf("gun" to gun))
        assertEquals(0, noPlant.ratio); assertEquals(0, noPlant.totalSegments)
        assertEquals(1000.0, noPlant.consumption); assertEquals(1000, noPlant.usedSegments); assertEquals(0, noPlant.spareSegments)
        val plant = component("plant", "power_plant", power = 1.0)
        val overflow = ShipPowerCalculator.calculate(mapOf("gun" to "gun", "plant" to "plant"), mapOf("gun" to gun, "plant" to plant))
        assertEquals(999, overflow.ratio); assertEquals(0, overflow.spareSegments)
        assertEquals(ShipPowerCalculator.calculate(emptyMap(), emptyMap()).groups.map { it.first }, overflow.groups.map { it.first })
    }

    @Test fun absentPowerUsesLegacySizeFallbacksAndFiveActualGroups() {
        val rows = listOf(component("plant", "power_plant", 3), component("gun", "weapon_gun", 3), component("turret", "turret", 2),
            component("rack", "missile_rack", 1), component("missile", "missile", 1), component("head", "mining_laser", 0),
            component("module", "mining_module", null), component("shield", "shield_generator", 2), component("quantum", "quantum_drive", 1),
            component("4557", "radar", 1), component("cooler", "cooler", 3), component("unknown", "engine", 9)).associateBy { it.id }
        val result = ShipPowerCalculator.calculate(rows.keys.associateWith { it }, rows)
        assertEquals(22.0, result.output); assertEquals(19.0, result.consumption)
        assertEquals(listOf("WPN" to 8, "SHD" to 4, "QTM" to 2, "RDR" to 2, "COOL" to 3), result.groups)
        assertEquals(listOf("武器", "护盾", "量子", "雷达", "冷却"), result.groups.map { ShipFitDisplay.powerGroupLabel(it.first) })
    }

    @Test fun allPowerPlantFallbackSizesAndMissingSizeRemainCompatible() {
        listOf(0 to 4.0, 1 to 10.0, 2 to 15.0, 3 to 22.0, 4 to 30.0, 5 to 40.0).forEach { (size, expected) ->
            val plant = component("p", "power_plant", size)
            assertEquals(expected, ShipPowerCalculator.calculate(mapOf("slot" to "p"), mapOf("p" to plant)).output)
        }
        val unknown = component("p", "power_plant", null)
        assertEquals(10.0, ShipPowerCalculator.calculate(mapOf("slot" to "p"), mapOf("p" to unknown)).output)
    }

    @Test fun ratioUsesRoundedSegmentsThenTruncatesRatherThanRawPower() {
        val rows = listOf(component("p", "power_plant", power = 6.4), component("g", "weapon_gun", power = 2.6)).associateBy { it.id }
        val result = ShipPowerCalculator.calculate(mapOf("p" to "p", "g" to "g"), rows)
        assertEquals(6, result.totalSegments); assertEquals(3, result.usedSegments); assertEquals(50, result.ratio)
    }
}
