package com.euedrc.bugsc.wb

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

@Serializable
data class WbCatalog(
    val version: Long = 0,
    val generatedAt: String = "",
    val items: List<WbItem> = emptyList(),
)

@Serializable
data class WbItem(
    val nameEn: String,
    val nameZh: String? = null,
    val warbondPrice: Double? = null,
    val standardPrice: Double? = null,
    val currency: String = "USD",
    val url: String? = null,
    val thumbnail: String? = null,
) {
    val displayName: String get() = nameZh?.takeIf(String::isNotBlank)?.let { "$it ($nameEn)" } ?: nameEn
    val savings: Double? get() = standardPrice?.let { standard -> warbondPrice?.let { (standard.wbCents() - it.wbCents()) / 100.0 } }
    val discountPercent: Int? get() = standardPrice?.takeIf { it.wbCents() > 0 }?.let { standard ->
        warbondPrice?.let { ((standard.wbCents() - it.wbCents()) * 100 / standard.wbCents()).toInt() }
    }
}

object WbCatalogCodec {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true; encodeDefaults = true }
    fun decode(text: String): WbCatalog {
        require(json.parseToJsonElement(text).jsonObject["items"] is JsonArray) { "WB 快照缺少列表" }
        return json.decodeFromString<WbCatalog>(text).also(::validate)
    }
    fun encode(catalog: WbCatalog): String = json.encodeToString(catalog.also(::validate))
    fun validate(catalog: WbCatalog) {
        require(catalog.version >= 0) { "WB 版本无效" }
        require(catalog.items.all { item ->
            item.nameEn.isNotBlank() && listOf(item.warbondPrice, item.standardPrice).all { it == null || (it.isFinite() && it >= 0) }
        }) { "WB 数据格式无效" }
    }
    fun aliases(text: String): Map<String, String> {
        val root = json.parseToJsonElement(text).jsonObject
        return listOf("ships", "components").flatMap { section ->
            (root[section] as? JsonObject).orEmpty().mapNotNull { (key, value) ->
                (value as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)?.let { key to it }
            }
        }.toMap()
    }
}

/** Two decimals retain RSI cents; unavailable prices remain explicitly unavailable. */
fun Double?.wbMoney(currency: String): String {
    if (this == null) return "价格暂无"
    val cents = kotlin.math.abs(this).wbCents()
    val sign = if (this < 0) "-" else ""
    return "$currency $sign${cents / 100}.${(cents % 100).toString().padStart(2, '0')}"
}

private fun Double.wbCents(): Long = kotlin.math.round(this * 100).toLong()
