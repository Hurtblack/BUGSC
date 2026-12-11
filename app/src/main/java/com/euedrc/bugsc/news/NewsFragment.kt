package com.euedrc.bugsc.news

import android.os.Bundle
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.euedrc.bugsc.R
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.ui.ImagePreviewDialog
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class NewsFragment : Fragment() {

    private lateinit var repo: NewsRepository
    private lateinit var etSearch: EditText
    private lateinit var btnSearch: ImageView
    private lateinit var btnRefresh: ImageView
    private lateinit var tvStatus: TextView
    private lateinit var tvPage: TextView
    private lateinit var tvPaging: TextView
    private lateinit var container: LinearLayout
    private lateinit var scrollView: ScrollView

    private val pagination = NewsPaginationState()
    private val carousels = mutableListOf<NewsImageCarousel>()
    private var currentQuery = ""
    private var requestGeneration = 0
    private var request: Job? = null
    private var firstPagePending = false
    private var retryFirstPage = false
    private var feedCaption = ""

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_news, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        repo = NewsRepository(requireContext())
        etSearch = view.findViewById(R.id.et_news_search)
        btnSearch = view.findViewById(R.id.btn_news_search)
        btnRefresh = view.findViewById(R.id.btn_news_refresh)
        tvStatus = view.findViewById(R.id.tv_news_status)
        tvPage = view.findViewById(R.id.tv_news_page)
        tvPaging = view.findViewById(R.id.tv_news_paging)
        container = view.findViewById(R.id.container_news_list)
        scrollView = view.findViewById(R.id.scroll_news)

        btnSearch.setOnClickListener { submitSearch() }
        btnRefresh.setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("news", "refresh")
            loadFirstPage()
        }
        etSearch.setOnEditorActionListener { _, _, event ->
            if (event == null || event.keyCode == KeyEvent.KEYCODE_ENTER) {
                submitSearch()
                true
            } else {
                false
            }
        }
        tvPaging.setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("news", "load_more")
            if (retryFirstPage) loadFirstPage() else loadNextPage()
        }
        scrollView.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            val contentHeight = scrollView.getChildAt(0)?.height ?: return@setOnScrollChangeListener
            if (!firstPagePending && !retryFirstPage && pagination.canAutoLoad &&
                contentHeight - scrollView.height - scrollY <= dp(240)
            ) {
                loadNextPage()
            }
        }

        val initialGeneration = requestGeneration
        viewLifecycleOwner.lifecycleScope.launch {
            val cached = withContext(Dispatchers.IO) { repo.loadCachedFirstPage() }
            if (requestGeneration != initialGeneration) return@launch
            if (currentQuery.isEmpty() && cached != null) {
                pagination.seedFirstPage(cached.items, Int.MAX_VALUE)
                showFeedCaption("本地缓存", cached.cachedAt)
                renderItems(cached.items, replace = true)
            }
            loadFirstPage()
        }
    }

    override fun onStart() {
        super.onStart()
        carousels.forEach(NewsImageCarousel::resume)
    }

    override fun onStop() {
        carousels.forEach(NewsImageCarousel::pause)
        super.onStop()
    }

    override fun onDestroyView() {
        carousels.forEach(NewsImageCarousel::pause)
        carousels.clear()
        request = null
        firstPagePending = false
        retryFirstPage = false
        feedCaption = ""
        super.onDestroyView()
    }

    private fun loadFirstPage() {
        val generation = ++requestGeneration
        val query = currentQuery
        request?.cancel()
        firstPagePending = true
        retryFirstPage = false
        btnRefresh.isEnabled = false
        btnRefresh.alpha = 0.45f
        showMainStatus(if (query.isEmpty()) "正在刷新资讯…" else "正在刷新搜索结果…")
        showPagingStatus("正在加载…", clickable = false, colorRes = R.color.hud_text_3)

        request = viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val pageInfo = repo.fetchPageInfo(query)
                    val items = repo.fetchPage(pageNumber = 1, searchText = query)
                    val encoded = if (query.isEmpty()) NewsCacheCodec.encode(items, System.currentTimeMillis()) else null
                    Triple(items, pageInfo, encoded)
                }
            }
            if (generation != requestGeneration) return@launch
            btnRefresh.isEnabled = true
            btnRefresh.alpha = 1f
            firstPagePending = false
            result.onSuccess { (items, pageInfo, encoded) ->
                pagination.reset(pageInfo.totalPages)
                val uniqueItems = pagination.complete(1, items)
                encoded?.let(repo::saveFirstPage)
                showFeedCaption("实时资讯", System.currentTimeMillis())
                renderItems(uniqueItems, replace = true)
                scrollView.scrollTo(0, 0)
                updatePagingStatus()
                scrollView.post(::maybeLoadMore)
            }.onFailure {
                retryFirstPage = true
                val reason = when (it) {
                    is java.net.SocketTimeoutException -> "请求超时"
                    is java.io.IOException -> "网络连接失败"
                    is IllegalStateException -> it.message?.takeIf { msg -> msg.startsWith("资讯源返回 ") } ?: "响应异常"
                    else -> "资讯数据异常"
                }
                val retained = feedCaption.takeIf(String::isNotBlank)?.let { label -> " · $label" }.orEmpty()
                showMainStatus("刷新失败：$reason$retained", R.color.hud_pill_red_text)
                showPagingStatus("重试刷新", clickable = true, colorRes = R.color.hud_pill_red_text)
            }
        }
    }

    private fun loadNextPage() {
        if (firstPagePending || retryFirstPage || !this::container.isInitialized) return
        val page = pagination.beginNextPage() ?: return
        val generation = requestGeneration
        val query = currentQuery
        showPagingStatus("正在加载更多...", clickable = false, colorRes = R.color.hud_text_3)

        request = viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { repo.fetchPage(pageNumber = page, searchText = query) }
            }
            if (generation != requestGeneration) return@launch
            result.onSuccess { items ->
                appendItems(pagination.complete(page, items))
                updatePagingStatus()
                scrollView.post(::maybeLoadMore)
            }.onFailure {
                pagination.fail(page)
                showPagingStatus("加载失败，点击重试", clickable = true, colorRes = R.color.hud_pill_red_text)
            }
        }
    }

    private fun maybeLoadMore() {
        if (view == null || firstPagePending || retryFirstPage || !pagination.canAutoLoad) return
        val contentHeight = scrollView.getChildAt(0)?.height ?: return
        if (contentHeight - scrollView.height - scrollView.scrollY <= dp(240)) loadNextPage()
    }

    private fun submitSearch() {
        currentQuery = etSearch.text.toString().trim()
        AnalyticsTracker.get(requireContext()).trackFeatureClick("news", "search")
        clearRenderedItems()
        feedCaption = ""
        tvPage.visibility = View.GONE
        loadFirstPage()
    }

    private fun renderItems(items: List<NewsItem>, replace: Boolean) {
        if (replace) clearRenderedItems()
        if (items.isEmpty() && container.childCount == 0) {
            showMainStatus("暂无资讯 · $feedCaption")
            return
        }
        appendItems(items)
    }

    private fun appendItems(items: List<NewsItem>) {
        items.forEach { container.addView(buildItemView(it)) }
    }

    private fun clearRenderedItems() {
        carousels.forEach(NewsImageCarousel::pause)
        carousels.clear()
        container.removeAllViews()
    }

    /** 资讯行：标题完整换行 + 发布者与时间；摘要只在阅读器里出现。 */
    private fun buildItemView(item: NewsItem): View {
        val row = layoutInflater.inflate(R.layout.hud_home_news_row, container, false)
        val byline = newsByline(item)
        val tag = item.tag.trim()
        row.findViewById<TextView>(R.id.news_title).text = item.title
        row.findViewById<TextView>(R.id.news_by).apply {
            text = byline
            visibility = if (byline.isEmpty()) View.GONE else View.VISIBLE
        }
        row.findViewById<TextView>(R.id.news_tag).apply {
            text = tag
            // 署名回退到来源时不再重复显示来源标签
            visibility = if (tag.isEmpty() || byline.contains(tag)) View.GONE else View.VISIBLE
        }
        row.findViewById<View>(R.id.news_by_row).visibility =
            if (byline.isEmpty() && tag.isEmpty()) View.GONE else View.VISIBLE
        row.setOnClickListener { NewsReaderDialog.show(this@NewsFragment, item) }

        val media = row.findViewById<FrameLayout>(R.id.news_media)
        if (item.imageUrls.isNotEmpty()) {
            val carousel = NewsImageCarousel(this, item.imageUrls, ::showImagePreview)
            carousel.view.layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
            media.addView(carousel.view)
            carousels += carousel
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) carousel.resume()
        } else {
            // 无图条目使用整行宽度
            media.visibility = View.GONE
        }
        return row
    }

    private fun updatePagingStatus() {
        if (pagination.hasMorePages) {
            showPagingStatus("加载更多", clickable = true)
        } else {
            showPagingStatus("已加载全部资讯", clickable = false, colorRes = R.color.hud_text_3)
        }
        updatePageIndicator()
    }

    private fun showPagingStatus(
        text: String,
        clickable: Boolean,
        colorRes: Int = R.color.hud_text_1,
    ) {
        tvPaging.visibility = View.VISIBLE
        tvPaging.text = text
        tvPaging.isClickable = clickable
        tvPaging.setTextColor(ContextCompat.getColor(requireContext(), colorRes))
    }

    private fun showMainStatus(text: String, colorRes: Int = R.color.hud_text_2) {
        tvStatus.visibility = View.VISIBLE
        tvStatus.text = text
        tvStatus.setTextColor(ContextCompat.getColor(requireContext(), colorRes))
    }

    /** 说明行：来源与最近一次更新时间。 */
    private fun showFeedCaption(source: String, updatedAt: Long) {
        feedCaption = source + " · " + formatClock(updatedAt) + " 更新"
        showMainStatus(feedCaption)
    }

    private fun updatePageIndicator() {
        if (pagination.totalPages > 1) {
            tvPage.visibility = View.VISIBLE
            tvPage.text = "第 " + pagination.currentPage + " 页"
        } else {
            tvPage.visibility = View.GONE
        }
    }

    private fun formatClock(millis: Long): String =
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(millis))

    private fun showImagePreview(imageUrls: List<String>, initialIndex: Int) {
        AnalyticsTracker.get(requireContext()).trackFeatureClick("news", "preview_image")
        ImagePreviewDialog.show(this, imageUrls, initialIndex)
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics,
    ).toInt()
}

internal fun newsByline(item: NewsItem): String =
    listOf(item.author.ifBlank { item.tag }, formatPubDate(item.pubDate))
        .filter(String::isNotBlank).joinToString(" · ")

private fun formatPubDate(raw: String): String {
    if (raw.isBlank()) return ""
    val timestamp = runCatching {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .parse(raw)?.time
    }.getOrNull() ?: return raw
    return DateUtils.getRelativeTimeSpanString(
        timestamp,
        System.currentTimeMillis(),
        DateUtils.MINUTE_IN_MILLIS,
    ).toString()
}
