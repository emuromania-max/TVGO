package com.tvrongo.tv.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.tvrongo.tv.R
import com.tvrongo.tv.data.Channel
import com.tvrongo.tv.databinding.ItemChannelBinding

/**
 * Rând orizontal de canale. Cardurile cresc ușor la focus, ca să se vadă
 * clar pe ce este telecomanda (comportament standard pe Android TV).
 */
class ChannelCardAdapter(
    private val onClick: (Channel) -> Unit,
    private val onFocus: (Channel, ChannelCardViewHolder) -> Unit,
) : RecyclerView.Adapter<ChannelCardAdapter.ChannelCardViewHolder>() {

    private var items: List<Channel> = emptyList()

    fun submitList(channels: List<Channel>) {
        items = channels
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChannelCardViewHolder {
        val binding = ItemChannelBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ChannelCardViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ChannelCardViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class ChannelCardViewHolder(
        private val binding: ItemChannelBinding,
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundChannel: Channel? = null

        fun bind(channel: Channel) {
            boundChannel = channel
            binding.channelName.text = channel.name
            binding.channelNow.text = ""

            if (channel.logoUrl.isNullOrBlank()) {
                binding.channelLogo.setImageDrawable(null)
                binding.channelFallbackIcon.visibility = android.view.View.VISIBLE
            } else {
                binding.channelFallbackIcon.visibility = android.view.View.GONE
                binding.channelLogo.load(channel.logoUrl) {
                    crossfade(true)
                    placeholder(R.drawable.ic_tv)
                    error(R.drawable.ic_tv)
                }
            }

            binding.root.setOnClickListener { onClick(channel) }
            binding.root.setOnFocusChangeListener { _, hasFocus ->
                animateFocus(hasFocus)
                if (hasFocus) onFocus(channel, this)
            }
        }

        /**
         * Actualizează linia „Acum: …". Este ignorată dacă cardul a fost
         * reciclat între timp (alt canal sau alt rând).
         */
        fun setNowText(channelKey: String, text: String) {
            if (boundChannel?.key == channelKey && bindingAdapterPosition != RecyclerView.NO_POSITION) {
                binding.channelNow.text = text
            }
        }

        private fun animateFocus(focused: Boolean) {
            val scale = if (focused) FOCUS_SCALE else 1f
            itemView.animate()
                .scaleX(scale)
                .scaleY(scale)
                .setDuration(FOCUS_ANIM_MS)
                .start()
            itemView.isSelected = focused
        }

        private companion object {
            const val FOCUS_SCALE = 1.07f
            const val FOCUS_ANIM_MS = 120L
        }
    }
}
