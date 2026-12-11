package com.euedrc.bugsc.shipfit

import kotlin.test.*

class ShipFitSessionTest {
    private class MemoryStore : ShipFitStore {
        val records = mutableMapOf<String, String>()
        var failReads = false
        var failWrites = false
        var writeAttempts = 0

        override fun read(ship: String): String? {
            check(!failReads)
            return records[ship]
        }

        override fun conditionalReplace(ship: String, expectedRaw: String?, nextRaw: String?): Boolean {
            writeAttempts++
            check(!failWrites)
            if (records[ship] != expectedRaw) return false
            if (nextRaw == null) records.remove(ship) else records[ship] = nextRaw
            return true
        }
    }

    private val template = mapOf("gun" to "starter")
    private val base = listOf(ShipSlot("gun", 1, 1, listOf("WeaponGun")), ShipSlot("head", 1, 2, listOf("ToolArm")))
    private val components = listOf(
        FitComponent("starter", "Starter", "weapon_gun", 1, null),
        FitComponent("large", "Oversized", "weapon_gun", 3, null),
        FitComponent("two", "Helix I", "mining_laser", 1, null),
        FitComponent("one", "Arbor MH1", "mining_laser", 1, null),
        FitComponent("module", "Module", "mining_module", 1, null),
    ).associateBy { it.id }
    private fun session(store: ShipFitStore, ship: String = "alpha", locked: Set<String> = emptySet()) =
        ShipFitSession(ship, template, base, components, locked, store)
    private fun code(ship: String, slots: Map<String, String>) = ShipFitCodec.encode(ShipFitPayload(ship, slots))
    private fun payload(raw: String) = assertIs<DecodeResult.Success>(ShipFitCodec.decode(raw)).payload

    @Test fun absentPresetOnlyInitializesDraftAndSavedEmptySurvivesRestartUntilExplicitClear() {
        val store = MemoryStore()
        val a = session(store)
        assertTrue(a.restore())
        assertEquals(template, a.draft)
        assertEquals(0, store.writeAttempts)
        a.edit(emptyMap())
        assertTrue(a.save())
        assertEquals(emptyMap(), payload(store.records.getValue("alpha")).slots)
        val b = session(store, "beta")
        assertTrue(b.restore())
        b.edit(mapOf("historical" to "b"))
        assertTrue(b.save())
        val restarted = session(store)
        assertTrue(restarted.restore())
        assertEquals(emptyMap(), restarted.draft)
        assertTrue(restarted.clearSaved())
        assertEquals(emptyMap(), restarted.draft, "Deleting a preset leaves the active draft available")
        assertFalse("alpha" in store.records)
        assertEquals(mapOf("historical" to "b"), payload(store.records.getValue("beta")).slots)
        val fresh = session(store)
        assertTrue(fresh.restore())
        assertEquals(template, fresh.draft)
    }

    @Test fun invalidWrongShipAndOverLimitRecordsAreNeverReplacedWithoutExplicitConsent() {
        val store = MemoryStore()
        // Raw Android records with slot values 1e400 and [-1e400] respectively.
        val overflowObject = "BUGFIT:v1:eyJzaGlwIjoiYWxwaGEiLCJzIjp7InNsb3QiOjFlNDAwfX0"
        val overflowArray = "BUGFIT:v1:eyJzaGlwIjoiYWxwaGEiLCJzIjp7InNsb3QiOlstMWU0MDBdfX0"
        for (old in listOf("damaged legacy record", code("beta", template), "x".repeat(256 * 1024 + 1),
                overflowObject, overflowArray)) {
            store.records["alpha"] = old
            val a = session(store)
            val before = store.writeAttempts
            assertFalse(a.restore())
            assertTrue(a.requiresReplacementConfirmation)
            a.edit(template)
            assertFalse(a.save())
            assertEquals(before, store.writeAttempts)
            assertEquals(old, store.records["alpha"])
            assertTrue(a.save(replaceDamaged = true))
            assertEquals(template, payload(store.records.getValue("alpha")).slots)
        }
    }

    @Test fun failedReadCannotBlindlyWriteOrClearAndRetryRecoversPreviousRawRecord() {
        val store = MemoryStore()
        val history = mapOf("unrecognized" to "old")
        val old = code("alpha", history)
        store.records["alpha"] = old
        store.failReads = true
        val a = session(store)
        assertFalse(a.restore())
        assertFalse(a.save(replaceDamaged = true))
        assertFalse(a.clearSaved())
        assertEquals(0, store.writeAttempts)
        assertEquals(old, store.records["alpha"])
        store.failReads = false
        assertTrue(a.restore())
        assertEquals(history, a.draft)
    }

    @Test fun previewReadFailureBlocksSaveAndClearForBothPresentAndAbsentBaselines() {
        for (prior in listOf(code("alpha", template), null)) {
            val store = MemoryStore()
            if (prior != null) store.records["alpha"] = prior
            val a = session(store)
            assertTrue(a.restore())
            val edited = mapOf("gun" to "edited")
            a.edit(edited)
            store.failReads = true
            assertNull(a.prepareImport(code("alpha", emptyMap())))
            assertEquals(prior, a.savedRaw)
            assertEquals(edited, a.draft)
            assertTrue(a.canRestore, "A failed read can always be retried, including when the previous preset was absent")
            assertFalse(a.save(), "Android's edit autosave uses the same write gate")
            assertFalse(a.save(replaceDamaged = true))
            assertFalse(a.clearSaved())
            assertEquals(0, store.writeAttempts)
            assertEquals(prior, store.records["alpha"])
            store.failReads = false
            assertTrue(a.restore())
            a.edit(edited)
            assertTrue(a.save())
        }
    }

    @Test fun failedOrdinarySaveRetainsUserEditAndPriorDurablePreset() {
        val store = MemoryStore()
        val a = session(store)
        a.restore()
        assertTrue(a.save())
        val old = store.records["alpha"]
        a.edit(emptyMap())
        store.failWrites = true
        assertFalse(a.save())
        assertEquals(emptyMap(), a.draft)
        assertEquals(old, store.records["alpha"])
        assertFalse(a.isDraftSaved)
        store.failWrites = false
        assertTrue(a.save())
        assertTrue(a.isDraftSaved)
    }

    @Test fun previewDisclosesHistoricalIdsAndImportOnlyPublishesAfterSuccessfulStorage() {
        val store = MemoryStore()
        val a = session(store)
        a.restore()
        a.save()
        val old = store.records["alpha"]
        val history = linkedMapOf("gun" to "large", "old=slot\n" to "  missing\nID  ", "retired" to "starter")
        val preview = assertNotNull(a.prepareImport(code("alpha", history)))
        assertTrue(preview.canApply)
        assertEquals(setOf("old=slot\n", "retired"), preview.unknownSlotKeys)
        assertEquals(setOf("  missing\nID  "), preview.unknownComponentIds)
        assertEquals(setOf("gun"), preview.incompatibleSlotKeys)
        assertEquals(template, a.draft)
        store.failWrites = true
        assertFalse(a.confirmImport())
        assertEquals(template, a.draft)
        assertEquals(old, store.records["alpha"])
        assertEquals(preview, a.preview)
        store.failWrites = false
        assertTrue(a.confirmImport())
        assertNull(a.preview)
        assertEquals(history, a.draft)
        assertEquals(history, payload(store.records.getValue("alpha")).slots)
    }

    @Test fun cancelWrongShipAndChangingDraftEvenBackToSameContentInvalidateConfirmation() {
        val store = MemoryStore()
        val a = session(store)
        a.restore()
        val imported = code("alpha", emptyMap())
        assertTrue(assertNotNull(a.prepareImport(imported)).canApply)
        a.cancelImport()
        assertFalse(a.confirmImport())
        val other = assertNotNull(a.prepareImport(code("beta", emptyMap())))
        assertEquals("beta", other.payload.ship)
        assertFalse(other.canApply)
        assertFalse(a.confirmImport())
        a.prepareImport(imported)
        a.edit(emptyMap())
        a.edit(template)
        assertFalse(a.confirmImport())
        assertEquals(0, store.writeAttempts)
        assertEquals(template, a.draft)
    }

    @Test fun anotherSessionSavingAfterPreviewCannotBeOverwrittenByStaleConfirmation() {
        val store = MemoryStore()
        val a = session(store)
        a.restore()
        a.prepareImport(code("alpha", emptyMap()))
        val b = session(store)
        b.restore()
        val external = mapOf("gun" to "large")
        b.edit(external)
        assertTrue(b.save())
        assertFalse(a.confirmImport())
        assertEquals(template, a.draft)
        assertEquals(external, payload(store.records.getValue("alpha")).slots)
        assertFalse(a.confirmImport(), "A conflict requires a fresh preview")
    }

    @Test fun reentryKeepsFailedImportPreviewIfItsOwnBaselineStillMatches() {
        val activeRaw = code("alpha", template)
        val incoming = mapOf("import" to "new")
        for (previewRaw in listOf(code("alpha", mapOf("other" to "external")), null)) {
            val store = MemoryStore()
            store.records["alpha"] = activeRaw
            val a = session(store)
            assertTrue(a.restore())
            if (previewRaw == null) store.records.remove("alpha") else store.records["alpha"] = previewRaw
            val preview = assertNotNull(a.prepareImport(code("alpha", incoming)))
            store.failWrites = true
            assertFalse(a.confirmImport())
            val failure = a.message
            a.checkBaseline()
            assertEquals(preview, a.preview)
            assertEquals(failure, a.message, "The existing retryable write failure remains visible")
            assertEquals(activeRaw, a.savedRaw)
            assertEquals(template, a.draft)
            val attempts = store.writeAttempts
            assertFalse(a.save())
            assertFalse(a.clearSaved())
            assertEquals(attempts, store.writeAttempts, "The active draft still has a stale baseline")
            store.failWrites = false
            assertTrue(a.confirmImport())
            assertEquals(incoming, a.draft)
            assertEquals(incoming, payload(store.records.getValue("alpha")).slots)
        }
    }

    @Test fun reentryInvalidatesPreviewWhenStoreReturnsToActiveDraftBaseline() {
        val activeRaw = code("alpha", template)
        for (previewRaw in listOf(code("alpha", mapOf("other" to "external")), null)) {
            val store = MemoryStore()
            store.records["alpha"] = activeRaw
            val a = session(store)
            assertTrue(a.restore())
            if (previewRaw == null) store.records.remove("alpha") else store.records["alpha"] = previewRaw
            assertNotNull(a.prepareImport(code("alpha", emptyMap())))
            store.failWrites = true
            assertFalse(a.confirmImport())
            store.records["alpha"] = activeRaw
            a.checkBaseline()
            assertNull(a.preview)
            assertTrue(a.message.contains("重新预览"))
            val attempts = store.writeAttempts
            assertFalse(a.confirmImport())
            assertEquals(attempts, store.writeAttempts)
            assertEquals(activeRaw, store.records["alpha"])
            assertEquals(template, a.draft)
        }
    }

    @Test fun restorationPreservesLockedHistoryButImportProtectsDirectAndParentDependentLocks() {
        val store = MemoryStore()
        val history = mapOf("gun" to "retired", "head" to "two", "head/module_2" to "module")
        val old = code("alpha", history)
        store.records["alpha"] = old
        val a = session(store, locked = setOf("gun", "head/module_2"))
        assertTrue(a.restore())
        assertEquals(history, a.draft)
        for (forbidden in listOf(history - "gun", history + ("gun" to "starter"), history - "head/module_2",
                history + ("head" to "one"), history - "head")) {
            assertFalse(assertNotNull(a.prepareImport(code("alpha", forbidden))).canApply)
            assertFalse(a.confirmImport())
        }
        assertEquals(0, store.writeAttempts)
        assertEquals(old, store.records["alpha"])
        assertEquals(history, a.draft)
        assertTrue(assertNotNull(a.prepareImport(code("alpha", history + ("extra" to "x")))).canApply)
    }

    @Test fun copyExportsOnlyTheCurrentShipAndDraftAndReturnsTheActualClipboardResult() {
        val store = MemoryStore()
        val a = session(store)
        a.restore()
        a.edit(emptyMap())
        for (platformResult in listOf(false, true)) {
            var copied: String? = null
            assertEquals(platformResult, a.copyDraft { raw -> copied = raw; platformResult })
            assertEquals(ShipFitPayload("alpha", emptyMap()), payload(assertNotNull(copied)))
        }
        assertEquals(0, store.writeAttempts)
    }

    @Test fun explicitlyListedOnlineChildStillRejectsImportThatShrinksItsMiningHead() {
        val store = MemoryStore()
        val child = "head/module_2"
        val old = mapOf("head" to "two", child to "module")
        store.records["alpha"] = code("alpha", old)
        val a = ShipFitSession("alpha", template, base + ShipSlot(child, 1, 1, listOf("MiningModule")),
            components, setOf(child), store)
        assertTrue(a.restore())
        val preview = assertNotNull(a.prepareImport(code("alpha", old + ("head" to "one"))))
        assertFalse(preview.canApply, "The flattened online base still lists module_2 after its head loses that port")
        assertFalse(a.confirmImport())
        assertEquals(old, a.draft)
        assertEquals(old, payload(store.records.getValue("alpha")).slots)
        assertEquals(0, store.writeAttempts)
    }

    @Test fun navigationReadFailurePreservesBaselineAndDetectsLaterExternalDeletion() {
        val store = MemoryStore()
        val raw = code("alpha", template)
        val edited = mapOf("gun" to "different")
        store.records["alpha"] = raw
        val first = session(store)
        assertTrue(first.restore())
        first.edit(edited)

        store.failReads = true
        val second = session(store)
        assertFalse(second.restore())
        val readFailure = second.message
        second.resumeDraft(first.draft, first.savedRaw)
        assertEquals(edited, second.draft)
        assertEquals(readFailure, second.message, "Reattaching a draft must retain the read failure")
        assertEquals(raw, second.savedRaw)
        assertFalse(second.save())

        store.failReads = false
        store.records.remove("alpha")
        val third = session(store)
        assertTrue(third.restore())
        third.resumeDraft(second.draft, second.savedRaw)
        assertEquals(edited, third.draft)
        assertTrue(third.message.contains("存档已变化"))
        assertFalse(third.save())
        assertFalse("alpha" in store.records)
        assertEquals(0, store.writeAttempts)
    }
}
