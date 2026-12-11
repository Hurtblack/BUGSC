package com.euedrc.bugsc.wb

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.euedrc.bugsc.R
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.databinding.FragmentWbBinding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class WbSearchState : ViewModel() {
    var query = ""
}

class WbFragment : Fragment(R.layout.fragment_wb) {
    private val searchState: WbSearchState by activityViewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ui = FragmentWbBinding.bind(view)
        ViewCompat.setOnApplyWindowInsetsListener(view) { target, insets ->
            target.updatePadding(bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom)
            insets
        }
        val repo = WbRepository(requireContext())
        val adapter = WbOfferAdapter(this, onUpgrade = {
            open("ship_upgrades", "https://robertsspaceindustries.com/en/pledge/ship-upgrades")
        }, onDetail = { open("ship_detail", it) })
        ui.wbOffers.layoutManager = LinearLayoutManager(requireContext())
        ui.wbOffers.adapter = adapter
        var snapshot: WbSnapshot? = null
        var readingLocal = true

        fun render() {
            val query = searchState.query.trim()
            val current = snapshot
            val items = current?.catalog?.items.orEmpty()
            val matches = if (query.isEmpty()) items else items.filter {
                it.nameEn.contains(query, ignoreCase = true) || it.nameZh?.contains(query, ignoreCase = true) == true
            }
            adapter.submitList(matches)
            ui.tvWbUpdated.text = current?.let {
                listOf(it.source.label, formatTime(it.catalog.generatedAt)).filter(String::isNotBlank).joinToString(" · ")
            }
            ui.wbCount.text = when {
                current == null -> ""
                query.isEmpty() -> "${items.size} 艘"
                else -> "${matches.size} / ${items.size} 艘"
            }
            ui.wbEmpty.isVisible = matches.isEmpty()
            ui.wbEmpty.text = when {
                readingLocal -> "正在读取 WB 快照…"
                current == null -> "暂无可用快照"
                items.isEmpty() -> "当前没有 WB 折扣船"
                else -> "没有匹配的折扣船"
            }
        }

        fun sync(manual: Boolean) {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("daily_wb", "refresh")
            ui.btnWbSync.isEnabled = false
            ui.btnWbSync.text = "刷新中"
            ui.tvWbStatus.isVisible = false
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    val result = withContext(Dispatchers.IO) { repo.refreshSnapshot() }
                    snapshot = result.snapshot
                    render()
                    if (!result.updated) {
                        ui.tvWbStatus.text = "远端快照较旧，已保留当前数据"
                        ui.tvWbStatus.isVisible = true
                    } else if (manual) {
                        toast("已更新最新折扣船")
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    ui.tvWbStatus.text = if (snapshot == null) "刷新失败，可点实时刷新重试" else "刷新失败，保留上次数据 · 可重试"
                    ui.tvWbStatus.isVisible = true
                }
                ui.btnWbSync.text = "实时刷新"
                ui.btnWbSync.isEnabled = true
            }
        }

        ui.wbBack.setOnClickListener { findNavController().navigateUp() }
        ui.wbSearch.setText(searchState.query)
        ui.wbSearch.doAfterTextChanged {
            searchState.query = it.toString()
            render()
        }
        ui.wbSearch.setOnEditorActionListener { field, action, _ ->
            if (action != EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
            val keyboard = field.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            keyboard.hideSoftInputFromWindow(field.windowToken, 0)
            field.clearFocus()
            true
        }
        ui.btnWbSync.setOnClickListener { sync(manual = true) }
        ui.btnWbSync.isEnabled = false
        render()
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                snapshot = withContext(Dispatchers.IO) { repo.loadSnapshot() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ui.tvWbStatus.text = "读取快照失败，可点实时刷新重试"
                ui.tvWbStatus.isVisible = true
            }
            readingLocal = false
            render()
            if (snapshot != null) sync(manual = false) else ui.btnWbSync.isEnabled = true
        }
    }

    private fun open(action: String, url: String) {
        AnalyticsTracker.get(requireContext()).trackFeatureClick("daily_wb", action)
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { toast("无法打开链接，请重试") }
    }

    private fun toast(message: String) =
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()

    private fun formatTime(iso: String): String {
        if (iso.isBlank()) return ""
        val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        parser.timeZone = TimeZone.getTimeZone("UTC")
        val date = runCatching { parser.parse(iso) }.getOrNull() ?: return iso
        return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(date)
    }
}
