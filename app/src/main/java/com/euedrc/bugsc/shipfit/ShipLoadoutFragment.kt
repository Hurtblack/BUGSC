package com.euedrc.bugsc.shipfit

import com.euedrc.bugsc.ui.hudDialogForm
import com.euedrc.bugsc.ui.hudDialogField
import com.euedrc.bugsc.ui.hudSpinnerAdapter
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import androidx.appcompat.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.text.InputFilter
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.view.doOnNextLayout
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.fragment.findNavController
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.euedrc.bugsc.R
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.databinding.FragmentShipLoadoutBinding
import kotlinx.coroutines.launch

class ShipLoadoutFragment : Fragment() {

    private var _binding: FragmentShipLoadoutBinding? = null
    private val binding get() = _binding!!

    private val editor by lazy { ViewModelProvider(this)[ShipLoadoutViewModel::class.java] }
    private lateinit var fitting: AndroidShipFitting
    private val session get() = fitting.session
    private val currentSlots get() = fitting.ship.slots
    private val componentsById get() = fitting.byId
    private var categorySlots: List<ShipSlot> = emptyList()
    private var categories: List<String> = emptyList()
    private var shipPageState: SavedStateHandle? = null
    private var slotKey: String? = null
    private var currentCategory: String? = null
    private var currentSlot: ShipSlot? = null
    private var filteredComponents: List<FitComponent> = emptyList()
    private var lastPowerSummary: PowerSummary? = null

    private var draft: Map<String, String> = emptyMap()
    private var busy = false
    private var activeDialog: AlertDialog? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentShipLoadoutBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val shipId = arguments?.getString("shipId").orEmpty()
        shipPageState = findNavController().previousBackStackEntry?.savedStateHandle
        binding.tvShipName.text = "正在加载飞船配装…"
        viewLifecycleOwner.lifecycleScope.launch {
            val application = requireContext().applicationContext
            val content = editor.open(shipId) { AndroidShipFitting.load(application, shipId) }
            if (content == null) {
                binding.tvShipName.text = "找不到船只：$shipId"
                toast("找不到船只：$shipId")
                return@launch
            }
            initializeLoadout(content)
        }
    }

    private fun initializeLoadout(content: AndroidShipFitting) {
        fitting = content
        val ship = content.ship
        binding.btnResetDefault.isEnabled = ship.slots.isNotEmpty() || content.record.loadout.defaultComponents.isNotEmpty()
        binding.tvShipName.text = ship.zhName?.let { "$it (${ship.name})" } ?: ship.name
        val viewport = shipPageState?.get<Bundle>("loadout:${content.requestedId}")
        currentCategory = viewport?.getString("category") ?: editor.category
        slotKey = viewport?.getString("slot")
        viewport?.let { saved -> binding.shipLoadoutScroll.doOnNextLayout { it.scrollTo(0, saved.getInt("scrollY")) } }
        renderSession(initializeSpinners = true)
        binding.btnSaveFit.setOnClickListener {
            if (session.requiresReplacementConfirmation) {
                ask("覆盖无法恢复的旧存档？", "将以当前草稿替换该船的旧存档。", "确认覆盖") {
                    perform { it.save(replaceDamaged = true) }
                }
            } else perform { it.save() }
        }
        binding.btnRestoreFit.setOnClickListener { perform { it.restore() } }
        binding.btnClearFit.setOnClickListener {
            ask("清除已保存配装？", "当前草稿将保留。", "确认清除") { perform { it.clearSaved() } }
        }

        binding.powerGrid.setOnAllocationChanged { allocations ->
            val summary = lastPowerSummary ?: return@setOnAllocationChanged
            binding.tvPowerGroups.text = summary.groups.mapIndexed { index, group ->
                "${ShipFitDisplay.powerGroupLabel(group.first)} ${allocations.getOrNull(index) ?: 0}/${group.second}"
            }.joinToString(" | ")
        }
        binding.btnAddSlot.setOnClickListener {
            track("add_slot")
            addSlotConfig()
        }
        binding.btnRemoveSlot.setOnClickListener {
            track("remove_slot")
            removeSlotConfig()
        }
        binding.btnResetDefault.setOnClickListener {
            track("reset_default")
            applyDefaultTemplate()
        }
        binding.btnGenerate.setOnClickListener {
            track("generate_code")
            generateCode()
        }
        binding.btnDecode.setOnClickListener {
            track("decode_code")
            showImportInput()
        }
        binding.btnCopyCode.setOnClickListener {
            track("copy_code")
            copyCode()
        }
        binding.btnPasteCode.setOnClickListener {
            track("paste_code")
            pasteCode()
        }
        if (session.preview != null) showPreview()
    }

    private fun refreshSlots() {
        val selectedCategory = currentCategory
        val allSlots = effectiveSlots()
        categories = ShipFitDisplay.topLevelCategories(allSlots)
        binding.spCategory.adapter = hudSpinnerAdapter(
            requireContext(),
            categories
        )
        currentCategory = selectedCategory?.takeIf { it in categories } ?: categories.firstOrNull()
        currentCategory?.let { binding.spCategory.setSelection(categories.indexOf(it), false) }
        editor.category = currentCategory
        refreshSlotsByCategory()
        updatePowerPanel(draft)
        binding.spCategory.setOnItemSelectedListener(SimpleItemSelectedListener { pos ->
            val next = categories.getOrNull(pos)
            if (next == currentCategory) return@SimpleItemSelectedListener
            currentCategory = next
            editor.category = currentCategory
            refreshSlotsByCategory()
        })
        binding.spSlot.setOnItemSelectedListener(SimpleItemSelectedListener { pos ->
            val next = categorySlots.getOrNull(pos)
            if (next == currentSlot) return@SimpleItemSelectedListener
            currentSlot = next
            slotKey = next?.key
            refreshComponents()
        })
    }

    private fun refreshSlotsByCategory() {
        val cat = currentCategory ?: return
        categorySlots = ShipFitDisplay.slotsInCategory(cat, effectiveSlots())
        val slotLabels = categorySlots.map { ShipFitDisplay.slotLabel(it, categorySlots) }
        val singleSlot = categorySlots.size == 1
        binding.tvStepSlot.text = if (singleSlot) "槽位 · ${slotLabels.single()}" else "槽位"
        binding.spSlot.visibility = if (singleSlot) View.GONE else View.VISIBLE
        binding.spSlot.adapter = hudSpinnerAdapter(
            requireContext(),
            slotLabels.ifEmpty { listOf("该分类暂无槽位") }
        )
        val index = categorySlots.indexOfFirst { it.key == slotKey }.coerceAtLeast(0)
        binding.spSlot.setSelection(index, false)
        currentSlot = categorySlots.getOrNull(index)
        slotKey = currentSlot?.key
        refreshComponents()
    }

    private fun refreshComponents() {
        showInstalledComponent()
        val slot = currentSlot ?: return
        filteredComponents = ShipLoadoutRules.candidates(slot, fitting.components)
        val labels = filteredComponents.map { "${componentDisplayName(it)} [${ShipFitDisplay.categoryLabel(it.type)}] S${it.size ?: "?"}" }
        binding.spComponent.adapter = hudSpinnerAdapter(
            requireContext(),
            labels.ifEmpty { listOf("无可装组件") }
        )
        val installedIndex = filteredComponents.indexOfFirst { it.id == draft[slot.key] }
        if (installedIndex >= 0) binding.spComponent.setSelection(installedIndex, false)
    }

    private fun showInstalledComponent() {
        val id = currentSlot?.let { draft[it.key] }
        val name = componentsById[id]?.let(::componentDisplayName) ?: id
        binding.tvInstalledComponent.text = name?.let { "当前安装：$it" } ?: "未安装组件"
    }

    private fun applyDefaultTemplate() {
        val ship = fitting.ship
        val onlineDefaults = fitting.record.loadout.defaultComponents
        if (currentSlots.isEmpty() && onlineDefaults.isEmpty()) {
            binding.tvResult.text = "暂无本地槽位资料或原厂默认配装，无法生成兼容模板"
            return
        }
        val label = if (onlineDefaults.isEmpty()) "本地兼容模板" else "原厂默认配装"
        session.edit(fitting.template)
        renderSession()
        var saved = false
        perform(after = { if (saved) binding.tvResult.text = "已加载$label：${ship.name} · 配装已保存" }) {
            saved = it.save()
        }
    }

    private fun renderSession(initializeSpinners: Boolean = false) {
        val priorSlots = effectiveSlots()
        if (draft != session.draft) binding.tvGeneratedCode.visibility = View.GONE
        draft = session.draft
        if (initializeSpinners || categories.isEmpty() || priorSlots != effectiveSlots()) refreshSlots() else updatePowerPanel(draft)
        showInstalledComponent()
        val source = if (fitting.record.loadout.defaultComponents.isNotEmpty()) "原厂默认配装" else "本地兼容模板"
        binding.tvResult.text = if (session.message == "当前配装尚未保存" && draft == fitting.template && fitting.template.isNotEmpty())
            "$source · ${session.message}" else session.message
        binding.btnRestoreFit.isEnabled = !busy && session.canRestore
        binding.btnClearFit.isEnabled = !busy && session.savedRaw != null
    }

    private fun setBusy(value: Boolean) {
        busy = value
        listOf(binding.btnSaveFit, binding.btnRestoreFit, binding.btnAddSlot, binding.btnRemoveSlot, binding.btnGenerate,
            binding.btnDecode, binding.btnCopyCode, binding.btnPasteCode).forEach { it.isEnabled = !value }
        binding.btnResetDefault.isEnabled = !value && (currentSlots.isNotEmpty() || fitting.record.loadout.defaultComponents.isNotEmpty())
        binding.btnClearFit.isEnabled = !value && session.savedRaw != null
    }

    private fun perform(after: () -> Unit = {}, operation: (ShipFitSession) -> Unit) {
        if (busy) return
        setBusy(true)
        val pending = editor.perform(operation)
        viewLifecycleOwner.lifecycleScope.launch {
            pending.await()
            setBusy(false)
            renderSession()
            after()
        }
    }

    private fun ask(title: String, explanation: String, confirm: String, action: () -> Unit) {
        activeDialog = MaterialAlertDialogBuilder(requireContext()).setTitle(title).setMessage(explanation)
            .setNegativeButton("取消", null).setPositiveButton(confirm) { _, _ -> action() }.show()
    }

    private fun addSlotConfig() {
        val slot = currentSlot ?: return
        if (slot.key in fitting.locked) {
            toast("该组件为原厂锁定项，不能替换")
            return
        }
        if (filteredComponents.isEmpty()) {
            toast("当前槽位没有可装组件")
            return
        }
        val idx = binding.spComponent.selectedItemPosition.coerceAtLeast(0)
        val comp = filteredComponents.getOrNull(idx) ?: return
        val selected = draft
        val map = ShipLoadoutRules.changeInstallation(
            currentSlots, selected,
            slot.key, comp.id, componentsById, fitting.locked,
        )
        if (selected[slot.key] != comp.id && map == selected) {
            toast("替换会移除已安装的锁定采矿模组，配置未更改")
            return
        }
        editAndSave(map)
    }

    private fun removeSlotConfig() {
        val slot = currentSlot ?: return
        if (slot.key in fitting.locked) {
            toast("该组件为原厂锁定项，不能拆除")
            return
        }
        val selected = draft
        if (slot.key !in selected) {
            toast("当前槽位尚未安装组件")
            return
        }
        val map = ShipLoadoutRules.changeInstallation(currentSlots, selected, slot.key, null, componentsById, fitting.locked)
        if (map == selected) {
            toast("拆除会移除已安装的锁定采矿模组，配置未更改")
            return
        }
        editAndSave(map)
    }

    private fun editAndSave(map: Map<String, String>) {
        session.edit(map)
        renderSession()
        perform { it.save() }
    }

    private fun generateCode() {
        val raw = session.exportDraft()
        if (raw != null) {
            binding.tvGeneratedCode.text = raw
            binding.tvGeneratedCode.visibility = View.VISIBLE
            binding.tvResult.text = "已生成配船码，共 ${draft.size} 个槽位"
        } else binding.tvResult.text = session.message
    }

    private fun hideKeyboard(view: View) {
        val keyboard = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        keyboard.hideSoftInputFromWindow(view.windowToken, 0)
        view.clearFocus()
    }

    private fun showImportInput(initial: String = "") {
        val input = EditText(requireContext()).hudDialogField().apply {
            hint = "输入配船码"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 3
            setText(initial)
            filters = arrayOf(InputFilter { _, start, end, previous, replaceStart, replaceEnd ->
                val size = previous.length - (replaceEnd - replaceStart) + (end - start)
                if (size <= ShipFitCodec.MAX_TEXT_LENGTH) null else {
                    error = "配船码超过允许的大小，已保留上次输入"
                    previous.subSequence(replaceStart, replaceEnd)
                }
            })
        }
        val fields = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            isFocusableInTouchMode = true
            addView(input)
            addView(Button(context).apply {
                text = "收起键盘"
                setOnClickListener { hideKeyboard(input) }
            })
        }
        val dialog = MaterialAlertDialogBuilder(requireContext()).setTitle("导入配船码").setView(hudDialogForm(fields))
            .setNegativeButton("取消") { _, _ -> hideKeyboard(input) }
            .setOnCancelListener { hideKeyboard(input) }
            .setPositiveButton("预览配船码", null).show()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val raw = input.text.toString()
            if (raw.isBlank()) {
                input.error = "请输入配船码"
                return@setOnClickListener
            }
            hideKeyboard(input)
            dialog.dismiss()
            perform(after = {
                if (session.preview == null) {
                    toast(session.message)
                    showImportInput(raw)
                } else showPreview()
            }) { it.prepareImport(raw) }
        }
        activeDialog = dialog
    }

    private fun showPreview() {
        val preview = session.preview ?: return
        val dialog = MaterialAlertDialogBuilder(requireContext()).setTitle("配船码预览")
            .setMessage(preview.description() + if (session.message == "配船码预览") "" else "\n" + session.message)
            .setNegativeButton("取消") { _, _ -> hideKeyboard(binding.root); session.cancelImport() }
            .setPositiveButton("应用并保存") { _, _ ->
                hideKeyboard(binding.root)
                perform(after = ::showPreview) { it.confirmImport() }
            }
            .setOnCancelListener { hideKeyboard(binding.root); session.cancelImport() }.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = preview.canApply
        activeDialog = dialog
    }

    private fun copyCode() {
        session.copyDraft { code ->
            val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("BUGFIT", code))
            true
        }
        binding.tvResult.text = session.message
        toast(session.message)
    }

    private fun pasteCode() {
        val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(requireContext())?.toString().orEmpty()
        if (text.isBlank()) {
            toast("剪贴板为空")
            return
        }
        if (text.length > ShipFitCodec.MAX_TEXT_LENGTH) {
            toast("配船码超过允许的大小")
        } else showImportInput(text)
    }

    private fun updatePowerPanel(slotsMap: Map<String, String>) {
        val p = ShipPowerCalculator.calculate(
            slotsMap = slotsMap,
            componentsById = componentsById,
        )
        binding.tvPowerHead.text = "输出 %.1f · 已用 %.1f · 剩余 %d / %d 格"
            .format(p.output, p.consumption, p.spareSegments, p.totalSegments)
        binding.pbPowerRatio.progress = p.ratio.coerceAtMost(100)
        val powerState = if (p.consumption > p.output) "电力不足" else "电力充足"
        binding.tvPowerRatio.text = "总耗电 ${p.ratio}% · 已占 ${p.usedSegments} 格 · $powerState"
        lastPowerSummary = p
        binding.powerGrid.setSummary(p)
        binding.tvPowerGroups.text = p.groups.joinToString(" | ") { "${ShipFitDisplay.powerGroupLabel(it.first)} 需求${it.second}" }
        renderSlotSummary(slotsMap)
    }

    private fun renderSlotSummary(slotsMap: Map<String, String>) {
        if (slotsMap.isEmpty()) {
            binding.tvSlotSummary.text = "当前配置：暂无组件"
            return
        }
        binding.tvSlotSummary.text = buildString {
            append("当前配置（中文优先）\n")
            ShipLoadoutRules.installedSummary(currentSlots, slotsMap, componentsById).forEach { row ->
                append(row.label).append(" = ").append(row.name)
                if (!row.knownSlot) append("（历史槽位未知，已保留：${row.slotKey}）")
                when {
                    !row.available -> append("（当前组件不可用，已保留 ID：${row.componentId}）")
                    !row.compatible -> append("（与当前槽位不兼容，已保留 ID：${row.componentId}）")
                }
                append('\n')
            }
        }.trimEnd()
    }

    private fun effectiveSlots(): List<ShipSlot> = ShipLoadoutRules.effectiveSlots(
        currentSlots, draft, componentsById,
    )

    private fun componentDisplayName(c: FitComponent): String = ShipLoadoutRules.componentDisplayName(c)

    private fun toast(msg: String) {
        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
    }

    private fun track(feature: String) {
        AnalyticsTracker.get(requireContext()).trackFeatureClick("ship_loadout", feature)
    }

    override fun onPause() {
        if (::fitting.isInitialized && _binding != null) {
            shipPageState?.set("loadout:${fitting.requestedId}", Bundle().apply {
                putString("category", currentCategory)
                putString("slot", slotKey)
                putInt("scrollY", binding.shipLoadoutScroll.scrollY)
            })
        }
        super.onPause()
    }

    override fun onDestroyView() {
        activeDialog?.dismiss()
        activeDialog = null
        busy = false
        super.onDestroyView()
        _binding = null
    }
}

private class SimpleItemSelectedListener(
    private val onSelected: (Int) -> Unit,
) : android.widget.AdapterView.OnItemSelectedListener {
    override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
        onSelected(position)
    }
    override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
}
