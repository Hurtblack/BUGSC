package com.euedrc.bugsc.timer

import kotlin.test.*

class HangarTimerSyncValidationTest {
    @Test fun oversizedScriptsAreRejectedBeforeParsing() {
        assertFailsWith<IllegalArgumentException> { HangarTimerSync.parse("x".repeat(HangarTimerSync.MAX_SCRIPT_BYTES + 1)) }
        assertFailsWith<IllegalArgumentException> { HangarTimerSync.parse("汉".repeat(HangarTimerSync.MAX_SCRIPT_BYTES / 2)) }
    }
    @Test fun rejectsInvalidCalendarAndCycle() {
        for (iso in listOf("2026-02-30T12:00:00+00:00", "2026-13-01T00:00:00+00:00", "2026-01-01T25:00:00+00:00")) {
            assertFailsWith<IllegalArgumentException> { HangarTimerSync.parseIsoSeconds(iso) }
        }
        for (cycle in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertFailsWith<IllegalArgumentException> { HangarTimerSync.projectToCurrentCycle(HangarTimerSyncAnchor(1, cycle), 1000) }
        }
    }
    @Test fun preservesFractionalCycleDriftInProjectionAndChoosesLatest() {
        val candidate = HangarTimerSyncCandidate("fractional", 1000, 11100.226)
        val now = 1000L + 11100L * 10000 + 3000
        val projected = HangarTimerSync.chooseClosestToNow(now, listOf(candidate))
        assertEquals((1000 + 10000 * 11100.226).toLong(), projected.projectedAnchorSeconds)
        assertEquals("fractional", HangarTimerSync.chooseClosestToNow(now, listOf(candidate,
            HangarTimerSyncCandidate("old", now - 10000, 20000.0))).name)
    }
}
