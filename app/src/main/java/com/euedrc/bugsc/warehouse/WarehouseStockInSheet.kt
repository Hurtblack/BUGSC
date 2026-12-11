package com.euedrc.bugsc.warehouse

import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.doOnTextChanged
import androidx.lifecycle.lifecycleScope
import com.euedrc.bugsc.R
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.data.AppServices
import com.euedrc.bugsc.data.WarehouseItemOption
import com.euedrc.bugsc.data.WarehouseQualityDraft
import com.euedrc.bugsc.data.WarehouseSpace
import com.euedrc.bugsc.data.WarehouseStockInDraft
import com.euedrc.bugsc.data.toQualityData
import com.euedrc.bugsc.data.validate
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class WarehouseStockInSheet : BottomSheetDialogFragment() {
    private val warehouse get() = AppServices.warehouse
    private lateinit var spaceLayout: TextInputLayout
    private lateinit var spaceInput: AutoCompleteTextView
    private lateinit var itemLayout: TextInputLayout
    private lateinit var itemInput: AutoCompleteTextView
    private lateinit var itemStatus: TextView
    private lateinit var quantityLayout: TextInputLayout
    private lateinit var quantityInput: TextInputEditText
    private lateinit var qualityLayout: TextInputLayout
    private lateinit var qualityInput: TextInputEditText
    private lateinit var attributesLayout: TextInputLayout
    private lateinit var attributesInput: TextInputEditText
    private lateinit var noteInput: TextInputEditText
    private lateinit var validation: TextView
    private lateinit var submit: MaterialButton
    private var selectedSpace: WarehouseSpace? = null
    private var selectedItem: WarehouseItemOption? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.bottom_sheet_warehouse_stock_in, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        spaceLayout = view.findViewById(R.id.layout_stock_in_space)
        spaceInput = view.findViewById(R.id.input_stock_in_space)
        itemLayout = view.findViewById(R.id.layout_stock_in_item)
        itemInput = view.findViewById(R.id.input_stock_in_item)
        itemStatus = view.findViewById(R.id.tv_stock_in_item_status)
        quantityLayout = view.findViewById(R.id.layout_stock_in_quantity)
        quantityInput = view.findViewById(R.id.input_stock_in_quantity)
        qualityLayout = view.findViewById(R.id.layout_stock_in_quality)
        qualityInput = view.findViewById(R.id.input_stock_in_quality)
        attributesLayout = view.findViewById(R.id.layout_stock_in_attributes)
        attributesInput = view.findViewById(R.id.input_stock_in_attributes)
        noteInput = view.findViewById(R.id.input_stock_in_note)
        validation = view.findViewById(R.id.tv_stock_in_validation)
        submit = view.findViewById(R.id.btn_stock_in_submit)
        view.requestFocus()

        view.findViewById<View>(R.id.btn_stock_in_close).setOnClickListener { dismiss() }
        view.findViewById<View>(R.id.btn_stock_in_cancel).setOnClickListener { dismiss() }
        spaceInput.setOnClickListener { spaceInput.showDropDown() }
        itemLayout.setEndIconOnClickListener { searchItems() }
        itemInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) { searchItems(); true } else false
        }
        itemInput.doOnTextChanged { text, _, _, _ ->
            if (text?.toString() != selectedItem?.name) selectedItem = null
            itemLayout.error = null
        }
        quantityInput.doOnTextChanged { _, _, _, _ -> quantityLayout.error = null }
        qualityInput.doOnTextChanged { _, _, _, _ -> qualityLayout.error = null }
        attributesInput.doOnTextChanged { _, _, _, _ -> attributesLayout.error = null }
        submit.setOnClickListener { submit() }
        loadSpaces()
    }

    override fun onStart() {
        super.onStart()
        val sheet = (dialog as? BottomSheetDialog)
            ?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet) ?: return
        sheet.setBackgroundColor(Color.TRANSPARENT)
        sheet.layoutParams = sheet.layoutParams.apply {
            height = (resources.displayMetrics.heightPixels * 0.92f).toInt()
        }
        BottomSheetBehavior.from(sheet).apply {
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
    }

    private fun loadSpaces() {
        spaceInput.isEnabled = false
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { warehouse.spaces() } }
            result.onSuccess { spaces ->
                val options = spaces.map(::SpaceOption)
                spaceInput.setAdapter(ArrayAdapter(requireContext(), R.layout.item_warehouse_location_dropdown, options))
                spaceInput.isEnabled = options.isNotEmpty()
                val preferred = arguments?.getLong(ARG_SPACE_ID)?.takeIf { it > 0 }
                selectSpace(options.firstOrNull { it.space.id == preferred } ?: options.firstOrNull())
                spaceInput.setOnItemClickListener { parent, _, position, _ ->
                    selectSpace(parent.getItemAtPosition(position) as SpaceOption)
                }
            }.onFailure { showError("仓库加载失败：${it.message ?: "请稍后重试"}") }
        }
    }

    private fun selectSpace(option: SpaceOption?) {
        selectedSpace = option?.space
        spaceInput.setText(option?.label.orEmpty(), false)
        spaceLayout.error = null
    }

    private fun searchItems() {
        val keyword = itemInput.text?.toString().orEmpty().trim()
        if (keyword.isBlank()) {
            itemLayout.error = "请输入物品名称"
            return
        }
        itemLayout.isEndIconVisible = false
        itemInput.isEnabled = false
        itemStatus.text = "正在搜索 SCM 物品…"
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { warehouse.searchItems(keyword) } }
            itemLayout.isEndIconVisible = true
            itemInput.isEnabled = true
            result.onSuccess { items ->
                val options = items.take(20).map(::ItemOption)
                itemInput.setAdapter(ArrayAdapter(requireContext(), R.layout.item_warehouse_location_dropdown, options))
                itemStatus.text = if (options.isEmpty()) "没有找到匹配物品" else "找到 ${options.size} 个结果，请选择一个物品"
                itemInput.setOnItemClickListener { parent, _, position, _ ->
                    val option = parent.getItemAtPosition(position) as ItemOption
                    selectedItem = option.item
                    itemInput.setText(option.label, false)
                    itemStatus.text = "已选择：${option.label}"
                }
                if (options.isNotEmpty()) itemInput.showDropDown()
            }.onFailure { showError("物品搜索失败：${it.message ?: "请稍后重试"}") }
        }
    }

    private fun submit() {
        val qualityDraft = WarehouseQualityDraft(
            qualityText = qualityInput.text?.toString().orEmpty(),
            attributes = attributesInput.text?.toString().orEmpty(),
        )
        val qualityResult = qualityDraft.validate()
        qualityLayout.error = qualityResult.qualityError
        attributesLayout.error = qualityResult.attributesError
        if (!qualityResult.isValid) {
            showError(listOfNotNull(qualityResult.qualityError, qualityResult.attributesError).joinToString("；"))
            return
        }
        val draft = WarehouseStockInDraft(
            spaceId = selectedSpace?.id,
            itemId = selectedItem?.id,
            quantity = quantityInput.text?.toString()?.toLongOrNull() ?: 0,
            qualityData = qualityDraft.toQualityData(),
            note = noteInput.text?.toString().orEmpty().trim(),
        )
        val result = draft.validate()
        spaceLayout.error = result.spaceError
        itemLayout.error = result.itemError
        quantityLayout.error = result.quantityError
        if (!result.isValid) {
            showError(listOfNotNull(result.spaceError, result.itemError, result.quantityError).joinToString("；"))
            return
        }

        submit.isEnabled = false
        submit.text = "入库中…"
        validation.text = "正在写入 SCM 仓储记录"
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching { warehouse.stockIn(draft, "scmobiglas-${UUID.randomUUID()}") }
            }
            saved.onSuccess {
                AnalyticsTracker.get(requireContext()).trackFeatureClick("warehouse", "stock_in_success")
                parentFragmentManager.setFragmentResult(RESULT_KEY, Bundle.EMPTY)
                Toast.makeText(context, "入库成功", Toast.LENGTH_SHORT).show()
                dismiss()
            }.onFailure {
                submit.isEnabled = true
                submit.text = "确认入库"
                showError("入库失败：${it.message ?: "请稍后重试"}")
            }
        }
    }

    private fun showError(message: String) {
        validation.text = message
        validation.setTextColor(requireContext().getColor(R.color.sc_danger))
    }

    private data class SpaceOption(val space: WarehouseSpace) {
        val label = space.name
        override fun toString(): String = label
    }

    private data class ItemOption(val item: WarehouseItemOption) {
        val label = item.name.ifBlank { item.nameEn }
        override fun toString(): String = label
    }

    companion object {
        const val RESULT_KEY = "warehouse_stock_in_saved"
        private const val ARG_SPACE_ID = "space_id"

        fun newInstance(spaceId: Long?): WarehouseStockInSheet = WarehouseStockInSheet().apply {
            arguments = Bundle().apply { putLong(ARG_SPACE_ID, spaceId ?: 0L) }
        }

    }
}
