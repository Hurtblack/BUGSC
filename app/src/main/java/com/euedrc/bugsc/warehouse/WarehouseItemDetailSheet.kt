package com.euedrc.bugsc.warehouse

import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.euedrc.bugsc.R
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.data.WarehouseInventoryItem
import com.euedrc.bugsc.warehouse.WarehouseItemPresentation.available
import com.euedrc.bugsc.warehouse.WarehouseItemPresentation.displayName
import com.euedrc.bugsc.warehouse.WarehouseItemPresentation.locationLabel
import com.euedrc.bugsc.warehouse.WarehouseItemPresentation.number
import com.euedrc.bugsc.warehouse.WarehouseItemPresentation.quality
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton

/** Read-only item card. Stock actions live behind the footer buttons so the list stays scannable. */
class WarehouseItemDetailSheet : BottomSheetDialogFragment() {
    private lateinit var item: WarehouseInventoryItem

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View =
        inflater.inflate(R.layout.bottom_sheet_warehouse_item_detail, container, false)

    override fun onViewCreated(view: View, state: Bundle?) {
        super.onViewCreated(view, state)
        item = requireArguments().toWarehouseItem()
        val availableCount = available(item)

        WarehouseItemPresentation.bindThumbnail(
            this,
            view.findViewById(R.id.iv_item_detail_thumb),
            item.thumbnailUrl,
            glyphPaddingDp = 22,
        )
        view.findViewById<TextView>(R.id.tv_item_detail_name).text = displayName(item)
        view.findViewById<TextView>(R.id.tv_item_detail_name_en).apply {
            text = item.itemNameEn
            visibility = if (item.itemNameEn.isBlank() || item.itemNameEn == item.itemName) View.GONE else View.VISIBLE
        }
        view.findViewById<TextView>(R.id.tv_item_detail_quantity).text =
            "库存 ${number(item.quantity)}  ·  可用 ${number(availableCount)}"

        bindRows(view.findViewById(R.id.container_item_detail_rows))

        val sell = view.findViewById<MaterialButton>(R.id.btn_item_detail_sell)
        val stockOut = view.findViewById<MaterialButton>(R.id.btn_item_detail_stock_out)
        val hint = view.findViewById<TextView>(R.id.tv_item_detail_hint)
        if (availableCount > 0) {
            hint.text = "上架会预留库存，出库会写入 SCM 台账且不可撤销。"
            sell.setOnClickListener { openAction(WarehouseItemActionSheet.Mode.SELL, "sell_item_open") }
            stockOut.setOnClickListener { openAction(WarehouseItemActionSheet.Mode.STOCK_OUT, "stock_out_open") }
        } else {
            hint.text = "这件物品的可用数量为 0，已全部被挂单预留。"
            listOf(sell, stockOut).forEach {
                it.isEnabled = false
                it.alpha = 0.42f
            }
        }
        view.findViewById<View>(R.id.btn_item_detail_close).setOnClickListener { dismiss() }
    }

    override fun onStart() {
        super.onStart()
        val sheet = (dialog as? BottomSheetDialog)
            ?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet) ?: return
        sheet.setBackgroundColor(Color.TRANSPARENT)
        BottomSheetBehavior.from(sheet).apply {
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
    }

    private fun bindRows(container: LinearLayout) {
        val rows = buildList {
            add("数量" to number(item.quantity))
            if (item.reservedQuantity > 0) add("已预留" to number(item.reservedQuantity))
            add("可用" to number(available(item)))
            item.location?.let { add("地点" to locationLabel(it)) }
            item.spaceName.takeIf(String::isNotBlank)?.let { add("所属仓库" to it) }
            quality(item.qualityData)?.let { add("品质" to it) }
            item.qualityKey.takeIf(String::isNotBlank)?.let { add("品质标识" to it) }
            add("物品编号" to "#${item.itemId}")
        }
        val inflater = LayoutInflater.from(container.context)
        rows.forEachIndexed { index, (label, value) ->
            if (index > 0) container.addView(divider(container))
            val row = inflater.inflate(R.layout.item_warehouse_detail_row, container, false)
            row.findViewById<TextView>(R.id.tv_detail_row_label).text = label
            row.findViewById<TextView>(R.id.tv_detail_row_value).text = value
            container.addView(row)
        }
    }

    private fun divider(parent: LinearLayout) = View(parent.context).apply {
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
        setBackgroundColor(context.getColor(R.color.sc_line))
    }

    private fun openAction(mode: WarehouseItemActionSheet.Mode, analytics: String) {
        AnalyticsTracker.get(requireContext()).trackFeatureClick("warehouse", analytics)
        val tag = if (mode == WarehouseItemActionSheet.Mode.SELL) "warehouse_sell_item" else "warehouse_stock_out"
        WarehouseItemActionSheet.newInstance(item, mode).show(parentFragmentManager, tag)
        dismiss()
    }

    companion object {
        fun newInstance(item: WarehouseInventoryItem) = WarehouseItemDetailSheet().apply {
            arguments = item.toArgs()
        }
    }
}
