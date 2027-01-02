package com.gpstv.player.ui.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.gpstv.player.R
import com.gpstv.player.data.model.Channel
import com.gpstv.player.databinding.ItemChannelBinding

class ChannelAdapter(
    private val onChannelSelected: (Channel) -> Unit
) : RecyclerView.Adapter<ChannelAdapter.ViewHolder>() {

    private var items: List<Channel> = emptyList()
    private var activeChannelId: String? = null

    fun submitList(newItems: List<Channel>, currentActiveId: String?) {
        items = newItems
        activeChannelId = currentActiveId
        notifyDataSetChanged()
    }

    fun setActiveChannel(channelId: String?) {
        if (activeChannelId == channelId) return
        val oldIndex = items.indexOfFirst { it.id == activeChannelId }
        val newIndex = items.indexOfFirst { it.id == channelId }
        activeChannelId = channelId
        if (oldIndex >= 0) notifyItemChanged(oldIndex)
        if (newIndex >= 0) notifyItemChanged(newIndex)
    }

    fun getActiveIndex(): Int = items.indexOfFirst { it.id == activeChannelId }.coerceAtLeast(0)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemChannelBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        holder.bind(item, item.id == activeChannelId)
    }

    override fun getItemCount(): Int = items.size

    inner class ViewHolder(
        private val binding: ItemChannelBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: Channel, isActive: Boolean) {
            binding.tvChannelNumber.text = item.number.toString()
            binding.tvChannelName.text = item.name
            binding.tvChannelGroup.text = item.group
            binding.root.isSelected = isActive
            binding.viewActiveDot.visibility = if (isActive) View.VISIBLE else View.GONE

            if (!item.logoUrl.isNullOrBlank()) {
                Glide.with(binding.ivChannelLogo)
                    .load(item.logoUrl)
                    .override(96, 72)
                    .format(DecodeFormat.PREFER_RGB_565)
                    .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
                    .placeholder(R.drawable.ic_tv_placeholder)
                    .error(R.drawable.ic_tv_placeholder)
                    .into(binding.ivChannelLogo)
            } else {
                Glide.with(binding.ivChannelLogo).clear(binding.ivChannelLogo)
                binding.ivChannelLogo.setImageResource(R.drawable.ic_tv_placeholder)
            }

            binding.root.setOnClickListener {
                onChannelSelected(item)
            }
        }
    }
}
