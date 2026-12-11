package com.euedrc.bugsc.shipfit

import kotlin.test.*

/** Cross-client contracts; restored history deliberately stays lossless. */
class ShipLoadoutRulesTest {
    private fun slot(key: String, min: Int? = 1, max: Int? = min, vararg types: String) =
        ShipSlot(key, min, max, types.toList())

    private fun component(id: String, name: String = id, type: String = "weapon_gun", size: Int? = 1,
                          zh: String? = null, power: Double? = null) =
        FitComponent(id, name, type, size, zh, power)

    @Test fun knownSlotTypesKeepAndroidMappingsAndUnknownTypesOfferNothing() {
        val mappings = mapOf("PowerPlant" to "power_plant", "Cooler" to "cooler", "Shield" to "shield_generator",
            "QuantumDrive" to "quantum_drive", "Radar" to "radar", "WeaponGun" to "weapon_gun",
            "MissileRack" to "missile_rack", "MissileLauncher" to "missile_rack", "WeaponDefensive" to "missile_rack",
            "Missile" to "missile", "Turret" to "turret", "UtilityTurret" to "mining_laser",
            "ToolArm" to "mining_laser", "MiningModule" to "mining_module")
        mappings.forEach { (raw, expected) ->
            assertEquals(expected, ShipFitDisplay.mapErkulTypeToUexType(raw))
            assertEquals(expected, ShipFitDisplay.mapErkulTypeToUexType(expected))
        }
        assertNull(ShipFitDisplay.mapErkulTypeToUexType("unknown"))
        assertTrue(ShipLoadoutRules.candidates(slot("x", 1, 3, "unknown"), listOf(component("gun"))).isEmpty())
    }

    @Test fun compatibilityHonorsInclusiveSingleAndUnknownBounds() {
        data class Case(val min: Int?, val max: Int?, val size: Int?, val expected: Boolean)
        val cases = listOf(Case(1, 3, 1, true), Case(1, 3, 3, true), Case(1, 3, 0, false), Case(1, 3, 4, false),
            Case(2, null, 2, true), Case(2, null, 8, true), Case(2, null, 1, false),
            Case(null, 2, 0, true), Case(null, 2, 2, true), Case(null, 2, 3, false),
            Case(1, 3, null, false), Case(2, null, null, false), Case(null, 2, null, false),
            Case(null, null, null, true), Case(null, null, 0, true), Case(null, null, 1, true), Case(null, null, 2, false))
        cases.forEach { c -> assertEquals(c.expected, ShipFitDisplay.isSizeCompatible(c.min, c.max, c.size), c.toString()) }
    }

    @Test fun pickerUsesChineseDisplayNameThenEnglishIgnoringCaseRatherThanTemplateSizeOrder() {
        val gun = slot("gun", 1, 3, "WeaponGun")
        val rows = listOf(component("large", "Zulu", size = 3, zh = "一号"),
            component("small", "Alpha", zh = "二号"), component("tie-z", "zeta", zh = "三号"),
            component("tie-a", "ALPHA", zh = "三号"), component("wrong-type", type = "cooler"),
            component("too-large", size = 4), component("unknown-size", size = null))
        assertEquals(listOf("large", "tie-a", "tie-z", "small"), ShipLoadoutRules.candidates(gun, rows).map { it.id })
        assertEquals("一号 (Zulu)", ShipLoadoutRules.componentDisplayName(rows[0]))
        assertEquals("English", ShipLoadoutRules.componentDisplayName(component("plain", "English", zh = "  ")))
        assertEquals(mapOf("gun" to "small"), ShipLoadoutRules.localTemplate(listOf(gun), rows))
        // Equal size/lowercase-English keys retain source order, regardless of Chinese picker order.
        assertEquals(mapOf("gun" to "tie-a"), ShipLoadoutRules.localTemplate(listOf(gun), listOf(rows[3], rows[1])))
    }

    @Test fun templateDeduplicatesMappedTypesUsesSizeThenEnglishAndOnlyBaseSlots() {
        val base = listOf(slot("rack", 1, 3, "MissileRack", "MissileLauncher"),
            slot("head", 1, 2, "ToolArm"), slot("head/module_1", null, null, "MiningModule"),
            slot("unknown", 1, 3, "Unrecognized"))
        val rows = listOf(component("big", "A", "missile_rack", 3), component("small-z", "zeta", "missile_rack", 1),
            component("small-a", "ALPHA", "missile_rack", 1), component("small-a", "duplicate", "missile_rack", 1),
            component("head", "Helix I", "mining_laser", 1), component("module", type = "mining_module"))
        val expected = linkedMapOf("rack" to "small-a", "head" to "head")
        assertEquals(expected, ShipLoadoutRules.localTemplate(base, rows))
        assertEquals(expected, ShipLoadoutRules.localTemplate(base, rows.reversed().distinctBy { it.id }))
        assertEquals(listOf("rack", "head"), ShipLoadoutRules.localTemplate(base, rows).keys.toList())
        assertTrue(ShipLoadoutRules.localTemplate(emptyList(), rows).isEmpty(), "Railen has no invented slots or equipment")
    }

    @Test fun rejectedInstallationAndLockedRemovalLeaveWholeDraftUnchanged() {
        val gun = slot("gun", 2, 3, "WeaponGun")
        val rows = listOf(component("fits", size = 2), component("too-small"), component("unknown-size", size = null),
            component("wrong-type", type = "cooler", size = 2)).associateBy { it.id }
        val history = linkedMapOf("historical-slot" to "missing-id", "gun" to "fits")
        listOf("too-small", "unknown-size", "wrong-type", "missing-id").forEach { id ->
            assertEquals(history, ShipLoadoutRules.changeInstallation(listOf(gun), history, "gun", id, rows))
        }
        assertEquals(history, ShipLoadoutRules.changeInstallation(listOf(gun), history, "unknown-slot", "fits", rows))
        assertEquals(history, ShipLoadoutRules.changeInstallation(listOf(gun), history, "gun", null, rows, setOf("gun")))
        assertEquals(mapOf("historical-slot" to "missing-id"), ShipLoadoutRules.changeInstallation(listOf(gun), history, "gun", null, rows))
    }

    @Test fun successfulInstallRetainsOtherEntriesAndStableOrder() {
        val gun = slot("gun", 2, 3, "WeaponGun")
        val fits = component("fits", size = 3)
        val history = linkedMapOf("before" to "missing-a", "gun" to "missing-old", "after" to "missing-b")
        val changed = ShipLoadoutRules.changeInstallation(listOf(gun), history, "gun", fits.id, mapOf(fits.id to fits))
        assertEquals(linkedMapOf("before" to "missing-a", "gun" to "fits", "after" to "missing-b"), changed)
        assertEquals(listOf("before", "gun", "after"), changed.keys.toList())
        assertEquals("missing-old", history["gun"], "The input draft is not mutated")
    }

    @Test fun miningHeadLegacyNamesExposeExactModuleCountsIncludingS0() {
        val counts = mapOf("Arbor MHV" to 0, "Arbor MH1" to 1, "Arbor MH2" to 2, "Helix II" to 3, "Helix I" to 2,
            "Hofstede-S1" to 1, "Hofstede-S2" to 2, "Impact II" to 3, "Impact I" to 2,
            "Klein-S1" to 0, "Klein-S2" to 1, "Lancet MH1" to 1, "Lancet MH2" to 2,
            "Pitman" to 2, "Lawson" to 0, "S0 Helix" to 0, "S00 Hofstede" to 0, "Unknown Head" to 0)
        counts.forEach { (name, count) -> assertEquals(count, ShipLoadoutRules.miningModuleSlotCount(name.uppercase()), name) }
    }

    @Test fun dynamicModulesAppearImmediatelyAfterOwnHeadWithoutTopLevelCategory() {
        val base = listOf(slot("head-a", 1, 2, "UtilityTurret"), slot("power", 1, 1, "PowerPlant"), slot("head-b", 1, 2, "ToolArm"))
        val rows = listOf(component("helix", "Helix II", "mining_laser", 2), component("arbor", "Arbor MH1", "mining_laser"))
            .associateBy { it.id }
        val effective = ShipLoadoutRules.effectiveSlots(base, mapOf("head-a" to "helix", "head-b" to "arbor"), rows)
        assertEquals(listOf("head-a", "head-a/module_1", "head-a/module_2", "head-a/module_3", "power", "head-b", "head-b/module_1"), effective.map { it.key })
        effective.filter { "/module_" in it.key }.forEach {
            assertNull(it.minSize); assertNull(it.maxSize); assertEquals(listOf("MiningModule"), it.types)
        }
        assertEquals(listOf("采矿头", "电源"), ShipFitDisplay.topLevelCategories(effective))
        assertEquals(listOf("head-a", "head-a/module_1", "head-a/module_2", "head-a/module_3", "head-b", "head-b/module_1"),
            ShipFitDisplay.slotsInCategory("采矿头", effective).map { it.key })
    }

    @Test fun changingHeadPrunesOnlyItsUnavailableModulesAndRemovalPrunesItsWholeModuleSet() {
        val base = listOf(slot("a", 1, 2, "UtilityTurret"), slot("b", 1, 2, "UtilityTurret"))
        val rows = listOf(component("helix", "Helix II", "mining_laser", 2), component("arbor", "Arbor MH1", "mining_laser"),
            component("module", type = "mining_module")).associateBy { it.id }
        val history = linkedMapOf("a" to "helix", "a/module_1" to "module", "a/module_2" to "module", "a/module_3" to "missing-module",
            "b" to "helix", "b/module_3" to "module", "unknown-history" to "missing-component", "other/module_9" to "missing-other")
        val changed = ShipLoadoutRules.changeInstallation(base, history, "a", "arbor", rows)
        assertEquals(history.filterKeys { it != "a/module_2" && it != "a/module_3" } + ("a" to "arbor"), changed)
        assertTrue("b/module_3" in changed)
        assertTrue("other/module_9" in changed)
        assertEquals(history, ShipLoadoutRules.changeInstallation(base, history, "a", "helix", rows), "Re-selecting the same head is not a changed head")
        val removed = ShipLoadoutRules.changeInstallation(base, history, "a", null, rows)
        assertEquals(history.filterKeys { it != "a" && !it.startsWith("a/module_") }, removed)
        assertEquals(3, history.keys.count { it.startsWith("a/module_") }, "History is not mutated")
    }

    @Test fun moduleCandidatesUseUnknownSlotSizeFallbackAndDoNotAcceptWeapons() {
        val moduleSlot = slot("head/module_1", null, null, "MiningModule")
        val rows = listOf(component("unknown", type = "mining_module", size = null), component("s1", type = "mining_module"),
            component("s2", type = "mining_module", size = 2), component("gun"))
        assertEquals(setOf("unknown", "s1"), ShipLoadoutRules.candidates(moduleSlot, rows).map { it.id }.toSet())
    }

    @Test fun changingHeadOnlyPrunesPreviouslyValidGeneratedChildrenAndPreservesSameParentHistory() {
        val base = listOf(slot("a", 1, 2, "UtilityTurret"), slot("b", 1, 2, "ToolArm"))
        val rows = listOf(component("helix", "Helix II", "mining_laser", 2), component("arbor", "Arbor MH1", "mining_laser"),
            component("module", type = "mining_module")).associateBy { it.id }
        val history = linkedMapOf("a" to "helix", "a/module_1" to "module", "a/module_2" to "module", "a/module_3" to "module",
            "a/module_legacy" to "unknown-legacy", "a/module_9" to "unknown-nine", "b" to "helix", "b/module_3" to "module")
        val original = LinkedHashMap(history)
        val changed = ShipLoadoutRules.changeInstallation(base, history, "a", "arbor", rows)
        val expected = linkedMapOf("a" to "arbor", "a/module_1" to "module", "a/module_legacy" to "unknown-legacy",
            "a/module_9" to "unknown-nine", "b" to "helix", "b/module_3" to "module")
        assertEquals(expected, changed)
        assertEquals(expected.keys.toList(), changed.keys.toList())
        val removed = ShipLoadoutRules.changeInstallation(base, history, "a", null, rows)
        assertEquals(linkedMapOf("a/module_legacy" to "unknown-legacy", "a/module_9" to "unknown-nine", "b" to "helix", "b/module_3" to "module"), removed)
        assertEquals(original, history, "Explicit edits never mutate the input history")
    }

    @Test fun templateKeepsLegacySlotTypeOrderWhenDifferentTypesTieOnSizeAndEnglishName() {
        val mixed = slot("mixed", 1, 1, "WeaponGun", "Turret")
        val turret = component("turret", "Same Name", "turret")
        val gun = component("gun", "same name", "weapon_gun")
        assertEquals(mapOf("mixed" to "gun"), ShipLoadoutRules.localTemplate(listOf(mixed), listOf(turret, gun)))
        assertEquals(mapOf("mixed" to "gun"), ShipLoadoutRules.localTemplate(listOf(mixed), listOf(gun, turret)))
        assertEquals(mapOf("mixed" to "turret"), ShipLoadoutRules.localTemplate(listOf(mixed.copy(types = listOf("Turret", "WeaponGun"))), listOf(gun, turret)))
    }

    @Test fun explicitlyReplacingOrRemovingHistoricalMiningHeadInWeaponSlotPrunesItsGeneratedModuleLoad() {
        val base = listOf(slot("gun", 2, 2, "WeaponGun"), slot("other", 2, 2, "WeaponGun"))
        val rows = listOf(component("helix", "Helix II", "mining_laser", 2, power = 3.0),
            component("module", type = "mining_module", power = 1.0), component("weapon", size = 2, power = 1.0)).associateBy { it.id }
        // Historical codes are preserved even when their actual component violates the current slot type.
        val history = linkedMapOf("gun" to "helix", "gun/module_1" to "module", "gun/module_2" to "module", "gun/module_3" to "module",
            "gun/module_legacy" to "missing-legacy", "gun/module_9" to "missing-nine", "other" to "weapon", "unknown-history" to "missing-id")
        val original = LinkedHashMap(history)
        assertTrue(ShipLoadoutRules.effectiveSlots(base, history, rows).any { it.key == "gun/module_1" })
        assertEquals(7.0, ShipPowerCalculator.calculate(history, rows).consumption)
        val retained = linkedMapOf("gun/module_legacy" to "missing-legacy", "gun/module_9" to "missing-nine", "other" to "weapon", "unknown-history" to "missing-id")
        val removed = ShipLoadoutRules.changeInstallation(base, history, "gun", null, rows)
        assertEquals(retained, removed)
        assertEquals(1.0, ShipPowerCalculator.calculate(removed, rows).consumption)
        val replaced = ShipLoadoutRules.changeInstallation(base, history, "gun", "weapon", rows)
        assertEquals(linkedMapOf("gun" to "weapon") + retained, replaced)
        assertEquals(2.0, ShipPowerCalculator.calculate(replaced, rows).consumption)
        assertEquals(original, history)
    }

    @Test fun parentEditCannotRemoveInstalledLockedModuleButCanRetainItOrIgnoreUninstalledLock() {
        val base = listOf(slot("head", 1, 2, "UtilityTurret"))
        val rows = listOf(component("helix", "Helix II", "mining_laser", 2), component("arbor", "Arbor MH2", "mining_laser", 2),
            component("impact", "Impact II", "mining_laser", 2), component("module", type = "mining_module")).associateBy { it.id }
        val history = linkedMapOf("head" to "helix", "head/module_2" to "module", "head/module_3" to "module", "unrelated-history" to "missing-id")
        val original = LinkedHashMap(history)
        val lockedThird = setOf("head/module_3")
        assertEquals(history, ShipLoadoutRules.changeInstallation(base, history, "head", "arbor", rows, lockedThird))
        assertEquals(history, ShipLoadoutRules.changeInstallation(base, history, "head", null, rows, lockedThird))
        val sameCapacity = ShipLoadoutRules.changeInstallation(base, history, "head", "impact", rows, lockedThird)
        assertEquals(history + ("head" to "impact"), sameCapacity)
        val keepsLockedSecond = ShipLoadoutRules.changeInstallation(base, history, "head", "arbor", rows, setOf("head/module_2"))
        assertEquals(linkedMapOf("head" to "arbor", "head/module_2" to "module", "unrelated-history" to "missing-id"), keepsLockedSecond)
        val thirdUninstalled = history - "head/module_3"
        assertEquals(thirdUninstalled + ("head" to "arbor"), ShipLoadoutRules.changeInstallation(base, thirdUninstalled, "head", "arbor", rows, lockedThird))
        assertEquals(original, history, "Rejected and accepted edits never mutate the original history")
    }

    @Test fun completeSummaryPreservesHistoryIdsOrderAndMarksUnavailableAndIncompatibleEntries() {
        val base = listOf(slot("gun", 1, 1, "WeaponGun"), slot("cooler", 1, 1, "Cooler"))
        val known = component("known", "Omnisky III", zh = "全知 III")
        val history = linkedMapOf("unknown-slot" to "missing-id", "gun" to "known", "cooler" to "known", "orphan/module_2" to "missing-module")
        val summary = ShipLoadoutRules.installedSummary(base, history, mapOf(known.id to known))
        assertEquals(history.keys.toList(), summary.map { it.slotKey })
        assertEquals(history.values.toList(), summary.map { it.componentId })
        assertEquals("missing-id", summary[0].name)
        assertFalse(summary[0].available); assertFalse(summary[0].compatible)
        assertEquals("武器 · S1", summary[1].label)
        assertEquals("全知 III (Omnisky III)", summary[1].name)
        assertTrue(summary[1].available); assertTrue(summary[1].compatible)
        assertTrue(summary[2].available); assertFalse(summary[2].compatible)
        assertFalse(summary[3].available)
        assertEquals(4, history.size, "Rendering a restored draft never cleans it")
    }
}
