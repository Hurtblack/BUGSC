package com.euedrc.bugsc

import android.content.SharedPreferences

internal object InventorySnapshotCache {
    private const val VERSION = 4
    private const val VERSION_KEY = "inventoryCacheVersion"
    private const val ITEMS_KEY = "inventoryItemsCache"
    const val LAST_SYNC = "inventoryLastSync"

    fun read(prefs: SharedPreferences): List<InventoryItem>? {
        if (prefs.getInt(VERSION_KEY, 0) != VERSION) return null
        val encoded = prefs.getString(ITEMS_KEY, null) ?: return null
        val items = runCatching { InventoryCacheCodec.decodeItems(encoded) }.getOrNull() ?: return null
        return items.takeIf { encoded.isEmpty() || items.size == encoded.lineSequence().count { it.isNotBlank() } }
    }

    fun write(prefs: SharedPreferences, encoded: String, syncTime: String) {
        prefs.edit().putInt(VERSION_KEY, VERSION).putString(ITEMS_KEY, encoded)
            .putString(LAST_SYNC, syncTime).apply()
    }
}
