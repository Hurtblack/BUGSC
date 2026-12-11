package com.euedrc.bugsc.timer

import com.euedrc.bugsc.data.ClientSettings
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

/** Ordinary local calibration, independent of accounts and credentials. */
data class HangarTimerAnchor(
    val lights: List<HangarTimerEngine.LightColor>,
    val anchorAtSeconds: Long,
    val ruleVersion: Int = 1,
) {
    init {
        require(lights.size == 5) { "校准需要五盏灯" }
        require(anchorAtSeconds > 0 && ruleVersion == 1) { "校准锚点无效" }
    }
}

interface HangarTimerStore {
    suspend fun load(): HangarTimerAnchor?
    /** Must preserve the previous saved value if writing fails. */
    suspend fun save(anchor: HangarTimerAnchor)
}

class SettingsHangarTimerStore(private val settings: ClientSettings) : HangarTimerStore {
    override suspend fun load(): HangarTimerAnchor? = settings.read(KEY)?.let { raw ->
        val j = Json.parseToJsonElement(raw).jsonObject
        HangarTimerAnchor(HangarTimerCalibrationCodec.readLights(j), j.getValue("confirmedAt").jsonPrimitive.long,
            j.getValue("ruleVersion").jsonPrimitive.int)
    }
    override suspend fun save(anchor: HangarTimerAnchor) {
        settings.write(KEY, buildJsonObject {
            put("confirmedAt", anchor.anchorAtSeconds); put("ruleVersion", anchor.ruleVersion)
            put("lights", JsonArray(anchor.lights.map { JsonPrimitive(it.name.lowercase()) }))
        }.toString())
    }
    companion object { const val KEY = "hangar_timer_anchor" }
}

/** Callers publish [anchor] only after the store has accepted a write. */
class HangarTimerSession(private val store: HangarTimerStore, private val clock: () -> Long) {
    private val mutex = Mutex()
    var anchor = HangarTimerAnchor(HangarTimerEngine.defaultLights, clock())
        private set
    var confirmed = false
        private set
    var revision = 0L
        private set
    val clockBehindAnchor: Boolean get() = clock() < anchor.anchorAtSeconds
    suspend fun load() = mutex.withLock {
        store.load()?.let { anchor = it; confirmed = true; revision++ }
    }
    fun current(now: Long = clock()) = HangarTimerEngine.computeStateByElapsed(anchor.lights,
        if (now < anchor.anchorAtSeconds) 0 else now - anchor.anchorAtSeconds)
    suspend fun calibrate(lights: List<HangarTimerEngine.LightColor>) {
        HangarTimerCalibrationCodec.validateLights(lights)
        publish(HangarTimerAnchor(lights.toList(), clock()))
    }
    suspend fun importCode(code: String) = publish(HangarTimerCalibrationCodec.decode(code, clock()))
    fun exportCode(): String {
        check(confirmed) { "请先确认一次灯状态后再分享" }
        return HangarTimerCalibrationCodec.encode(anchor, clock())
    }
    /** Capture before network work. A later manual/import choice invalidates that response. */
    suspend fun applySync(candidate: HangarTimerSyncCandidate, expectedRevision: Long): Boolean = mutex.withLock {
        if (revision != expectedRevision) return@withLock false
        HangarTimerCalibrationCodec.validateLights(candidate.lights)
        save(HangarTimerAnchor(candidate.lights, candidate.projectedAnchorSeconds))
        true
    }
    private suspend fun publish(value: HangarTimerAnchor) = mutex.withLock { save(value) }
    private suspend fun save(value: HangarTimerAnchor) {
        currentCoroutineContext().ensureActive()
        store.save(value)
        anchor = value
        confirmed = true
        revision++
    }
}
