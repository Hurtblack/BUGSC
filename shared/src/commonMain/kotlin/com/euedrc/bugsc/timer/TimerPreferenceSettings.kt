package com.euedrc.bugsc.timer

import com.euedrc.bugsc.data.ClientSettings

/** Retain native preference objects so a failed recovery never erases corrupt data. */
interface TimerPreferenceAccess {
    fun readObject(key: String): Any?
    fun writeObject(key: String, value: Any)
    fun removeObject(key: String)
    fun synchronize(): Boolean
}

class TimerPreferenceSettings(private val preferences: TimerPreferenceAccess) : ClientSettings {
    override fun read(key: String): String? {
        val value = preferences.readObject(key) ?: return null
        return value as? String ?: error("已保存校准类型无效，请重试或重新校准")
    }
    override fun write(key: String, value: String) {
        val previous = preferences.readObject(key)
        try {
            preferences.writeObject(key, value)
            check(preferences.synchronize()) { "校准保存失败" }
        } catch (failure: Exception) {
            try {
                if (previous == null) preferences.removeObject(key) else preferences.writeObject(key, previous)
                preferences.synchronize()
            } catch (_: Exception) { /* The original save remains a failure. */ }
            throw failure
        }
    }
}
