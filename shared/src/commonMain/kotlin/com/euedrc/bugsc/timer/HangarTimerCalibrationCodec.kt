package com.euedrc.bugsc.timer

import kotlin.io.encoding.Base64
import kotlinx.serialization.json.*
import com.euedrc.bugsc.timer.HangarTimerEngine.LightColor

object HangarTimerCalibrationCodec {
    const val MAX_CODE_LENGTH = 16 * 1024
    fun validateLights(lights: List<LightColor>) {
        require(lights.size == 5 && !(LightColor.RED in lights && LightColor.GRAY in lights)) { "校准码灯状态组合不合法" }
    }
    internal fun readLights(j: JsonObject): List<LightColor> {
        val values = j.getValue("lights").jsonArray.map { value ->
            when (value.jsonPrimitive.content) {
                "red" -> LightColor.RED; "green" -> LightColor.GREEN; "gray" -> LightColor.GRAY
                else -> error("校准码灯颜色无效")
            }
        }
        require(values.size == 5) { "校准码需要五盏灯" }
        return values
    }
    fun encode(anchor: HangarTimerAnchor, sharedAt: Long): String {
        require(sharedAt > 0 && sharedAt >= anchor.anchorAtSeconds) { "设备时间早于校准锚点，请检查系统时间" }
        val snapshot = HangarTimerEngine.computeStateByElapsed(anchor.lights, sharedAt - anchor.anchorAtSeconds)
        require(runCatching { validateLights(snapshot.lights) }.isSuccess) { "历史灯序暂不可分享，请先重新校准" }
        val elapsed = total(snapshot.lights) - snapshot.remainingSeconds
        return "CAL|" + Base64.encode(buildJsonObject {
            put("version", 2)
            put("rule", buildJsonObject { put("redToGreen",24); put("greenToGray",12); put("grayHold",5) })
            put("confirmedAt", anchor.anchorAtSeconds)
            put("lights", JsonArray(snapshot.lights.map { JsonPrimitive(it.name.lowercase()) }))
            put("sharedAt", sharedAt); put("phaseElapsedSeconds", elapsed)
        }.toString().encodeToByteArray())
    }
    fun decode(raw: String, nowSeconds: Long): HangarTimerAnchor {
        require(raw.length <= MAX_CODE_LENGTH) { "校准码过长" }
        val code = raw.trim()
        require(code.startsWith("CAL|")) { "校准码格式错误" }
        try {
            val j = Json.parseToJsonElement(Base64.decode(code.substring(4)).decodeToString(throwOnInvalidSequence = true)).jsonObject
            val version = j["version"]?.jsonPrimitive?.int ?: 1
            require(version in 1..2) { "不支持的校准码版本" }
            val rule = j.getValue("rule").jsonObject
            require(rule["redToGreen"]?.jsonPrimitive?.int == 24 && rule["greenToGray"]?.jsonPrimitive?.int == 12 &&
                rule["grayHold"]?.jsonPrimitive?.int == 5) { "校准码计时规则不匹配" }
            val lights = readLights(j)
            validateLights(lights)
            val confirmedAt = j.getValue("confirmedAt").jsonPrimitive.long
            require(confirmedAt > 0) { "校准时间无效" }
            require(!future(confirmedAt, nowSeconds)) { "校准码时间超前，请检查系统时间" }
            val at = if (version == 1) confirmedAt else {
                val sharedAt = j.getValue("sharedAt").jsonPrimitive.long
                val elapsed = j.getValue("phaseElapsedSeconds").jsonPrimitive.long
                require(sharedAt > 0 && elapsed >= 0 && elapsed < total(lights) && sharedAt > elapsed) { "校准码阶段时间无效" }
                require(!future(sharedAt, nowSeconds)) { "校准码时间超前，请检查系统时间" }
                sharedAt - elapsed
            }
            require(!future(at, nowSeconds)) { "校准码时间超前，请检查系统时间" }
            return HangarTimerAnchor(lights, at)
        } catch (e: IllegalArgumentException) { throw e }
        catch (e: Exception) { throw IllegalArgumentException("校准码解析失败", e) }
    }
    private fun future(at: Long, now: Long) = at > now && (now < 0 || at - now > 300)
    private fun total(lights: List<LightColor>) = HangarTimerEngine.phaseTotalSeconds(lights,
        HangarTimerEngine.resolvePhase(lights), 24*60L,12*60L,5*60L)
}
