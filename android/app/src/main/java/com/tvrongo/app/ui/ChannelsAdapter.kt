package com.tvrongo.app.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.tvrongo.app.R
import com.tvrongo.app.data.Channel
import com.tvrongo.app.databinding.ItemChannelBinding
import com.tvrongo.app.databinding.ItemSectionHeaderBinding

/** Lista de canale: antete de categorie + canale cu badge cu numărul de surse. */
class ChannelsAdapter(
    private val onClick: (Channel) -> Unit,
    private val onLongClick: (Channel) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    sealed class Row {
        data class Header(val title: String) : Row()
        data class Item(val channel: Channel, val sourceCount: Int) : Row()
    }

    private val rows = ArrayList<Row>()

    fun submit(newRows: List<Row>) {
        rows.clear()
        rows.addAll(newRows)
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = rows.size

    override fun getItemViewType(position: Int): Int = when (rows[position]) {
        is Row.Header -> TYPE_HEADER
        is Row.Item -> TYPE_ITEM
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_HEADER) {
            HeaderVH(ItemSectionHeaderBinding.inflate(inflater, parent, false))
        } else {
            ItemVH(ItemChannelBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is Row.Header -> (holder as HeaderVH).bind(row)
            is Row.Item -> (holder as ItemVH).bind(row)
        }
    }

    inner class HeaderVH(private val b: ItemSectionHeaderBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(row: Row.Header) {
            b.title.text = row.title
        }
    }

    inner class ItemVH(private val b: ItemChannelBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(row: Row.Item) {
            b.name.text = row.channel.n
            val count = row.sourceCount
            b.sourceBadge.text = when {
                count == 0 -> "0 surse"
                count == 1 -> "1 sursă"
                else -> "$count surse"
            }
            when {
                count == 0 -> {
                    b.sourceBadge.setBackgroundResource(R.drawable.badge_warn)
                    b.sourceBadge.setTextColor(b.root.context.getColor(R.color.warn_fg))
                }
                count == 1 -> {
                    b.sourceBadge.setBackgroundResource(R.drawable.badge_user)
                    b.sourceBadge.setTextColor(b.root.context.getColor(R.color.primary))
                }
                else -> {
                    b.sourceBadge.setBackgroundResource(R.drawable.badge_ok)
                    b.sourceBadge.setTextColor(b.root.context.getColor(R.color.ok))
                }
            }
            b.root.setOnClickListener { onClick(row.channel) }
            b.root.setOnLongClickListener {
                onLongClick(row.channel)
                true
            }
            // logo-ul se încarcă din rețea (Coil); placeholder simplu între timp
            b.logo.setImageResource(R.drawable.ic_placeholder)
            try {
                val req = coil.request.ImageRequest.Builder(b.logo.context)
                    .data(row.channel.l)
                    .target(b.logo)
                    .build()
                coil.imageLoader(b.logo.context).enqueue(req)
            } catch (e: Exception) {
                // rămâne placeholder-ul
            }
        }
    }

    companion object {
        private const val TYPE_HEADER = 0
        private const val TYPE_ITEM = 1
    }
}
