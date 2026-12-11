package com.euedrc.bugsc

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.euedrc.bugsc.analytics.AnalyticsTracker

/**
 * Opens an official RSI page inside the app with the existing session injected, so that
 * official operations (upgrade, buy-back) happen on RSI's own page and confirmation UI.
 */
class RsiOfficialPageFragment : Fragment() {

    private lateinit var webView: WebView
    private lateinit var tvStatus: TextView
    private lateinit var btnBack: Button
    private lateinit var btnForward: Button

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_rsi_official_page, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val requested = arguments?.getString(ARG_URL).orEmpty()
        val url = if (RsiOfficialPages.isOfficial(requested)) requested else RsiOfficialPages.PLEDGES
        val title = arguments?.getString(ARG_TITLE).orEmpty().ifBlank { "RSI 官方页面" }

        view.findViewById<TextView>(R.id.tv_official_title).text = title
        tvStatus = view.findViewById(R.id.tv_official_status)
        btnBack = view.findViewById(R.id.btn_official_back)
        btnForward = view.findViewById(R.id.btn_official_forward)
        webView = view.findViewById(R.id.web_official)

        RsiWebViewSetup.configure(webView)
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val target = request.url.toString()
                if (RsiOfficialPages.isOfficial(target)) return false
                openExternally(target)
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                tvStatus.text = "正在打开 $title ..."
                updateNavButtons()
            }

            override fun onPageFinished(view: WebView, url: String?) {
                RsiWebViewSetup.enableScrollableDialogs(view)
                tvStatus.text = "已在应用内打开官方页面，操作与确认均由 RSI 页面完成。"
                if (url == requested && arguments?.containsKey(ARG_BUYBACK_ID) == true) {
                    showBuybackPledge(view, arguments?.getLong(ARG_BUYBACK_ID) ?: 0)
                }
                updateNavButtons()
            }
        }

        val close = view.findViewById<Button>(R.id.btn_official_close)
        if (findNavController().previousBackStackEntry?.destination?.id == R.id.BuybackFragment) close.text = "返回回购"
        close.setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("inventory", "official_close")
            findNavController().popBackStack()
        }
        view.findViewById<Button>(R.id.btn_official_reload).setOnClickListener { load(url) }
        btnBack.setOnClickListener { if (webView.canGoBack()) webView.goBack() }
        btnForward.setOnClickListener { if (webView.canGoForward()) webView.goForward() }

        load(url)
    }

    // Only scroll the official list. RSI owns every action button on it.
    private fun showBuybackPledge(view: WebView, id: Long) {
        if (id <= 0) return
        view.evaluateJavascript("""
            (function() {
                for (const link of document.querySelectorAll('article.pledge .holosmallbtn')) {
                    const path = (link.pathname || '').replace(/\/$/, '');
                    if (link.dataset.pledgeid === '$id' || path.split('/').pop() === '$id') {
                        link.closest('article.pledge').scrollIntoView({block: 'center'});
                        return true;
                    }
                }
                return false;
            })()
        """.trimIndent()) { located ->
            if (located == "false" && this.view != null && view.url == arguments?.getString(ARG_URL)) {
                tvStatus.text = "官网列表已更新，请按物品名称核对后继续。"
            }
        }
    }

    private fun load(url: String) {
        val session = RsiCookieStore.injectIntoWebView(requireContext(), webView)
        tvStatus.text = if (session.isLoggedIn) {
            "已注入 RSI 登录状态，正在打开页面..."
        } else {
            "未找到 RSI 登录状态，请先在机库页登录后再操作。"
        }
        webView.loadUrl(url)
    }

    private fun openExternally(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { tvStatus.text = "无法打开外部链接" }
    }

    private fun updateNavButtons() {
        btnBack.isEnabled = webView.canGoBack()
        btnForward.isEnabled = webView.canGoForward()
    }

    override fun onDestroyView() {
        if (::webView.isInitialized) webView.stopLoading()
        super.onDestroyView()
    }

    companion object {
        const val ARG_URL = "url"
        const val ARG_TITLE = "title"
        const val ARG_BUYBACK_ID = "buybackId"
    }
}
