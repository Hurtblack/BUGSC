package com.euedrc.bugsc.client

import com.euedrc.bugsc.timer.TimerPreferenceAccess
import com.euedrc.bugsc.timer.TimerPreferenceSettings
import com.euedrc.bugsc.timer.HangarTimerStore
import com.euedrc.bugsc.timer.SettingsHangarTimerStore
import platform.Foundation.NSUserDefaults

actual fun platformTimerStore(): HangarTimerStore = SettingsHangarTimerStore(TimerPreferenceSettings(object : TimerPreferenceAccess {
    private val defaults = IosSessionHooks.timerNamespaceForAcceptance?.let { NSUserDefaults(suiteName = "scmobiglas.timer.test.$it") }
        ?: NSUserDefaults.standardUserDefaults
    override fun readObject(key: String): Any? = defaults.objectForKey(key)
    override fun writeObject(key: String, value: Any) = defaults.setObject(value, forKey = key)
    override fun removeObject(key: String) = defaults.removeObjectForKey(key)
    override fun synchronize(): Boolean = defaults.synchronize()
}))

actual fun observeTimerForeground(onForeground: () -> Unit): () -> Unit {
    val center = platform.Foundation.NSNotificationCenter.defaultCenter
    val observer = center.addObserverForName(platform.UIKit.UIApplicationDidBecomeActiveNotification,
        `object` = null, queue = platform.Foundation.NSOperationQueue.mainQueue) { onForeground() }
    return { center.removeObserver(observer) }
}
