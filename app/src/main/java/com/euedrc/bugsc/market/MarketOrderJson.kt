package com.euedrc.bugsc.market

import org.json.JSONArray
import org.json.JSONObject

/** Compatibility parser for SCM's current additive order response model. */
object MarketOrderJson {
    fun parse(obj: JSONObject): MarketOrder {
        val details = obj.optJSONArray("itemDetails").objects().map { item ->
            MarketOrderItem(
                item.text("itemId"), item.text("itemName"), item.text("thumbnailUrl"),
                item.text("thumbnailUrlHd"), item.optInt("quantity", 1), item.optDouble("unitPrice"), quality(item),
            )
        }
        return MarketOrder(
            obj.text("orderNumber"), obj.optLong("creatorId"), obj.optInt("creatorType"),
            obj.optInt("remainingQuantity"), obj.optDouble("unitPrice"), obj.optInt("status"), obj.text("remark"),
            obj.optLong("expireTime"), obj.optLong("createTime"), obj.text("nickname"), obj.text("avatar"),
            obj.optInt("point"), obj.optInt("creatorStatus"), obj.text("itemName"), obj.text("locationName"),
            obj.text("locationUrl"), obj.text("tradeTime"), obj.text("tradeStartTime"),
            obj.text("tradeEndTime"), details,
        )
    }

    private fun quality(item: JSONObject): Int? {
        val raw = item.opt("qualityData") ?: item.opt("qualityInfo") ?: return null
        val value = when (raw) {
            is JSONObject -> if (raw.isNull("quality")) null else raw.optInt("quality")
            is String -> runCatching { JSONObject(raw).optInt("quality") }.getOrNull()
            else -> null
        }
        return value?.takeIf { it in 0..1000 }
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)

    private fun JSONObject.text(key: String): String = if (isNull(key)) "" else optString(key)
}
