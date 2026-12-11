package com.euedrc.bugsc.client

import com.euedrc.bugsc.data.ClientSettings
import platform.Foundation.NSUserDefaults

internal actual fun platformQueryToolSettings(): ClientSettings {
    // Capture once: an existing store cannot move into another test or ordinary namespace.
    val prefix = try { iosQueryToolSettingsPrefix(IosSessionHooks.newsCacheNamespaceForAcceptance) }
    catch (_: IllegalArgumentException) {
        // A bad acceptance configuration is reported by ordinary operations, not by composition.
        return object : ClientSettings {
            override fun read(key: String): String? = error("验收设置空间无效")
            override fun write(key: String, value: String): Unit = error("验收设置空间无效")
        }
    }
    return object : ClientSettings {
        private val defaults = NSUserDefaults.standardUserDefaults
        override fun read(key: String): String? {
            val value = defaults.objectForKey(prefix + key) ?: return null
            return value as? String ?: error("本地设置格式无效")
        }
        override fun write(key: String, value: String) {
            val name = prefix + key
            val previous = defaults.objectForKey(name)
            defaults.setObject(value, forKey = name)
            if (!defaults.synchronize()) {
                if (previous == null) defaults.removeObjectForKey(name) else defaults.setObject(previous, forKey = name)
                defaults.synchronize()
                error("本地设置保存失败")
            }
        }
    }
}

internal fun iosQueryToolSettingsPrefix(acceptanceNamespace: String?): String {
    if (acceptanceNamespace == null) return "scmobiglas_query_tools_"
    require(Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}").matches(acceptanceNamespace))
    return "scmobiglas_query_tools_acceptance-${acceptanceNamespace.lowercase()}_"
}
