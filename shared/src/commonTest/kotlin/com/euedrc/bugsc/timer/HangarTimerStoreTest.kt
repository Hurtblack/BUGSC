package com.euedrc.bugsc.timer

import com.euedrc.bugsc.data.ClientSettings
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class HangarTimerStoreTest {
    @Test fun ordinaryStoreRestoresAndNeverDeletesCorruptOrFutureCalibration(): Unit = runBlocking {
        var raw: String? = null
        val settings = object : ClientSettings {
            override fun read(key: String): String? { assertEquals("hangar_timer_anchor", key); return raw }
            override fun write(key: String, value: String) { raw = value }
        }
        val store = SettingsHangarTimerStore(settings)
        val anchor = HangarTimerAnchor(HangarTimerEngine.defaultLights,200000)
        store.save(anchor)
        assertEquals(anchor, store.load())
        val session = HangarTimerSession(store) { 100000 }
        session.load()
        assertTrue(session.clockBehindAnchor)
        assertEquals(anchor, session.anchor)
        raw = "broken"
        assertFails { session.load() }
        assertEquals("broken", raw)
        assertEquals(anchor, session.anchor)
        raw = """{"ruleVersion":1,"confirmedAt":100,"lights":["red","gray","red","red","red"]}"""
        val historical = store.load()!!
        assertEquals(listOf(HangarTimerEngine.LightColor.RED, HangarTimerEngine.LightColor.GRAY,
            HangarTimerEngine.LightColor.RED, HangarTimerEngine.LightColor.RED, HangarTimerEngine.LightColor.RED), historical.lights)
        val restored = HangarTimerSession(store) { 101 }
        restored.load()
        assertEquals(HangarTimerEngine.computeStateByElapsed(historical.lights,1), restored.current())
        assertFailsWith<IllegalArgumentException> { restored.exportCode() }
        assertNotNull(raw)
    }
}
