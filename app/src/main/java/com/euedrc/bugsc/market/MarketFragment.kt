package com.euedrc.bugsc.market

import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.annotation.StyleRes
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.widget.TextViewCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.euedrc.bugsc.ImageLoader
import com.euedrc.bugsc.R
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.data.AppServices
import com.euedrc.bugsc.requireScmLogin
import com.euedrc.bugsc.ui.ImagePreviewDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.util.Locale

class MarketFragment : Fragment() {

    private val marketOrders get() = AppServices.marketOrders

    private lateinit var tvTotal: TextView
    private lateinit var etSearch: EditText
    private lateinit var btnSearch: ImageView
    private lateinit var btnTabSell: TextView
    private lateinit var btnTabBuy: TextView
    private lateinit var tvLoading: TextView
    private lateinit var tvEmpty: TextView
    private lateinit var containerList: LinearLayout
    private lateinit var btnLoadMore: Button
    private lateinit var scrollView: ScrollView

    private var currentTab = TAB_SELL
    private var currentPage = 1
    private var totalCount = 0
    private var isLoading = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_market, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        tvTotal = view.findViewById(R.id.tv_total)
        etSearch = view.findViewById(R.id.et_search)
        btnSearch = view.findViewById(R.id.btn_search)
        btnTabSell = view.findViewById(R.id.btn_tab_sell)
        btnTabBuy = view.findViewById(R.id.btn_tab_buy)
        tvLoading = view.findViewById(R.id.tv_loading)
        tvEmpty = view.findViewById(R.id.tv_empty)
        containerList = view.findViewById(R.id.container_list)
        btnLoadMore = view.findViewById(R.id.btn_load_more)
        scrollView = view.findViewById(R.id.scroll_view)

        view.findViewById<View>(R.id.btn_market_create).setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("market", "create_order")
            requireScmLogin {
                findNavController().navigate(R.id.MarketOrderEditFragment)
            }
        }
        btnTabSell.setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("market", "tab_sell")
            switchTab(TAB_SELL)
        }
        btnTabBuy.setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("market", "tab_buy")
            switchTab(TAB_BUY)
        }
        btnSearch.setOnClickListener { doSearch() }
        etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) { doSearch(); true } else false
        }
        btnLoadMore.setOnClickListener { loadMore() }

        updateTabStyle()
        loadFirstPage()
    }

    private fun switchTab(tab: Int) {
        if (tab == currentTab) return
        currentTab = tab
        updateTabStyle()
        loadFirstPage()
    }

    private fun updateTabStyle() {
        val context = requireContext()
        val activeText = ContextCompat.getColor(context, R.color.sc_ink)
        val inactiveText = ContextCompat.getColor(context, R.color.hud_text_2)
        btnTabSell.setBackgroundResource(
            if (currentTab == TAB_SELL) R.drawable.hud_mkt_seg_on_bg else R.drawable.hud_mkt_seg_item_bg
        )
        btnTabSell.setTextColor(if (currentTab == TAB_SELL) activeText else inactiveText)
        btnTabBuy.setBackgroundResource(
            if (currentTab == TAB_BUY) R.drawable.hud_mkt_seg_on_bg else R.drawable.hud_mkt_seg_item_bg
        )
        btnTabBuy.setTextColor(if (currentTab == TAB_BUY) activeText else inactiveText)
    }

    private fun doSearch() {
        AnalyticsTracker.get(requireContext()).trackFeatureClick("market", "search")
        loadFirstPage()
    }

    private fun loadFirstPage() {
        currentPage = 1
        containerList.removeAllViews()
        showLoading()
        fetchPage()
    }

    private fun loadMore() {
        AnalyticsTracker.get(requireContext()).trackFeatureClick("market", "load_more")
        currentPage++
        btnLoadMore.text = "加载中…"
        btnLoadMore.isEnabled = false
        fetchPage()
    }

    private fun fetchPage() {
        if (isLoading) return
        isLoading = true
        val keyword = etSearch.text.toString().trim()
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { marketOrders.fetchPage(currentTab, currentPage, PAGE_SIZE, keyword) }
            }
            isLoading = false
            result.onSuccess { page ->
                totalCount = page.total
                tvTotal.text = "${totalCount} 个"
                if (currentPage == 1 && page.list.isEmpty()) {
                    showEmpty()
                } else {
                    showList()
                    page.list.forEach { order ->
                        if (containerList.childCount > 0) containerList.addView(buildDivider())
                        containerList.addView(buildOrderRow(order))
                    }
                    val loaded = containerList.childCount
                    btnLoadMore.visibility = if (loaded < totalCount) View.VISIBLE else View.GONE
                    btnLoadMore.text = "加载更多"
                    btnLoadMore.isEnabled = true
                }
            }.onFailure {
                if (currentPage == 1) showEmpty()
                Toast.makeText(context, "加载失败：${it.message}", Toast.LENGTH_SHORT).show()
                btnLoadMore.text = "加载更多"
                btnLoadMore.isEnabled = true
            }
        }
    }

    /** 订单行：缩略图 + 名称 + 单价 + 卖家地点 + 数量，等宽字体只用于价格与数量。 */
    private fun buildOrderRow(order: MarketOrder): View {
        val row = LinearLayout(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12.dp, 10.dp, 12.dp, 10.dp)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                AnalyticsTracker.get(requireContext()).trackFeatureClick("market", "order_detail")
                findNavController().navigate(
                    R.id.MarketDetailFragment,
                    bundleOf("orderNumber" to order.orderNumber),
                )
            }
        }

        val previewUrl = order.thumbnailUrlHd.ifBlank { order.thumbnailUrl }
        if (previewUrl.isNotBlank()) {
            val thumb = ImageView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(56.dp, 56.dp).apply { marginEnd = 12.dp }
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundResource(R.drawable.hud_ui_thumb_bg)
                clipToOutline = true
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    AnalyticsTracker.get(requireContext()).trackFeatureClick("market", "preview_image")
                    ImagePreviewDialog.show(this@MarketFragment, listOf(previewUrl))
                }
            }
            row.addView(thumb)
            ImageLoader.load(this, thumb, previewUrl)
        }

        val main = LinearLayout(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            orientation = LinearLayout.VERTICAL
        }

        main.addView(marketText(R.style.HudMarketName, order.itemName).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })

        val priceRow = LinearLayout(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        priceRow.addView(marketText(R.style.HudMarketPrice, "¤${formatPrice(order.unitPrice)}").apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        })
        priceRow.addView(marketText(R.style.HudMarketPriceUnit, "aUEC").apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = 5.dp }
        })
        main.addView(priceRow)

        val metaLine = buildList {
            add(order.nickname)
            if (order.locationName.isNotBlank()) add(order.locationName)
        }.joinToString(" · ")
        if (metaLine.isNotBlank()) {
            main.addView(marketText(R.style.HudMarketBy, metaLine).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = 1.dp }
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
        }

        row.addView(main)

        row.addView(marketText(R.style.HudMarketQty, "×${order.remainingQuantity}").apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = 8.dp }
        })
        return row
    }

    private fun buildDivider(): View = View(requireContext()).apply {
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            1.dp,
        )
        setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.hud_line))
    }

    private fun formatPrice(price: Double): String =
        NumberFormat.getNumberInstance(Locale.US).format(price.toLong())

    private fun marketText(@StyleRes style: Int, text: String): TextView = TextView(requireContext()).apply {
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        )
        TextViewCompat.setTextAppearance(this, style)
        this.text = text
    }

    private fun showLoading() {
        tvLoading.visibility = View.VISIBLE
        tvEmpty.visibility = View.GONE
        containerList.visibility = View.GONE
        btnLoadMore.visibility = View.GONE
    }

    private fun showEmpty() {
        tvLoading.visibility = View.GONE
        tvEmpty.visibility = View.VISIBLE
        containerList.visibility = View.GONE
        btnLoadMore.visibility = View.GONE
    }

    private fun showList() {
        tvLoading.visibility = View.GONE
        tvEmpty.visibility = View.GONE
        containerList.visibility = View.VISIBLE
    }

    private val Int.dp: Int get() = (this * resources.displayMetrics.density).toInt()

    companion object {
        private const val TAB_SELL = 1
        private const val TAB_BUY = 0
        private const val PAGE_SIZE = 10
    }
}
