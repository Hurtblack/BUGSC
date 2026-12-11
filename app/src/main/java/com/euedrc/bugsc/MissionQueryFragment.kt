package com.euedrc.bugsc

import android.graphics.Color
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
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.blueprint.BlueprintDataRepository
import com.euedrc.bugsc.blueprint.MissionDetailSheet
import com.euedrc.bugsc.blueprint.MissionSpecialFilter
import com.euedrc.bugsc.blueprint.RewardMission
import com.euedrc.bugsc.blueprint.MissionQuery
import com.euedrc.bugsc.blueprint.matchesMissionQuery
import com.euedrc.bugsc.data.AppServices
import com.euedrc.bugsc.data.OnlineCatalogCard
import android.widget.Toast
import com.euedrc.bugsc.data.OnlineCatalogKind
import com.euedrc.bugsc.data.OnlineCatalogLookup
import com.euedrc.bugsc.data.OnlineCatalogOutcome
import com.google.android.material.chip.Chip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 任务查询：按关键词与星系 / 派系 / 合法性筛选本地任务，可补充线上条目。
 */
class MissionQueryFragment : Fragment() {

    private lateinit var tvCount: TextView
    private lateinit var etSearch: EditText
    private lateinit var btnSearch: ImageView
    private lateinit var btnToggleFilters: View
    private lateinit var tvFilterSummary: TextView
    private lateinit var btnFilterChevron: ImageView
    private lateinit var filterContainer: LinearLayout
    private lateinit var systemChips: LinearLayout
    private lateinit var factionChips: LinearLayout
    private lateinit var specialChips: LinearLayout
    private lateinit var tvLoading: TextView
    private lateinit var tvEmpty: TextView
    private lateinit var containerOnline: LinearLayout
    private lateinit var results: MissionResultsAdapter

    private lateinit var repo: BlueprintDataRepository

    private var allMissions: List<RewardMission> = emptyList()
    private var systems: List<String> = emptyList()
    private var factions: List<String> = emptyList()
    private var selectedSystem: String = FILTER_ALL
    private var selectedFaction: String = FILTER_ALL
    private var selectedSpecial: MissionSpecialFilter = MissionSpecialFilter.ALL
    private var queryText = ""
    private var noLocalResults = true
    private var filtersExpanded = false
    private var filterJob: Job? = null
    private var loadJob: Job? = null
    private var onlineJob: Job? = null
    private var loading = false
    private var loadFailed = false
    private var onlineCards: List<OnlineCatalogCard> = emptyList()
    private var onlineQuery = ""
    private var onlineToken = 0L

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_mission_query, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        repo = BlueprintDataRepository(requireContext())

        val list = view as RecyclerView
        list.layoutManager = LinearLayoutManager(requireContext())
        val header = layoutInflater.inflate(R.layout.mission_query_header, list, false)
        tvCount = header.findViewById(R.id.tv_count)
        etSearch = header.findViewById(R.id.et_search)
        btnSearch = header.findViewById(R.id.btn_search)
        btnToggleFilters = header.findViewById(R.id.btn_toggle_filters)
        tvFilterSummary = header.findViewById(R.id.tv_filter_summary)
        btnFilterChevron = header.findViewById(R.id.btn_filter_chevron)
        filterContainer = header.findViewById(R.id.container_filters)
        systemChips = header.findViewById(R.id.container_system_chips)
        factionChips = header.findViewById(R.id.container_faction_chips)
        specialChips = header.findViewById(R.id.container_special_chips)
        tvLoading = header.findViewById(R.id.tv_loading)
        tvEmpty = header.findViewById(R.id.tv_empty)
        containerOnline = header.findViewById(R.id.container_online)
        results = MissionResultsAdapter { mission ->
            track("open_detail")
            MissionDetailSheet.newInstance(mission.guid).show(parentFragmentManager, "mission_detail")
        }
        val headerAdapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = 1
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
                object : RecyclerView.ViewHolder(header) {}
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
        }
        list.itemAnimator = null
        list.adapter = ConcatAdapter(headerAdapter, results)
        selectedSystem = savedInstanceState?.getString("system") ?: selectedSystem
        selectedFaction = savedInstanceState?.getString("faction") ?: selectedFaction
        selectedSpecial = savedInstanceState?.getString("special")?.let(MissionSpecialFilter::valueOf) ?: selectedSpecial
        filtersExpanded = savedInstanceState?.getBoolean("expanded") ?: filtersExpanded
        queryText = savedInstanceState?.getString("query") ?: queryText
        etSearch.setText(queryText)
        updateFilterVisibility()

        btnSearch.setOnClickListener {
            track("search")
            applyFilters()
            searchOnline()
        }
        btnToggleFilters.setOnClickListener {
            filtersExpanded = !filtersExpanded
            track(if (filtersExpanded) "expand_filters" else "collapse_filters")
            if (filtersExpanded && systemChips.childCount == 0) setupFilterChips() else updateFilterVisibility()
        }
        etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                track("search")
                applyFilters()
                searchOnline()
                true
            } else {
                false
            }
        }
        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                queryText = s?.toString().orEmpty()
                if (queryText.trim() != onlineQuery && onlineCards.isNotEmpty()) showOnlineCards(emptyList())
                applyFilters()
            }
        })

        loadMissions()
    }

    private fun loadMissions() {
        loadJob?.cancel()
        filterJob?.cancel()
        loading = true
        loadFailed = false
        tvLoading.visibility = View.VISIBLE
        tvEmpty.visibility = View.GONE
        tvEmpty.setOnClickListener(null)
        tvEmpty.isClickable = false
        results.submitList(emptyList())
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val (missions, systemOptions, factionOptions) = withContext(Dispatchers.IO) {
                    val ordered = MissionQuery.byReward(repo.loadAllMissions())
                    Triple(ordered, MissionQuery.systems(ordered), MissionQuery.factions(ordered))
                }
                systems = systemOptions
                factions = factionOptions
                allMissions = missions
                tvCount.text = "${missions.size}个"
                if (filtersExpanded || systemChips.childCount > 0) setupFilterChips() else updateFilterVisibility()
                loading = false
                tvLoading.visibility = View.GONE
                applyFilters()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loading = false
                loadFailed = true
                tvLoading.visibility = View.GONE
                tvEmpty.text = "任务加载失败，点按重试加载任务"
                tvEmpty.visibility = View.VISIBLE
                tvEmpty.setOnClickListener { loadMissions() }
            }
        }
    }

    private fun setupFilterChips() {
        systemChips.removeAllViews()
        (listOf(FILTER_ALL) + systems).forEach { value ->
            systemChips.addView(buildFilterChip(value, selectedSystem == value) {
                track("filter_system")
                selectedSystem = value
                selectChip(systemChips, it)
                applyFilters()
            })
        }

        factionChips.removeAllViews()
        (listOf(FILTER_ALL) + factions).forEach { value ->
            factionChips.addView(buildFilterChip(value, selectedFaction == value) {
                track("filter_faction")
                selectedFaction = value
                selectChip(factionChips, it)
                applyFilters()
            })
        }

        specialChips.removeAllViews()
        listOf(
            MissionSpecialFilter.ALL to "全部",
            MissionSpecialFilter.LAWFUL to "合法",
            MissionSpecialFilter.ILLEGAL to "非法",
        ).forEach { (filter, label) ->
            specialChips.addView(buildFilterChip(label, selectedSpecial == filter) {
                track("filter_${filter.name.lowercase()}")
                selectedSpecial = filter
                selectChip(specialChips, it)
                applyFilters()
            })
        }
        updateFilterVisibility()
    }

    private fun updateFilterVisibility() {
        filterContainer.visibility = if (filtersExpanded) View.VISIBLE else View.GONE
        val selected = buildList {
            if (selectedSystem != FILTER_ALL) add(selectedSystem)
            if (selectedFaction != FILTER_ALL) add(selectedFaction)
            when (selectedSpecial) {
                MissionSpecialFilter.ALL -> Unit
                MissionSpecialFilter.LAWFUL -> add("合法")
                MissionSpecialFilter.ILLEGAL -> add("非法")
            }
        }
        val summary = selected.takeIf { it.isNotEmpty() }?.joinToString(" / ") ?: "全部"
        tvFilterSummary.text = "筛选条件 · $summary"
        btnFilterChevron.rotation = if (filtersExpanded) 180f else 0f
        btnToggleFilters.contentDescription =
            if (filtersExpanded) "收起筛选条件，当前：$summary" else "展开筛选条件，当前：$summary"
    }

    private fun selectChip(group: LinearLayout, selected: Chip) {
        for (index in 0 until group.childCount) {
            val chip = group.getChildAt(index) as Chip
            chip.isChecked = chip === selected
        }
        updateFilterVisibility()
    }

    private fun buildFilterChip(label: String, selected: Boolean, onClick: (Chip) -> Unit): Chip {
        val text = if (label == FILTER_ALL) "全部" else label
        return (layoutInflater.inflate(R.layout.hud_filter_chip, null) as Chip).apply {
            this.text = text
            isChecked = selected
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = 8.dp }
            setOnClickListener { onClick(this) }
        }
    }

    private fun applyFilters() {
        if (view == null || loading || loadFailed) return
        val query = etSearch.text.toString().trim()
        filterJob?.cancel()
        val system = selectedSystem
        val faction = selectedFaction
        val special = selectedSpecial
        val catalog = allMissions
        filterJob = viewLifecycleOwner.lifecycleScope.launch {
            val matches = if (query.isEmpty() && system == FILTER_ALL && faction == FILTER_ALL &&
                special == MissionSpecialFilter.ALL) catalog else withContext(Dispatchers.Default) {
                catalog.filter { it.matchesMissionQuery(query, system, faction, special) }
            }
            results.submitList(matches)
            noLocalResults = matches.isEmpty()
            updateEmptyState()
        }
    }

    private fun updateEmptyState() {
        tvEmpty.text = if (allMissions.isEmpty()) "暂无任务数据" else "未找到匹配的任务"
        tvEmpty.visibility = if (noLocalResults && onlineCards.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun showOnlineCards(cards: List<OnlineCatalogCard>) {
        onlineCards = cards
        containerOnline.removeAllViews()
        cards.forEach { containerOnline.addView(OnlineCatalogCardView.create(requireContext(), it)) }
    }

    private fun searchOnline() {
        val query = etSearch.text.toString().trim()
        if (query.isBlank()) return
        val token = ++onlineToken
        val requestedView = requireView()
        onlineJob?.cancel()
        onlineJob = viewLifecycleOwner.lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                try {
                    OnlineCatalogLookup.search(AppServices.shipOnline, OnlineCatalogKind.MISSION, query)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    OnlineCatalogOutcome(emptyList())
                }
            }
            if (view !== requestedView || !isAdded || token != onlineToken || etSearch.text.toString().trim() != query) return@launch
            // 在线失败只提示一次，本地结果照常展示。
            outcome.message?.let { Toast.makeText(requireContext(), it, Toast.LENGTH_SHORT).show() }
            onlineQuery = query
            showOnlineCards(outcome.results)
            if (!loading && !loadFailed) updateEmptyState()
        }
    }

    override fun onDestroyView() {
        ++onlineToken
        onlineJob?.cancel()
        onlineJob = null
        loadJob?.cancel()
        loadJob = null
        filterJob?.cancel()
        filterJob = null
        (view as? RecyclerView)?.adapter = null
        onlineCards = emptyList()
        super.onDestroyView()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("query", queryText)
        outState.putString("system", selectedSystem)
        outState.putString("faction", selectedFaction)
        outState.putString("special", selectedSpecial.name)
        outState.putBoolean("expanded", filtersExpanded)
    }

    private val Int.dp: Int get() = (this * resources.displayMetrics.density).toInt()

    private fun track(feature: String) {
        AnalyticsTracker.get(requireContext()).trackFeatureClick("mission_query", feature)
    }

    companion object {
        private const val FILTER_ALL = "__all__"
    }
}
