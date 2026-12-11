package com.euedrc.bugsc.warehouse

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.euedrc.bugsc.R
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.data.AppServices
import com.euedrc.bugsc.data.WarehouseInventoryItem
import com.euedrc.bugsc.data.WarehouseSellDraft
import com.euedrc.bugsc.data.WarehouseStockOutDraft
import com.euedrc.bugsc.data.WarehouseStockOutReason
import com.euedrc.bugsc.data.validate
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.UUID

class WarehouseItemActionSheet : BottomSheetDialogFragment() {
    private val warehouse get() = AppServices.warehouse
    private lateinit var item: WarehouseInventoryItem
    private lateinit var mode: Mode
    private lateinit var quantityLayout: TextInputLayout
    private lateinit var quantityInput: TextInputEditText
    private lateinit var priceLayout: TextInputLayout
    private lateinit var priceInput: TextInputEditText
    private lateinit var noteLayout: TextInputLayout
    private lateinit var noteInput: TextInputEditText
    private lateinit var reasonInput: AutoCompleteTextView
    private lateinit var expiryInput: AutoCompleteTextView
    private lateinit var listedSwitch: MaterialSwitch
    private lateinit var validation: TextView
    private lateinit var submit: MaterialButton
    private var selectedReason = WarehouseStockOutReason.PHYSICAL_WITHDRAWAL
    private var selectedExpiry = ExpiryOption(0, "7 天")

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View =
        inflater.inflate(R.layout.bottom_sheet_warehouse_item_action, container, false)

    override fun onViewCreated(view: View, state: Bundle?) {
        super.onViewCreated(view, state)
        item = requireArguments().toWarehouseItem()
        mode = Mode.valueOf(requireArguments().getString(ARG_MODE).orEmpty())
        quantityLayout = view.findViewById(R.id.layout_item_action_quantity)
        quantityInput = view.findViewById(R.id.input_item_action_quantity)
        priceLayout = view.findViewById(R.id.layout_item_action_price)
        priceInput = view.findViewById(R.id.input_item_action_price)
        noteLayout = view.findViewById(R.id.layout_item_action_note)
        noteInput = view.findViewById(R.id.input_item_action_note)
        reasonInput = view.findViewById(R.id.input_item_action_reason)
        expiryInput = view.findViewById(R.id.input_item_action_expiry)
        listedSwitch = view.findViewById(R.id.switch_item_action_listed)
        validation = view.findViewById(R.id.tv_item_action_validation)
        submit = view.findViewById(R.id.btn_item_action_submit)
        view.requestFocus()

        view.findViewById<TextView>(R.id.tv_item_action_name).text = item.itemName.ifBlank { item.itemNameEn }
        view.findViewById<TextView>(R.id.tv_item_action_meta).text =
            "${item.spaceName.ifBlank { "当前仓库" }}  ·  可用 ${number(available())} / 库存 ${number(item.quantity)}"
        quantityLayout.helperText = "最多 ${number(available())}"
        view.findViewById<View>(R.id.btn_item_action_close).setOnClickListener { dismiss() }
        view.findViewById<View>(R.id.btn_item_action_cancel).setOnClickListener { dismiss() }
        submit.setOnClickListener { submit() }
        bindMode(view)
        bindDropdowns()
    }

    override fun onStart() {
        super.onStart()
        val sheet = (dialog as? BottomSheetDialog)
            ?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet) ?: return
        sheet.setBackgroundColor(Color.TRANSPARENT)
        sheet.layoutParams = sheet.layoutParams.apply {
            height = (resources.displayMetrics.heightPixels * 0.90f).toInt()
        }
        BottomSheetBehavior.from(sheet).apply {
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
    }

    private fun bindMode(view: View) {
        val sell = mode == Mode.SELL
        view.findViewById<LinearLayout>(R.id.group_item_action_sell).visibility = if (sell) View.VISIBLE else View.GONE
        view.findViewById<LinearLayout>(R.id.group_item_action_stock_out).visibility = if (sell) View.GONE else View.VISIBLE
        view.findViewById<TextView>(R.id.tv_item_action_title).text = if (sell) "上架出售" else "物品出库"
        view.findViewById<TextView>(R.id.tv_item_action_eyebrow).text =
            if (sell) "WAREHOUSE // SELL RESERVE" else "WAREHOUSE // STOCK OUT"
        view.findViewById<TextView>(R.id.tv_item_action_notice).text = if (sell) {
            "SCM 仓储绑定要求账号使用仓储订单模式。确认上架时，如当前不是该模式，App 会先切换；所选数量随后会被预留给挂单。"
        } else {
            "出库会写入 SCM 仓储台账且不可撤销。若只是暂时出售，请返回并选择“上架”。"
        }
        validation.text = if (sell) "价格为每件单价，库存不会立即扣除" else "请确认数量和出库原因"
        submit.text = if (sell) "确认上架" else "确认出库"
        if (!sell) {
            submit.backgroundTintList = ColorStateList.valueOf(requireContext().getColor(R.color.sc_danger))
            submit.setTextColor(requireContext().getColor(R.color.sc_text))
        }
    }

    private fun bindDropdowns() {
        val reasons = WarehouseStockOutReason.entries.map(::ReasonOption)
        reasonInput.setAdapter(ArrayAdapter(requireContext(), R.layout.item_warehouse_location_dropdown, reasons))
        reasonInput.setText(reasons.first().label, false)
        reasonInput.setOnItemClickListener { parent, _, position, _ ->
            selectedReason = (parent.getItemAtPosition(position) as ReasonOption).reason
            noteLayout.error = null
        }
        val expiry = listOf(ExpiryOption(0, "7 天"), ExpiryOption(1, "14 天"), ExpiryOption(2, "永久"))
        expiryInput.setAdapter(ArrayAdapter(requireContext(), R.layout.item_warehouse_location_dropdown, expiry))
        expiryInput.setText(expiry.first().label, false)
        expiryInput.setOnItemClickListener { parent, _, position, _ ->
            selectedExpiry = parent.getItemAtPosition(position) as ExpiryOption
        }
    }

    private fun submit() {
        val quantity = quantityInput.text?.toString()?.trim()?.toLongOrNull() ?: 0L
        quantityLayout.error = null
        priceLayout.error = null
        noteLayout.error = null
        if (mode == Mode.SELL) submitSell(quantity) else submitStockOut(quantity)
    }

    private fun submitSell(quantity: Long) {
        val price = priceInput.text?.toString()?.trim()?.toBigDecimalOrNull() ?: BigDecimal.ZERO
        val draft = WarehouseSellDraft(quantity, price, selectedExpiry.apiValue, listedSwitch.isChecked)
        val result = draft.validate(available())
        quantityLayout.error = result.quantityError
        priceLayout.error = result.priceError
        if (!result.isValid) return showValidation("请检查数量和单价")
        execute("正在检查仓储订单模式并创建挂单…", "挂单已创建，库存已预留", "warehouse_sell_success") { key ->
            warehouse.listForSale(item, draft, key)
        }
    }

    private fun submitStockOut(quantity: Long) {
        val draft = WarehouseStockOutDraft(quantity, selectedReason, noteInput.text?.toString().orEmpty().trim())
        val result = draft.validate(available())
        quantityLayout.error = result.quantityError
        noteLayout.error = result.noteError
        if (!result.isValid) return showValidation(result.noteError ?: "请检查出库数量")
        execute("正在写入 SCM 出库台账…", "出库成功", "warehouse_stock_out_success") { key ->
            warehouse.stockOut(item, draft, key)
        }
    }

    private fun execute(
        progress: String,
        success: String,
        analytics: String,
        operation: suspend (String) -> Any?,
    ) {
        submit.isEnabled = false
        validation.text = progress
        val key = "scmobiglas-${mode.name.lowercase()}-${UUID.randomUUID()}"
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { operation(key) } }
            result.onSuccess {
                AnalyticsTracker.get(requireContext()).trackFeatureClick("warehouse", analytics)
                parentFragmentManager.setFragmentResult(RESULT_KEY, Bundle.EMPTY)
                Toast.makeText(context, success, Toast.LENGTH_SHORT).show()
                dismiss()
            }.onFailure {
                submit.isEnabled = true
                showValidation(it.message ?: "操作失败，请刷新后重试")
            }
        }
    }

    private fun showValidation(message: String) {
        validation.text = message
        validation.setTextColor(requireContext().getColor(R.color.sc_danger))
    }

    private fun available() = (item.quantity - item.reservedQuantity).coerceAtLeast(0)
    private fun number(value: Long) = NumberFormat.getIntegerInstance().format(value)

    private data class ReasonOption(val reason: WarehouseStockOutReason) {
        val label = reason.label
        override fun toString() = label
    }

    private data class ExpiryOption(val apiValue: Int, val label: String) {
        override fun toString() = label
    }

    enum class Mode { SELL, STOCK_OUT }

    companion object {
        const val RESULT_KEY = "warehouse_item_action_saved"
        private const val ARG_MODE = "mode"

        fun newInstance(item: WarehouseInventoryItem, mode: Mode) = WarehouseItemActionSheet().apply {
            arguments = item.toArgs().apply { putString(ARG_MODE, mode.name) }
        }
    }
}
