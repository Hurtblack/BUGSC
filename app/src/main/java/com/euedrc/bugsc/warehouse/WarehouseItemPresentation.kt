package com.euedrc.bugsc.warehouse

import android.content.res.ColorStateList
import android.os.Bundle
import android.widget.ImageView
import androidx.fragment.app.Fragment
import com.euedrc.bugsc.ImageLoader
import com.euedrc.bugsc.R
import com.euedrc.bugsc.data.WarehouseInventoryItem
import com.euedrc.bugsc.data.WarehouseLocation
import java.text.NumberFormat
import java.util.Locale

/** Shared presentation helpers so the inventory card, the detail sheet and the action sheet stay in sync. */
internal object WarehouseItemPresentation {

    fun displayName(item: WarehouseInventoryItem): String =
        item.itemName.ifBlank { item.itemNameEn }.ifBlank { "未知物品 #${item.itemId}" }

    fun available(item: WarehouseInventoryItem): Long =
        (item.quantity - item.reservedQuantity).coerceAtLeast(0)

    fun number(value: Long): String = NumberFormat.getIntegerInstance().format(value)

    fun locationLabel(value: WarehouseLocation): String =
        value.fullPath.ifBlank { value.name }.let { path ->
            if (value.systemCode.isBlank()) {
                path
            } else {
                "$path  [${value.systemCode.removePrefix("system:").uppercase(Locale.ROOT)}]"
            }
        }

    fun quality(raw: String?): String? =
        raw?.let { Regex("\"quality\"\\s*:\\s*(\\d+)").find(it)?.groupValues?.get(1) }

    /** Loads the item art, falling back to a tinted glyph when SCM has no thumbnail for it. */
    fun bindThumbnail(fragment: Fragment, view: ImageView, url: String, glyphPaddingDp: Int) {
        val density = view.resources.displayMetrics.density
        if (url.isBlank()) {
            val padding = (glyphPaddingDp * density).toInt()
            view.setPadding(padding, padding, padding, padding)
            view.scaleType = ImageView.ScaleType.FIT_CENTER
            view.imageTintList = ColorStateList.valueOf(view.context.getColor(R.color.sc_text_dim))
            view.setImageResource(R.drawable.ic_query_inventory)
            return
        }
        view.setPadding(0, 0, 0, 0)
        view.scaleType = ImageView.ScaleType.CENTER_CROP
        view.imageTintList = null
        view.setImageDrawable(null)
        ImageLoader.load(fragment, view, url)
    }
}

internal fun WarehouseInventoryItem.toArgs(): Bundle = Bundle().apply {
    putLong("id", id)
    putLong("itemId", itemId)
    putString("itemName", itemName)
    putString("itemNameEn", itemNameEn)
    putString("thumbnailUrl", thumbnailUrl)
    putLong("quantity", quantity)
    putLong("reservedQuantity", reservedQuantity)
    putString("qualityKey", qualityKey)
    putString("qualityData", qualityData)
    putLong("spaceId", spaceId)
    putString("spaceName", spaceName)
    putLong("locationId", location?.id ?: 0L)
    putString("locationName", location?.name)
    putString("locationPath", location?.fullPath)
    putString("locationSystem", location?.systemCode)
}

internal fun Bundle.toWarehouseItem() = WarehouseInventoryItem(
    id = getLong("id"),
    itemId = getLong("itemId"),
    itemName = getString("itemName").orEmpty(),
    itemNameEn = getString("itemNameEn").orEmpty(),
    thumbnailUrl = getString("thumbnailUrl").orEmpty(),
    quantity = getLong("quantity"),
    reservedQuantity = getLong("reservedQuantity"),
    qualityKey = getString("qualityKey").orEmpty(),
    qualityData = getString("qualityData"),
    spaceId = getLong("spaceId"),
    spaceName = getString("spaceName").orEmpty(),
    location = WarehouseLocation(
        id = getLong("locationId"),
        name = getString("locationName").orEmpty(),
        fullPath = getString("locationPath").orEmpty(),
        systemCode = getString("locationSystem").orEmpty(),
    ).takeIf { it.id > 0 || it.name.isNotBlank() },
)
