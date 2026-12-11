package com.euedrc.bugsc.blueprint

import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.euedrc.bugsc.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 蓝图详情。
 *
 * 版式：Hero（名称 / 分类路径 / 制作信息）→ 材料槽位与品质滑块 → 获取任务，
 * 属性结果吸底显示，随材料品质滑块实时更新；获取任务先显示前几条，再提供「展开全部 N 个」。
 */
class BlueprintDetailSheet : BottomSheetDialogFragment() {

    private val nameEn: String get() = requireArguments().getString(ARG_NAME_EN)!!

    // ---- views ----
    private lateinit var tvNameCn: TextView
    private lateinit var tvNameEn: TextView
    private lateinit var tvCategory: TextView
    private lateinit var tvCraftTime: TextView
    private lateinit var tvSlotCount: TextView
    private lateinit var tvTier: TextView
    private lateinit var containerSlots: LinearLayout
    private lateinit var containerStats: LinearLayout
    private lateinit var tvStatsHint: TextView
    private lateinit var tvMissionsLabel: TextView
    private lateinit var tvMissionsNote: TextView
    private lateinit var containerMissions: LinearLayout
    private lateinit var tvLoading: TextView
    private lateinit var bpHero: View
    private lateinit var bpSlotsGroup: View
    private lateinit var bpMissionsGroup: View
    private lateinit var bpDock: View

    // ---- state ----
    private var blueprint: ScCraftBlueprint? = null
    private var translations: CodexTranslations = CodexTranslations.EMPTY
    private var missionTranslations: Map<String, String> = emptyMap()
    private var slotTranslations: Map<String, String> = emptyMap()
    private var missions: List<RewardMission> = emptyList()
    /** statLocKey → 绝对基准值（来自 star-citizen.wiki）；无基准的属性不在此表。 */
    private var baseStats: Map<String, Double> = emptyMap()
    /** slot index → current quality */
    private val slotQuality = mutableMapOf<Int, Int>()
    /** 获取任务是否已展开全部 */
    private var missionsExpanded = false

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.bottom_sheet_blueprint_detail, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        tvNameCn = view.findViewById(R.id.tv_name_cn)
        tvNameEn = view.findViewById(R.id.tv_name_en)
        tvCategory = view.findViewById(R.id.tv_category)
        tvCraftTime = view.findViewById(R.id.tv_craft_time)
        tvSlotCount = view.findViewById(R.id.tv_slot_count)
        tvTier = view.findViewById(R.id.tv_tier)
        containerSlots = view.findViewById(R.id.container_slots)
        containerStats = view.findViewById(R.id.container_stats)
        tvStatsHint = view.findViewById(R.id.tv_stats_hint)
        tvMissionsLabel = view.findViewById(R.id.tv_missions_label)
        tvMissionsNote = view.findViewById(R.id.tv_missions_note)
        containerMissions = view.findViewById(R.id.container_missions)
        tvLoading = view.findViewById(R.id.tv_loading)
        bpHero = view.findViewById(R.id.bp_hero)
        bpSlotsGroup = view.findViewById(R.id.bp_slots_group)
        bpMissionsGroup = view.findViewById(R.id.bp_missions_group)
        bpDock = view.findViewById(R.id.bp_dock)

        loadBlueprint()
    }

    override fun onStart() {
        super.onStart()
        val sheet = (dialog as? BottomSheetDialog)
            ?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet) ?: return
        sheet.layoutParams = sheet.layoutParams.apply {
            height = ViewGroup.LayoutParams.MATCH_PARENT
        }
        BottomSheetBehavior.from(sheet).apply {
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
    }

    private fun loadBlueprint() {
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val repo = BlueprintDataRepository(requireContext())
                LoadedData(
                    blueprint = repo.loadScCraftBlueprint(nameEn),
                    translations = repo.loadTranslations(),
                    missionTranslations = repo.loadMissionTranslations(),
                    slotTranslations = repo.loadSlotTranslations(),
                    baseStats = repo.loadItemBaseStatsFor(nameEn),
                    missions = repo.loadMissionsForBlueprint(nameEn),
                )
            }
            translations = loaded.translations
            missionTranslations = loaded.missionTranslations
            slotTranslations = loaded.slotTranslations
            baseStats = loaded.baseStats
            missions = loaded.missions
            blueprint = loaded.blueprint ?: return@launch
            val bp = loaded.blueprint
            bindHeader(bp, translations)
            bindSlots(bp, translations)
            bindStats(bp)
            bindMissions()
        }
    }

    private fun bindHeader(bp: ScCraftBlueprint, t: CodexTranslations) {
        tvLoading.visibility = View.GONE
        bpHero.visibility = View.VISIBLE
        bpDock.visibility = View.VISIBLE
        val nameCn = t.itemName(bp.nameEn) ?: fallbackItemNameCn(bp.nameEn)
        tvNameCn.text = nameCn ?: bp.nameEn
        tvNameEn.text = bp.nameEn
        tvNameEn.visibility = if (nameCn != null && nameCn != bp.nameEn) View.VISIBLE else View.GONE

        tvCategory.text = bp.category
        tvCategory.visibility = if (bp.category.isBlank()) View.GONE else View.VISIBLE

        tvCraftTime.text = if (bp.craftTimeSeconds > 0) "制作 ${formatTime(bp.craftTimeSeconds)}" else ""
        tvCraftTime.visibility = if (tvCraftTime.text.isBlank()) View.GONE else View.VISIBLE
        tvSlotCount.text = "${bp.slots.size} 槽位"
        tvTier.text = "${bp.tiers} 阶"
    }

    private fun bindSlots(bp: ScCraftBlueprint, t: CodexTranslations) {
        bpSlotsGroup.visibility = View.VISIBLE
        containerSlots.removeAllViews()
        if (bp.slots.isEmpty()) {
            containerSlots.addView(
                HudBpUi.text(requireContext(), "暂无材料数据", R.color.hud_text_3, 13f).apply {
                    setPadding(14.dp, 12.dp, 14.dp, 12.dp)
                },
            )
            return
        }

        bp.slots.forEachIndexed { index, slot ->
            if (index > 0) containerSlots.addView(HudBpUi.divider(requireContext()))
            containerSlots.addView(buildSlot(slot, index, t))
        }
    }

    /** 单个材料槽位：名称 / 英文标识 / 当前材料 + 品质滑块 + 用量与影响说明。 */
    private fun buildSlot(
        slot: ScCraftSlot,
        index: Int,
        t: CodexTranslations,
    ): View {
        val view = layoutInflater.inflate(R.layout.hud_bp_slot, containerSlots, false)
        val slotName = localizeSlot(slot.slot, slotTranslations)
        val options = slot.options()
        val hasQualityEffects = slot.qualityEffects.isNotEmpty()

        view.findViewById<TextView>(R.id.bp_slot_name).text = slotName
        view.findViewById<TextView>(R.id.bp_slot_tag).text = slot.slot

        val tvMaterial = view.findViewById<TextView>(R.id.bp_slot_mat)
        val tvAmount = view.findViewById<TextView>(R.id.bp_slot_amount)
        val tvEffects = view.findViewById<TextView>(R.id.bp_slot_effects)
        val tvValue = view.findViewById<TextView>(R.id.bp_slot_value)
        val tvNote = view.findViewById<TextView>(R.id.bp_slot_note)
        val seekBar = view.findViewById<SeekBar>(R.id.bp_slot_slider)
        val optionsScroll = view.findViewById<View>(R.id.bp_slot_options)
        val optionsRow = view.findViewById<LinearLayout>(R.id.bp_slot_options_row)

        // 当前材料：中文名 + 源名，用量与最低品质来自来源数据
        fun applyMaterial(option: ScCraftOption) {
            val translated = t.itemName(option.name) ?: fallbackItemNameCn(option.name)
            tvMaterial.text = if (!translated.isNullOrBlank() && translated != option.name) {
                "$translated · ${option.name}"
            } else {
                option.name
            }
            tvAmount.text = "${option.quantityScu} SCU · 最低品质 ${option.minQuality}"
            for (i in 0 until optionsRow.childCount) {
                val chip = optionsRow.getChildAt(i) as TextView
                val selected = chip.tag == option.name
                chip.setBackgroundResource(
                    if (selected) R.drawable.hud_bp_chip_on_bg else R.drawable.hud_ui_chip_bg,
                )
                chip.setTextColor(
                    ContextCompat.getColor(
                        requireContext(),
                        if (selected) R.color.hud_cyan_2 else R.color.hud_text_1,
                    ),
                )
            }
        }

        // 可选材料：保留候选切换能力，切换后保留当前品质
        if (options.size > 1) {
            optionsScroll.visibility = View.VISIBLE
            options.forEach { option ->
                val chip = HudBpUi.chip(requireContext(), option.name, false).apply {
                    tag = option.name
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { applyMaterial(option) }
                }
                optionsRow.addView(chip)
            }
        }
        applyMaterial(options.first())

        // 影响的属性：每个属性只出现一次
        if (slot.qualityEffects.isNotEmpty()) {
            tvEffects.text = effectsText(slot.qualityEffects)
            tvEffects.visibility = View.VISIBLE
        } else {
            tvEffects.visibility = View.GONE
        }

        slotQuality[index] = MAX_QUALITY / 2
        seekBar.contentDescription = "$slotName 材料品质"
        seekBar.max = MAX_QUALITY
        seekBar.progress = MAX_QUALITY / 2
        seekBar.isEnabled = hasQualityEffects
        seekBar.alpha = if (hasQualityEffects) 1f else 0.5f
        tvValue.text = if (hasQualityEffects) (MAX_QUALITY / 2).toString() else "--"

        if (hasQualityEffects) {
            seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    tvValue.text = progress.toString()
                    slotQuality[index] = progress
                    blueprint?.let { refreshStats(it) }
                }

                override fun onStartTrackingTouch(bar: SeekBar) {}

                override fun onStopTrackingTouch(bar: SeekBar) {}
            })
        } else {
            tvNote.text = "该槽位无品质修正，不影响属性结果"
            tvNote.visibility = View.VISIBLE
        }
        return view
    }

    /** 「影响 属性 最低 → 最高」：按属性名合并，同一属性只出现一次。 */
    private fun effectsText(effects: List<ScCraftEffect>): CharSequence {
        val text = SpannableStringBuilder("影响 ")
        effects.groupBy { it.stat }.forEach { (stat, group) ->
            if (text.length > "影响 ".length) text.append("、")
            val name = ScCraftLabels.localizeStatName(stat, group.first().statLocKey)
            val start = text.length
            text.append(name)
            text.setSpan(
                ForegroundColorSpan(ContextCompat.getColor(requireContext(), R.color.hud_text_2)),
                start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
            text.setSpan(StyleSpan(Typeface.BOLD), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val min = group.minOf { it.modifierAtMin }
            val max = group.maxOf { it.modifierAtMax }
            text.append(
                " ${ScCraftStatPresenter.fixed(min, 2)} → ${ScCraftStatPresenter.fixed(max, 2)}",
            )
        }
        return text
    }

    private fun bindStats(bp: ScCraftBlueprint) {
        if (bp.category.contains("Armour", ignoreCase = true)) {
            tvStatsHint.text = "护甲基础减伤通常为轻甲20% / 中甲30% / 重甲40%，颜色款式一般不改变该基线"
            tvStatsHint.visibility = View.VISIBLE
        } else {
            tvStatsHint.visibility = View.GONE
        }
        refreshStats(bp)
    }

    /** 吸底属性结果：每个属性保留基础、强化与变化。 */
    private fun refreshStats(bp: ScCraftBlueprint) {
        val qualityBySlot = bp.slots.mapIndexed { i, slot ->
            slot.slot to (slotQuality[i] ?: 0)
        }.toMap()

        val deltas = bp.aggregateDeltas(qualityBySlot)

        containerStats.removeAllViews()

        if (deltas.isEmpty()) {
            containerStats.addView(
                HudBpUi.text(requireContext(), "无品质影响数据", R.color.hud_text_3, 13f),
            )
            return
        }

        // 说明文字：负向修正对后坐力/温度等属性可能是有利的
        val hasInverted = bp.slots.any { slot ->
            slot.qualityEffects.any { it.modifierAtMin > it.modifierAtMax }
        }
        if (hasInverted) {
            containerStats.addView(
                HudBpUi.text(
                    requireContext(),
                    "部分属性越小越好（后坐力/温度/燃料消耗等），负值修正为有利效果",
                    R.color.hud_amber, 12f,
                ).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { bottomMargin = 8.dp }
                },
            )
        }

        // 属性结果两列排布，每列保留基础 / 强化 / 变化
        val rows = ScCraftStatPresenter.rows(bp, baseStats, qualityBySlot)
        var index = 0
        while (index < rows.size) {
            val line = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            containerStats.addView(line)
            for (column in 0..1) {
                val rowIndex = index + column
                if (rowIndex >= rows.size) break
                val cell = statCell(rows[rowIndex])
                if (column == 1) {
                    (cell.layoutParams as LinearLayout.LayoutParams).marginStart = 14.dp
                }
                line.addView(cell)
            }
            index += 2
        }
    }

    private fun statCell(row: ScCraftStatRow): LinearLayout {
        val cell = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        cell.addView(HudBpUi.text(requireContext(), row.name, R.color.hud_text_2, 12f))
        val value = if (row.base == row.enhanced) row.base else "${row.base} → ${row.enhanced}"
        cell.addView(HudBpUi.text(requireContext(), value, R.color.hud_text_1, 15f, mono = true))
        val changed = row.change != "."
        cell.addView(
            HudBpUi.text(
                requireContext(),
                row.changeLabel,
                if (changed) R.color.sc_ok else R.color.hud_text_3,
                12f,
                mono = true,
            ),
        )
        return cell
    }

    private fun bindMissions() {
        bpMissionsGroup.visibility = View.VISIBLE
        containerMissions.removeAllViews()
        if (missions.isEmpty()) {
            tvMissionsLabel.visibility = View.GONE
            tvMissionsNote.visibility = View.GONE
            return
        }
        tvMissionsLabel.visibility = View.VISIBLE
        tvMissionsNote.visibility = View.VISIBLE

        val chances = dropChances()
        val shown = if (missionsExpanded) missions else missions.take(MISSION_PREVIEW_COUNT)
        shown.forEach { mission ->
            containerMissions.addView(missionRow(mission, chances[mission.guid]))
        }
        tvMissionsNote.text = missionsNote(chances)

        if (!missionsExpanded && missions.size > MISSION_PREVIEW_COUNT) {
            containerMissions.addView(
                HudBpUi.moreRow(requireContext(), "展开全部 ${missions.size} 个任务") {
                    missionsExpanded = true
                    bindMissions()
                },
            )
        }
    }

    private fun missionRow(mission: RewardMission, chance: Double?): View {
        val tag = chance?.let(::formatChance)
            ?: mission.rewardUec?.let { "${MissionPresenter.integer(it)} aUEC" }
        val row = HudBpUi.miniRow(requireContext(), R.drawable.hud_bp_ic_flag, mission.displayTitle, tag)
        row.foreground = HudBpUi.selectableForeground(row.context)
        row.isClickable = true
        row.isFocusable = true
        row.setOnClickListener {
            MissionDetailSheet.newInstance(mission.guid)
                .show(parentFragmentManager, "mission_detail")
        }
        return row
    }

    /** 掉率来自 sc-craft 的蓝图任务表；只按同名任务关联，不猜测。 */
    private fun dropChances(): Map<String, Double> {
        val bp = blueprint ?: return emptyMap()
        val byName = bp.missions.associate { it.name to it.dropChance }
        if (byName.isEmpty()) return emptyMap()
        val result = mutableMapOf<String, Double>()
        for (mission in missions) {
            val title = mission.title?.takeIf { it.isNotBlank() } ?: continue
            val chance = byName[title] ?: continue
            result[mission.guid] = chance
        }
        return result
    }

    private fun missionsNote(chances: Map<String, Double>): String {
        val values = chances.values
        val note = if (values.size == missions.size && values.distinct().size == 1) {
            " · 掉落概率 ${formatChance(values.first())}"
        } else {
            ""
        }
        return "${missions.size} 个$note"
    }

    private fun formatChance(value: Double): String =
        if (value % 1.0 == 0.0) "${value.toInt()}%" else "$value%"

    // ---- util ----

    private val Int.dp: Int
        get() = (this * (resources?.displayMetrics?.density ?: 1f)).toInt()

    private fun formatTime(seconds: Int): String = when {
        seconds < 60 -> "${seconds}s"
        seconds < 3600 -> "${seconds / 60}m ${seconds % 60}s"
        else -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
    }

    private data class LoadedData(
        val blueprint: ScCraftBlueprint?,
        val translations: CodexTranslations,
        val missionTranslations: Map<String, String>,
        val slotTranslations: Map<String, String>,
        val baseStats: Map<String, Double>,
        val missions: List<RewardMission>,
    )

    companion object {
        private const val ARG_NAME_EN = "name_en"
        private const val MAX_QUALITY = 1000

        /** 长列表先显示前几条，再提供「展开全部 N 个」。 */
        private const val MISSION_PREVIEW_COUNT = 5

        fun newInstance(nameEn: String) = BlueprintDetailSheet().apply {
            arguments = Bundle().apply { putString(ARG_NAME_EN, nameEn) }
        }

        private val FALLBACK_ITEM_CN = mapOf(
            "Armoured Carapace" to "装甲甲壳",
            "Armored Carapace" to "装甲甲壳"
        )

        private fun fallbackItemNameCn(nameEn: String): String? {
            return FALLBACK_ITEM_CN[nameEn.trim()]
        }

        fun localizeSlot(slot: String, slotTranslations: Map<String, String> = emptyMap()) = ScCraftLabels.localizeSlot(slot, slotTranslations)
        fun localizeStatName(stat: String, statLocKey: String = "") = ScCraftLabels.localizeStatName(stat, statLocKey)
    }
}
