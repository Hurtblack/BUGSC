package com.euedrc.bugsc.blueprint

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.euedrc.bugsc.R
import com.euedrc.bugsc.OnlineCatalogCardView
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.data.AppServices
import com.euedrc.bugsc.data.OnlineCatalogCard
import android.widget.Toast
import com.euedrc.bugsc.data.OnlineCatalogKind
import com.euedrc.bugsc.data.OnlineCatalogLookup
import com.euedrc.bugsc.data.OnlineCatalogOutcome
import com.euedrc.bugsc.data.catalogIdentity
import com.euedrc.bugsc.data.catalogEntityKey
import com.google.android.material.chip.Chip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 蓝图图鉴：按分类与材料搜索本地蓝图，可补充线上条目。
 */
class BlueprintFragment : Fragment() {

    // ---- views ----
    private lateinit var tvDataVer: TextView
    private lateinit var etSearch: EditText
    private lateinit var btnSearch: ImageView
    private lateinit var containerChips: LinearLayout
    private lateinit var tvLoading: TextView
    private lateinit var tvEmpty: TextView
    private lateinit var containerOnline: LinearLayout
    private lateinit var containerList: LinearLayout
    private lateinit var btnMore: android.widget.Button

    // ---- data ----
    private lateinit var repo: BlueprintDataRepository

    /** nameEn → (displayName, categoryTop) pre-built for fast filtering */
    private var allItems: List<BlueprintSummary> = emptyList()
    private var filtered: List<BlueprintSummary> = emptyList()
    private var selectedCategory: String = CAT_ALL
    private var displayCount = PAGE_SIZE
    private var onlineCards: List<OnlineCatalogCard> = emptyList()
    private var onlineQuery: String = ""
    private var onlineToken = 0L
    private val onlineMissionDetails = HashMap<String, OnlineCatalogCard>()

    /** 任务浏览模式数据（首次切到「任务」chip 时懒加载）。 */
    private var allMissions: List<RewardMission> = emptyList()
    private var filteredMissions: List<RewardMission> = emptyList()
    private var missionsLoaded = false
    private val isMissionMode get() = selectedCategory == CAT_MISSIONS

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_blueprint, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        tvDataVer = view.findViewById(R.id.tv_data_ver)
        etSearch = view.findViewById(R.id.et_search)
        btnSearch = view.findViewById(R.id.btn_search)
        containerChips = view.findViewById(R.id.container_category_chips)
        tvLoading = view.findViewById(R.id.tv_loading)
        tvEmpty = view.findViewById(R.id.tv_empty)
        containerOnline = view.findViewById(R.id.container_online)
        containerList = view.findViewById(R.id.container_list)
        btnMore = view.findViewById(R.id.btn_more)

        repo = BlueprintDataRepository(requireContext())

        btnSearch.setOnClickListener {
            track("search")
            applyFilter()
            searchOnline()
        }
        etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                track("search")
                applyFilter()
                searchOnline()
                true
            } else false
        }
        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (s?.toString()?.trim() != onlineQuery) {
                    onlineCards = emptyList()
                    onlineMissionDetails.clear()
                }
                applyFilter()
            }
        })
        btnMore.setOnClickListener {
            track("load_more")
            displayCount += PAGE_SIZE
            if (isMissionMode) renderMissionList() else renderList()
        }

        loadData()
    }

    // ---- data loading ----

    private fun loadData() {
        tvLoading.visibility = View.VISIBLE
        tvEmpty.visibility = View.GONE
        containerList.visibility = View.GONE
        btnMore.visibility = View.GONE

        lifecycleScope.launch {
            val (items, ver) = withContext(Dispatchers.IO) {
                val t = repo.loadTranslations()
                val index = repo.loadScCraftIndex()   // Room 轻量索引；首次导入失败时才回退 JSON
                val gameVer = repo.gameVersion(BlueprintDataRepository.Dataset.SCCRAFT) ?: "v${repo.currentVersion(BlueprintDataRepository.Dataset.SCCRAFT)}"
                index.map { it.toBlueprintSummary(t::itemName) }.sortedBy { it.displayName } to gameVer
            }
            allItems = items

            tvDataVer.text = "$ver · ${allItems.size}个"
            tvLoading.visibility = View.GONE
            setupCategoryChips()
            applyFilter()
        }
    }

    // ---- category chips ----

    private fun setupCategoryChips() {
        containerChips.removeAllViews()
        listOf(CAT_ALL to "全部", "Armour" to "装甲", "Vehiclegear" to "载具", "Weapons" to "武器", "Ammo" to "弹药", CAT_MISSIONS to "任务").forEach { (key, label) ->
            containerChips.addView(buildCategoryChip(key, label))
        }
    }

    private fun buildCategoryChip(key: String, label: String): Chip {
        return (layoutInflater.inflate(R.layout.hud_filter_chip, containerChips, false) as Chip).apply {
            text = label
            isChecked = key == selectedCategory
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = 8.dp }
            setOnClickListener {
                track(if (key == CAT_MISSIONS) "category_missions" else "category_filter")
                val changedDataKind = isMissionMode != (key == CAT_MISSIONS)
                selectedCategory = key
                if (changedDataKind) {
                    onlineToken += 1L
                    onlineCards = emptyList()
                    onlineQuery = ""
                    onlineMissionDetails.clear()
                }
                setupCategoryChips()
                displayCount = PAGE_SIZE
                applyFilter()
            }
        }
    }

    // ---- filter & render ----

    private fun applyFilter() {
        val query = etSearch.text.toString().trim().lowercase()
        if (isMissionMode) { applyMissionFilter(query); return }
        filtered = allItems.filter { it.matches(query, selectedCategory) }
        displayCount = PAGE_SIZE
        renderList()
    }

    private fun renderList() {
        containerOnline.removeAllViews()
        containerList.removeAllViews()
        onlineCards.forEach { containerOnline.addView(OnlineCatalogCardView.create(requireContext(), it)) }
        if (filtered.isEmpty() && onlineCards.isEmpty()) {
            tvEmpty.visibility = View.VISIBLE
            containerList.visibility = View.GONE
            btnMore.visibility = View.GONE
            return
        }
        tvEmpty.visibility = View.GONE
        containerList.visibility = View.VISIBLE

        val query = etSearch.text.toString()
        val toShow = filtered.take(displayCount)
        toShow.forEachIndexed { index, item ->
            if (index > 0) containerList.addView(HudBpUi.rowDivider(requireContext()))
            containerList.addView(buildItemCard(item, query))
        }

        btnMore.visibility = if (filtered.size > displayCount) View.VISIBLE else View.GONE
        btnMore.text = "加载更多（还有 ${filtered.size - displayCount} 个）"
    }

    private fun searchOnline() {
        val query = etSearch.text.toString().trim()
        if (query.isBlank()) return
        val kind = if (isMissionMode) OnlineCatalogKind.MISSION else OnlineCatalogKind.BLUEPRINT
        val token = ++onlineToken
        lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching { OnlineCatalogLookup.search(AppServices.shipOnline, kind, query) }
                    .getOrDefault(OnlineCatalogOutcome(emptyList()))
            }
            val currentKind = if (isMissionMode) OnlineCatalogKind.MISSION else OnlineCatalogKind.BLUEPRINT
            if (!isAdded || token != onlineToken || currentKind != kind ||
                etSearch.text.toString().trim() != query
            ) {
                return@launch
            }
            // 线上蓝图/任务只做补充展示：SCAPI 的 craft/mission 详情缺材料名称、完整品质曲线、
            // 候选材料与掉率，覆盖或写回本地 sc-craft / SCMDB 数据会让详情页算错。
            val cards = if (kind == OnlineCatalogKind.BLUEPRINT) {
                supplementaryBlueprintCards(outcome.results)
            } else {
                mergeOnlineMissions(outcome.results)
            }
            // 在线失败只提示一次，本地蓝图/任务数据照常展示。
            outcome.message?.let { Toast.makeText(requireContext(), it, Toast.LENGTH_SHORT).show() }
            onlineQuery = query
            onlineCards = cards
            if (isMissionMode) renderMissionList() else applyFilter()
            // 本地条目始终来自本地权威数据，这里只说明补充了几条线上条目。
            if (cards.isNotEmpty()) tvDataVer.text = "本地数据 · ${allItems.size}个 · 线上补充 ${cards.size}项"
        }
    }

    private fun mergeOnlineMissions(cards: List<OnlineCatalogCard>): List<OnlineCatalogCard> {
        onlineMissionDetails.clear()
        return cards.filter { card ->
            val keys = listOf(card.nameEn, card.nameCn).map(::catalogIdentity).filter(String::isNotBlank).toSet()
            val local = allMissions.firstOrNull { mission ->
                mission.guid == card.id ||
                    (mission.debugName?.isNotBlank() == true &&
                        catalogEntityKey(mission.debugName) == catalogEntityKey(card.id)) ||
                    catalogIdentity(mission.title) in keys || catalogIdentity(mission.titleCn) in keys ||
                    catalogIdentity(mission.debugName) in keys
            }
            if (local != null) onlineMissionDetails[local.guid] = card
            local == null
        }
    }

    /**
     * 线上蓝图只作为补充条目展示，绝不写回本地蓝图列表或详情缓存。
     *
     * 本地 sc-craft 数据是蓝图的权威来源：它带有材料名称、localization key、完整品质曲线、
     * 候选材料与任务掉率。SCAPI 的 craft 详情没有这些字段，一旦覆盖同名本地条目或进入
     * 详情入口，品质计算就会拿着残缺配方算出错误结果。因此这里只保留本地没有的条目。
     */
    private fun supplementaryBlueprintCards(cards: List<OnlineCatalogCard>): List<OnlineCatalogCard> =
        cards.filter { card ->
            val keys = listOf(card.nameEn, card.nameCn).map(::catalogIdentity).filter(String::isNotBlank).toSet()
            allItems.none { local ->
                (card.id.isNotBlank() && local.blueprintId.isNotBlank() &&
                    catalogEntityKey(local.blueprintId) == catalogEntityKey(card.id)) ||
                    catalogIdentity(local.nameEn) in keys ||
                    catalogIdentity(local.displayName) in keys
            }
        }

    private fun buildItemCard(item: BlueprintSummary, query: String): View {
        val row = layoutInflater.inflate(R.layout.hud_bp_item_blueprint, containerList, false)
        val hit = item.matchingMaterialsLabel(query)
        fun bind(id: Int, value: String?) {
            row.findViewById<TextView>(id).apply {
                text = value
                visibility = if (value.isNullOrBlank()) View.GONE else View.VISIBLE
            }
        }
        bind(R.id.blueprint_name, item.displayName)
        bind(R.id.blueprint_english, item.nameEn.takeIf { it != item.displayName })
        bind(R.id.blueprint_material_hit, hit)
        bind(R.id.blueprint_meta, item.listMetadata(showCategory = hit == null))
        bind(R.id.blueprint_duration, item.craftTimeLabel())
        row.setOnClickListener { openDetail(item.nameEn) }
        return row
    }

    private fun openDetail(nameEn: String) {
        track("open_detail")
        val sheet = BlueprintDetailSheet.newInstance(nameEn)
        sheet.show(parentFragmentManager, "blueprint_detail")
    }

    // ---- mission browse mode ----

    private fun applyMissionFilter(query: String) {
        if (!missionsLoaded) {
            tvLoading.visibility = View.VISIBLE
            tvEmpty.visibility = View.GONE
            containerList.visibility = View.GONE
            btnMore.visibility = View.GONE
            lifecycleScope.launch {
                val ms = withContext(Dispatchers.IO) { repo.loadAllMissions() }
                allMissions = ms.sortedByDescending { it.rewardUec }
                missionsLoaded = true
                tvLoading.visibility = View.GONE
                if (isMissionMode) filterAndRenderMissions(query)
            }
            return
        }
        filterAndRenderMissions(query)
    }

    private fun filterAndRenderMissions(query: String) {
        filteredMissions = allMissions.filter { m ->
            m.matchesMissionQuery(
                query = query,
                selectedSystem = "__all__",
                selectedFaction = "__all__",
            )
        }
        displayCount = PAGE_SIZE
        renderMissionList()
    }

    private fun renderMissionList() {
        containerOnline.removeAllViews()
        containerList.removeAllViews()
        onlineCards.forEach { containerOnline.addView(OnlineCatalogCardView.create(requireContext(), it)) }
        if (filteredMissions.isEmpty() && onlineCards.isEmpty()) {
            tvEmpty.visibility = View.VISIBLE
            containerList.visibility = View.GONE
            btnMore.visibility = View.GONE
            return
        }
        tvEmpty.visibility = View.GONE
        containerList.visibility = View.VISIBLE

        val toShow = filteredMissions.take(displayCount)
        toShow.forEachIndexed { index, item ->
            if (index > 0) containerList.addView(HudBpUi.rowDivider(requireContext()))
            containerList.addView(buildMissionCard(item))
        }

        btnMore.visibility = if (filteredMissions.size > displayCount) View.VISIBLE else View.GONE
        btnMore.text = "加载更多（还有 ${filteredMissions.size - displayCount} 个）"
    }

    private fun buildMissionCard(m: RewardMission): View {
        val card = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14.dp, 10.dp, 14.dp, 11.dp)
            isClickable = true
            isFocusable = true
            foreground = HudBpUi.selectableForeground(context)
            setOnClickListener {
                track("open_mission_detail")
                MissionDetailSheet.newInstance(m.guid).show(parentFragmentManager, "mission_detail")
            }
        }
        card.addView(HudBpUi.text(requireContext(), m.displayTitle, R.color.hud_text_1, 16f, bold = true))
        if (m.cardSecondaryLine.isNotBlank()) {
            card.addView(
                HudBpUi.text(requireContext(), m.cardSecondaryLine, R.color.hud_text_2, 13f).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = 2.dp }
                },
            )
        }
        val tags = m.cardTertiaryBadges +
            if (onlineMissionDetails.containsKey(m.guid)) listOf("线上已核对") else emptyList()
        if (tags.isNotEmpty()) {
            card.addView(
                HudBpUi.text(requireContext(), tags.joinToString(" · "), R.color.hud_text_3, 12f).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = 4.dp }
                },
            )
        }
        return card
    }

    // ---- helpers ----

    private val Int.dp: Int get() = (this * resources.displayMetrics.density).toInt()

    private fun track(feature: String) {
        AnalyticsTracker.get(requireContext()).trackFeatureClick("blueprint", feature)
    }

    companion object {
        private const val CAT_ALL = "All"
        private const val CAT_MISSIONS = "__missions__"
        private const val PAGE_SIZE = 40
    }
}
