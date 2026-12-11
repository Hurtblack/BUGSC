package com.euedrc.bugsc.blueprint

import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.euedrc.bugsc.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 任务详情卡。
 *
 * 任务主体来自 SCMDB 任务库；蓝图掉落列表来自蓝图-任务关联表。
 * 版式：Hero（任务名 / 英文名 / 状态签）→ 报酬 → 键值分组 → 简介 → 地点与目的地；
 * 长列表先显示前几条，再提供「展开全部 N 个」，保证全部条目可达。
 */
class MissionDetailSheet : BottomSheetDialogFragment() {

    private val guid: String get() = requireArguments().getString(ARG_GUID)!!
    private lateinit var root: LinearLayout
    private lateinit var tvMissionTitle: TextView
    private lateinit var tvMissionEn: TextView
    private lateinit var containerMissionPills: LinearLayout
    private lateinit var missionHero: View

    /** 已展开的长列表分组键。 */
    private val expandedGroups = mutableSetOf<String>()

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.bottom_sheet_mission_detail, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        root = view.findViewById(R.id.container_root)
        tvMissionTitle = view.findViewById(R.id.tv_mission_title)
        tvMissionEn = view.findViewById(R.id.tv_mission_en)
        containerMissionPills = view.findViewById(R.id.container_mission_pills)
        missionHero = view.findViewById(R.id.mission_hero)
        load()
    }

    /** 默认展开到全高并跳过半展开态，让长内容靠内部滚动而不是把整张卡拖走关闭。 */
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

    private fun load() {
        root.removeAllViews()
        root.addView(label("正在加载任务", R.color.hud_text_3, 14f))
        lifecycleScope.launch {
            try {
                val (mission, translations, blueprintNames) = withContext(Dispatchers.IO) {
                    val repo = BlueprintDataRepository(requireContext())
                    Triple(repo.loadMissionByGuid(guid), repo.loadTranslations(), repo.loadScCraftIndex().map { it.nameEn }.toSet())
                }
                if (mission == null) {
                    root.removeAllViews()
                    root.addView(label("任务数据缺失", R.color.hud_text_3, 14f))
                } else bind(mission, translations, blueprintNames)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                root.removeAllViews()
                root.addView(label("任务加载失败", R.color.hud_text_3, 14f))
                root.addView(label("重试加载任务", R.color.sc_accent, 14f).apply { setOnClickListener { load() } })
            }
        }
    }

    private fun bind(mission: RewardMission, t: CodexTranslations, blueprintNames: Set<String>) {
        currentMission = mission
        currentTranslations = t
        currentBlueprintNames = blueprintNames
        bindHero(mission)
        root.removeAllViews()
        root.addView(rewardPanel(mission))
        addConditionsGroup(mission)
        addInformationGroup(mission)
        addDescriptionGroup(mission)
        addFactionRewardsGroup(mission)
        addLocationsGroup(mission)
        addDestinationsGroup(mission)
        addBlueprintPoolsGroup(mission)
        addBlueprintDropsGroup(mission, t, blueprintNames)
    }

    // ---- Hero ----

    private fun bindHero(mission: RewardMission) {
        missionHero.visibility = View.VISIBLE
        val title = mission.displayTitle
        val qualifier = title.indexOf("\n[").takeIf { it >= 0 } ?: title.length
        tvMissionTitle.text = SpannableString(title).apply {
            setSpan(StyleSpan(Typeface.BOLD), 0, qualifier, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (qualifier < length) {
                setSpan(RelativeSizeSpan(0.67f), qualifier, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(
                    ForegroundColorSpan(ContextCompat.getColor(requireContext(), R.color.hud_text_2)),
                    qualifier, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
        }
        val en = mission.title?.takeIf { it.isNotBlank() && it != title }
        tvMissionEn.text = en.orEmpty()
        tvMissionEn.visibility = if (en.isNullOrBlank()) View.GONE else View.VISIBLE

        containerMissionPills.removeAllViews()
        mission.typeLabel?.takeIf { it.isNotBlank() }?.let {
            containerMissionPills.addView(pill(it, R.drawable.hud_ui_pill_cyan, R.color.hud_cyan_2))
        }
        mission.availableSystems.filter { it.isNotBlank() }.distinct().takeIf { it.isNotEmpty() }?.let {
            containerMissionPills.addView(
                pill(it.joinToString(" / "), R.drawable.hud_pill_muted, R.color.hud_text_2),
            )
        }
        when (mission.canBeShared) {
            true -> containerMissionPills.addView(
                pill("可共享", R.drawable.hud_pill_green, R.color.hud_pill_green_text),
            )
            false -> containerMissionPills.addView(
                pill("不可共享", R.drawable.hud_pill_red, R.color.hud_pill_red_text),
            )
            null -> Unit
        }
        when (mission.illegal) {
            true -> containerMissionPills.addView(pill("非法", R.drawable.hud_ui_pill_amber, R.color.hud_pill_amber_text))
            false -> containerMissionPills.addView(
                pill("合法", R.drawable.hud_pill_muted, R.color.hud_text_2),
            )
            null -> Unit
        }
    }

    // ---- 报酬 ----

    private fun rewardPanel(mission: RewardMission): View {
        val panel = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(14.dp, 13.dp, 14.dp, 14.dp)
            setBackgroundResource(R.drawable.hud_tools_card_bg)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        val left = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        left.addView(label("报酬", R.color.hud_text_3, 12f))
        val amount = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        val reward = mission.rewardUec
        if (reward == null) {
            amount.addView(label("未提供", R.color.hud_text_1, 24f, mono = true))
        } else {
            amount.addView(label(MissionPresenter.integer(reward), R.color.hud_text_1, 30f, mono = true))
            amount.addView(label("aUEC", R.color.hud_text_2, 13f).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginStart = 6.dp; bottomMargin = 4.dp }
            })
        }
        left.addView(amount)
        panel.addView(left, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        mission.timeToComplete?.let { minutes ->
            val side = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
            }
            side.addView(label("限时", R.color.hud_text_3, 12f))
            side.addView(
                label("${MissionPresenter.decimal(minutes)} 分钟", R.color.hud_text_1, 15f, mono = true).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = 2.dp }
                },
            )
            panel.addView(side, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
        }
        return panel
    }

    // ---- 分组 ----

    private fun addConditionsGroup(mission: RewardMission) {
        val (card, body) = HudBpUi.groupCard(requireContext(), "前置与接取条件")
        root.addView(card)
        val rows = buildList {
            if (mission.prerequisites.locationNames.isNotEmpty()) {
                add("前置地点" to mission.prerequisites.locationNames.joinToString(" / "))
            }
            MissionPresenter.entryCost(mission)?.let { add("接单成本" to it) }
            mission.maxPlayersPerInstance?.let { add("人数上限" to it.toString()) }
            mission.personalCooldownTime?.let { add("个人冷却" to "$it 分钟") }
            mission.abandonedCooldownTime?.let { add("放弃冷却" to "$it 分钟") }
            mission.canReacceptAfterAbandoning?.let { add("放弃后可重接" to if (it) "是" else "否") }
            mission.canReacceptAfterFailing?.let { add("失败后可重接" to if (it) "是" else "否") }
            mission.availableInPrison?.let { add("监狱可用" to if (it) "是" else "否") }
        }
        rows.forEachIndexed { index, (key, value) ->
            body.addView(HudBpUi.kvRow(requireContext(), key, value, topDivider = index > 0))
        }
        mission.prerequisites.displayLines().forEach { line ->
            body.addView(label(line, R.color.hud_text_1, 14f).apply {
                setPadding(14.dp, 4.dp, 14.dp, 4.dp)
            })
        }
    }

    private fun addInformationGroup(mission: RewardMission) {
        val (card, body) = HudBpUi.groupCard(requireContext(), "任务信息")
        root.addView(card)
        val rows = buildList {
            add("可共享" to MissionPresenter.listSharing(mission.canBeShared))
            addAll(
                MissionPresenter.otherInformation(mission).filterNot { (key, _) ->
                    key in CONDITION_KEYS
                },
            )
        }
        rows.forEachIndexed { index, (key, value) ->
            body.addView(HudBpUi.kvRow(requireContext(), key, value, topDivider = index > 0))
        }
    }

    private fun addDescriptionGroup(mission: RewardMission) {
        val description = mission.displayDescription ?: return
        val (card, body) = HudBpUi.groupCard(requireContext(), "任务简介")
        root.addView(card)
        body.addView(label(description, R.color.hud_text_1, 14f).apply {
            setPadding(14.dp, 2.dp, 14.dp, 12.dp)
            setLineSpacing(4.dp.toFloat(), 1.0f)
        })
    }

    private fun addFactionRewardsGroup(mission: RewardMission) {
        if (mission.factionRewards.isEmpty()) return
        val (card, body) = HudBpUi.groupCard(requireContext(), "声望奖励")
        root.addView(card)
        mission.factionRewards.forEach { reward ->
            body.addView(label(MissionPresenter.factionReward(reward), R.color.hud_text_1, 13f).apply {
                setPadding(14.dp, 6.dp, 14.dp, 6.dp)
            })
        }
    }

    private fun addLocationsGroup(mission: RewardMission) {
        addExpandableGroup(
            title = "任务地点",
            key = "locations",
            items = mission.locations,
            moreLabel = { count -> "展开全部 $count 个地点" },
            buildRow = { location ->
                HudBpUi.miniRow(
                    requireContext(),
                    R.drawable.hud_bp_ic_place,
                    MissionPresenter.location(location),
                    location.type?.takeIf { it.isNotBlank() },
                )
            },
        )
    }

    private fun addDestinationsGroup(mission: RewardMission) {
        addExpandableGroup(
            title = "目的地",
            key = "destinations",
            items = mission.destinations,
            moreLabel = { count -> "展开全部 $count 个目的地" },
            buildRow = { location ->
                HudBpUi.miniRow(
                    requireContext(),
                    R.drawable.hud_bp_ic_place,
                    MissionPresenter.location(location),
                    location.type?.takeIf { it.isNotBlank() },
                )
            },
        )
    }

    private fun addBlueprintPoolsGroup(mission: RewardMission) {
        if (mission.blueprintRewards.isEmpty()) return
        val (card, body) = HudBpUi.groupCard(requireContext(), "蓝图奖励池")
        root.addView(card)
        mission.blueprintRewards.forEach { reward ->
            body.addView(label(MissionPresenter.pool(reward), R.color.hud_text_1, 13f).apply {
                setPadding(14.dp, 6.dp, 14.dp, 6.dp)
            })
        }
    }

    private fun addBlueprintDropsGroup(
        mission: RewardMission,
        t: CodexTranslations,
        blueprintNames: Set<String>,
    ) {
        if (mission.blueprints.isEmpty()) return
        addExpandableGroup(
            title = "可获得蓝图（${mission.blueprints.size}）",
            key = "blueprints",
            items = mission.blueprints,
            moreLabel = { count -> "展开全部 $count 个蓝图" },
            buildRow = { bp ->
                val cn = t.itemName(bp.nameEn)
                val name = cn?.takeIf { it.isNotBlank() } ?: bp.nameEn
                val available = bp.nameEn in blueprintNames
                val row = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = 48.dp
                    setPadding(14.dp, 8.dp, 14.dp, 8.dp)
                }
                row.addView(label(name, if (available) R.color.sc_accent else R.color.hud_text_1, 15f, bold = true))
                if (name != bp.nameEn) {
                    row.addView(label(bp.nameEn, R.color.hud_text_2, 13f))
                }
                bp.dropChance?.let {
                    row.addView(label("掉落概率：${MissionPresenter.probability(it)}", R.color.hud_text_3, 12f))
                }
                if (available) {
                    row.foreground = HudBpUi.selectableForeground(row.context)
                    row.isClickable = true
                    row.isFocusable = true
                    row.setOnClickListener {
                        BlueprintDetailSheet.newInstance(bp.nameEn).show(parentFragmentManager, "blueprint_detail")
                    }
                } else {
                    row.addView(label("暂无本地蓝图详情", R.color.hud_text_3, 12f))
                }
                row
            },
        )
    }

    /** 长列表先显示前几条，再提供「展开全部 N 个」。 */
    private fun <T> addExpandableGroup(
        title: String,
        key: String,
        items: List<T>,
        moreLabel: (Int) -> String,
        buildRow: (T) -> View,
    ) {
        val (card, body) = HudBpUi.groupCard(requireContext(), title)
        root.addView(card)
        if (items.isEmpty()) {
            body.addView(label("暂无信息", R.color.hud_text_3, 13f).apply {
                setPadding(14.dp, 8.dp, 14.dp, 12.dp)
            })
            return
        }
        val expanded = key in expandedGroups
        val shown = if (expanded) items else items.take(PREVIEW_COUNT)
        shown.forEach { body.addView(buildRow(it)) }
        if (!expanded && items.size > PREVIEW_COUNT) {
            body.addView(
                HudBpUi.moreRow(requireContext(), moreLabel(items.size)) {
                    expandedGroups += key
                    currentMission?.let { bind(it, currentTranslations, currentBlueprintNames) }
                },
            )
        }
    }

    // ---- view builders ----

    private var currentMission: RewardMission? = null
    private var currentTranslations: CodexTranslations = CodexTranslations.EMPTY
    private var currentBlueprintNames: Set<String> = emptySet()

    private fun label(text: String, colorRes: Int, sizeSp: Float, bold: Boolean = false, mono: Boolean = false) =
        HudBpUi.text(requireContext(), text, colorRes, sizeSp, bold, mono)

    /** 状态小签：只给有状态含义的词用。 */
    private fun pill(text: String, @DrawableRes backgroundRes: Int, @ColorRes colorRes: Int): TextView =
        TextView(requireContext()).apply {
            this.text = text
            textSize = 12f
            setTextColor(ContextCompat.getColor(requireContext(), colorRes))
            typeface = Typeface.DEFAULT_BOLD
            setBackgroundResource(backgroundRes)
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(8.dp, 0, 8.dp, 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = 6.dp }
        }

    private val Int.dp: Int get() = (this * (resources?.displayMetrics?.density ?: 1f)).toInt()

    companion object {
        private const val ARG_GUID = "guid"

        /** 长列表先显示的条数。 */
        private const val PREVIEW_COUNT = 4

        /** 这些字段归入「前置与接取条件」，避免与「任务信息」重复。 */
        private val CONDITION_KEYS = setOf(
            "人数上限", "个人冷却", "放弃冷却", "放弃后重接", "失败后重接", "监狱可用",
        )

        fun newInstance(guid: String) = MissionDetailSheet().apply {
            arguments = Bundle().apply { putString(ARG_GUID, guid) }
        }
    }
}
