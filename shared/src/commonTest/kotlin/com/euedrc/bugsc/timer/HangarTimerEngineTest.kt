package com.euedrc.bugsc.timer

import com.euedrc.bugsc.timer.HangarTimerEngine.LightColor.*
import kotlin.test.Test
import kotlin.test.assertEquals

class HangarTimerEngineTest {
    @Test fun nextOpeningUsesFutureAnchorWhenClockRollsBack() {
        val future = 100000L
        assertEquals(future + 7200, HangarTimerEngine.nextOpenAtSeconds(HangarTimerEngine.defaultLights, future, future - 100))
        assertEquals(future + 3900 + 7200, HangarTimerEngine.nextOpenAtSeconds(List(5) { HangarTimerEngine.LightColor.GREEN }, future, future - 100))
    }

    @Test fun allGrayHoldStaysOpen() {
        val state = HangarTimerEngine.computeStateByElapsed(List(5) { GREEN }, 12L * 60L * 5L)
        assertEquals(List(5) { GRAY }, state.lights)
        assertEquals(HangarTimerEngine.Phase.OPEN, state.phase)
        assertEquals(5L * 60L, state.remainingSeconds)
    }

    @Test fun holdExpiresToClosed() {
        val state = HangarTimerEngine.computeStateByElapsed(List(5) { GREEN }, 12L * 60L * 5L + 5L * 60L)
        assertEquals(List(5) { RED }, state.lights)
        assertEquals(HangarTimerEngine.Phase.CLOSED, state.phase)
    }

    @Test fun nextOpeningUsesWholeClosedWindow() {
        val result = HangarTimerEngine.nextOpenAtSeconds(List(5) { RED }, 1_000, 1_010)
        assertEquals(5L * 24L * 60L - 10L, result - 1_010)
    }
}
