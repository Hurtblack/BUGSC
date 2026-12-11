package com.euedrc.bugsc

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.euedrc.bugsc.blueprint.MissionPresenter
import com.euedrc.bugsc.blueprint.RewardMission

internal class MissionResultsAdapter(
    private val openMission: (RewardMission) -> Unit,
) : ListAdapter<RewardMission, MissionResultsAdapter.Holder>(object : DiffUtil.ItemCallback<RewardMission>() {
    override fun areItemsTheSame(oldItem: RewardMission, newItem: RewardMission) = oldItem.guid == newItem.guid
    override fun areContentsTheSame(oldItem: RewardMission, newItem: RewardMission) = oldItem == newItem
}) {
    init {
        stateRestorationPolicy = StateRestorationPolicy.PREVENT_WHEN_EMPTY
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val row = LayoutInflater.from(parent.context).inflate(R.layout.hud_bp_item_mission, parent, false)
        row.setBackgroundResource(R.drawable.hud_tools_row_bg)
        row.isFocusable = true
        return Holder(row).also { holder ->
            row.setOnClickListener {
                val position = holder.bindingAdapterPosition
                if (position != RecyclerView.NO_POSITION) openMission(getItem(position))
            }
        }
    }

    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(getItem(position))

    class Holder(row: View) : RecyclerView.ViewHolder(row) {
        private val title = row.findViewById<TextView>(R.id.mission_title)
        private val contextLine = row.findViewById<TextView>(R.id.mission_context)
        private val reward = row.findViewById<TextView>(R.id.mission_reward)
        private val sharing = row.findViewById<TextView>(R.id.mission_sharing)

        fun bind(mission: RewardMission) {
            title.text = mission.displayTitle
            contextLine.text = MissionPresenter.listContext(mission.cardSecondaryLine, mission.listFlags)
            contextLine.isVisible = contextLine.text.isNotEmpty()
            reward.text = MissionPresenter.listReward(mission.rewardUec)
            reward.setTextColor(itemView.context.getColor(if (mission.rewardUec == null) R.color.hud_text_3 else R.color.sc_accent))
            sharing.text = MissionPresenter.listSharing(mission.canBeShared)
            val sharingColor = when (mission.canBeShared) {
                true -> R.color.hud_pill_green_text
                false -> R.color.hud_pill_red_text
                null -> R.color.hud_text_3
            }
            sharing.setTextColor(itemView.context.getColor(sharingColor))
        }
    }
}
