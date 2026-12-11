package com.euedrc.bugsc

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView

/**
 * Virtualized hangar rows. Row identity is the pledge id, so a progressive refresh or a
 * filter change only rebinds what actually changed instead of re-inflating the whole list.
 */
internal class InventoryAdapter(
    private val fragment: Fragment,
    private val onOpen: (InventoryStack) -> Unit,
) : ListAdapter<InventoryStack, InventoryAdapter.RowHolder>(Diff) {

    private val thumbPx: Int = (72 * fragment.resources.displayMetrics.density).toInt()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_inventory_row, parent, false)
        return RowHolder(view)
    }

    override fun onBindViewHolder(holder: RowHolder, position: Int) = holder.bind(getItem(position))

    inner class RowHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val image: ImageView = view.findViewById(R.id.iv_row_image)
        private val title: TextView = view.findViewById(R.id.tv_row_title)
        private val subtitle: TextView = view.findViewById(R.id.tv_row_subtitle)
        private val value: TextView = view.findViewById(R.id.tv_row_value)
        private val reclaim: TextView = view.findViewById(R.id.tv_row_reclaim)
        private val badges: TextView = view.findViewById(R.id.tv_row_badges)
        private val date: TextView = view.findViewById(R.id.tv_row_date)

        fun bind(stack: InventoryStack) {
            val row = stack.first
            title.text = if (stack.rows.size > 1) "${row.display.title} ×${stack.rows.size}" else row.display.title
            subtitle.text = row.display.subtitle
            subtitle.visibility = if (row.display.subtitle.isBlank()) View.GONE else View.VISIBLE
            // 当前价值是主数字（放大加粗）；可融价值作为次要信息放在下一行。缺失都显示 --，不伪造 0。
            value.text = row.currentValueCents?.let(InventoryListModel::money) ?: "--"
            reclaim.text = if (row.item.priceAvailable) InventoryListModel.money(row.item.priceCents.toLong()) else "--"
            val marks = buildList {
                if (row.item.canReclaim) add("可融")
                if (row.item.canGift) add("可赠")
                if (row.item.canUpgrade) add("可升")
            }
            badges.text = marks.joinToString(" · ")
            badges.visibility = if (marks.isEmpty()) View.GONE else View.VISIBLE
            date.text = row.item.date
            date.visibility = if (row.item.date.isBlank()) View.GONE else View.VISIBLE
            image.setImageDrawable(null)
            image.contentDescription = row.display.title
            ImageLoader.load(
                fragment,
                image,
                row.display.imageUrl,
                mapOf("Referer" to "https://robertsspaceindustries.com/"),
                thumbPx,
                thumbPx,
            )
            itemView.setOnClickListener { onOpen(stack) }
        }
    }

    private object Diff : DiffUtil.ItemCallback<InventoryStack>() {
        override fun areItemsTheSame(oldItem: InventoryStack, newItem: InventoryStack): Boolean =
            oldItem.first.id == newItem.first.id

        override fun areContentsTheSame(oldItem: InventoryStack, newItem: InventoryStack): Boolean =
            oldItem == newItem
    }
}
