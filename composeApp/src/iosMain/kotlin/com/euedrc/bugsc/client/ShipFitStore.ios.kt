package com.euedrc.bugsc.client

import com.euedrc.bugsc.shipfit.ShipFitStore
import platform.Foundation.NSLock
import platform.Foundation.NSUserDefaults

private val userShipFits by lazy { IosShipFitStore(NSUserDefaults.standardUserDefaults) }
internal actual fun platformShipFitStore(): ShipFitStore = userShipFits

internal class IosShipFitStore(private val defaults: NSUserDefaults) : ShipFitStore {
    private companion object { val access = NSLock() }
    private fun key(ship: String) = "shipfit_loadouts.$ship"

    private inline fun <T> withLock(operation: () -> T): T {
        access.lock()
        return try { operation() } finally { access.unlock() }
    }

    private fun readKey(key: String): String? {
        val stored = defaults.objectForKey(key) ?: return null
        return stored as? String ?: error("配装存档类型无效")
    }

    override fun read(ship: String): String? = withLock { readKey(key(ship)) }

    override fun conditionalReplace(ship: String, expectedRaw: String?, nextRaw: String?): Boolean = withLock {
        val key = key(ship)
        val previous = readKey(key)
        if (previous != expectedRaw) return@withLock false
        try {
            write(key, nextRaw)
            check(defaults.synchronize()) { "配装写入失败" }
        } catch (failure: Exception) {
            try { write(key, previous); defaults.synchronize() } catch (_: Exception) { }
            throw failure
        }
        true
    }

    private fun write(key: String, raw: String?) {
        if (raw == null) defaults.removeObjectForKey(key) else defaults.setObject(raw, forKey = key)
    }
}
