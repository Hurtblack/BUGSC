package com.euedrc.bugsc.warehouse

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.euedrc.bugsc.R
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.data.AppServices
import com.euedrc.bugsc.data.WarehouseInventoryItem
import com.euedrc.bugsc.data.WarehouseLocation
import com.euedrc.bugsc.data.WarehouseSpace
import com.euedrc.bugsc.navigateToLoginGated
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import kotlin.math.ceil

class WarehouseFragment : Fragment() {
    private val warehouse get() = AppServices.warehouse
    private lateinit var spaceSpinner: AutoCompleteTextView
    private lateinit var searchInput: EditText
    private lateinit var status: TextView
    private lateinit var total: TextView
    private lateinit var location: TextView
    private lateinit var items: LinearLayout
    private lateinit var pagination: LinearLayout
    private lateinit var pageText: TextView
    private lateinit var previous: Button
    private lateinit var next: Button
    private lateinit var stockIn: View
    private lateinit var createSpace: View
    private var spaces: List<WarehouseSpace> = emptyList()
    private var activeSpace: WarehouseSpace? = null
    private var currentPage = 1
    private var totalCount = 0L
    private var loading = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View =
        inflater.inflate(R.layout.fragment_warehouse, container, false)

    override fun onViewCreated(view: View, state: Bundle?) {
        super.onViewCreated(view, state)
        spaceSpinner = view.findViewById(R.id.spinner_warehouse_space)
        searchInput = view.findViewById(R.id.et_warehouse_search)
        status = view.findViewById(R.id.tv_warehouse_status)
        total = view.findViewById(R.id.tv_warehouse_total)
        location = view.findViewById(R.id.tv_warehouse_location)
        items = view.findViewById(R.id.container_warehouse_items)
        pagination = view.findViewById(R.id.container_warehouse_pagination)
        pageText = view.findViewById(R.id.tv_warehouse_page)
        previous = view.findViewById(R.id.btn_warehouse_prev)
        next = view.findViewById(R.id.btn_warehouse_next)
        stockIn = view.findViewById(R.id.btn_warehouse_stock_in)
        createSpace = view.findViewById(R.id.btn_warehouse_create_space)

        parentFragmentManager.setFragmentResultListener(
            WarehouseCreateSheet.RESULT_KEY,
            viewLifecycleOwner,
        ) { _, _ -> loadSpaces() }
        parentFragmentManager.setFragmentResultListener(
            WarehouseStockInSheet.RESULT_KEY,
            viewLifecycleOwner,
        ) { _, _ -> reload() }
        parentFragmentManager.setFragmentResultListener(
            WarehouseItemActionSheet.RESULT_KEY,
            viewLifecycleOwner,
        ) { _, _ -> reload() }

        if (!warehouse.isAvailable) {
            showDisabled(view)
            return
        }
        if (!AppServices.auth.isLoggedIn()) {
            navigateToLoginGated(R.id.ScmLoginFragment, R.id.WarehouseFragment)
            return
        }

        view.findViewById<Button>(R.id.btn_warehouse_search).setOnClickListener { reload() }
        searchInput.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) { reload(); true } else false
        }
        previous.setOnClickListener { if (currentPage > 1) { currentPage--; loadInventory() } }
        next.setOnClickListener { if (currentPage < pageCount()) { currentPage++; loadInventory() } }
        stockIn.setOnClickListener {
            track("stock_in_open")
            WarehouseStockInSheet.newInstance(selectedSpace()?.id).show(parentFragmentManager, "warehouse_stock_in")
        }
        createSpace.setOnClickListener {
            track("create_space_open")
            WarehouseCreateSheet().show(parentFragmentManager, "warehouse_create")
        }
        view.findViewById<View>(R.id.btn_warehouse_starmap).setOnClickListener { openStarMap() }
        loadSpaces()
    }

    private fun showDisabled(root: View) {
        status.text = "当前构建未启用 SCM 仓储，请使用 full 版本。"
        total.text = "DISABLED"
        listOf(
            R.id.spinner_warehouse_space,
            R.id.et_warehouse_search,
            R.id.btn_warehouse_search,
            R.id.btn_warehouse_stock_in,
            R.id.btn_warehouse_create_space,
        ).forEach { root.findViewById<View>(it).isEnabled = false }
    }

    private fun loadSpaces() {
        status.text = "正在读取仓库空间…"
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { warehouse.spaces() } }
            result.onSuccess { loaded ->
                spaces = loaded
                stockIn.isEnabled = spaces.isNotEmpty()
                stockIn.alpha = if (spaces.isNotEmpty()) 1f else 0.48f
                bindSpaces()
                if (spaces.isEmpty()) {
                    status.text = "还没有个人仓库空间，可点击“创建仓库”选择 SCM 地点。"
                }
                loadInventory()
            }.onFailure(::showError)
        }
    }

    private fun bindSpaces() {
        val options = listOf(PageSpaceOption(null)) + spaces.map(::PageSpaceOption)
        spaceSpinner.setAdapter(ArrayAdapter(requireContext(), R.layout.item_warehouse_location_dropdown, options))
        selectSpace(options.first())
        spaceSpinner.setOnItemClickListener { parent, _, position, _ ->
            selectSpace(parent.getItemAtPosition(position) as PageSpaceOption)
            reload()
        }
    }

    private fun selectSpace(option: PageSpaceOption) {
        activeSpace = option.space
        spaceSpinner.setText(option.label, false)
        location.text = activeSpace?.location?.let(::locationLabel) ?: "全部地点 // SCM 星图统一地点数据"
    }

    private fun reload() {
        currentPage = 1
        loadInventory()
    }

    private fun loadInventory() {
        if (loading) return
        loading = true
        status.visibility = View.VISIBLE
        status.text = "正在读取第 ${currentPage} 页…"
        items.removeAllViews()
        val selectedId = selectedSpace()?.id
        val keyword = searchInput.text.toString().trim()
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { warehouse.inventory(currentPage, PAGE_SIZE, selectedId, keyword) }
            }
            loading = false
            result.onSuccess { page ->
                totalCount = page.total
                total.text = "${NumberFormat.getIntegerInstance().format(totalCount)} ITEMS"
                status.visibility = if (page.items.isEmpty()) View.VISIBLE else View.GONE
                status.text = if (spaces.isEmpty()) {
                    "还没有个人仓库空间，可点击“创建仓库”选择 SCM 地点。"
                } else if (keyword.isBlank()) "这个仓库目前没有物品" else "没有匹配“$keyword”的库存"
                page.items.forEach { items.addView(itemCard(it)) }
                updatePagination()
            }.onFailure(::showError)
        }
    }

    private fun itemCard(item: WarehouseInventoryItem): View {
        val card = layoutInflater.inflate(R.layout.item_warehouse_inventory, items, false)
        WarehouseItemPresentation.bindThumbnail(
            this,
            card.findViewById(R.id.iv_warehouse_item_thumb),
            item.thumbnailUrl,
            glyphPaddingDp = 16,
        )
        card.findViewById<TextView>(R.id.tv_warehouse_item_name).text =
            WarehouseItemPresentation.displayName(item)
        val available = WarehouseItemPresentation.available(item)
        card.findViewById<TextView>(R.id.tv_warehouse_item_quantity).text =
            if (item.reservedQuantity > 0) {
                "×${number(item.quantity)}  ·  可用 ${number(available)}"
            } else {
                "×${number(item.quantity)}"
            }
        card.findViewById<TextView>(R.id.tv_warehouse_item_location).text = placeLabel(item)
        card.findViewById<TextView>(R.id.tv_warehouse_item_quality).apply {
            val quality = WarehouseItemPresentation.quality(item.qualityData)
            text = quality?.let { "品质 $it" }
            visibility = if (quality == null) View.GONE else View.VISIBLE
        }
        card.setOnClickListener {
            track("item_detail_open")
            WarehouseItemDetailSheet.newInstance(item).show(parentFragmentManager, "warehouse_item_detail")
        }
        return card
    }

    private fun placeLabel(item: WarehouseInventoryItem): String {
        val place = item.location?.let(::locationLabel)
            ?: listOf(
                item.spaceName.takeIf(String::isNotBlank),
                spaces.firstOrNull { it.id == item.spaceId }?.let(::spaceLabel),
            ).filterNotNull().firstOrNull().orEmpty()
        return if (place.isBlank()) "地点未记录" else "⌖ $place"
    }

    private fun openStarMap() {
        track("open_starmap")
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(getString(R.string.scm_starmap_url)))) }
            .onFailure { Toast.makeText(context, "无法打开星图", Toast.LENGTH_SHORT).show() }
    }

    private fun selectedSpace(): WarehouseSpace? = activeSpace
    private fun spaceLabel(space: WarehouseSpace): String {
        val place = space.location?.fullPath.orEmpty().ifBlank { space.location?.name.orEmpty() }
        return if (place.isBlank()) space.name else "${space.name} · $place"
    }
    private fun locationLabel(value: WarehouseLocation) = WarehouseItemPresentation.locationLabel(value)

    private fun updatePagination() {
        val pages = pageCount()
        pagination.visibility = if (pages > 1) View.VISIBLE else View.GONE
        pageText.text = "$currentPage / $pages"
        previous.isEnabled = currentPage > 1
        next.isEnabled = currentPage < pages
    }
    private fun pageCount() = ceil(totalCount.toDouble() / PAGE_SIZE).toInt().coerceAtLeast(1)
    private fun number(value: Long) = WarehouseItemPresentation.number(value)
    private fun showError(error: Throwable) {
        loading = false
        status.visibility = View.VISIBLE
        status.text = "仓储读取失败：${error.message ?: "未知错误"}\n点击筛选可重试"
        pagination.visibility = View.GONE
    }
    private fun track(feature: String) = AnalyticsTracker.get(requireContext()).trackFeatureClick("warehouse", feature)

    private companion object { const val PAGE_SIZE = 20 }
}

private data class PageSpaceOption(val space: WarehouseSpace?) {
    val label: String = space?.name ?: "全部仓库"

    override fun toString(): String = label
}
