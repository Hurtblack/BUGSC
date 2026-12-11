package com.euedrc.bugsc.warehouse

import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.doOnTextChanged
import androidx.lifecycle.lifecycleScope
import com.euedrc.bugsc.R
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.data.AppServices
import com.euedrc.bugsc.data.WarehouseLocation
import com.euedrc.bugsc.data.WarehouseSpaceDraft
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
import java.util.Locale

class WarehouseCreateSheet : BottomSheetDialogFragment() {
    private val warehouse get() = AppServices.warehouse
    private lateinit var locationLayout: TextInputLayout
    private lateinit var locationInput: AutoCompleteTextView
    private lateinit var nameLayout: TextInputLayout
    private lateinit var nameInput: TextInputEditText
    private lateinit var descriptionInput: TextInputEditText
    private lateinit var defaultSwitch: MaterialSwitch
    private lateinit var validation: TextView
    private lateinit var submit: MaterialButton
    private var selectedLocation: WarehouseLocation? = null
    private var options: List<LocationOption> = emptyList()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.bottom_sheet_warehouse_create, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        locationLayout = view.findViewById(R.id.layout_warehouse_location)
        locationInput = view.findViewById(R.id.input_warehouse_location)
        nameLayout = view.findViewById(R.id.layout_warehouse_name)
        nameInput = view.findViewById(R.id.input_warehouse_name)
        descriptionInput = view.findViewById(R.id.input_warehouse_description)
        defaultSwitch = view.findViewById(R.id.switch_warehouse_default)
        validation = view.findViewById(R.id.tv_warehouse_create_validation)
        submit = view.findViewById(R.id.btn_warehouse_create_submit)
        view.requestFocus()

        view.findViewById<View>(R.id.btn_warehouse_create_close).setOnClickListener { dismiss() }
        view.findViewById<View>(R.id.btn_warehouse_create_cancel).setOnClickListener { dismiss() }
        submit.setOnClickListener { submit() }
        locationInput.setOnClickListener { locationInput.showDropDown() }
        locationInput.doOnTextChanged { text, _, _, _ ->
            if (text?.toString() != selectedLocation?.let(::locationLabel)) selectedLocation = null
            locationLayout.error = null
        }
        nameInput.doOnTextChanged { _, _, _, _ -> nameLayout.error = null }
        loadLocations()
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

    private fun loadLocations() {
        locationInput.isEnabled = false
        locationInput.hint = "正在读取 SCM 星图地点…"
        validation.text = "正在同步可创建仓库的地点"
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { warehouse.locations() } }
            result.onSuccess { locations ->
                options = locations.filter(WarehouseLocation::warehouseEnabled).map(::LocationOption)
                val adapter = ArrayAdapter(
                    requireContext(),
                    R.layout.item_warehouse_location_dropdown,
                    options,
                )
                locationInput.setAdapter(adapter)
                locationInput.isEnabled = options.isNotEmpty()
                if (options.isNotEmpty()) {
                    select(options.first())
                    validation.text = "已同步 ${options.size} 个仓储可用地点，可输入关键词筛选"
                } else {
                    locationInput.hint = "没有可用地点"
                    validation.text = "当前没有可创建仓库的 SCM 地点"
                    validation.setTextColor(requireContext().getColor(R.color.sc_danger))
                }
                locationInput.setOnItemClickListener { parent, _, position, _ ->
                    select(parent.getItemAtPosition(position) as LocationOption)
                }
            }.onFailure {
                locationInput.hint = "地点加载失败"
                validation.text = "地点加载失败：${it.message ?: "请稍后重试"}"
                validation.setTextColor(requireContext().getColor(R.color.sc_danger))
            }
        }
    }

    private fun select(option: LocationOption) {
        selectedLocation = option.location
        locationInput.setText(option.label, false)
        locationLayout.error = null
    }

    private fun submit() {
        val draft = WarehouseSpaceDraft(
            locationId = selectedLocation?.id,
            name = nameInput.text?.toString().orEmpty(),
            description = descriptionInput.text?.toString().orEmpty(),
            isDefault = defaultSwitch.isChecked,
        )
        val result = draft.validate()
        locationLayout.error = result.locationError
        nameLayout.error = result.nameError
        if (!result.isValid) {
            validation.text = listOfNotNull(result.locationError, result.nameError).joinToString("；")
            validation.setTextColor(requireContext().getColor(R.color.sc_danger))
            return
        }

        submit.isEnabled = false
        submit.text = "创建中…"
        validation.text = "正在创建个人仓库"
        validation.setTextColor(requireContext().getColor(R.color.sc_text_mid))
        lifecycleScope.launch {
            val created = withContext(Dispatchers.IO) { runCatching { warehouse.createSpace(draft) } }
            created.onSuccess {
                AnalyticsTracker.get(requireContext()).trackFeatureClick("warehouse", "create_space_success")
                parentFragmentManager.setFragmentResult(RESULT_KEY, Bundle.EMPTY)
                Toast.makeText(context, "仓库创建成功", Toast.LENGTH_SHORT).show()
                dismiss()
            }.onFailure {
                submit.isEnabled = true
                submit.text = "确认创建"
                validation.text = "创建失败：${it.message ?: "请稍后重试"}"
                validation.setTextColor(requireContext().getColor(R.color.sc_danger))
            }
        }
    }

    private data class LocationOption(val location: WarehouseLocation) {
        val label: String = locationLabel(location)
        override fun toString(): String = label
    }

    companion object {
        const val RESULT_KEY = "warehouse_space_created"

        private fun locationLabel(value: WarehouseLocation): String =
            value.fullPath.ifBlank { value.name }.let { path ->
                if (value.systemCode.isBlank()) path
                else "$path  [${value.systemCode.removePrefix("system:").uppercase(Locale.ROOT)}]"
            }
    }
}
