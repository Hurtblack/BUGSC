package com.euedrc.bugsc.timer

import kotlin.math.floor

data class HangarTimerSyncAnchor(
    val anchorSeconds: Long,
    val cycleSeconds: Double,
    val lights: List<HangarTimerEngine.LightColor> = List(5) { HangarTimerEngine.LightColor.GREEN },
)

data class HangarTimerSyncCandidate(
    val name: String,
    val anchorSeconds: Long,
    val cycleSeconds: Double,
    val lights: List<HangarTimerEngine.LightColor> = List(5) { HangarTimerEngine.LightColor.GREEN },
    val projectedAnchorSeconds: Long = anchorSeconds,
)

object HangarTimerSync {
    const val MAX_SCRIPT_BYTES = 1024 * 1024
    private fun validateScript(script: String) {
        require(script.length <= MAX_SCRIPT_BYTES && script.encodeToByteArray().size <= MAX_SCRIPT_BYTES) { "同步源响应过大" }
    }
    fun candidate(script: String): HangarTimerSyncCandidate = parse(script).let {
        HangarTimerSyncCandidate("exec.xyxyll.com", it.anchorSeconds, it.cycleSeconds, it.lights)
    }
    fun chooseClosestToNow(nowSeconds: Long, candidates: List<HangarTimerSyncCandidate>): HangarTimerSyncCandidate {
        require(candidates.isNotEmpty()) { "没有可用同步源" }
        return candidates.map { c ->
            val projected = projectToCurrentCycle(HangarTimerSyncAnchor(c.anchorSeconds, c.cycleSeconds, c.lights), nowSeconds)
            c.copy(projectedAnchorSeconds = projected.anchorSeconds)
        }.maxBy { it.projectedAnchorSeconds }
    }
    fun parseAnchorSeconds(script: String): Long {
        validateScript(script)
        val iso = Regex("""INITIAL_OPEN_TIME\s*=\s*new Date\('([^']+)'\)""").find(script)?.groupValues?.get(1)
            ?: error("同步源缺少 INITIAL_OPEN_TIME")
        return parseIsoSeconds(iso).also { require(it > 0) { "同步时间无效" } }
    }
    fun parseCycleSeconds(script: String): Double {
        validateScript(script)
        val online = number(script, "DESIGN_ONLINE_MIN")
        val offline = number(script, "DESIGN_OFFLINE_MIN")
        val drift = number(script, "CYCLE_DRIFT_MS")
        require(online > 0 && offline > 0) { "同步周期无效" }
        return (online * 60.0 + offline * 60.0 + drift / 1000.0).also {
            require(it.isFinite() && it > 0) { "同步周期无效" }
        }
    }
    fun parse(script: String): HangarTimerSyncAnchor =
        HangarTimerSyncAnchor(parseAnchorSeconds(script), parseCycleSeconds(script))

    fun projectToCurrentCycle(anchor: HangarTimerSyncAnchor, nowSeconds: Long): HangarTimerSyncAnchor {
        require(anchor.anchorSeconds > 0 && anchor.cycleSeconds.isFinite() && anchor.cycleSeconds > 0) { "同步周期无效" }
        if (anchor.anchorSeconds >= nowSeconds) return anchor
        val cycles = floor((nowSeconds - anchor.anchorSeconds) / anchor.cycleSeconds).toLong()
        return anchor.copy(anchorSeconds = (anchor.anchorSeconds + cycles * anchor.cycleSeconds).toLong())
    }

    private fun number(script: String, name: String): Long =
        Regex("""$name\s*=\s*(\d+)""").find(script)?.groupValues?.get(1)?.toLongOrNull()
            ?: error("同步源缺少 $name")

    internal fun parseIsoSeconds(value: String): Long {
        val normalized = if (value.endsWith("Z")) value.dropLast(1) + "+00:00" else value
        val match = Regex("""(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2})(?:\.\d+)?([+-])(\d{2}):(\d{2})""")
            .matchEntire(normalized) ?: error("同步时间格式无效")
        val values = match.groupValues.drop(1).take(6).map(String::toLong)
        val year = values[0]
        val month = values[1]
        val day = values[2]
        val hour = values[3]
        val minute = values[4]
        val second = values[5]
        val leap = year % 4 == 0L && (year % 100 != 0L || year % 400 == 0L)
        val monthDays = listOf(31, if (leap) 29 else 28,31,30,31,30,31,31,30,31,30,31)
        require(year >= 1 && month in 1..12 && day >= 1 && day <= monthDays[(month - 1).toInt()] &&
            hour in 0..23 && minute in 0..59 && second in 0..59 &&
            match.groupValues[8].toInt() in 0..23 && match.groupValues[9].toInt() in 0..59) { "同步时间无效" }
        val offset = (match.groupValues[8].toLong() * 60 + match.groupValues[9].toLong()) * 60
        val signedOffset = if (match.groupValues[7] == "+") offset else -offset
        return daysFromCivil(year, month, day) * 86_400 + hour * 3_600 + minute * 60 + second - signedOffset
    }

    private fun daysFromCivil(yearValue: Long, month: Long, day: Long): Long {
        val year = yearValue - if (month <= 2) 1 else 0
        val era = if (year >= 0) year / 400 else (year - 399) / 400
        val yoe = year - era * 400
        val shiftedMonth = month + if (month > 2) -3 else 9
        val doy = (153 * shiftedMonth + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }
}
