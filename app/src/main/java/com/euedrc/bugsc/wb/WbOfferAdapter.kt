package com.euedrc.bugsc.wb

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.euedrc.bugsc.ImageLoader
import com.euedrc.bugsc.R
import com.euedrc.bugsc.databinding.ItemWbOfferBinding
import kotlin.math.abs

internal class WbOfferAdapter(
    private val fragment: Fragment,
    private val onUpgrade: () -> Unit,
    private val onDetail: (String) -> Unit,
) : ListAdapter<WbItem, WbOfferAdapter.Holder>(Diff) {
    init {
        stateRestorationPolicy = StateRestorationPolicy.PREVENT_WHEN_EMPTY
    }

    class Holder(val ui: ItemWbOfferBinding) : RecyclerView.ViewHolder(ui.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemWbOfferBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = getItem(position)
        val ui = holder.ui
        val translatedName = item.nameZh?.takeIf { it.isNotBlank() && !it.equals(item.nameEn, ignoreCase = true) }
        ui.shipName.text = translatedName ?: item.nameEn
        ui.englishName.isVisible = translatedName != null
        ui.englishName.text = item.nameEn
        ui.bindPrices(item)
        ui.root.setOnClickListener { onUpgrade() }
        val url = item.url?.takeIf(String::isNotBlank)
        ui.detail.isVisible = url != null
        ui.detail.setOnClickListener { url?.let(onDetail) }
        ui.artwork.tag = null
        ui.artwork.setImageDrawable(null)
        fun loadArtwork() {
            ui.retryImage.isVisible = false
            val size = ui.artwork.parent as android.view.View
            ImageLoader.load(fragment, ui.artwork, item.thumbnail,
                headers = mapOf("Referer" to "https://robertsspaceindustries.com/"),
                requestedWidth = size.layoutParams.width, requestedHeight = size.layoutParams.height,
                onUnavailable = { ui.retryImage.isVisible = true })
        }
        ui.retryImage.setOnClickListener { loadArtwork() }
        loadArtwork()
    }

    private object Diff : DiffUtil.ItemCallback<WbItem>() {
        override fun areItemsTheSame(oldItem: WbItem, newItem: WbItem) =
            oldItem.nameEn == newItem.nameEn && oldItem.url == newItem.url && oldItem.currency == newItem.currency
        override fun areContentsTheSame(oldItem: WbItem, newItem: WbItem) = oldItem == newItem
    }
}

internal fun ItemWbOfferBinding.bindPrices(item: WbItem) {
    warbond.text = item.warbondPrice?.wbMoney(item.currency) ?: "暂无"
    standard.text = "原价 ${item.standardPrice?.wbMoney(item.currency) ?: "暂无"}"
    val savings = item.savings
    differenceLabel.text = if (savings != null && savings < 0) "高于原价" else "节省"
    difference.text = savings?.let { abs(it).wbMoney(item.currency) } ?: "暂无"
    val color = when {
        savings == null || savings == 0.0 -> R.color.hud_text_2
        savings > 0 -> R.color.sc_ok
        else -> R.color.hud_pill_amber_text
    }
    difference.setTextColor(ContextCompat.getColor(root.context, color))
}
