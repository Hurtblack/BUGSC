package com.euedrc.bugsc

import com.euedrc.bugsc.timer.HangarTimerAnchor
import com.euedrc.bugsc.timer.HangarTimerCalibrationCodec
import com.euedrc.bugsc.timer.HangarTimerEngine as SharedEngine
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class HangarTimerCalibrationCompatibilityTest {
    @Test fun androidOrgJsonV1AndV2ImportIntoSharedCodec() {
        for (version in 1..2) {
            val payload = JSONObject().put("version", version)
                .put("rule", JSONObject().put("redToGreen",24).put("greenToGray",12).put("grayHold",5))
                .put("lights", JSONArray(listOf("gray","gray","gray","gray","gray")))
                .put("confirmedAt",100000L)
            if (version == 2) payload.put("sharedAt",110900L).put("phaseElapsedSeconds",100)
            val imported = HangarTimerCalibrationCodec.decode("CAL|" + Base64.getEncoder().encodeToString(payload.toString().toByteArray(Charsets.UTF_8)),111000)
            assertEquals(if (version == 1) 100000L else 110800L, imported.anchorAtSeconds)
            assertEquals(List(5) { SharedEngine.LightColor.GRAY }, imported.lights)
        }
    }
    @Test fun sharedV2ExportUsesAndroidSnapshotPhaseSemantics() {
        val anchor = HangarTimerAnchor(List(5) { SharedEngine.LightColor.RED },100000)
        val now = 108001L
        val code = HangarTimerCalibrationCodec.encode(anchor,now)
        val payload = JSONObject(String(Base64.getDecoder().decode(code.substring(4)),Charsets.UTF_8))
        val snapshot = HangarTimerEngine.computeStateByElapsed(List(5){"red"}, now-100000,1440,720,300,List(5){"red"})
        val phaseTotal = HangarTimerEngine.phaseTotalSeconds(snapshot.lights,snapshot.phase,1440,720,300)
        assertEquals(2,payload.getInt("version"))
        assertEquals(snapshot.lights,(0 until 5).map { payload.getJSONArray("lights").getString(it) })
        assertEquals(phaseTotal-snapshot.remainingSeconds,payload.getLong("phaseElapsedSeconds"))
        assertEquals(now,payload.getLong("sharedAt"))
    }
}
