package com.euedrc.bugsc.shipfit

import android.content.SharedPreferences
import com.euedrc.bugsc.data.ShipDataSource
import com.euedrc.bugsc.data.ShipIdentity
import com.euedrc.bugsc.data.ShipRecord
import kotlinx.coroutines.runBlocking
import java.lang.reflect.Proxy
import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AndroidShipFitStoreTest {
    /** Android publishes SharedPreferences' memory map even when the subsequent disk commit fails. */
    private class PreferencesFixture(initial: Map<String, Any>) {
        val memory = initial.toMutableMap()
        val disk = initial.toMutableMap()
        var failNextCommit = false
        private fun editor(): SharedPreferences.Editor {
            val changes = mutableMapOf<String, Any?>()
            return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences.Editor::class.java)) { self, method, args ->
                when (method.name) {
                    "putString" -> { changes[args!![0] as String] = args[1]; self }
                    "remove" -> { changes[args!![0] as String] = null; self }
                    "commit" -> {
                        changes.forEach { (k, v) -> if (v == null) memory.remove(k) else memory[k] = v }
                        if (failNextCommit) { failNextCommit = false; false }
                        else { disk.clear(); disk.putAll(memory); true }
                    }
                    else -> error("Unexpected editor operation: ${method.name}")
                }
            } as SharedPreferences.Editor
        }
        val preferences = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "getAll" -> memory.toMap()
                "contains" -> memory.containsKey(args!![0] as String)
                "getString" -> memory[args!![0] as String] as String? ?: args[1]
                "edit" -> editor()
                else -> error("Unexpected preferences operation: ${method.name}")
            }
        } as SharedPreferences
    }

    @Test fun oldAndroidCodeAndNewSharedCodeReadAcrossBothImplementations() {
        val ship = "旧船"
        val slots = mapOf("历史=槽\n" to "  组件\n ")
        val oldJson = JSONObject().put("s", JSONObject(slots)).put("ship", ship)
        val old = "BUGFIT:v1:" + Base64.getUrlEncoder().withoutPadding().encodeToString(oldJson.toString().toByteArray(Charsets.UTF_8))
        val decoded = ShipFitCodec.decode(old) as DecodeResult.Success
        assertEquals(ShipFitPayload(ship, slots), decoded.payload)
        val encoded = ShipFitCodec.encode(decoded.payload)
        assertTrue(encoded.startsWith("BUGFIT:v1:"))
        assertFalse(encoded.endsWith("="))
        val reloaded = JSONObject(String(Base64.getUrlDecoder().decode(encoded.removePrefix("BUGFIT:v1:")), Charsets.UTF_8))
        assertEquals(setOf("ship", "s"), reloaded.keys().asSequence().toSet())
        assertEquals(ship, reloaded.getString("ship"))
        assertEquals(slots.values.single(), reloaded.getJSONObject("s").getString(slots.keys.single()))
    }

    @Test fun perShipLegacyKeyAndCodeRemainReadableAfterFailedReplacementOrDeletion() {
        val old = "BUGFIT:v1:eyJzaGlwIjoiYSIsInMiOnt9fQ"
        val fixture = PreferencesFixture(mapOf("a" to old, "other" to "other legacy raw"))
        val store = AndroidShipFitStore(fixture.preferences)
        assertEquals(old, store.read("a"))
        for (next in listOf("new raw", null)) {
            fixture.failNextCommit = true
            assertThrows(Exception::class.java) { store.conditionalReplace("a", old, next) }
            assertEquals(old, fixture.memory["a"])
            assertEquals(fixture.disk, fixture.memory)
            assertEquals("other legacy raw", store.read("other"))
        }
        assertFalse(store.conditionalReplace("a", null, "stale"))
        assertTrue(store.conditionalReplace("a", old, "ok"))
        assertEquals("ok", fixture.disk["a"])
        assertEquals("ok", AndroidShipFitStore(fixture.preferences).read("a"))
    }

    @Test fun wrongTypedOldPreferenceIsNeverInterpretedAsMissing() {
        val fixture = PreferencesFixture(mapOf("a" to 7))
        val store = AndroidShipFitStore(fixture.preferences)
        assertThrows(Exception::class.java) { store.read("a") }
        assertEquals(mapOf("a" to 7), fixture.disk)
    }

    @Test fun rebuiltViewReusesFailedDraftItsBaselineAndCategoryEvenAfterClearingThePreset() = runBlocking {
        val installed = mapOf("gun" to "old")
        val raw = ShipFitCodec.encode(ShipFitPayload("alpha", installed))
        val prefs = PreferencesFixture(mapOf("alpha" to raw))
        val store = AndroidShipFitStore(prefs.preferences)
        val record = ShipRecord(ShipIdentity("alpha", "Alpha"), source = ShipDataSource.LOCAL)
        val ship = record.toShipCard()
        val model = ShipLoadoutViewModel()
        val fitting = model.open("alpha") {
            val session = ShipFitSession("alpha", emptyMap(), ship.slots, emptyMap(), emptySet(), store)
            assertTrue(session.restore())
            AndroidShipFitting("alpha", record, ship, emptyList(), emptyMap(), emptySet(), emptyMap(), session)
        }!!
        model.category = "武器"
        val edited = mapOf("gun" to "edited")
        fitting.session.edit(edited)
        prefs.failNextCommit = true
        assertFalse(fitting.session.save())
        val rebound = model.open("alpha") { error("A new View must not reopen the persisted preset") }!!
        assertSame(fitting.session, rebound.session)
        assertEquals(raw, rebound.session.savedRaw)
        assertEquals(edited, rebound.session.draft)
        assertEquals("武器", model.category)
        assertTrue(rebound.session.clearSaved())
        val afterClear = model.open("alpha") { error("Clearing only removes the durable record") }!!
        assertNull(afterClear.session.savedRaw)
        assertEquals(edited, afterClear.session.draft)
        assertFalse("alpha" in prefs.disk)
    }
}
