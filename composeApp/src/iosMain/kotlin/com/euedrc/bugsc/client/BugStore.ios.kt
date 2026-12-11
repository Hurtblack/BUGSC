package com.euedrc.bugsc.client

import com.euedrc.bugsc.data.BugStore
import com.euedrc.bugsc.data.ClientSettings
import com.euedrc.bugsc.data.SettingsBugStore
import platform.Foundation.NSUserDefaults

actual fun platformBugStore(): BugStore = SettingsBugStore(IosSettings())

class IosSettings : ClientSettings {
    private val defaults = NSUserDefaults.standardUserDefaults
    override fun read(key: String): String? = defaults.stringForKey(key)
    override fun write(key: String, value: String) {
        val previous = defaults.stringForKey(key)
        defaults.setObject(value, forKey = key)
        if (!defaults.synchronize()) {
            if (previous == null) defaults.removeObjectForKey(key) else defaults.setObject(previous, forKey = key)
            defaults.synchronize()
            error("Local BUG data could not be saved")
        }
    }
}
