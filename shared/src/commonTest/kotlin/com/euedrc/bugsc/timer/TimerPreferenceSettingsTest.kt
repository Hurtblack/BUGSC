package com.euedrc.bugsc.timer

import kotlin.test.*

class TimerPreferenceSettingsTest {
    private class Preferences(var value: Any?) : TimerPreferenceAccess {
        var failNextSync = false
        override fun readObject(key: String) = value
        override fun writeObject(key: String, value: Any) { this.value = value }
        override fun removeObject(key: String) { value = null }
        override fun synchronize(): Boolean = if (failNextSync) { failNextSync = false; false } else true
    }
    @Test fun corruptNativeObjectsRemainDistinctFromMissingValues() {
        for (original in listOf(listOf("red"), mapOf("lights" to "red"), 123)) {
            val preferences = Preferences(original)
            assertFailsWith<IllegalStateException> { TimerPreferenceSettings(preferences).read("anchor") }
            assertEquals(original, preferences.value)
        }
        assertNull(TimerPreferenceSettings(Preferences(null)).read("anchor"))
    }
    @Test fun failedExplicitRecoveryRestoresTheOriginalNativeObject() {
        val original = mapOf("corrupt" to listOf("retained"))
        val preferences = Preferences(original).apply { failNextSync = true }
        assertFailsWith<IllegalStateException> { TimerPreferenceSettings(preferences).write("anchor","replacement") }
        assertSame(original, preferences.value)
    }
}
