package com.tvrongo.tv.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.tvrongo.tv.R
import com.tvrongo.tv.data.ProgramItem
import com.tvrongo.tv.databinding.ItemProgramBinding

/**
 * Grila de program a unui canal. Fiecare rând are un clopoțel care
 * programează (sau anulează) amintirea.
 */
class GuideAdapter(
    private val onPlay: () -> Unit,
    private val onReminderToggle: (ProgramItem) -> Unit,
) : RecyclerView.Adapter<GuideAdapter.ProgramViewHolder>() {

    private var items: List<ProgramItem> = emptyList()
    private var channelKey: String = ""
    private var scheduled: Set<String> = emptySet()

    fun submitItems(channelKey: String, list: List<ProgramItem>) {
        this.channelKey = channelKey
        this.items = list
        notifyDataSetChanged()
    }

    /** Id-urile amintirilor active, ca să aprindem clopoțelele. */
    fun submitScheduled(ids: Set<String>) {
        scheduled = ids
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ProgramViewHolder {
        val binding = ItemProgramBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ProgramViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ProgramViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    private fun reminderId(item: ProgramItem): String? =
        item.startMillis?.let { com.tvrongo.tv.db.ReminderEntity.idFor(channelKey, it) }

    inner class ProgramViewHolder(
        private val binding: ItemProgramBinding,
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: ProgramItem) {
            binding.programTime.text = item.startLabel
            binding.programTitle.text = item.title

            val meta = buildList {
                if (item.endLabel.isNotBlank()) add("până la ${item.endLabel}")
                if (item.startMillis == null) add("oră indisponibilă")
            }.joinToString(" · ")
            binding.programMeta.text = meta
            binding.programMeta.visibility =
                if (meta.isBlank()) android.view.View.GONE else android.view.View.VISIBLE

            binding.programNowBadge.visibility =
                if (item.isNow) android.view.View.VISIBLE else android.view.View.GONE

            val id = reminderId(item)
            if (id == null) {
                binding.programBell.visibility = android.view.View.INVISIBLE
                binding.programBell.isEnabled = false
            } else {
                binding.programBell.visibility = android.view.View.VISIBLE
                binding.programBell.isEnabled = true
                binding.programBell.isActivated = scheduled.contains(id)
                binding.programBell.contentDescription = binding.root.context.getString(
                    if (scheduled.contains(id)) R.string.reminder_on else R.string.reminder_off,
                )
                binding.programBell.setOnClickListener { onReminderToggle(item) }
            }

            binding.root.setOnClickListener { onPlay() }
        }
    }
}
