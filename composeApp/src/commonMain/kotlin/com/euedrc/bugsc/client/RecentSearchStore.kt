package com.euedrc.bugsc.client

import com.euedrc.bugsc.data.ClientSettings
import kotlinx.serialization.json.*

/** Ordinary, noncredential preferences. Failed reads are not interpreted as empty history. */
internal class RecentSearchStore(private val settings: ClientSettings) {
    fun load(): List<String> {
        val raw = settings.read(KEY) ?: return emptyList()
        require(raw.length <= 65_536) { "搜索记录过大" }
        val list = Json.parseToJsonElement(raw) as? JsonArray ?: error("搜索记录格式无效")
        return list.map { value ->
            val text = value as? JsonPrimitive ?: error("搜索记录格式无效")
            check(text.isString) { "搜索记录格式无效" }
            text.content
        }.filter(String::isNotBlank).distinctBy(String::lowercase).take(8)
    }
    fun remember(raw: String) {
        val query = raw.trim()
        if (query.isEmpty()) return
        save((listOf(query) + load().filterNot { it.equals(query, ignoreCase = true) }).take(8))
    }
    fun clear() = save(emptyList())
    private fun save(values: List<String>) {
        val encoded = JsonArray(values.map(::JsonPrimitive)).toString()
        require(encoded.length <= 65_536) { "搜索记录过大" }
        settings.write(KEY, encoded)
    }
    private companion object { const val KEY = "query_recent_v1" }
}

internal expect fun platformQueryToolSettings(): ClientSettings
