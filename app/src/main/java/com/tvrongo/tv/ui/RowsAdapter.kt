package com.tvrongo.tv.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.tvrongo.tv.data.Channel
import com.tvrongo.tv.databinding.ItemCategoryRowBinding

/** Un rând din ecranul principal: o categorie + canalele ei. */
data class RowItem(
    val title: String,
    val subtitle: String,
    val channels: List<Channel>,
)

/**
 * Lista verticală de rânduri (categorii), fiecare cu propria listă
 * orizontală de canale — modelul clasic de navigare pe Android TV.
 */
class RowsAdapter(
    private val onChannelClick: (Channel) -> Unit,
    private val onChannelFocused: (Channel, ChannelCardAdapter.ChannelCardViewHolder) -> Unit,
) : RecyclerView.Adapter<RowsAdapter.RowViewHolder>() {

    private var items: List<RowItem> = emptyList()

    fun submitItems(newItems: List<RowItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowViewHolder {
        val binding = ItemCategoryRowBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return RowViewHolder(binding)
    }

    override fun onBindViewHolder(holder: RowViewHolder, position: Int) {
        val item = items[position]
        holder.bind(item)
    }

    override fun getItemCount(): Int = items.size

    inner class RowViewHolder(
        private val binding: ItemCategoryRowBinding,
    ) : RecyclerView.ViewHolder(binding.root) {

        private val channelAdapter = ChannelCardAdapter(onChannelClick, onChannelFocused)

        init {
            binding.rowChannels.apply {
                layoutManager = LinearLayoutManager(context, RecyclerView.HORIZONTAL, false)
                adapter = channelAdapter
                setHasFixedSize(true)
                // Fără animații de item: pe TV produc sărituri de focus.
                itemAnimator = null
            }
        }

        fun bind(item: RowItem) {
            binding.rowTitle.text = item.title
            binding.rowCount.text = item.subtitle
            channelAdapter.submitList(item.channels)
        }
    }
}
