package com.euedrc.bugsc.shipfit

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.google.android.material.chip.Chip
import com.euedrc.bugsc.R
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.data.OnlineQueryResult
import com.euedrc.bugsc.data.userMessageOrNull
import com.euedrc.bugsc.data.ShipDataSource
import com.euedrc.bugsc.data.ShipEquipmentSummary
import com.euedrc.bugsc.data.ShipFlightAxis
import com.euedrc.bugsc.data.ShipRecord
import com.euedrc.bugsc.databinding.FragmentShipFitBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class ShipFitFragment : Fragment() {
    companion object {
        const val ARG_LOCAL_SHIP_ID = "localShipId"
        private const val TAG = "ShipFitFragment"
    }

    private var _binding: FragmentShipFitBinding? = null
    private val binding get() = _binding!!
    private var loadoutEntryScroll: Int? = null
    private var currentShip: ShipRecord? = null
    private lateinit var queryRepository: ShipQueryRepository
    private var lookupJob: Job? = null
    private var suppressSuggestions = false
    private var matches = emptyList<ShipQuerySuggestion>()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentShipFitBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        loadData()
        binding.btnLoadout.setOnClickListener { openLoadout("open_loadout") }
        binding.rowFactoryLoadout.setOnClickListener { openLoadout("open_loadout_summary") }
        binding.btnOfficialUrl.setOnClickListener {
            val url = currentShip?.identity?.officialUrl ?: return@setOnClickListener
            track("open_official_url")
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    /** 打开配装页；保留原导航参数与滚动位置恢复。 */
    private fun openLoadout(feature: String) {
        val ship = currentShip ?: return
        loadoutEntryScroll = binding.shipFitScroll.scrollY
        track(feature)
        val bundle = Bundle().apply { putString("shipId", ship.identity.id) }
        findNavController().navigate(R.id.action_ShipFitFragment_to_ShipLoadoutFragment, bundle)
    }

    private fun loadData() {
        binding.searchOnline.setOnClickListener { searchOnline(binding.etShipId.text.toString()) }
        binding.refreshShip.setOnClickListener { currentShip?.let(::refreshShip) }
        listOf("600i", "Polaris", "MOLE").forEach { query ->
            binding.shipExampleChips.addView(Chip(requireContext()).apply {
                text = query
                styleExampleChip()
                setOnClickListener {
                    binding.etShipId.requestFocus()
                    binding.etShipId.setText(query)
                    binding.etShipId.setSelection(query.length)
                }
            })
        }
        binding.etShipId.isEnabled = false
        binding.tvShipCard.text = "正在加载本地飞船资料…"
        binding.etShipId.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (!suppressSuggestions && ::queryRepository.isInitialized) showLocalMatches(s.toString())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        binding.etShipId.setOnEditorActionListener { _, actionId, event ->
            val submit = actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_UP)
            if (submit) {
                hideKeyboard()
                matches.singleOrNull()?.takeIf { it.onlineId == null }?.let { openLocal(it.id) }
            }
            submit
        }
        val appContext = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val repository = try {
                withContext(Dispatchers.IO) { ShipQueryRepositoryProvider.get(appContext) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (_binding != null) binding.tvShipCard.text = "飞船资料加载失败，请稍后重试"
                return@launch
            }
            if (_binding == null) return@launch
            queryRepository = repository
            binding.etShipId.isEnabled = true
            val previous = currentShip
            val localId = arguments?.getString(ARG_LOCAL_SHIP_ID)
            when {
                previous != null -> {
                    selectShip(previous)
                    loadoutEntryScroll?.let { y -> binding.shipFitScroll.doOnNextLayout { it.scrollTo(0, y) } }
                    loadoutEntryScroll = null
                }
                localId != null -> {
                    openLocal(localId)
                }
                else -> {
                    showLocalMatches(binding.etShipId.text.toString())
                }
            }
        }
    }

    private fun hideKeyboard() {
        WindowCompat.getInsetsController(requireActivity().window, binding.etShipId)
            .hide(WindowInsetsCompat.Type.ime())
    }

    private fun showLocalMatches(input: String) {
        lookupJob?.cancel()
        currentShip = null
        binding.shipDetailContent.isVisible = false
        binding.shipActionBar.isVisible = false
        binding.shipSearchExamples.isVisible = input.isBlank()
        binding.searchOnline.isVisible = input.isNotBlank() && queryRepository.onlineEnabled
        binding.searchOnline.text = "在线搜索「${input.trim()}」"
        binding.searchOnline.isEnabled = true
        showMatches(queryRepository.suggestions(input))
        status(if (input.isNotBlank() && matches.isEmpty()) "本地未找到匹配型号" else "")
    }

    private fun showMatches(rows: List<ShipQuerySuggestion>) {
        matches = rows
        binding.shipMatches.removeAllViews()
        for (row in rows) {
            binding.shipMatches.addView(Chip(requireContext()).apply {
                text = row.label
                styleExampleChip()
                setOnClickListener {
                    hideKeyboard()
                    if (row.onlineId == null) openLocal(row.id)
                    else runLookup { fetchDetail(row.id, row) }
                }
            })
        }
        binding.shipMatches.isVisible = rows.isNotEmpty()
    }

    private fun openLocal(id: String) {
        lookupJob?.cancel()
        lookupJob = viewLifecycleOwner.lifecycleScope.launch {
            val record = withContext(Dispatchers.IO) { queryRepository.openLocal(id) }
            if (record == null) status("本地未找到所选飞船") else selectShip(record)
        }
    }

    private fun status(message: String) {
        binding.tvShipCard.text = message
        binding.tvShipCard.isVisible = message.isNotBlank()
    }

    private fun runLookup(action: suspend () -> Unit) {
        lookupJob?.cancel()
        hideKeyboard()
        lookupJob = viewLifecycleOwner.lifecycleScope.launch {
            binding.searchOnline.isEnabled = false
            binding.refreshShip.isEnabled = false
            status("正在查询在线资料…")
            try {
                action()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                status(OnlineQueryResult.Unavailable.userMessageOrNull().orEmpty())
            } finally {
                if (isActive && _binding != null) {
                    binding.searchOnline.isEnabled = true
                    binding.refreshShip.isEnabled = true
                }
            }
        }
    }

    private fun refreshShip(ship: ShipRecord) {
        if (queryRepository.isRecent(ship)) {
            toast("刚刚已更新")
        } else if (ship.source == ShipDataSource.ONLINE || ship.source == ShipDataSource.CACHED_ONLINE) {
            runLookup { fetchDetail(ship.identity.id) }
        } else {
            searchOnline(ship.identity.name, ship)
        }
    }

    private fun searchOnline(query: String, selected: ShipRecord? = null) = runLookup {
        when (val result = withContext(Dispatchers.IO) { queryRepository.searchOnline(query) }) {
            is OnlineQueryResult.Success -> {
                val rows = result.value
                val exact = selected?.let { ship -> rows.singleOrNull {
                    it.id.equals(ship.identity.id, true) || it.lookupQuery.equals(ship.identity.name, true)
                } }
                when {
                    exact != null -> fetchDetail(exact.id, exact)
                    rows.isEmpty() -> status("在线目录未找到匹配型号")
                    else -> {
                        showMatches(rows)
                        status("在线搜索结果 · 请选择具体型号")
                        binding.shipFitScroll.smoothScrollTo(0, 0)
                    }
                }
            }
            else -> status(result.userMessageOrNull() ?: "在线目录未找到匹配型号")
        }
    }

    private suspend fun fetchDetail(id: String, suggestion: ShipQuerySuggestion? = null) {
        when (val result = withContext(Dispatchers.IO) { queryRepository.onlineDetail(id) }) {
            is OnlineQueryResult.Success -> selectShip(result.value)
            else -> {
                if (currentShip == null && suggestion != null) {
                    withContext(Dispatchers.IO) { queryRepository.offlineDetail(suggestion) }?.let(::selectShip)
                }
                status(result.userMessageOrNull() ?: "在线目录没有此型号的详情")
            }
        }
    }

    private fun selectShip(ship: ShipRecord) {
        track(if (ship.source == ShipDataSource.ONLINE) "select_online_ship" else "select_ship")
        currentShip = ship
        val displayName = ship.identity.nameCn?.let { "$it (${ship.identity.name})" } ?: ship.identity.name
        suppressSuggestions = true
        binding.etShipId.setText(displayName)
        suppressSuggestions = false
        showMatches(emptyList())
        binding.searchOnline.isVisible = false
        binding.shipSearchExamples.isVisible = false
        renderShipCard(ship)
        binding.shipActionBar.isVisible = true
        binding.btnLoadout.visibility = View.VISIBLE
        binding.btnOfficialUrl.visibility = if (ship.identity.officialUrl != null) View.VISIBLE else View.GONE
    }

    private fun renderShipCard(record: ShipRecord) {
        val ship = record.toShipCard()
        val displaySlots = ship.slots
        val typeCounts = summarizeShipTypes(displaySlots)
        val sizeSummary = summarizeTypeSizes(displaySlots)
        binding.tvShipCard.visibility = View.GONE
        binding.shipDetailContent.visibility = View.VISIBLE
        binding.tvShipName.text = ship.zhName ?: ship.name
        binding.tvShipNameEn.text = ship.name.takeIf { ship.zhName != null }.orEmpty()
        binding.tvShipNameEn.visibility = if (ship.zhName != null) View.VISIBLE else View.GONE
        binding.tvShipMeta.text = listOfNotNull(record.identity.role, record.identity.manufacturer).joinToString(" · ")
        binding.tvShipMeta.isVisible = binding.tvShipMeta.text.isNotBlank()
        applySourcePill(record)
        val online = record.source in listOf(ShipDataSource.ONLINE, ShipDataSource.CACHED_ONLINE)
        binding.refreshShip.isEnabled = true
        binding.refreshShip.isVisible = queryRepository.onlineEnabled
        binding.refreshShip.text = if (online) "刷新" else "查询在线资料"
        val time = record.onlineFetchedAtMillis?.let {
            java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
                .format(java.util.Date(it))
        }
        binding.onlineStatus.text = listOfNotNull(time?.let { "上次在线查询 $it" },
            "部分资料由本地补全".takeIf { record.localSupplemented }).joinToString(" · ")
        binding.onlineStatus.isVisible = binding.onlineStatus.text.isNotBlank()
        binding.tvShipVersion.text = record.gameVersion.orEmpty()
        binding.tvShipVersion.isVisible = !record.gameVersion.isNullOrBlank()

        val metricPrice = record.commerce?.storePriceCents?.let(::formatUsdPrice)
        val metricCargo = ship.cargo
        val metricScm = record.flight?.scmSpeed?.let { "${numberText(it)} m/s" }
        val metricHp = record.durability?.bodyHp?.let(::formatCompactNumber)
        binding.tvMetricPrice.text = metricPrice.orEmpty()
        binding.tvMetricCargo.text = metricCargo.orEmpty()
        binding.tvMetricScm.text = metricScm.orEmpty()
        binding.tvMetricHp.text = metricHp.orEmpty()
        binding.metricPrice.isVisible = metricPrice != null
        binding.metricCargo.isVisible = metricCargo != null
        binding.metricScm.isVisible = metricScm != null
        binding.metricHp.isVisible = metricHp != null
        binding.metricDividerPrice.isVisible = metricPrice != null && metricCargo != null
        binding.metricDividerCargo.isVisible =
            (metricPrice != null || metricCargo != null) && (metricScm != null || metricHp != null)
        binding.metricDividerScm.isVisible = metricScm != null && metricHp != null
        binding.metricsPanel.isVisible = listOf(metricPrice, metricCargo, metricScm, metricHp).any { it != null }

        val commerceRows = buildList {
            if (online || record.commerce?.storePriceCents != null) {
                add(ShipRow("官网价", record.commerce?.storePriceCents?.let(::formatUsdPrice) ?: "暂无数据"))
            }
            record.commerce?.let { commerce ->
                commerce.currentWarbondPriceCents?.let { add(ShipRow("当前 WB", formatUsdPrice(it), numeric = true)) }
                    ?: if (record.source == ShipDataSource.ONLINE || record.source == ShipDataSource.CACHED_ONLINE) {
                        add(ShipRow("当前 WB", "暂无数据"))
                    } else Unit
                commerce.historicalWarbondPriceCents?.let { add(ShipRow("历史 WB", formatUsdPrice(it), numeric = true)) }
                commerce.ccuPriceCents?.let { add(ShipRow("CCU 价", formatUsdPrice(it), numeric = true)) }
                commerce.ccuPurchasable?.let { add(ShipRow("CCU", if (it) "可购买" else "不可购买")) }
                commerce.uecPurchasable?.let {
                    add(ShipRow("游戏内购买", if (it) commerce.uecPrice?.let(::formatUec) ?: "可购买" else "不可购买"))
                }
                commerce.rentable?.let {
                    add(ShipRow("租赁", if (it) commerce.rentalPrice?.let(::formatUec) ?: "可租赁" else "不可租赁"))
                }
                commerce.delivered?.let { add(ShipRow("交付状态", if (it) "已交付" else "未交付")) }
                if (commerce.uecPurchaseLocations.isNotEmpty()) add(ShipRow("购买地点", commerce.uecPurchaseLocations.joinToString("、")))
                if (commerce.rentalLocations.isNotEmpty()) add(ShipRow("租赁地点", commerce.rentalLocations.joinToString("、")))
            }
        }
        setSectionRows(binding.sectionCommerce, binding.rowsCommerce, commerceRows)

        val durabilityRows = buildList {
            record.durability?.let { d ->
                d.bodyHp?.let { add(ShipRow("船体 HP", formatWholeNumber(it), numeric = true)) }
                d.armorHp?.let { add(ShipRow("装甲 HP", formatWholeNumber(it), numeric = true)) }
                d.hydrogenFuelScu?.let { add(ShipRow("氢燃料", "${numberText(it)} SCU", numeric = true)) }
                d.quantumFuelScu?.let { add(ShipRow("量子燃料", "${numberText(it)} SCU", numeric = true)) }
            }
        }
        setSectionRows(binding.sectionDurability, binding.rowsDurability, durabilityRows)

        val insuranceRows = buildList {
            record.insurance?.manufacturerClaimTimeSeconds?.let { add(ShipRow("原厂索赔时间", durationText(it), numeric = true)) }
            record.insurance?.manufacturerClaimCostUec?.let { add(ShipRow("原厂索赔费用", formatUec(it), numeric = true)) }
            record.insurance?.insuredClaimTimeSeconds?.let { add(ShipRow("保险索赔时间", durationText(it), numeric = true)) }
        }
        setSectionRows(binding.sectionInsurance, binding.rowsInsurance, insuranceRows)

        renderFlightSection(record)

        val protectionRows = buildList {
            record.protection?.let { protection ->
                protection.armorLayer.takeIf { it.isNotEmpty() }
                    ?.let { add(ShipRow("装甲层", percentageMapText(it))) }
                protection.body.takeIf { it.isNotEmpty() }
                    ?.let { add(ShipRow("机身防护", percentageMapText(it))) }
                protection.signalMultipliers.takeIf { it.isNotEmpty() }
                    ?.let { add(ShipRow("信号倍率", percentageMapText(it))) }
            }
            record.crossSection?.let { cross ->
                listOfNotNull(cross.x, cross.y, cross.z).takeIf { it.size == 3 }
                    ?.let { values -> add(ShipRow("横截面信号", values.joinToString(" × ", postfix = cross.mode?.let { " · $it" }.orEmpty()) { formatCompactNumber(it) }, numeric = true)) }
            }
        }
        setSectionRows(binding.sectionProtection, binding.rowsProtection, protectionRows)

        val combatRows = buildList {
            record.combat?.missileTotalDamage?.let { add(ShipRow("导弹总伤害", formatCompactNumber(it), numeric = true)) }
            record.combat?.pdcDps?.let { add(ShipRow("PDC DPS", formatCompactNumber(it), numeric = true)) }
            record.combat?.weaponCapacitor?.let { add(ShipRow("武器电容", formatCompactNumber(it), numeric = true)) }
        }
        setSectionRows(binding.sectionCombat, binding.rowsCombat, combatRows)

        val componentRows = if (record.equipmentSummary.isNotEmpty()) {
            record.equipmentSummary.sortedWith(compareBy<ShipEquipmentSummary> { equipmentOrder(it) }.thenBy { it.name })
                .map { equipment -> ShipRow(equipmentLabel(equipment), equipmentName(equipment)) }
        } else {
            buildList {
                listOf(
                    "电源" to "power_plant", "冷却" to "cooler", "护盾" to "shield_generator",
                    "量子" to "quantum_drive", "雷达" to "radar", "武器" to "weapon_gun",
                    "导弹架" to "missile_rack", "炮塔" to "turret",
                ).forEach { (label, type) ->
                    typeLabel(typeCounts, sizeSummary, type).takeUnless { it == "—" }?.let { add(ShipRow(label, it, numeric = true)) }
                }
            }
        }
        setSectionRows(binding.sectionComponents, binding.rowsComponents, componentRows)

        val basicRows = buildList {
            record.identity.manufacturer?.let { add(ShipRow("制造商", it)) }
            record.identity.role?.let { add(ShipRow("定位", it)) }
            ship.size?.let { add(ShipRow("尺寸", it, numeric = true)) }
            ship.crew?.let { add(ShipRow("乘员", it)) }
            add(ShipRow("数据来源", sourceLabel(record)))
        }
        setSectionRows(binding.sectionBasic, binding.rowsBasic, basicRows)
        renderExtraRows(record)

        binding.ivShip.visibility = View.GONE
        binding.ivShip.setImageDrawable(null)
        binding.ivShip.tag = null
        binding.ivShip.contentDescription = "${binding.tvShipName.text}飞船图片"
        loadShipImage(ship.imageUrl, ship.backupImageUrl)
    }

    /** 详情行：单列键值，标签在左、取值在右。 */
    private fun setSectionRows(
        section: View,
        container: LinearLayout,
        rows: List<ShipRow>,
    ) {
        container.removeAllViews()
        section.visibility = if (rows.isEmpty()) View.GONE else View.VISIBLE
        rows.forEachIndexed { index, row ->
            if (index > 0) container.addView(horizontalDivider())
            container.addView(kvRow(row))
        }
    }

    /** 键值行：数值与测量用等宽字体，其余用正文字重。 */
    private fun kvRow(row: ShipRow): View = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(9), 0, dp(9))
        addView(TextView(context).apply {
            text = row.key
            setTextColor(colorOf(R.color.hud_text_2))
            textSize = 13f
        })
        addView(TextView(context).apply {
            text = row.value
            setTextColor(colorOf(R.color.hud_text_1))
            textSize = 14f
            gravity = Gravity.END
            if (row.numeric) {
                setTypeface(Typeface.MONOSPACE, Typeface.NORMAL)
            } else {
                setTypeface(typeface, Typeface.BOLD)
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(14)
            }
        })
    }

    /** 飞行性能：速度条加姿态轴；只有一组可比较速度时退回普通键值行。 */
    private fun renderFlightSection(record: ShipRecord) {
        val container = binding.rowsFlight
        container.removeAllViews()
        val flight = record.flight
        val speeds = buildList {
            flight?.scmSpeed?.let { add("SCM 巡航" to it) }
            flight?.navSpeed?.let { add("NAV 巡航" to it) }
            flight?.forwardBoost?.let { add("前进加力" to it) }
            flight?.reverseBoost?.let { add("后退加力" to it) }
        }
        val axisRows = buildList {
            flight?.pitch?.let(::axisText)?.takeIf(String::isNotBlank)?.let { add(ShipRow("俯仰", it, numeric = true)) }
            flight?.roll?.let(::axisText)?.takeIf(String::isNotBlank)?.let { add(ShipRow("滚转", it, numeric = true)) }
            flight?.yaw?.let(::axisText)?.takeIf(String::isNotBlank)?.let { add(ShipRow("偏航", it, numeric = true)) }
        }
        if (speeds.isEmpty() && axisRows.isEmpty()) {
            binding.sectionFlight.visibility = View.GONE
            return
        }
        binding.sectionFlight.visibility = View.VISIBLE
        val peak = speeds.maxOfOrNull { it.second } ?: 0.0
        val useBars = speeds.size >= 2 && peak > 0
        speeds.forEachIndexed { index, (label, value) ->
            if (index > 0) container.addView(horizontalDivider())
            container.addView(
                if (useBars) speedRow(label, value, peak)
                else kvRow(ShipRow(label, "${numberText(value)} m/s", numeric = true))
            )
        }
        axisRows.forEach { row ->
            container.addView(horizontalDivider())
            container.addView(kvRow(row))
        }
    }

    /** 速度条：以本船最快速度为满格，只表达同一艘船内的相对快慢。 */
    private fun speedRow(label: String, value: Double, peak: Double): View =
        LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(9))
            addView(LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(context).apply {
                    text = label
                    setTextColor(colorOf(R.color.hud_text_2))
                    textSize = 13f
                })
                addView(TextView(context).apply {
                    text = numberText(value)
                    setTextColor(colorOf(R.color.hud_text_1))
                    textSize = 15f
                    setTypeface(Typeface.MONOSPACE, Typeface.NORMAL)
                    gravity = Gravity.END
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
            })
            val percent = maxOf(5.0, value / peak * 100.0).toInt()
            addView(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progressDrawable = ContextCompat.getDrawable(context, R.drawable.hud_ui_slider_track)
                progressTintList = null
                progressBackgroundTintList = null
                progress = percent
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4)).apply {
                    topMargin = dp(6)
                }
            })
        }

    /** 原厂配装与借用载具：只展示数据源里真实存在的条目。 */
    private fun renderExtraRows(record: ShipRecord) {
        val defaults = record.loadout.defaultComponents
        val loans = record.commerce?.loanVehicles.orEmpty()
        binding.rowFactoryLoadout.isVisible = defaults.isNotEmpty()
        binding.tvFactoryLoadoutTag.text = "${defaults.size} 个组件"
        binding.rowLoanVehicle.isVisible = loans.isNotEmpty()
        binding.rowLoanVehicle.isClickable = false
        binding.rowLoanVehicle.isFocusable = false
        binding.tvLoanVehicleTag.text = "${loans.size} 架"
        binding.tvLoanVehicleDesc.text = loans.joinToString("、")
        binding.shipExtraDivider.isVisible = defaults.isNotEmpty() && loans.isNotEmpty()
        binding.shipExtraGroup.isVisible = defaults.isNotEmpty() || loans.isNotEmpty()
    }

    /** 数据来源标签：线上资料用青色，本地与缓存用中性色。 */
    private fun applySourcePill(record: ShipRecord) {
        val pill = binding.tvShipSource
        val online = record.source == ShipDataSource.ONLINE || record.source == ShipDataSource.CACHED_ONLINE
        pill.text = when (record.source) {
            ShipDataSource.ONLINE -> "线上资料"
            ShipDataSource.CACHED_ONLINE -> "缓存资料"
            ShipDataSource.LOCAL -> "本地数据"
            ShipDataSource.LOCAL_FALLBACK -> "本地快照"
        }
        pill.setBackgroundResource(if (online) R.drawable.hud_ui_pill_cyan else R.drawable.hud_pill_muted)
        pill.setTextColor(colorOf(if (online) R.color.hud_cyan_2 else R.color.hud_text_2))
    }

    /** 搜索示例筹码：与搜索框同一套面与描边。 */
    private fun Chip.styleExampleChip() {
        isClickable = true
        isCheckable = false
        chipBackgroundColor = ColorStateList.valueOf(colorOf(R.color.sc_panel2))
        chipStrokeColor = ColorStateList.valueOf(colorOf(R.color.sc_line2))
        chipStrokeWidth = dp(1).toFloat()
        setTextColor(colorOf(R.color.hud_text_1))
        textSize = 13f
        chipMinHeight = dp(30).toFloat()
    }

    private fun horizontalDivider(): View = View(requireContext()).apply {
        setBackgroundColor(colorOf(R.color.hud_line))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
    }

    private fun colorOf(res: Int): Int = ContextCompat.getColor(requireContext(), res)

    /** 详情行数据：标签、取值，以及是否按数据/测量使用等宽字体。 */
    private data class ShipRow(val key: String, val value: String, val numeric: Boolean = false)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun formatUsdPrice(cents: Long): String {
        val dollars = cents / 100
        val remainder = cents % 100
        val base = "$" + String.format(Locale.US, "%,d", dollars)
        return if (remainder == 0L) base else "$base.${remainder.toString().padStart(2, '0')}"
    }

    private fun formatUec(value: Long): String = String.format(Locale.US, "%,d aUEC", value)
    private fun durationText(seconds: Double): String = when {
        seconds >= 3_600 -> "${numberText(seconds / 3_600)} 小时"
        seconds >= 60 -> "${numberText(seconds / 60)} 分钟"
        else -> "${numberText(seconds)} 秒"
    }
    private fun numberText(value: Double): String = if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
    private fun formatWholeNumber(value: Double): String = String.format(Locale.US, "%,.0f", value)
    private fun formatCompactNumber(value: Double): String = when {
        value >= 1_000_000 -> String.format(Locale.US, "%.2fM", value / 1_000_000).trimEnd('0').trimEnd('.')
        value >= 1_000 -> String.format(Locale.US, "%.1fK", value / 1_000).trimEnd('0').trimEnd('.')
        else -> numberText(value)
    }
    private fun sourceLabel(record: ShipRecord): String = when (record.source) {
        ShipDataSource.ONLINE -> if (record.localSupplemented) "线上资料 / 本地补全" else "线上资料"
        ShipDataSource.CACHED_ONLINE -> if (record.localSupplemented) "缓存线上资料 / 本地补全" else "已缓存线上资料"
        ShipDataSource.LOCAL -> "本地数据"
        ShipDataSource.LOCAL_FALLBACK -> "本地快照 / 线上未命中"
    }

    private fun axisText(axis: ShipFlightAxis): String {
        val normal = axis.default?.let(::numberText)
        val boost = axis.boost?.let(::numberText)
        return when {
            normal != null && boost != null -> "$normal°/s（加力 $boost°/s）"
            normal != null -> "$normal°/s"
            boost != null -> "加力 $boost°/s"
            else -> ""
        }
    }

    private fun percentageMapText(values: Map<String, Double>): String = values.entries
        .sortedBy { protectionOrder(it.key) }
        .joinToString(" · ") { (key, value) -> "${protectionLabel(key)} ${percentText(value)}" }

    private fun percentText(value: Double): String {
        val percent = if (value in -1.0..1.0) value * 100 else value
        return "${numberText(percent)}%"
    }

    private fun protectionLabel(key: String): String = when (key.lowercase(Locale.ROOT)) {
        "physical" -> "物理"
        "energy" -> "能量"
        "distortion" -> "畸变"
        "component" -> "组件"
        "ir" -> "IR"
        "em" -> "EM"
        "cs" -> "CS"
        "rs" -> "RS"
        else -> key
    }

    private fun protectionOrder(key: String): Int = when (key.lowercase(Locale.ROOT)) {
        "physical" -> 0; "energy" -> 1; "distortion" -> 2; "component" -> 3
        "ir" -> 4; "em" -> 5; "cs" -> 6; "rs" -> 7; else -> 99
    }

    private fun equipmentLabel(item: ShipEquipmentSummary): String = buildString {
        append(equipmentCategory(item))
        item.size?.let { append(" · S$it") }
        if (item.count > 1) append(" ×${item.count}")
    }

    private fun equipmentName(item: ShipEquipmentSummary): String = item.nameCn
        ?.takeIf { !it.equals(item.name, ignoreCase = true) }
        ?.let { "$it / ${item.name}" }
        ?: item.name

    private fun equipmentCategory(item: ShipEquipmentSummary): String = when (item.itemType.lowercase(Locale.ROOT)) {
        "shield" -> "护盾"
        "cooler" -> "冷却"
        "powerplant" -> "电源"
        "quantumdrive", "jumpdrive" -> "量子驱动"
        "radar" -> "雷达"
        "missilerack" -> "导弹架"
        "missile" -> "导弹"
        "vehicleweapon", "weapon" -> "武器"
        "mount" -> "挂点"
        "countermeasurelauncher" -> "反制发射器"
        "noise", "decoy" -> "反制措施"
        "lifesupport" -> "生命维持"
        "selfdestruct" -> "自毁装置"
        else -> item.category
    }

    private fun equipmentOrder(item: ShipEquipmentSummary): Int = when (equipmentCategory(item)) {
        "护盾" -> 0; "冷却" -> 1; "电源" -> 2; "量子驱动" -> 3; "雷达" -> 4
        "武器" -> 5; "挂点" -> 6; "导弹架" -> 7; "导弹" -> 8; else -> 20
    }

    private fun loadShipImage(url: String?, backupUrl: String?) {
        if (url.isNullOrBlank()) return
        val candidates = listOfNotNull(url, backupUrl).distinct()
        binding.ivShip.tag = candidates.firstOrNull()
        binding.ivShip.visibility = View.VISIBLE
        viewLifecycleOwner.lifecycleScope.launch {
            var loaded = false
            for (candidate in candidates) {
                val bitmap = withContext(Dispatchers.IO) {
                    runCatching {
                        val imageUrl = URL(candidate)
                        val conn = imageUrl.openConnection() as HttpURLConnection
                        conn.connectTimeout = 10_000
                        conn.readTimeout = 10_000
                        conn.setRequestProperty("User-Agent", "Mozilla/5.0")
                        if (imageUrl.host.endsWith("robertsspaceindustries.com", ignoreCase = true)) {
                            conn.setRequestProperty("Referer", "https://robertsspaceindustries.com/")
                        }
                        val code = conn.responseCode
                        if (code !in 200..299) return@runCatching null
                        try {
                            BitmapFactory.decodeStream(conn.inputStream)
                        } finally {
                            conn.disconnect()
                        }
                    }.getOrNull()
                }
                if (binding.ivShip.tag == candidates.firstOrNull() && bitmap != null) {
                    binding.ivShip.setImageBitmap(bitmap)
                    loaded = true
                    break
                }
            }
            if (!loaded && binding.ivShip.tag == candidates.firstOrNull()) {
                binding.ivShip.visibility = View.GONE
            }
        }
    }

    private fun summarizeShipTypes(slots: List<ShipSlot>): Map<String, Int> {
        val out = mutableMapOf<String, Int>()
        slots.forEach { s ->
            s.types.mapNotNull { mapErkulTypeToUexType(it) }.distinct().forEach { t ->
                out[t] = (out[t] ?: 0) + 1
            }
        }
        return out
    }

    private fun summarizeTypeSizes(slots: List<ShipSlot>): Map<String, Map<Int, Int>> {
        val out = mutableMapOf<String, MutableMap<Int, Int>>()
        slots.forEach { s ->
            val size = s.maxSize ?: s.minSize ?: return@forEach
            s.types.mapNotNull { mapErkulTypeToUexType(it) }.distinct().forEach { t ->
                val sizes = out.getOrPut(t) { mutableMapOf() }
                sizes[size] = (sizes[size] ?: 0) + 1
            }
        }
        return out
    }

    private fun typeLabel(
        counts: Map<String, Int>,
        sizeSummary: Map<String, Map<Int, Int>>,
        type: String,
    ): String {
        val count = counts[type] ?: 0
        if (count <= 0) return "—"
        val sizes = sizeSummary[type].orEmpty()
        if (sizes.isEmpty()) return count.toString()
        val sizeText = sizes.entries.sortedBy { it.key }.joinToString("/") { "S${it.key}x${it.value}" }
        return "$count（$sizeText）"
    }

    private fun mapErkulTypeToUexType(t: String): String? = ShipFitDisplay.mapErkulTypeToUexType(t)

    private fun toast(msg: String) {
        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
    }

    private fun track(feature: String) {
        AnalyticsTracker.get(requireContext()).trackFeatureClick("ship_fit", feature)
    }

    override fun onDestroyView() {
        lookupJob?.cancel()
        super.onDestroyView()
        _binding = null
    }
}
