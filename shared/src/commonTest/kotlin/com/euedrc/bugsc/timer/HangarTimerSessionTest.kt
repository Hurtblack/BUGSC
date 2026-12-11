package com.euedrc.bugsc.timer

import kotlin.test.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CancellationException
import com.euedrc.bugsc.timer.HangarTimerEngine.LightColor

class HangarTimerSessionTest {
    private class Store : HangarTimerStore {
        var saved: HangarTimerAnchor? = null
        var fail = false
        override suspend fun load() = saved
        override suspend fun save(anchor: HangarTimerAnchor) { check(!fail) { "disk full" }; saved = anchor }
    }
    @Test fun writesPublishOnlyAfterSuccessfulSaveAndStaleSyncCannotOverwrite(): Unit = runBlocking {
        val store = Store()
        var now = 100_000L
        val session = HangarTimerSession(store) { now }
        val startupRevision = session.revision
        session.calibrate(List(5) { LightColor.GREEN })
        val saved = session.anchor
        store.fail = true
        assertFailsWith<IllegalStateException> { session.calibrate(List(5) { LightColor.GRAY }) }
        assertEquals(saved, session.anchor)
        assertEquals(saved, store.saved)
        assertFailsWith<IllegalStateException> { session.importCode(session.exportCode()) }
        assertFailsWith<IllegalStateException> { session.applySync(HangarTimerSyncCandidate("test", now, 11100.0), session.revision) }
        assertEquals(saved, session.anchor)
        assertEquals(saved, store.saved)
        assertFalse(session.applySync(HangarTimerSyncCandidate("test", now, 11100.0), startupRevision))
        now += 24 * 60
        val restarted = HangarTimerSession(store) { now }
        restarted.load()
        assertEquals(session.current(), restarted.current())
        now = saved.anchorAtSeconds - 50
        assertTrue(restarted.clockBehindAnchor)
        assertEquals(saved.lights, restarted.current().lights)
    }
    @Test fun cancelledSyncSaveRetainsConfirmedAnchor(): Unit = runBlocking {
        var cancel = false
        var stored: HangarTimerAnchor? = null
        val session = HangarTimerSession(object : HangarTimerStore {
            override suspend fun load() = stored
            override suspend fun save(anchor: HangarTimerAnchor) {
                if (cancel) throw CancellationException("cancelled")
                stored = anchor
            }
        }) { 100000 }
        session.calibrate(List(5) { LightColor.GRAY })
        val prior = session.anchor
        cancel = true
        assertFailsWith<CancellationException> {
            session.applySync(HangarTimerSyncCandidate("test", 100000, 11100.0), session.revision)
        }
        assertEquals(prior, session.anchor)
        assertEquals(prior, stored)
    }
    @Test fun allSnapshotStagesRoundTripAndAdvanceIdentically() {
        val anchor = HangarTimerAnchor(List(5) { LightColor.RED }, 100_000)
        for (elapsed in listOf(0L, 1441, 7199, 7200, 7921, 10801, 11099, 11100, 99999999999)) {
            val now = anchor.anchorAtSeconds + elapsed
            val imported = HangarTimerCalibrationCodec.decode(HangarTimerCalibrationCodec.encode(anchor, now), now)
            for (later in listOf(0L, 500, 9000)) {
                assertEquals(HangarTimerEngine.computeStateByElapsed(anchor.lights, elapsed + later),
                    HangarTimerEngine.computeStateByElapsed(imported.lights, now + later - imported.anchorAtSeconds))
            }
        }
    }
    @Test fun oldMixedAnchorCompletesItsOwnPhaseBeforeFastForward() {
        val lights = listOf(LightColor.GREEN,LightColor.RED,LightColor.GREEN,LightColor.RED,LightColor.GREEN)
        val boundary = 2 * 1440L + 5 * 720L + 300L
        assertEquals(HangarTimerEngine.computeStateByElapsed(lights, boundary + 21),
            HangarTimerEngine.computeStateByElapsed(lights, boundary + 11100L * 100000000 + 21))
    }
    @Test fun invalidNewInputDoesNotAffectSavedCalibration(): Unit = runBlocking {
        val store = Store()
        val session = HangarTimerSession(store) { 100_000 }
        session.calibrate(List(5) { LightColor.GREEN })
        val previous = session.anchor
        assertFailsWith<IllegalArgumentException> { session.importCode("CAL|bad") }
        assertEquals(previous, session.anchor)
        assertEquals(previous, store.saved)
        assertFailsWith<IllegalArgumentException> {
            session.calibrate(listOf(LightColor.RED,LightColor.GRAY,LightColor.RED,LightColor.RED,LightColor.RED))
        }
    }
}
