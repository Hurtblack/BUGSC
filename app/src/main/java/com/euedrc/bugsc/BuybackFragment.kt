package com.euedrc.bugsc

import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.euedrc.bugsc.databinding.FragmentBuybackBinding
import com.euedrc.bugsc.databinding.ItemBuybackPledgeBinding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BuybackFragment : Fragment(R.layout.fragment_buyback) {
    private var page = 1
    private var request: Job? = null

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("page", page)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val ui = FragmentBuybackBinding.bind(view)
        val session = RsiCookieStore.loadSession(requireContext())
        if (!session.isLoggedIn) {
            navigateToLoginGated(R.id.RsiLoginFragment, R.id.BuybackFragment)
            return
        }
        page = savedInstanceState?.getInt("page", page) ?: page
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom)
            insets
        }
        val adapter = PledgeAdapter(this) { item ->
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(item.title)
                .setMessage(listOf(item.contents, item.date, "回购条件与价格以 RSI 官网为准。").filter(String::isNotBlank).joinToString("\n\n"))
                .setNegativeButton("取消", null)
                .setPositiveButton("前往官网") { _, _ -> openOfficial(item) }
                .show()
        }
        ui.pledges.layoutManager = LinearLayoutManager(requireContext())
        ui.pledges.adapter = adapter
        ui.back.setOnClickListener { findNavController().popBackStack() }
        ui.official.setOnClickListener { openOfficial(null) }
        val client = RsiInventoryClient(session)
        fun load(target: Int) {
            request?.cancel()
            ui.progress.isVisible = true
            ui.retry.isVisible = false
            ui.refresh.isEnabled = false
            ui.pager.isVisible = false
            ui.status.text = "正在读取第 ${target} 页…"
            request = viewLifecycleOwner.lifecycleScope.launch {
                try {
                    val result = withContext(Dispatchers.IO) { client.fetchBuybackPage(target) }
                    if (RsiCookieStore.loadSession(requireContext()) != session) {
                        findNavController().popBackStack()
                        return@launch
                    }
                    val changed = page != target
                    page = target
                    adapter.replace(result.pledges)
                    if (changed) ui.pledges.scrollToPosition(0)
                    ui.status.text = if (result.pledges.isEmpty()) "暂无可回购的物品" else "本页 ${result.pledges.size} 件"
                    ui.pager.isVisible = page > 1 || result.hasNext
                    ui.previous.isEnabled = page > 1
                    ui.next.isEnabled = result.hasNext
                    ui.pageNumber.text = "第 ${page} 页"
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    ui.status.text = when {
                        error is InventoryParseException -> error.message
                        error is InventoryFetchException && error.statusCode in listOf(401, 403) -> "RSI 未授权访问，请到官网检查登录状态"
                        else -> "第 ${target} 页读取失败，请检查网络后重试"
                    }
                    ui.retry.isVisible = true
                    ui.retry.setOnClickListener { load(target) }
                    ui.pager.isVisible = adapter.itemCount > 0 && (page > 1 || ui.next.isEnabled)
                } finally {
                    ui.progress.isVisible = false
                    ui.refresh.isEnabled = true
                }
            }
        }
        ui.refresh.setOnClickListener { load(page) }
        ui.previous.setOnClickListener { load(page - 1) }
        ui.next.setOnClickListener { load(page + 1) }
        load(page)
    }

    private fun openOfficial(item: BuybackPledge?) {
        findNavController().navigate(R.id.RsiOfficialPageFragment, bundleOf(
            RsiOfficialPageFragment.ARG_TITLE to "RSI 回购",
            RsiOfficialPageFragment.ARG_URL to RsiBuyback.pageUrl(page),
            RsiOfficialPageFragment.ARG_BUYBACK_ID to (item?.pledgeId ?: 0L),
        ))
    }
}

private class PledgeAdapter(
    private val fragment: Fragment,
    private val onClick: (BuybackPledge) -> Unit,
) : RecyclerView.Adapter<PledgeAdapter.Holder>() {
    class Holder(val ui: ItemBuybackPledgeBinding) : RecyclerView.ViewHolder(ui.root)
    private var items = emptyList<BuybackPledge>()

    fun replace(pledges: List<BuybackPledge>) {
        items = pledges
        notifyDataSetChanged()
    }

    override fun getItemCount() = items.size
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemBuybackPledgeBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) = with(holder.ui) {
        val item = items[position]
        title.text = item.title
        contents.isVisible = item.contents.isNotBlank()
        contents.text = item.contents
        meta.text = listOf(if (item.upgrade) "升级包" else "回购物品", item.date.takeIf(String::isNotBlank)?.let { "融解于 $it" }).filterNotNull().joinToString("  ·  ")
        image.tag = null
        image.setImageResource(R.drawable.hud_ship_ic_ship)
        ImageLoader.load(fragment, image, item.imageUrl, requestedWidth = 160, requestedHeight = 160)
        root.setOnClickListener { onClick(item) }
    }
}
