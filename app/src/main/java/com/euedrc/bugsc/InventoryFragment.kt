package com.euedrc.bugsc

import com.euedrc.bugsc.ui.hudDialogForm
import com.euedrc.bugsc.ui.hudDialogField
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Typeface
import androidx.activity.addCallback
import android.os.Bundle
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.os.bundleOf
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.euedrc.bugsc.wbccu.WbccuChain
import com.euedrc.bugsc.wbccu.WbccuChainStore
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.euedrc.bugsc.analytics.AnalyticsTracker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Android 机库页：紧凑顶栏 + 搜索/筛选/排序 + 资产统计 + 虚拟化列表 + 底部弹窗详情。
 * 资产准备（别名、价格、CCU 汇总）与图片加载都不在主线程；刷新逐页发布，不整表重建。
 */
class InventoryFragment : Fragment() {

    private val prefs: SharedPreferences by lazy {
        requireContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }
    private val scope get() = viewLifecycleOwner.lifecycleScope
    private var client = RsiInventoryClient()

    private lateinit var tvCount: TextView
    private lateinit var btnSync: Button
    private lateinit var etSearch: EditText
    private lateinit var containerFilters: LinearLayout
    private lateinit var btnSort: TextView
    private lateinit var tvSumTotal: TextView
    private lateinit var tvSumPledge: TextView
    private lateinit var tvStoreCredit: TextView
    private lateinit var valuationNote: TextView
    private var creditJob: Job? = null
    private lateinit var progress: ProgressBar
    private lateinit var tvStatus: TextView
    private lateinit var tvError: TextView
    private lateinit var rvItems: RecyclerView
    private lateinit var tvEmpty: TextView
    private lateinit var adapter: InventoryAdapter

    private var allRows: List<InventoryRow> = emptyList()
    private var pendingItems: List<InventoryItem>? = null
    private var words = InventoryVocabulary(emptyMap())
    private var chains = emptyList<WbccuChain>()
    private var rowJob: Job? = null
    private var filterJob: Job? = null
    private var translated = true
    private var stacked = true
    private var shipPrices: List<InventoryShipPrice> = emptyList()
    private var assetsReady = false
    private var query = ""
    private var filter = InventoryFilters()
    private var sort = InventorySort.SOURCE
    private var fetchJob: Job? = null
    private var refreshOnResume = false

    private val actionLog: InventoryActionLog by lazy {
        InventoryActionLog(object : InventoryActionLogStore {
            override fun read(): String? = prefs.getString(KEY_ACTION_LOG, null)
            override fun write(value: String?) {
                prefs.edit().apply { if (value == null) remove(KEY_ACTION_LOG) else putString(KEY_ACTION_LOG, value) }.apply()
            }
        })
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_inventory, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        tvCount = view.findViewById(R.id.tv_hangar_count)
        btnSync = view.findViewById(R.id.btn_hangar_sync)
        etSearch = view.findViewById(R.id.et_hangar_search)
        containerFilters = view.findViewById(R.id.container_hangar_filters)
        btnSort = view.findViewById(R.id.btn_hangar_sort)
        tvSumTotal = view.findViewById(R.id.tv_sum_total)
        tvSumPledge = view.findViewById(R.id.tv_sum_pledge)
        tvStoreCredit = view.findViewById(R.id.tv_store_credit)
        valuationNote = view.findViewById(R.id.tv_hangar_valuation_note)
        progress = view.findViewById(R.id.progress_hangar_sync)
        tvStatus = view.findViewById(R.id.tv_hangar_status)
        tvError = view.findViewById(R.id.tv_hangar_error)
        rvItems = view.findViewById(R.id.rv_hangar_items)
        tvEmpty = view.findViewById(R.id.tv_hangar_empty)

        // 进页门禁：未登录跳 RSI 登录页（把本页弹出栈防死循环），登录后重新进入。
        if (!RsiCookieStore.loadSession(requireContext()).isLoggedIn) {
            navigateToLoginGated(R.id.RsiLoginFragment, R.id.InventoryFragment)
            return
        }

        // 机库首页是一级目的地；子页和对话框仍由各自的返回处理接管。
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner) { /* Stay on Hangar. */ }
        client = RsiInventoryClient(loadSession())
        translated = prefs.getBoolean("hangarTranslate", true)
        stacked = prefs.getBoolean("hangarStack", true)
        for (field in InventoryField.entries) {
            savedInstanceState?.getStringArrayList(field.name)?.let { filter = filter.with(field, it.toSet()) }
        }
        savedInstanceState?.getString("hangarSort")?.let { sort = InventorySort.valueOf(it) }
        adapter = InventoryAdapter(this) { stack ->
            track("open_item_detail")
            openStack(stack)
        }
        rvItems.layoutManager = LinearLayoutManager(requireContext())
        rvItems.setHasFixedSize(true)
        rvItems.adapter = adapter

        etSearch.doAfterTextChanged { text ->
            query = text?.toString().orEmpty()
            applyFilters()
        }
        buildFilterChips()
        btnSort.text = sort.label
        btnSort.setOnClickListener {
            val values = InventorySort.entries
            sort = values[(values.indexOf(sort) + 1) % values.size]
            btnSort.text = sort.label
            track("sort_${sort.name.lowercase(Locale.US)}")
            applyFilters()
        }
        btnSync.setOnClickListener {
            track("refresh")
            fetchInventory(forceRefresh = true)
        }
        view.findViewById<Button>(R.id.btn_hangar_upgrade).setOnClickListener {
            openOfficial(RsiOfficialPages.SHIP_UPGRADES, "升级", "open_upgrade")
        }
        view.findViewById<Button>(R.id.btn_hangar_buyback).setOnClickListener {
            openBuyback()
        }
        tvError.setOnClickListener { showDiagnostics() }

        loadAssets()
        showCachedInventoryOrFetch()
    }

    override fun onResume() {
        super.onResume()
        // 官方页面内可能已经改变了机库，回到本页时重新核对一次。
        if (refreshOnResume) {
            refreshOnResume = false
            if (isAdded && RsiCookieStore.loadSession(requireContext()).isLoggedIn) {
                fetchInventory(forceRefresh = true)
            }
        }
    }

    private fun buildFilterChips() {
        containerFilters.removeAllViews()
        fun add(label: String, active: Boolean, click: () -> Unit) {
            containerFilters.addView(chipView(label, active, click))
        }
        add("全部", filter.selections.isEmpty()) {
            filter = InventoryFilters()
            buildFilterChips()
            applyFilters()
        }
        val types = filter.selections[InventoryField.TYPE].orEmpty()
        add("舰船", "舰船" in types) {
            select(InventoryField.TYPE, if ("舰船" in types) types - "舰船" else types + "舰船")
        }
        for (field in InventoryField.entries) {
            val count = filter.selections[field].orEmpty().size
            add(if (count == 0) field.label else "${field.label} · $count", count > 0) { editFilter(field) }
        }
        add("中文", translated) {
            translated = !translated
            prefs.edit().putBoolean("hangarTranslate", translated).apply()
            buildFilterChips()
            pendingItems?.let(::publishItems)
        }
        add("堆叠", stacked) {
            stacked = !stacked
            prefs.edit().putBoolean("hangarStack", stacked).apply()
            buildFilterChips()
            applyFilters()
        }
    }

    private fun select(field: InventoryField, values: Set<String>) {
        filter = filter.with(field, values)
        buildFilterChips()
        applyFilters()
    }

    private fun editFilter(field: InventoryField) {
        val selected = filter.selections[field].orEmpty().toMutableSet()
        val options = when (field) {
            InventoryField.CHAIN -> chains.associate { it.id to it.name }
            InventoryField.FROM, InventoryField.TO -> {
                val names = allRows.flatMap { it.facets[field].orEmpty() } + selected
                names.distinct().sorted().associateWith { name ->
                    val label = words.ship(name)
                    if (translated && label != name) "$label · $name" else name
                }
            }
            else -> field.choices.associateWith { it }
        }
        val dialog = MaterialAlertDialogBuilder(requireContext()).setTitle(field.label).setNegativeButton("取消", null)
        if (options.isEmpty()) {
            dialog.setMessage(if (field == InventoryField.CHAIN) "暂无已保存的 CCU 链" else "当前机库没有对应舰船")
        } else {
            val keys = options.keys.toList()
            dialog.setMultiChoiceItems(options.values.toTypedArray(), BooleanArray(keys.size) { keys[it] in selected }) {
                    _, index, checked -> if (checked) selected.add(keys[index]) else selected.remove(keys[index])
                }
            dialog.setPositiveButton("应用") { _, _ -> select(field, selected) }
        }
        dialog.setNeutralButton("不限") { _, _ -> select(field, emptySet()) }.show()
    }

    private fun openStack(stack: InventoryStack) {
        if (stack.rows.size == 1) {
            showDetail(stack.first)
            return
        }
        val labels = stack.rows.map { "#${it.id} · ${it.item.date}" }.toTypedArray()
        MaterialAlertDialogBuilder(requireContext()).setTitle("选择具体物品")
            .setItems(labels) { _, index -> showDetail(stack.rows[index]) }
            .setNegativeButton("取消", null).show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        for ((field, selected) in filter.selections) outState.putStringArrayList(field.name, ArrayList(selected))
        outState.putString("hangarSort", sort.name)
    }

    private fun chipView(label: String, selected: Boolean, onClick: () -> Unit): TextView =
        TextView(requireContext()).apply {
            text = label
            textSize = 12f
            gravity = Gravity.CENTER
            isSelected = selected
            isFocusable = true
            minHeight = dp(48)
            setTextColor(context.getColor(if (selected) R.color.sc_accent else R.color.hud_text_2))
            setBackgroundResource(if (selected) R.drawable.hud_bp_chip_on_bg else R.drawable.hud_ui_chip_bg)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(6) }
            setOnClickListener { onClick() }
        }

    private fun loadAssets() {
        val context = requireContext().applicationContext
        assetsReady = false
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val aliases = readTerms(context, "shipfit/zh_aliases.json")
                val ships = aliases.dictionary("ships")
                val items = readTerms(context, "blueprint/scm_translations.json").dictionary("items_by_en") +
                    aliases.dictionary("components")
                Triple(InventoryVocabulary(ships, items), loadShipPrices(context, ships), WbccuChainStore(context).loadChains())
            }
            words = loaded.first
            shipPrices = loaded.second
            chains = loaded.third
            assetsReady = true
            pendingItems?.let(::publishItems)
        }
    }

    private fun showCachedInventoryOrFetch() {
        val cachedItems = loadCachedItems()
        if (cachedItems.isNotEmpty()) {
            refreshStoreCredit()
            val lastSync = prefs.getString(InventorySnapshotCache.LAST_SYNC, "").orEmpty()
            tvStatus.text = if (lastSync.isBlank()) "已加载本地缓存 ${cachedItems.size} 项" else "本地缓存 ${cachedItems.size} 项 · $lastSync"
            publishItems(cachedItems)
        } else {
            fetchInventory(forceRefresh = false)
        }
    }

    /** Builds rows off the UI thread; scrolling never recomputes names, translations or CCU math. */
    private fun publishItems(items: List<InventoryItem>) {
        pendingItems = items
        if (!assetsReady) return
        rowJob?.cancel()
        val vocabulary = words
        val savedChains = chains
        val useChinese = translated
        val prices = shipPrices
        rowJob = scope.launch {
            val (rows, summary) = withContext(Dispatchers.Default) {
                val rows = InventoryRowFactory.createAll(items, vocabulary, prices, savedChains, useChinese)
                rows to InventoryListModel.summarize(rows)
            }
            tvSumTotal.text = summary.currentCents?.let(InventoryListModel::money) ?: "--"
            tvSumPledge.text = summary.pledgeCents?.let(InventoryListModel::money) ?: "--"
            val gaps = buildList {
                if (summary.missingCurrent > 0) add("当前机库价值缺 ${summary.missingCurrent} 项")
                if (summary.missingPledge > 0) add("机库价值缺 ${summary.missingPledge} 项")
            }
            valuationNote.text = gaps.joinToString(" · ")
            valuationNote.visibility = if (gaps.isEmpty()) View.GONE else View.VISIBLE
            allRows = rows
            applyFilters()
        }
    }

    private fun applyFilters() {
        if (!::adapter.isInitialized) return
        filterJob?.cancel()
        val rows = allRows
        val selections = filter
        val search = query
        val order = sort
        val group = stacked
        filterJob = scope.launch {
            val (stacks, count) = withContext(Dispatchers.Default) {
                val visible = InventoryListModel.apply(rows, search, selections, order)
                InventoryListModel.stack(visible, group) to visible.size
            }
            adapter.submitList(stacks)
            tvCount.text = if (count == rows.size) "$count 项" else "显示 $count / 共 ${rows.size} 项"
            tvEmpty.visibility = if (count == 0) View.VISIBLE else View.GONE
            tvEmpty.text = if (rows.isEmpty()) "暂无机库物品" else "没有符合筛选条件的物品"
        }
    }

    private fun refreshStoreCredit() {
        creditJob?.cancel()
        val session = loadSession()
        tvStoreCredit.text = "--"
        creditJob = scope.launch {
            val cents = withContext(Dispatchers.IO) {
                try {
                    RsiInventoryClient(session).fetchStoreCreditCents()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            }
            if (loadSession().token == session.token) {
                tvStoreCredit.text = cents?.let(InventoryListModel::money) ?: "--"
            }
        }
    }

    private fun fetchInventory(forceRefresh: Boolean) {
        if (!client.currentSession().isLoggedIn) {
            showError("请先登录")
            return
        }
        fetchJob?.cancel()
        refreshStoreCredit()
        val prefix = if (forceRefresh) "正在刷新" else "正在首次同步"
        val syncTime = formatDateTime(Date())
        tvStatus.text = prefix
        tvError.visibility = View.GONE
        btnSync.isEnabled = false
        progress.visibility = View.VISIBLE

        val viewScope = scope
        fetchJob = viewScope.launch {
            try {
                val items = withContext(Dispatchers.IO) {
                    client.fetchInventory(
                        maxPages = MAX_PAGES,
                        onPageFetched = { page, _, allItems ->
                            viewScope.launch {
                                tvStatus.text = "$prefix · 第 $page 页 · 已加载 ${allItems.size} 项"
                                publishItems(allItems)
                            }
                        },
                        onRequestStateChanged = { state ->
                            viewScope.launch {
                                tvStatus.text = "$prefix · 第 ${state.page} 页（第 ${state.attempt}/${state.maxAttempts} 次）"
                            }
                        },
                    )
                }
                withContext(Dispatchers.IO) {
                    runCatching {
                        saveSession(cachedUsername(), client.currentSession())
                        saveCachedItems(items, syncTime)
                    }
                }
                publishItems(items)
                tvStatus.text = "已同步 ${items.size} 项 · $syncTime"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e(TAG, "inventory fetch fail", error)
                tvStatus.text = "同步失败，已保留可用数据"
                showError(formatFetchError(error))
            } finally {
                btnSync.isEnabled = true
                progress.visibility = View.GONE
            }
        }
    }

    private fun formatFetchError(error: Throwable): String = when (error) {
        is InventoryParseException -> "[PARSE_ERROR] ${error.message ?: "页面解析失败"}，请退出后重新登录"
        is InventoryFetchException -> {
            val page = error.page?.let { " 第${it}页" }.orEmpty()
            when (error.type) {
                InventoryErrorType.HTTP -> "[HTTP_${error.statusCode ?: "-"}]$page ${error.message ?: "请求失败"}"
                InventoryErrorType.TIMEOUT -> "[TIMEOUT]$page 请求超时，请稍后重试"
                InventoryErrorType.NETWORK -> "[NETWORK]$page ${error.message ?: "网络异常"}"
                InventoryErrorType.ACCESS_DENIED ->
                    "[ACCESS_DENIED]$page RSI 拒绝了当前访问。请切换 Wi-Fi/移动网络，并检查 VPN、代理或私人 DNS 后重试；已缓存库存不会被清除"
            }
        }
        else -> error.message ?: "库存拉取失败"
    }

    private fun showError(message: String) {
        tvError.text = "$message（点击查看诊断）"
        tvError.visibility = View.VISIBLE
    }

    private fun showDiagnostics() {
        val log = client.debugLog()
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("本次同步诊断")
            .setMessage(log.ifBlank { "暂无诊断信息" })
            .setPositiveButton("关闭", null)
            .show()
    }

    private fun showDetail(row: InventoryRow) {
        InventoryDetailSheet.show(
            this,
            row,
            InventoryDetailActions(
                onReclaim = { showReclaimDialog(row) },
                onGift = { showGiftDialog(row) },
                onCancelGift = { showCancelGiftDialog(row) },
                onUpgrade = { openOfficial(RsiOfficialPages.SHIP_UPGRADES, "升级", "open_upgrade") },
                onBuyBack = { openBuyback() },
                onLog = { showLog() },
                onOfficial = { openOfficial(RsiOfficialPages.PLEDGES, "RSI 机库", "open_official") },
            ),
        )
    }

    private fun openBuyback() {
        track("open_buyback")
        refreshOnResume = true
        findNavController().navigate(R.id.BuybackFragment)
    }

    private fun showLog() {
        track("open_log")
        InventoryLogSheet.show(this, actionLog.entries()) {
            actionLog.clear()
            toast("已清空本机操作记录")
        }
    }

    private fun openOfficial(url: String, title: String, feature: String) {
        track(feature)
        refreshOnResume = true
        findNavController().navigate(
            R.id.RsiOfficialPageFragment,
            bundleOf(RsiOfficialPageFragment.ARG_URL to url, RsiOfficialPageFragment.ARG_TITLE to title),
        )
    }

    private fun showReclaimDialog(row: InventoryRow) {
        track("open_reclaim")
        val passwordInput = passwordInput()
        MaterialAlertDialogBuilder(requireContext(), R.style.HudDialogTheme_Danger)
            .setTitle("确认融解")
            .setMessage("融解后该 pledge 会从机库移除，并转换为 RSI Store Credit。该操作通常不可逆，请确认物品 ID：${row.id}")
            .setView(hudDialogForm(passwordInput))
            .setNegativeButton("取消", null)
            .setPositiveButton("确认融解") { _, _ ->
                val password = passwordInput.text.toString()
                if (password.isBlank()) {
                    toast("请输入 RSI 当前密码")
                    return@setPositiveButton
                }
                performInventoryAction("融解", row) { client.reclaimPledge(row.id, password) }
            }
            .show()
    }

    private fun showGiftDialog(row: InventoryRow) {
        track("open_gift")
        val form = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
            dividerDrawable = context.getDrawable(R.drawable.hud_dialog_field_gap)
        }
        val nameInput = EditText(requireContext()).hudDialogField().apply {
            hint = "目标称呼"
            setText("SCMobiGlas 用户")
            setSingleLine(true)
        }
        val emailInput = EditText(requireContext()).hudDialogField().apply {
            hint = "目标邮箱"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            setSingleLine(true)
        }
        val passwordInput = passwordInput()
        form.addView(nameInput)
        form.addView(emailInput)
        form.addView(passwordInput)

        MaterialAlertDialogBuilder(requireContext(), R.style.HudDialogTheme_Danger)
            .setTitle("确认赠送")
            .setMessage("赠送后收件人领取即不可撤回。请确认目标邮箱和物品 ID：${row.id}")
            .setView(hudDialogForm(form))
            .setNegativeButton("取消", null)
            .setPositiveButton("确认赠送") { _, _ ->
                val name = nameInput.text.toString().ifBlank { "SCMobiGlas 用户" }
                val email = emailInput.text.toString().trim()
                val password = passwordInput.text.toString()
                if (email.isBlank() || password.isBlank()) {
                    toast("请输入目标邮箱和 RSI 当前密码")
                    return@setPositiveButton
                }
                performInventoryAction("赠送", row) { client.giftPledge(row.id, password, email, name) }
            }
            .show()
    }

    private fun showCancelGiftDialog(row: InventoryRow) {
        track("open_cancel_gift")
        MaterialAlertDialogBuilder(requireContext(), R.style.HudDialogTheme_Danger)
            .setTitle("撤回未领取礼物")
            .setMessage("仅未被领取的礼物可以撤回。确认撤回物品 ID：${row.id}？")
            .setNegativeButton("取消", null)
            .setPositiveButton("确认撤回") { _, _ ->
                performInventoryAction("撤回礼物", row) { client.cancelGift(row.id) }
            }
            .show()
    }

    /** One explicit submission; an unconfirmed result is never retried, only refreshed. */
    private fun performInventoryAction(
        label: String,
        row: InventoryRow,
        action: () -> RsiAccountActionResult,
    ) {
        tvStatus.text = "正在执行 $label ..."
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { action() } }
            result.onSuccess { actionResult ->
                val outcome = if (actionResult.success) "成功" else "失败：${actionResult.message}"
                withContext(Dispatchers.IO) { actionLog.append(label, row.display.title, row.id, outcome) }
                if (actionResult.success) {
                    toast("$label 成功")
                    fetchInventory(forceRefresh = true)
                } else {
                    tvStatus.text = "$label 失败"
                    showError("$label 失败：${actionResult.message}")
                }
            }.onFailure { error ->
                Log.e(TAG, "$label fail", error)
                withContext(Dispatchers.IO) {
                    actionLog.append(label, row.display.title, row.id, "结果未确认：${error.javaClass.simpleName}")
                }
                tvStatus.text = "$label 结果未确认"
                showError("$label 结果未确认，请先同步机库核对，避免重复提交")
            }
        }
    }

    private fun passwordInput(): EditText = EditText(requireContext()).hudDialogField().apply {
        hint = "RSI 当前密码"
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        setSingleLine(true)
    }

    private fun loadSession(): RsiSession = RsiSession(
        token = prefs.getString(KEY_TOKEN, "").orEmpty(),
        device = prefs.getString(KEY_DEVICE, "").orEmpty(),
        accountAuth = prefs.getString(KEY_AUTH, "").orEmpty(),
        upgradeContext = prefs.getString(KEY_UPGRADE_CONTEXT, "").orEmpty(),
    )

    private fun cachedUsername(): String = prefs.getString(KEY_USERNAME, "").orEmpty()

    private fun loadCachedItems(): List<InventoryItem> = InventorySnapshotCache.read(prefs).orEmpty()

    private fun readTerms(context: Context, file: String): JSONObject = runCatching {
        context.assets.open(file).bufferedReader().use { JSONObject(it.readText()) }
    }.getOrElse { JSONObject() }

    private fun JSONObject.dictionary(name: String): Map<String, String> {
        val values = optJSONObject(name) ?: return emptyMap()
        return values.keys().asSequence().mapNotNull { key ->
            values.optString(key).takeIf { it.isNotBlank() }?.let { key to it }
        }.toMap()
    }

    private fun loadShipPrices(context: Context, shipAliases: Map<String, String>): List<InventoryShipPrice> = runCatching {
        val root = readTerms(context, "shipfit/rsi_ship_prices.json")
        val ships = root.optJSONArray("ships") ?: return@runCatching emptyList()
        val out = ArrayList<InventoryShipPrice>()
        for (i in 0 until ships.length()) {
            val ship = ships.optJSONObject(i) ?: continue
            val name = ship.optString("name")
            val price = ship.optInt("sale_price_cents", 0)
            val id = ship.optInt("id").takeIf { it > 0 }
            if (name.isNotBlank() && price > 0) out += InventoryShipPrice(id, name, price)
        }
        InventoryShipPriceAliases.expand(out, shipAliases)
    }.getOrDefault(emptyList())

    private fun saveCachedItems(items: List<InventoryItem>, syncTime: String) {
        InventorySnapshotCache.write(prefs, InventoryCacheCodec.encodeItems(items), syncTime)
    }

    private fun saveSession(username: String, session: RsiSession) {
        prefs.edit()
            .putString(KEY_USERNAME, username)
            .putString(KEY_TOKEN, session.token)
            .putString(KEY_DEVICE, session.device)
            .putString(KEY_AUTH, session.accountAuth)
            .putString(KEY_UPGRADE_CONTEXT, session.upgradeContext)
            .apply()
    }

    private fun formatDateTime(date: Date): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(date)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun track(feature: String) {
        AnalyticsTracker.get(requireContext()).trackFeatureClick("inventory", feature)
    }

    private fun toast(message: String) {
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroyView() {
        fetchJob?.cancel()
        rowJob?.cancel()
        pendingItems = null
        allRows = emptyList()
        super.onDestroyView()
    }

    companion object {
        private const val MAX_PAGES = 30
        private const val TAG = "InventoryFragment"
        private const val PREFS = "inventory"
        private const val KEY_USERNAME = "inventoryUsername"
        private const val KEY_TOKEN = "inventoryRsiToken"
        private const val KEY_DEVICE = "inventoryRsiDevice"
        private const val KEY_AUTH = "inventoryRsiAccountAuth"
        private const val KEY_UPGRADE_CONTEXT = "inventoryRsiUpgradeContext"
        private const val KEY_ACTION_LOG = "inventoryActionLog"
    }
}
