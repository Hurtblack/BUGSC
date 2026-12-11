package com.euedrc.bugsc

import android.os.Bundle
import android.content.Context
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.core.widget.doOnTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.euedrc.bugsc.agent.LocalAgentDataProvider
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.databinding.FragmentQueryBinding
import com.euedrc.bugsc.shipfit.ShipFitFragment
import com.euedrc.bugsc.query.QueryDestination
import com.euedrc.bugsc.query.QuerySearchEngine
import com.euedrc.bugsc.query.QuerySearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** mobiGlas 查询模块：模块快捷入口 + 不依赖在线服务的本地跨模块搜索。 */
class QueryFragment : Fragment() {
    private var _binding: FragmentQueryBinding? = null
    private val binding get() = _binding!!
    private var searchJob: Job? = null
    private var restoredQuery: String? = null
    private var restoredScrollY = 0
    private val searchEngine by lazy { QuerySearchEngine(LocalAgentDataProvider(appContext).entityIndex()) }
    private var lastQuery: String? = null
    private var lastResults: List<QuerySearchResult> = emptyList()
    private val preferences by lazy { requireContext().getSharedPreferences(PREFS, 0) }
    private lateinit var appContext: Context

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentQueryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        appContext = requireContext().applicationContext
        bindModule(binding.cardBlueprint, QueryDestination.BLUEPRINT)
        bindModule(binding.cardMissionQuery, QueryDestination.MISSION)
        bindModule(binding.cardShipfit, QueryDestination.SHIP)
        bindModule(binding.cardWikelo, QueryDestination.WIKELO)
        bindModule(binding.cardMarket, QueryDestination.MARKET)
        bindModule(binding.cardWarehouse, QueryDestination.WAREHOUSE)
        bindModule(binding.cardMining, QueryDestination.MINING)

        renderRecent()
        binding.clearRecent.setOnClickListener {
            preferences.edit().remove(KEY_RECENT).apply()
            renderRecent()
        }
        binding.searchInput.setOnEditorActionListener { _, actionId, event ->
            val submitted = actionId == EditorInfo.IME_ACTION_SEARCH || event?.keyCode == KeyEvent.KEYCODE_ENTER
            if (submitted) rememberQuery(binding.searchInput.text.toString())
            submitted
        }
    }

    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)
        if (savedInstanceState != null && restoredQuery == null) {
            restoredQuery = savedInstanceState.getString("scrollQuery")
            restoredScrollY = savedInstanceState.getInt("scrollY")
        }
        scheduleSearch(binding.searchInput.text.toString())
        binding.searchInput.doOnTextChanged { text, _, _, _ ->
            restoredQuery = null
            scheduleSearch(text?.toString().orEmpty())
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("scrollQuery", restoredQuery ?: _binding?.searchInput?.text?.toString())
        outState.putInt("scrollY", if (restoredQuery != null) restoredScrollY else _binding?.scrollQuery?.scrollY ?: 0)
    }

    private fun restoreScroll(query: String) {
        if (query != restoredQuery) return
        binding.scrollQuery.doOnNextLayout { scroll ->
            if (restoredQuery == query) {
                scroll.scrollTo(0, restoredScrollY)
                restoredQuery = null
            }
        }
    }

    private fun bindModule(view: View, destination: QueryDestination) {
        view.setOnClickListener {
            track("open_${destination.name.lowercase()}")
            navigate(destination)
        }
    }

    private fun scheduleSearch(rawQuery: String) {
        searchJob?.cancel()
        val query = rawQuery.trim()
        if (query.isEmpty()) {
            binding.resultsPanel.isVisible = false
            binding.modulePanel.isVisible = true
            binding.recentPanel.isVisible = recentQueries().isNotEmpty()
            restoreScroll(rawQuery)
            return
        }
        binding.modulePanel.isVisible = false
        binding.recentPanel.isVisible = false
        binding.resultsPanel.isVisible = true
        if (query == lastQuery) {
            renderResults(lastResults)
            restoreScroll(rawQuery)
            return
        }
        binding.resultsContainer.removeAllViews()
        binding.searchProgress.isVisible = true
        binding.emptyResults.isVisible = false
        searchJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(280)
            val results = withContext(Dispatchers.Default) {
                searchEngine.search(query)
            }
            lastQuery = query
            lastResults = results
            renderResults(results)
            restoreScroll(rawQuery)
        }
    }

    private fun renderResults(results: List<QuerySearchResult>) {
        binding.searchProgress.isVisible = false
        binding.resultsContainer.removeAllViews()
        binding.emptyResults.isVisible = results.isEmpty()
        results.forEachIndexed { index, result ->
            if (index > 0) {
                binding.resultsContainer.addView(View(requireContext()).apply {
                    setBackgroundColor(ContextCompat.getColor(context, R.color.hud_line))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(1),
                    )
                })
            }
            binding.resultsContainer.addView(resultView(result))
        }
    }

    private fun resultView(result: QuerySearchResult): View = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = android.view.Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(11), dp(12), dp(11))
        background = androidx.appcompat.content.res.AppCompatResources.getDrawable(context, R.drawable.hud_tools_row_bg)
        isClickable = true
        isFocusable = true
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(context).apply {
                text = result.title
                textSize = 16f
                setTextColor(resources.getColor(R.color.hud_text_1, context.theme))
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
            addView(TextView(context).apply {
                text = "${result.subtitle}  //  本地数据"
                textSize = 13f
                setTextColor(resources.getColor(R.color.hud_text_2, context.theme))
                setPadding(0, dp(2), 0, 0)
            })
        })
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_hud_chevron)
            contentDescription = ""
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).also { it.marginStart = dp(8) }
        })
        setOnClickListener {
            rememberQuery(binding.searchInput.text.toString())
            track("search_open_${result.destination.name.lowercase()}")
            navigate(result.destination, result.value)
        }
    }

    /** 最近搜索用筹码呈现；按可用宽度换行，避免横向溢出。 */
    private fun renderRecent() {
        if (_binding == null) return
        val queries = recentQueries()
        binding.recentContainer.removeAllViews()
        binding.recentPanel.isVisible = binding.searchInput.text.isNullOrBlank() && queries.isNotEmpty()
        if (queries.isEmpty()) return

        val available = binding.recentContainer.width.takeIf { it > 0 }
            ?: (resources.displayMetrics.widthPixels - dp(32))
        var row: LinearLayout? = null
        var rowWidth = 0
        queries.forEach { query ->
            val chip = createRecentChip(query)
            chip.measure(
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            val chipWidth = chip.measuredWidth + dp(8)
            if (row == null || rowWidth + chipWidth > available) {
                val newRow = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                }
                binding.recentContainer.addView(newRow)
                row = newRow
                rowWidth = 0
            }
            row?.addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(32),
            ).also { it.marginEnd = dp(8) })
            rowWidth += chipWidth
        }
    }

    private fun createRecentChip(query: String): TextView = TextView(requireContext()).apply {
        text = query
        textSize = 13f
        setTextColor(ContextCompat.getColor(context, R.color.hud_text_1))
        gravity = android.view.Gravity.CENTER
        setPadding(dp(12), 0, dp(12), 0)
        background = ContextCompat.getDrawable(context, R.drawable.hud_ui_chip_bg)
        isClickable = true
        isFocusable = true
        contentDescription = "再次搜索 $query"
        setOnClickListener {
            binding.searchInput.setText(query)
            binding.searchInput.setSelection(query.length)
        }
    }

    private fun rememberQuery(raw: String) {
        val query = raw.trim()
        if (query.isEmpty()) return
        val updated = (listOf(query) + recentQueries().filterNot { it.equals(query, ignoreCase = true) }).take(MAX_RECENT)
        preferences.edit().putString(KEY_RECENT, updated.joinToString(SEPARATOR)).apply()
    }

    private fun recentQueries(): List<String> = preferences.getString(KEY_RECENT, null)
        ?.split(SEPARATOR)?.filter { it.isNotBlank() }?.take(MAX_RECENT).orEmpty()

    private fun navigate(destination: QueryDestination, value: String? = null) {
        restoredQuery = binding.searchInput.text.toString()
        restoredScrollY = binding.scrollQuery.scrollY
        val target = when (destination) {
            QueryDestination.BLUEPRINT -> R.id.BlueprintFragment
            QueryDestination.MISSION -> R.id.MissionQueryFragment
            QueryDestination.SHIP -> R.id.ShipFitFragment
            QueryDestination.WIKELO -> R.id.WikeloFragment
            QueryDestination.MARKET -> R.id.MarketFragment
            QueryDestination.WAREHOUSE -> R.id.WarehouseFragment
            QueryDestination.INVENTORY -> R.id.InventoryFragment
            QueryDestination.MINING -> R.id.MiningFragment
        }
        val args = if (destination == QueryDestination.SHIP && value != null) {
            bundleOf(ShipFitFragment.ARG_LOCAL_SHIP_ID to value)
        } else null
        findNavController().navigate(target, args)
    }

    private fun track(feature: String) = AnalyticsTracker.get(requireContext()).trackFeatureClick("query", feature)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroyView() {
        searchJob?.cancel()
        _binding = null
        super.onDestroyView()
    }

    private companion object {
        const val PREFS = "query_search"
        const val KEY_RECENT = "recent"
        const val SEPARATOR = "\u001F"
        const val MAX_RECENT = 8
    }
}
