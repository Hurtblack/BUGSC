package com.euedrc.bugsc

import org.json.JSONArray
import org.json.JSONObject

data class InventoryLogEntry(
    val timeMillis: Long,
    val action: String,
    val itemName: String,
    val itemId: String,
    val outcome: String,
)

/**
 * Local record of hangar operations the user actually submitted or opened.
 * It never stores passwords, recipient addresses, cookies or tokens: any address-like
 * fragment is replaced before the entry is kept.
 */
object InventoryActionLogCodec {
    const val MAX_ENTRIES = 50
    private const val MAX_TEXT = 120

    fun sanitize(text: String): String {
        val flattened = text.replace(Regex("""\s+""""), " ").trim()
        val withoutAddresses = flattened.replace(
            Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}"""),
            "[已隐藏]",
        )
        return if (withoutAddresses.length <= MAX_TEXT) withoutAddresses else withoutAddresses.take(MAX_TEXT)
    }

    fun encode(entries: List<InventoryLogEntry>): String {
        val kept = entries.takeLast(MAX_ENTRIES)
        val array = JSONArray()
        kept.forEach { entry ->
            array.put(
                JSONObject().apply {
                    put("t", entry.timeMillis)
                    put("a", sanitize(entry.action))
                    put("n", sanitize(entry.itemName))
                    put("i", sanitize(entry.itemId))
                    put("o", sanitize(entry.outcome))
                }
            )
        }
        return array.toString()
    }

    fun decode(raw: String): List<InventoryLogEntry> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val entry = array.optJSONObject(index) ?: return@mapNotNull null
                InventoryLogEntry(
                    timeMillis = entry.optLong("t"),
                    action = entry.optString("a"),
                    itemName = entry.optString("n"),
                    itemId = entry.optString("i"),
                    outcome = entry.optString("o"),
                )
            }.takeLast(MAX_ENTRIES)
        }.getOrDefault(emptyList())
    }
}

/** Minimal storage seam so the log stays unit-testable without Android preferences. */
interface InventoryActionLogStore {
    fun read(): String?
    fun write(value: String?)
}

class InventoryActionLog(private val store: InventoryActionLogStore) {

    fun entries(): List<InventoryLogEntry> =
        InventoryActionLogCodec.decode(store.read().orEmpty()).sortedByDescending { it.timeMillis }

    fun append(
        action: String,
        itemName: String,
        itemId: String,
        outcome: String,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        val current = InventoryActionLogCodec.decode(store.read().orEmpty())
        val updated = (current + InventoryLogEntry(nowMillis, action, itemName, itemId, outcome))
            .takeLast(InventoryActionLogCodec.MAX_ENTRIES)
        store.write(InventoryActionLogCodec.encode(updated))
    }

    fun clear() = store.write(null)
}
