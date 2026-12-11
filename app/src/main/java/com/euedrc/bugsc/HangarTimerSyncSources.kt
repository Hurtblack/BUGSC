package com.euedrc.bugsc

import com.euedrc.bugsc.timer.HangarTimerSync
import com.euedrc.bugsc.timer.HangarTimerSyncCandidate
import com.euedrc.bugsc.timer.HangarTimerEngine.LightColor

/** Compatibility facade retaining the released Android API. */
object HangarTimerSyncSources {
    data class SyncCandidate(
        val name: String,
        val anchorSeconds: Long,
        val anchorLights: List<String>,
        val cycleSeconds: Double,
        val projectedAnchorSeconds: Long = anchorSeconds,
    )
    fun parseXyxyllAnchorSeconds(script: String): Long = HangarTimerSync.parseAnchorSeconds(script)
    fun parseXyxyllCycleSeconds(script: String): Double = HangarTimerSync.parseCycleSeconds(script)
    fun buildAuthoritativeCandidate(script: String): SyncCandidate = buildXyxyllCandidate(script)
    fun buildXyxyllCandidate(script: String): SyncCandidate = HangarTimerSync.candidate(script).legacy()
    fun chooseClosestToNow(nowSeconds: Long, candidates: List<SyncCandidate>): SyncCandidate =
        HangarTimerSync.chooseClosestToNow(nowSeconds, candidates.map {
            HangarTimerSyncCandidate(it.name, it.anchorSeconds, it.cycleSeconds,
                it.anchorLights.map { value -> LightColor.valueOf(value.uppercase()) }, it.projectedAnchorSeconds)
        }).legacy()
    private fun HangarTimerSyncCandidate.legacy() = SyncCandidate(name, anchorSeconds,
        lights.map { it.name.lowercase() }, cycleSeconds, projectedAnchorSeconds)
}
