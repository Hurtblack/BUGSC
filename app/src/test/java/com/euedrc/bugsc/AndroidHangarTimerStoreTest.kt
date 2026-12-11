package com.euedrc.bugsc

import android.content.SharedPreferences
import com.euedrc.bugsc.timer.HangarTimerAnchor
import com.euedrc.bugsc.timer.HangarTimerEngine.LightColor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class AndroidHangarTimerStoreTest {
    private class MemoryPreferences(initial: Map<String, Any>) {
        val values = initial.toMutableMap()
        val disk = initial.toMutableMap()
        var failNext = false
        private val pending = mutableMapOf<String, Any?>()
        private lateinit var editor: SharedPreferences.Editor
        val prefs: SharedPreferences
        init {
            editor = Proxy.newProxyInstance(javaClass.classLoader,arrayOf(SharedPreferences.Editor::class.java)) { _, method, args ->
                when(method.name) {
                    "putString", "putLong", "putInt", "putBoolean", "putFloat", "putStringSet" -> { pending[args!![0] as String] = args[1]; editor }
                    "remove" -> { pending[args!![0] as String] = null; editor }
                    "commit" -> {
                        pending.forEach { (k,v) -> if(v == null) values.remove(k) else values[k] = v }
                        pending.clear()
                        if (failNext) { failNext = false; false } else { disk.clear(); disk.putAll(values); true }
                    }
                    else -> error(method.name)
                }
            } as SharedPreferences.Editor
            prefs = Proxy.newProxyInstance(javaClass.classLoader,arrayOf(SharedPreferences::class.java)) { _, method, args ->
                when(method.name) {
                    "getAll" -> values.toMap()
                    "contains" -> values.containsKey(args!![0] as String)
                    "getString", "getLong", "getInt" -> values[args!![0] as String] ?: args[1]
                    "edit" -> editor
                    else -> error(method.name)
                }
            } as SharedPreferences
        }
    }
    @Test fun legacyPrimitiveKeysLoadAndFailedCommitRestoresPriorMemoryAndDisk(): Unit = runBlocking {
        val prefs = MemoryPreferences(mapOf("confirmedLights" to "green,green,green,green,green", "confirmedAt" to 100000L, "ruleVersion" to 1))
        val store = AndroidHangarTimerStore(prefs.prefs)
        val prior = store.load()
        assertEquals(HangarTimerAnchor(List(5){LightColor.GREEN},100000), prior)
        prefs.failNext = true
        try { store.save(HangarTimerAnchor(List(5){LightColor.RED},200000)); fail("must fail") }
        catch (_: IllegalStateException) { }
        assertEquals(prior, store.load())
        assertEquals(prefs.disk, prefs.values)
        assertTrue(prefs.values["confirmedAt"] is Long)
        assertTrue(prefs.values["ruleVersion"] is Int)
    }
    @Test fun onlyCompletelyAbsentRecordIsEmptyAndPartialDataIsRetained(): Unit = runBlocking {
        assertNull(AndroidHangarTimerStore(MemoryPreferences(emptyMap()).prefs).load())
        for (initial in listOf(mapOf("confirmedAt" to 100000L), mapOf("ruleVersion" to 1), mapOf("confirmedLights" to "red,red,red,red,red"))) {
            val prefs = MemoryPreferences(initial)
            try { AndroidHangarTimerStore(prefs.prefs).load(); fail("partial record must fail") }
            catch (_: IllegalStateException) { }
            catch (_: IllegalArgumentException) { }
            assertEquals(initial, prefs.values)
        }
    }
    @Test fun failedRecoveryWriteRestoresAllSupportedPreferenceTypes(): Unit = runBlocking {
        for (initial in listOf(
            mapOf("confirmedLights" to true, "confirmedAt" to 1.25f, "ruleVersion" to setOf("old")),
            mapOf("confirmedLights" to setOf("red"), "confirmedAt" to false, "ruleVersion" to 2.5f),
        )) {
            val prefs = MemoryPreferences(initial)
            val store = AndroidHangarTimerStore(prefs.prefs)
            try { store.load(); fail("corrupt type must fail") } catch (_: ClassCastException) { }
            prefs.failNext = true
            try { store.save(HangarTimerAnchor(List(5){LightColor.GREEN},200000)); fail("must fail") }
            catch (_: IllegalStateException) { }
            assertEquals(initial, prefs.values)
            assertEquals(initial, prefs.disk)
        }
    }
    @Test fun historicalMixedColorsRemainReadable(): Unit = runBlocking {
        val prefs = MemoryPreferences(mapOf("confirmedLights" to "red,gray,green,red,gray", "confirmedAt" to 100000L, "ruleVersion" to 1))
        val anchor = AndroidHangarTimerStore(prefs.prefs).load()!!
        assertEquals(listOf(LightColor.RED,LightColor.GRAY,LightColor.GREEN,LightColor.RED,LightColor.GRAY),anchor.lights)
        assertEquals(prefs.disk, prefs.values)
    }
}
