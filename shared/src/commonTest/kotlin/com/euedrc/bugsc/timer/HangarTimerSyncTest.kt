package com.euedrc.bugsc.timer

import kotlin.test.Test
import kotlin.test.assertEquals

class HangarTimerSyncTest {
    @Test fun parsesAuthoritativeScript() {
        val anchor = HangarTimerSync.parse("""
            const CYCLE_DRIFT_MS = 226;
            const DESIGN_ONLINE_MIN = 65;
            const DESIGN_OFFLINE_MIN = 120;
            const INITIAL_OPEN_TIME = new Date('2026-06-09T20:37:55.696-04:00');
        """.trimIndent())
        assertEquals(1781051875L, anchor.anchorSeconds)
        assertEquals(11100.226, anchor.cycleSeconds)
    }
}
