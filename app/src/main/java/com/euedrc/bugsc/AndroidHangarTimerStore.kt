package com.euedrc.bugsc

import android.content.SharedPreferences
import com.euedrc.bugsc.timer.HangarTimerAnchor
import com.euedrc.bugsc.timer.HangarTimerEngine.LightColor
import com.euedrc.bugsc.timer.HangarTimerStore

/** Preserve the released preferences' names and primitive types. Call off the UI thread. */
class AndroidHangarTimerStore(private val prefs: SharedPreferences) : HangarTimerStore {
    override suspend fun load(): HangarTimerAnchor? {
        if (listOf("confirmedLights", "confirmedAt", "ruleVersion").none { prefs.contains(it) }) return null
        val lights = prefs.getString("confirmedLights", null) ?: error("已保存校准记录不完整")
        val at = prefs.getLong("confirmedAt", 0)
        val version = prefs.getInt("ruleVersion", 0)
        require(at > 0 && version == 1) { "已保存校准无效" }
        return HangarTimerAnchor(lights.split(',').map {
            when(it) { "red" -> LightColor.RED; "green" -> LightColor.GREEN; "gray" -> LightColor.GRAY; else -> error("已保存灯颜色无效") }
        }, at, version)
    }
    override suspend fun save(anchor: HangarTimerAnchor) {
        val previous = prefs.all
        val successful = prefs.edit().putString("confirmedLights", anchor.lights.joinToString(",") { it.name.lowercase() })
            .putLong("confirmedAt", anchor.anchorAtSeconds).putInt("ruleVersion", anchor.ruleVersion).commit()
        if (!successful) {
            val rollback = prefs.edit()
            for (key in listOf("confirmedLights", "confirmedAt", "ruleVersion")) {
                when (val value = previous[key]) {
                    null -> rollback.remove(key)
                    is String -> rollback.putString(key, value)
                    is Long -> rollback.putLong(key, value)
                    is Int -> rollback.putInt(key, value)
                    is Boolean -> rollback.putBoolean(key, value)
                    is Float -> rollback.putFloat(key, value)
                    is Set<*> -> rollback.putStringSet(key, value.map { it as String }.toSet())
                    else -> error("已保存校准类型无效")
                }
            }
            rollback.commit()
            error("校准保存失败")
        }
    }
}
