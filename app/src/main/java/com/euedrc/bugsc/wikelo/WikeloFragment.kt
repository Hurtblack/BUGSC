package com.euedrc.bugsc.wikelo

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.euedrc.bugsc.R
import com.euedrc.bugsc.OnlineCatalogCardView
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.data.AppServices
import com.euedrc.bugsc.data.OnlineCatalogKind
import com.euedrc.bugsc.data.OnlineCatalogLookup
import com.euedrc.bugsc.data.OnlineCatalogOutcome
import com.euedrc.bugsc.data.OnlineCatalogCard
import com.euedrc.bugsc.data.catalogIdentity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 维克洛兑换查询页面。
 *
 * 三层过滤: branch chip → category chip → 关键词搜索 + 隐藏不可用。
 * RecyclerView 列出筛选后的 [WikeloTrade], 每张卡片可展开材料行查看获取途径。
 */
class WikeloFragment : Fragment() {

    private var loadJob: Job? = null
    private var repo: WikeloRepository? = null

    // 过滤状态
    private var branchFilter: WikeloBranch? = null   // null = 全部分支
    private var categoryFilter: String? = null       // null = 全部分类
    private var keyword: String = ""
    private var hideUnavailable: Boolean = false
    /** 已展开材料列表的任务索引集合 (按 trade 引用)。 */
    private val expandedMats = HashSet<WikeloTrade>()

    private lateinit var tvVersion: TextView
    private lateinit var tvCount: TextView
    private lateinit var tvEmpty: TextView
    private lateinit var retry: Button
    private lateinit var etSearch: android.widget.EditText
    private lateinit var swHideOff: SwitchCompat
    private lateinit var barBranch: LinearLayout
    private lateinit var barCategory: LinearLayout
    private lateinit var rvList: RecyclerView

    private val adapter = TradeAdapter()
    private var onlineCardView: View? = null
    private val onlineDetails = HashMap<String, OnlineCatalogCard>()
    private var onlineToken = 0L

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, b: Bundle?): View =
        inflater.inflate(R.layout.fragment_wikelo, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        tvVersion = view.findViewById(R.id.tv_version)
        tvCount = view.findViewById(R.id.tv_count)
        tvEmpty = view.findViewById(R.id.tv_empty)
        retry = view.findViewById(R.id.btn_retry_wikelo)
        etSearch = view.findViewById(R.id.et_search)
        swHideOff = view.findViewById(R.id.sw_hide_unavailable)
        barBranch = view.findViewById(R.id.bar_branch)
        barCategory = view.findViewById(R.id.bar_category)
        rvList = view.findViewById(R.id.rv_list)

        rvList.layoutManager = LinearLayoutManager(requireContext())
        rvList.adapter = adapter

        etSearch.setText(keyword)
        swHideOff.isChecked = hideUnavailable
        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                keyword = s?.toString().orEmpty()
                onlineToken++
                onlineCardView?.let { (it.parent as? ViewGroup)?.removeView(it) }
                onlineCardView = null
                onlineDetails.clear()
                refresh()
            }
        })
        etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                track("search_online")
                searchOnline()
                true
            } else false
        }
        swHideOff.setOnCheckedChangeListener { _, isChecked ->
            track("toggle_hide_unavailable")
            hideUnavailable = isChecked
            refresh()
        }

        retry.setOnClickListener { loadCatalog() }
        loadCatalog()
    }

    private fun loadCatalog() {
        loadJob?.cancel()
        repo = null
        adapter.submit(emptyList())
        val context = requireContext().applicationContext
        retry.visibility = View.GONE
        tvEmpty.visibility = View.VISIBLE
        tvEmpty.text = "正在加载本地兑换数据"
        tvVersion.text = ""
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            val loaded = try {
                withContext(Dispatchers.IO) { WikeloRepository.get(context) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                tvEmpty.text = "本地兑换数据加载失败"
                retry.visibility = View.VISIBLE
                return@launch
            }
            repo = loaded
            tvVersion.text = listOfNotNull(loaded.version, "本地打包快照").joinToString(" · ")
            buildBranchBar()
            buildCategoryBar()
            refresh()
        }
    }

    override fun onDestroyView() {
        loadJob?.cancel()
        loadJob = null
        onlineToken++
        onlineCardView = null
        onlineDetails.clear()
        rvList.adapter = null
        super.onDestroyView()
    }

    // ──────────── 过滤条 ────────────

    private fun buildBranchBar() {
        barBranch.removeAllViews()
        // "全部" 在最前
        addChip(barBranch, "全部", branchFilter == null) {
            track("filter_branch")
            branchFilter = null; categoryFilter = null
            buildBranchBar(); buildCategoryBar(); refresh()
        }
        for (b in WikeloBranch.entries) {
            addChip(barBranch, b.labelCn, branchFilter == b) {
                track("filter_branch")
                branchFilter = b; categoryFilter = null
                buildBranchBar(); buildCategoryBar(); refresh()
            }
        }
    }

    private fun buildCategoryBar() {
        barCategory.removeAllViews()
        val cats = repo?.categoriesIn(branchFilter).orEmpty()
        addChip(barCategory, "全部分类", categoryFilter == null) {
            track("filter_category")
            categoryFilter = null; buildCategoryBar(); refresh()
        }
        for (c in cats) {
            addChip(barCategory, c, categoryFilter == c) {
                track("filter_category")
                categoryFilter = c; buildCategoryBar(); refresh()
            }
        }
    }

    private fun addChip(parent: LinearLayout, text: String, selected: Boolean, onClick: () -> Unit) {
        val ctx = parent.context
        val tv = TextView(ctx)
        tv.text = text
        tv.textSize = 12f
        tv.setPadding(dp(12), dp(5), dp(12), dp(5))
        tv.setBackgroundResource(R.drawable.wikelo_chip_bg)
        tv.isSelected = selected
        tv.setTextColor(
            ContextCompat.getColor(
                ctx,
                if (selected) R.color.sc_accent else R.color.sc_text_mid
            )
        )
        if (selected) tv.setTypeface(null, Typeface.BOLD)
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.marginEnd = dp(6)
        tv.layoutParams = lp
        tv.setOnClickListener { onClick() }
        parent.addView(tv)
    }

    // ──────────── 数据应用 ────────────

    private fun refresh() {
        val r = repo ?: return
        val list = r.catalog.filterTrades(branchFilter, categoryFilter, keyword, hideUnavailable)
        adapter.submit(list)
        tvCount.text = "${list.size} / ${r.trades.size}"
        tvEmpty.text = if (r.trades.isEmpty()) "暂无本地兑换数据" else "没有匹配的兑换"
        tvEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun searchOnline() {
        val query = keyword.trim()
        if (query.isBlank()) return
        val token = ++onlineToken
        viewLifecycleOwner.lifecycleScope.launch {
            val outcome = try {
                withContext(Dispatchers.IO) {
                    OnlineCatalogLookup.search(AppServices.shipOnline, OnlineCatalogKind.WIKELO, query, 3)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                OnlineCatalogOutcome(emptyList())
            }
            val cards = outcome.results
            if (!isAdded || token != onlineToken || keyword.trim() != query) return@launch
            // 在线失败只提示一次，本地兑换数据照常展示。
            outcome.message?.let { Toast.makeText(requireContext(), it, Toast.LENGTH_SHORT).show() }
            onlineCardView?.let { (it.parent as? ViewGroup)?.removeView(it) }
            onlineDetails.clear()
            val unmatched = cards.filter { card ->
                val keys = listOf(card.nameEn, card.nameCn).map(::catalogIdentity).filter(String::isNotBlank).toSet()
                val trade = repo?.trades?.firstOrNull {
                    catalogIdentity(it.nameEn) in keys || catalogIdentity(it.nameCn) in keys
                }
                if (trade != null) onlineDetails[trade.nameEn] = card
                trade == null
            }
            refresh()
            onlineCardView = unmatched.firstOrNull()?.let { card ->
                OnlineCatalogCardView.create(requireContext(), card).also { view ->
                    val parent = rvList.parent as? LinearLayout ?: return@also
                    parent.addView(view, parent.indexOfChild(rvList))
                }
            }
            if (cards.isNotEmpty()) {
                // 兑换关系与材料始终是本地权威数据，线上任务详情只作补充，不改写兑换表。
                tvVersion.text = buildString {
                    repo?.version?.let { append(it).append(" · ") }
                    append("本地兑换数据 · 线上补充 ${cards.size}项")
                }
            }
        }
    }

    // ──────────── RecyclerView ────────────

    private inner class TradeAdapter : RecyclerView.Adapter<TradeVH>() {
        private var items: List<WikeloTrade> = emptyList()
        fun submit(list: List<WikeloTrade>) {
            items = list
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TradeVH {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_wikelo_trade, parent, false)
            return TradeVH(v)
        }

        override fun getItemCount() = items.size
        override fun onBindViewHolder(holder: TradeVH, position: Int) = holder.bind(items[position])
    }

    private inner class TradeVH(val view: View) : RecyclerView.ViewHolder(view) {
        val ivReward: ImageView = view.findViewById(R.id.iv_reward)
        val tvNameCn: TextView = view.findViewById(R.id.tv_name_cn)
        val tvNameEn: TextView = view.findViewById(R.id.tv_name_en)
        val tvReward: TextView = view.findViewById(R.id.tv_reward)
        val badges: LinearLayout = view.findViewById(R.id.container_badges)
        val divider: View = view.findViewById(R.id.divider_mats)
        val matsBox: LinearLayout = view.findViewById(R.id.container_mats)
        val tvNotes: TextView = view.findViewById(R.id.tv_notes)

        fun bind(t: WikeloTrade) {
            // 不可用置灰
            view.alpha = if (t.available) 1f else 0.5f

            tvNameCn.text = t.nameCn
            tvNameEn.text = t.nameEn.takeIf { it.isNotBlank() } ?: ""
            tvNameEn.visibility = if (tvNameEn.text.isNullOrBlank()) View.GONE else View.VISIBLE
            if (t.rewardItem.isNullOrBlank()) {
                tvReward.visibility = View.GONE
            } else {
                tvReward.visibility = View.VISIBLE
                tvReward.text = "🎁 ${t.rewardItem}"
            }

            // 图片预留: imageAsset 非空时显示 (当前数据均为 null)
            // TODO: 接入兑换物图片 → 将 assets/wikelo/img/{slug}.webp 加载到 ivReward
            ivReward.visibility = if (t.imageAsset != null) View.VISIBLE else View.GONE

            // 徽章
            badges.removeAllViews()
            addBadge(badges, t.category, R.color.sc_accent_ink, R.color.sc_accent)
            t.favorCost?.takeIf { it > 0 }?.let {
                addBadge(badges, "人情 ×$it", R.color.sc_warn_ink, R.color.sc_warn)
            }
            t.reputation.reward?.takeIf { it > 0 }?.let {
                addBadge(badges, "声望 +$it", R.color.sc_ok_ink, R.color.sc_ok)
            }
            t.reputation.requiredTier?.let {
                addBadge(badges, "需 Lv$it", R.color.sc_danger_ink, R.color.sc_danger)
            }
            if (t.newThisVersion) addBadge(badges, "快照标记新增", R.color.sc_purple_ink, R.color.sc_purple)
            if (onlineDetails.containsKey(t.nameEn)) addBadge(badges, "线上已核对", R.color.sc_accent_ink, R.color.sc_accent)
            if (!t.available) addBadge(badges, "快照标记不可用", R.color.sc_danger_ink, R.color.sc_danger)

            // 材料列表
            matsBox.removeAllViews()
            if (t.materials.isEmpty()) {
                divider.visibility = View.GONE
            } else {
                divider.visibility = View.VISIBLE
                val expanded = expandedMats.contains(t)
                for (m in t.materials) {
                    matsBox.addView(buildMatRow(m, expanded, t))
                }
            }

            tvNotes.text = listOfNotNull(
                t.notes?.takeIf(String::isNotBlank),
                onlineDetails[t.nameEn]?.body?.takeIf(String::isNotBlank),
            ).joinToString("\n")
            tvNotes.visibility = if (tvNotes.text.isNullOrBlank()) View.GONE else View.VISIBLE
        }

        private fun buildMatRow(m: WikeloMaterialReq, openInit: Boolean, owner: WikeloTrade): View {
            val ctx = view.context
            val box = LinearLayout(ctx)
            box.orientation = LinearLayout.VERTICAL
            box.setPadding(0, dp(4), 0, dp(4))

            val row = LinearLayout(ctx)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL

            val arrow = TextView(ctx)
            arrow.text = if (openInit) "▼" else "▶"
            arrow.setTextColor(ContextCompat.getColor(ctx, R.color.sc_text_dim))
            arrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            arrow.setPadding(0, 0, dp(6), 0)

            val name = TextView(ctx)
            name.text = m.nameCn
            name.setTextColor(ContextCompat.getColor(ctx, R.color.sc_text))
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            val nameLp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            name.layoutParams = nameLp

            val qty = TextView(ctx)
            qty.text = m.qty?.let { "×$it${m.unit ?: "个"}" } ?: "×?"
            qty.setTextColor(ContextCompat.getColor(ctx, R.color.sc_accent))
            qty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            qty.setTypeface(null, Typeface.BOLD)

            row.addView(arrow)
            row.addView(name)
            row.addView(qty)

            val src = TextView(ctx)
            src.setPadding(dp(14), dp(2), 0, dp(2))
            src.setTextColor(ContextCompat.getColor(ctx, R.color.sc_text_mid))
            src.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            val material = repo?.catalog?.materialFor(m)
            src.text = buildList {
                add("获取途径：${material?.acquisition?.takeIf { it.isNotEmpty() }?.joinToString(" · ") ?: "未知"}")
                material?.records?.forEach { source ->
                    source.note?.let { add("备注：$it") }
                    source.synthesis?.let { add("合成配方：$it") }
                }
            }.joinToString("\n")
            src.visibility = if (openInit) View.VISIBLE else View.GONE

            box.addView(row)
            box.addView(src)

            box.setOnClickListener {
                track("toggle_material")
                val nowVisible = src.visibility == View.VISIBLE
                src.visibility = if (nowVisible) View.GONE else View.VISIBLE
                arrow.text = if (nowVisible) "▶" else "▼"
                if (nowVisible) expandedMats.remove(owner) else expandedMats.add(owner)
            }
            return box
        }

        private fun addBadge(parent: LinearLayout, text: String, bgColorRes: Int, textColorRes: Int) {
            val ctx = parent.context
            val tv = TextView(ctx)
            tv.text = text
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            tv.setTypeface(null, Typeface.BOLD)
            tv.setPadding(dp(6), dp(2), dp(6), dp(2))
            tv.setBackgroundResource(R.drawable.wikelo_badge_bg)
            tv.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, bgColorRes))
            tv.setTextColor(ContextCompat.getColor(ctx, textColorRes))
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.marginEnd = dp(5)
            tv.layoutParams = lp
            parent.addView(tv)
        }
    }

    private fun dp(v: Int): Int {
        val d = resources.displayMetrics.density
        return (v * d + 0.5f).toInt()
    }

    private fun track(feature: String) {
        AnalyticsTracker.get(requireContext()).trackFeatureClick("wikelo", feature)
    }
}
